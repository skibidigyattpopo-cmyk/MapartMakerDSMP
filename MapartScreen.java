package com.mapart;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class MapartScreen extends Screen {
    private static final int PER_PAGE = 24;
    // kept between openings of the screen
    private static final List<Mapart.Colour> PALETTE = Mapart.palette();
    private static String path = "";
    private static int mapsWide = 1, mapsHigh = 1;
    private static boolean staircase = false, flip = false;
    private static int dither = 1, fit = 0, turns = 0;
    private static final String[] FITS = {"Crop", "Stretch", "Borders"};
    // slider positions 0..1
    private static final double[] DEFAULTS = {0, .5, .5, .5, .5, .5, 0, 1};
    private static final int ZOOM = 0, PAN_X = 1, PAN_Y = 2, BRIGHT = 3, CONTRAST = 4, SATURATION = 5,
            SHARP = 6, STRENGTH = 7;
    private static final double[] values = DEFAULTS.clone();
    private static BufferedImage source;
    private static String sourcePath = "";
    private int redrawIn = -1; // ticks until the preview refreshes
    private static Mapart.Result result;

    private boolean blocksPage;
    private int page;
    private EditBox pathBox;
    private String status = "Drag an image onto the window or type its path";

    public MapartScreen() { super(Component.literal("Mapart Maker")); }

    private Button button(String label, int x, int y, int w, Button.OnPress action) {
        return addRenderableWidget(Button.builder(Component.literal(label), action).bounds(x, y, w, 16).build());
    }

    @Override
    protected void init() {
        if (blocksPage) { initBlocks(); return; }
        pathBox = new EditBox(font, 10, 18, width - 20, 18, Component.literal("Image path"));
        pathBox.setMaxLength(1024);
        pathBox.setValue(path);
        pathBox.setResponder(t -> path = t);
        addRenderableWidget(pathBox);
        button("Wide: " + mapsWide, 10, row(0), 108, b -> { mapsWide = mapsWide % 4 + 1; changed(); });
        button("High: " + mapsHigh, 122, row(0), 108, b -> { mapsHigh = mapsHigh % 4 + 1; changed(); });
        button(staircase ? "Staircase" : "Flat", 10, row(1), 108, b -> { staircase = !staircase; changed(); });
        button("Dither: " + Mapart.DITHERS[dither], 122, row(1), 108, b -> {
            dither = (dither + 1) % Mapart.DITHERS.length;
            changed();
        });
        button("Fit: " + FITS[fit], 10, row(2), 108, b -> { fit = (fit + 1) % FITS.length; changed(); });
        slider("Zoom", ZOOM, 122, row(2));
        slider("Move X", PAN_X, 10, row(3));
        slider("Move Y", PAN_Y, 122, row(3));
        slider("Brightness", BRIGHT, 10, row(4));
        slider("Contrast", CONTRAST, 122, row(4));
        slider("Saturation", SATURATION, 10, row(5));
        slider("Sharpness", SHARP, 122, row(5));
        slider("Dithering", STRENGTH, 10, row(6));
        button("Rotate: " + turns * 90, 122, row(6), 108, b -> { turns = (turns + 1) % 4; changed(); });
        button(flip ? "Mirrored" : "Not mirrored", 10, row(7), 108, b -> { flip = !flip; changed(); });
        button("Reset image", 122, row(7), 108, b -> {
            System.arraycopy(DEFAULTS, 0, values, 0, values.length);
            fit = 0; turns = 0; flip = false;
            changed();
        });
        button("Blocks...", 10, row(8), 108, b -> { blocksPage = true; rebuildWidgets(); });
        button("Save .litematic", 122, row(8), 108, b -> export());
        if (result == null && !path.isBlank()) redrawIn = 1;
    }

    private static int row(int n) { return 40 + n * 18; }

    private void slider(String name, int index, int x, int y) {
        addRenderableWidget(new AbstractSliderButton(x, y, 108, 16, Component.empty(), values[index]) {
            { updateMessage(); }

            @Override
            protected void updateMessage() {
                long shown = Math.round(value * 100);
                if (index == BRIGHT || index == CONTRAST || index == SATURATION) shown = shown * 2 - 100;
                setMessage(Component.literal(name + ": " + shown));
            }

            @Override
            protected void applyValue() {
                values[index] = value;
                redrawIn = 4; // wait until dragging pauses
            }
        });
    }

    @Override
    public void tick() {
        super.tick();
        if (redrawIn > 0 && --redrawIn == 0 && !path.isBlank()) preview();
    }

    private void initBlocks() {
        int w = (width - 20) / 3;
        for (int i = page * PER_PAGE; i < Math.min(PALETTE.size(), (page + 1) * PER_PAGE); i++) {
            Mapart.Colour c = PALETTE.get(i);
            int n = i - page * PER_PAGE;
            button(label(c), 10 + n % 3 * w + 12, 20 + n / 3 * 22, w - 14, b -> {
                c.cycle();
                result = null;
                b.setMessage(Component.literal(label(c)));
            });
        }
        int pages = (PALETTE.size() + PER_PAGE - 1) / PER_PAGE;
        button("Next page (" + (page + 1) + "/" + pages + ")", 10, height - 26, 130, b -> {
            page = (page + 1) % pages;
            rebuildWidgets();
        });
        button("Done", 146, height - 26, 80, b -> { blocksPage = false; rebuildWidgets(); });
    }

    private static String label(Mapart.Colour c) { return c.block() == null ? "OFF" : c.block(); }

    private void changed() {
        result = null;
        redrawIn = 1;
        rebuildWidgets();
    }

    // no @Override so a signature change here cannot break the build
    public void onFilesDrop(List<Path> files) {
        if (files.isEmpty() || blocksPage) return;
        path = files.get(0).toString();
        pathBox.setValue(path);
        preview();
    }

    private void preview() {
        try {
            String clean = path.strip().replace("\"", "");
            if (clean.isEmpty()) { status = "Enter an image path first"; return; }
            Path file = Path.of(clean);
            if (!file.isAbsolute()) file = FabricLoader.getInstance().getGameDir().resolve("mapart").resolve(file);
            if (source == null || !file.toString().equals(sourcePath)) {
                source = Files.exists(file) ? ImageIO.read(file.toFile()) : null;
                sourcePath = file.toString();
            }
            if (source == null) { result = null; status = "Can't read that image (use PNG, JPG, BMP or GIF)"; return; }
            int w = mapsWide * 128, h = mapsHigh * 128;
            int[] pixels = Mapart.adjust(place(turned(source), w, h), w, h,
                    values[BRIGHT] * 2 - 1, values[CONTRAST] * 2 - 1, values[SATURATION] * 2 - 1, values[SHARP]);
            result = Mapart.convert(pixels, w, h, PALETTE, staircase, dither, values[STRENGTH]);
            status = w + "x" + h + " blocks, " + result.maxHeight + " tall";
        } catch (Exception e) {
            result = null;
            status = "Error: " + e.getMessage();
        }
    }

    /** Applies rotation and mirroring. */
    private static BufferedImage turned(BufferedImage in) {
        boolean sideways = turns % 2 == 1;
        int w = sideways ? in.getHeight() : in.getWidth(), h = sideways ? in.getWidth() : in.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.translate(w / 2.0, h / 2.0);
        if (flip) g.scale(-1, 1);
        g.rotate(turns * Math.PI / 2);
        g.drawImage(in, -in.getWidth() / 2, -in.getHeight() / 2, null);
        g.dispose();
        return out;
    }

    /** Scales the image onto a w x h canvas using the fit mode, zoom and position. */
    private static int[] place(BufferedImage in, int w, int h) {
        double sx = (double) w / in.getWidth(), sy = (double) h / in.getHeight();
        if (fit == 0) sx = sy = Math.max(sx, sy);
        if (fit == 2) sx = sy = Math.min(sx, sy);
        double zoom = 1 + values[ZOOM] * 3;
        int dw = (int) Math.round(in.getWidth() * sx * zoom), dh = (int) Math.round(in.getHeight() * sy * zoom);
        int x = (int) Math.round((w - dw) * values[PAN_X]), y = (int) Math.round((h - dh) * values[PAN_Y]);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(in, x, y, dw, dh, null);
        g.dispose();
        return out.getRGB(0, 0, w, h, null, 0, w);
    }

    private void export() {
        preview(); // make sure the file matches the current settings
        if (result == null) return;
        try {
            String base = Path.of(sourcePath).getFileName().toString().replaceFirst("\\.[^.]*$", "");
            Path file = FabricLoader.getInstance().getGameDir().resolve("schematics").resolve("mapart")
                    .resolve(base + "_" + System.currentTimeMillis() / 1000 + ".litematic");
            Mapart.writeLitematic(result, file, SharedConstants.getCurrentVersion().dataVersion().version());
            status = "Saved schematics/mapart/" + file.getFileName();
        } catch (Exception e) {
            status = "Save failed: " + e.getMessage();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(font, title, width / 2, 6, 0xFFFFFFFF);
        if (blocksPage) {
            for (int i = page * PER_PAGE; i < Math.min(PALETTE.size(), (page + 1) * PER_PAGE); i++) {
                int n = i - page * PER_PAGE;
                int x = 10 + n % 3 * ((width - 20) / 3), y = 25 + n / 3 * 22;
                graphics.fill(x, y, x + 10, y + 10, 0xFF000000 | PALETTE.get(i).rgb);
            }
            return;
        }
        graphics.text(font, status, 10, height - 12, 0xFFFFFF55);
        if (result == null) return;
        int left = 238, top = 40;
        int side = width >= 520 ? 110 : 0; // material list only if there is room
        float scale = Math.min((width - left - side - 8f) / result.width, (height - top - 18f) / result.height);
        if (scale <= 0) return;
        int pw = (int) (result.width * scale), ph = (int) (result.height * scale);
        int cols = Math.min(pw, 160), rows = Math.min(ph, 160); // cap rectangles drawn per frame
        for (int row = 0; row < rows; row++) {
            int sy = row * result.height / rows;
            int start = 0, colour = result.argb[sy * result.width];
            for (int col = 1; col <= cols; col++) {
                int next = col < cols ? result.argb[sy * result.width + col * result.width / cols] : 0;
                if (next != colour) { // merge runs of one colour
                    graphics.fill(left + start * pw / cols, top + row * ph / rows,
                            left + col * pw / cols, top + (row + 1) * ph / rows, colour);
                    start = col;
                    colour = next;
                }
            }
        }
        if (side == 0) return;
        int y = top;
        for (var e : result.materials.entrySet().stream()
                .sorted((a, b) -> b.getValue() - a.getValue()).limit(14).toList()) {
            String name = font.plainSubstrByWidth(e.getValue() + " " + e.getKey(), 100);
            graphics.text(font, name, width - 104, y, 0xFFFFFFFF);
            y += 10;
        }
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
