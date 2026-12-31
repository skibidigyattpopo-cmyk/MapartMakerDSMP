package com.mapart;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** The whole menu is drawn and clicked by hand so it can look like the reference design. */
public class MapartScreen extends Screen {
    private static final int BG = 0xF0101116, BOX = 0xFF191A21, EDGE = 0xFF262833, TEXT = 0xFFB9BCC8,
            BLUE = 0xFF4A80F0, GREEN = 0xFF3FB886, W = 320, H = 200, SIZE = 128;
    private static final String[] PRESETS = {"Custom", "None", "Everything", "Carpets", "Greyscale"};
    private static final String[] FITS = {"Crop", "Stretch", "Borders"};
    private static final int NONE = 0, RESIZE = 1, COLORS = 2, BLOCKS = 3, FILES = 4, PRESET_LIST = 5, DITHER_LIST = 6;

    // kept between openings of the menu
    private static final List<Mapart.Colour> PALETTE = Mapart.palette();
    private static final int[] custom = new int[PALETTE.size()];
    private static int preset = 2, dither = 1, fit = 0, turns = 0, scroll = 0;
    private static boolean preview = true, adjust = false, flip = false;
    // zoom 0..1, move x, move y, brightness, contrast, saturation, sharpness
    private static final double[] DEFAULTS = {0, .5, .5, .5, .5, .5, 0};
    private static final double[] values = DEFAULTS.clone();
    private static BufferedImage source;
    private static String sourceName = "map";
    private static File folder = new File(System.getProperty("user.home"), "Downloads");

    private int open = NONE, pending = -1, dragging = -1, left, top;
    private boolean dirty = true;
    private int[] original;
    private Mapart.Result result;
    private String status = "";
    private final List<Zone> zones = new ArrayList<>();

    private record Zone(int x, int y, int w, int h, int slider, IntConsumer click) {
        boolean has(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }
    }

    public MapartScreen() { super(Component.literal("Map Art")); }

    // ---------- drawing ----------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractRenderState(g, mx, my, delta);
        zones.clear();
        left = (width - W) / 2;
        top = (height - H) / 2;
        box(g, left, top, W, H, BG, EDGE);
        icon(g, left + 8, top + 7, 0xFFDDDDDD, "..###...", ".#####..", "########", "########", "..#####.", "...###..");
        g.text(font, "Map Art", left + 24, top + 8, 0xFFFFFFFF);
        g.fill(left + 74, top + 17, left + W - 24, top + 18, EDGE);
        g.text(font, "x", left + W - 15, top + 7, TEXT);
        zone(left + W - 20, top + 3, 16, 16, b -> onClose());

        // picture / upload box
        int px = left + 12, py = top + 30;
        box(g, px - 3, py - 3, SIZE + 6, SIZE + 6, BOX, EDGE);
        if (source == null) {
            icon(g, px + 56, py + 40, BLUE, "...##...", "..####..", ".######.", "...##...", "...##...", "########");
            g.centeredText(font, "Click to upload", px + 64, py + 68, TEXT);
            g.centeredText(font, "or drag a file here", px + 64, py + 80, 0xFF70737F);
        } else if (result != null) {
            picture(g, px, py, preview ? result.argb : original);
        }
        zone(px, py, SIZE, SIZE, b -> show(FILES));
        button(g, left + 9, top + 166, SIZE + 6, "Blocks...", b -> show(BLOCKS));
        g.text(font, font.plainSubstrByWidth(status, W - 16), left + 8, top + H - 12, 0xFFE8D45A);

        int x = left + 150, y = top + 28;
        row(g, x, y, "Select Image...", b -> show(FILES));
        row(g, x, y + 22, "Resize          >", b -> show(RESIZE));
        row(g, x, y + 44, "Preview", b -> preview = !preview);
        toggle(g, x + 136, y + 48, preview);
        row(g, x, y + 66, "Adjust colors", b -> { adjust = !adjust; dirty = true; show(adjust ? COLORS : NONE); });
        toggle(g, x + 136, y + 70, adjust);
        dropdown(g, x, y + 88, "Blocks: " + PRESETS[preset], b -> show(PRESET_LIST));
        dropdown(g, x, y + 110, Mapart.DITHERS[dither], b -> show(DITHER_LIST));
        box(g, x, y + 132, 160, 20, BOX, BLUE);
        icon(g, x + 8, y + 138, BLUE, "...##...", "...##...", ".######.", "..####..", "...##...", "########");
        g.text(font, "Save Map Art", x + 30, y + 138, BLUE);
        zone(x, y + 132, 160, 20, b -> save());

        if (open != NONE) {
            g.nextStratum();
            zones.clear(); // only the open window can be clicked
            if (open == RESIZE) resizeWindow(g);
            if (open == COLORS) colorWindow(g);
            if (open == BLOCKS) blockWindow(g, mx, my);
            if (open == FILES) fileWindow(g, mx, my);
            if (open == PRESET_LIST) list(g, PRESETS, preset, top + 134, this::choosePreset);
            if (open == DITHER_LIST) list(g, Mapart.DITHERS, dither, top + 156, i -> { dither = i; dirty = true; });
        }
        if (pending >= 0) confirmWindow(g);
    }

    private void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int edge) {
        g.fill(x, y, x + w, y + h, edge);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    private void icon(GuiGraphicsExtractor g, int x, int y, int colour, String... rows) {
        for (int j = 0; j < rows.length; j++)
            for (int i = 0; i < rows[j].length(); i++)
                if (rows[j].charAt(i) == '#') g.fill(x + i, y + j, x + i + 1, y + j + 1, colour);
    }

    private void zone(int x, int y, int w, int h, IntConsumer click) { zones.add(new Zone(x, y, w, h, -1, click)); }

    private void button(GuiGraphicsExtractor g, int x, int y, int w, String label, IntConsumer click) {
        box(g, x, y, w, 16, BOX, EDGE);
        g.centeredText(font, label, x + w / 2, y + 4, TEXT);
        zone(x, y, w, 16, click);
    }

    private void row(GuiGraphicsExtractor g, int x, int y, String label, IntConsumer click) {
        box(g, x, y, 160, 20, BOX, EDGE);
        g.fill(x + 22, y + 1, x + 23, y + 19, EDGE);
        icon(g, x + 7, y + 6, BLUE, "########", "#.....##", "#....###", "#.##.###", "########", "########", "########");
        g.text(font, label, x + 30, y + 6, TEXT);
        zone(x, y, 160, 20, click);
    }

    private void toggle(GuiGraphicsExtractor g, int x, int y, boolean on) {
        g.fill(x, y + 1, x + 20, y + 11, on ? 0xFF25509C : EDGE);
        int k = on ? x + 10 : x;
        g.fill(k + 1, y, k + 9, y + 12, on ? BLUE : 0xFF70737F);
    }

    private void dropdown(GuiGraphicsExtractor g, int x, int y, String label, IntConsumer click) {
        box(g, x, y, 160, 20, BOX, GREEN);
        g.text(font, label, x + 8, y + 6, 0xFFFFFFFF);
        icon(g, x + 144, y + 8, TEXT, "#######", ".#####.", "..###..", "...#...");
        zone(x, y, 160, 20, click);
    }

    private void list(GuiGraphicsExtractor g, String[] items, int chosen, int y, IntConsumer pick) {
        int x = left + 150, h = items.length * 12 + 4;
        y = Math.max(2, Math.min(y, height - h - 2));
        zone(0, 0, width, height, b -> open = NONE);
        box(g, x, y, 160, h, 0xFF22252E, GREEN);
        for (int i = 0; i < items.length; i++) {
            int n = i;
            g.text(font, items[i], x + 8, y + 4 + i * 12, i == chosen ? GREEN : TEXT);
            zone(x, y + 2 + i * 12, 160, 12, b -> { open = NONE; pick.accept(n); });
        }
    }

    private void window(GuiGraphicsExtractor g, int x, int y, int w, int h, String name) {
        box(g, x, y, w, h, 0xFF14151B, BLUE);
        g.text(font, name, x + 8, y + 7, 0xFFFFFFFF);
        button(g, x + w - 46, y + 3, 42, "Done", b -> open = NONE);
    }

    private void slider(GuiGraphicsExtractor g, int y, String name, int index, boolean centred) {
        int x = left + 154, w = 152;
        box(g, x, y, w, 16, BOX, EDGE);
        int knob = x + 1 + (int) (values[index] * (w - 6));
        g.fill(knob, y + 1, knob + 4, y + 15, BLUE);
        long shown = Math.round(values[index] * 100);
        g.centeredText(font, name + ": " + (centred ? shown * 2 - 100 : shown), x + w / 2, y + 4, 0xFFFFFFFF);
        zones.add(new Zone(x, y, w, 16, index, b -> {}));
    }

    private void resizeWindow(GuiGraphicsExtractor g) {
        window(g, left + 150, top + 24, 160, 154, "Resize");
        button(g, left + 154, top + 46, 152, "Fit: " + FITS[fit], b -> { fit = (fit + 1) % 3; dirty = true; });
        slider(g, top + 64, "Zoom", 0, false);
        slider(g, top + 82, "Move X", 1, false);
        slider(g, top + 100, "Move Y", 2, false);
        button(g, left + 154, top + 118, 152, "Rotate: " + turns * 90, b -> { turns = (turns + 1) % 4; dirty = true; });
        button(g, left + 154, top + 136, 152, flip ? "Mirrored" : "Not mirrored", b -> { flip = !flip; dirty = true; });
        button(g, left + 154, top + 156, 152, "Reset", b -> {
            System.arraycopy(DEFAULTS, 0, values, 0, 3);
            fit = 0; turns = 0; flip = false; dirty = true;
        });
    }

    private void colorWindow(GuiGraphicsExtractor g) {
        window(g, left + 150, top + 48, 160, 118, "Adjust colors");
        slider(g, top + 70, "Brightness", 3, true);
        slider(g, top + 88, "Contrast", 4, true);
        slider(g, top + 106, "Saturation", 5, true);
        slider(g, top + 124, "Sharpness", 6, false);
        button(g, left + 154, top + 144, 152, "Reset", b -> {
            System.arraycopy(DEFAULTS, 3, values, 3, 4);
            dirty = true;
        });
    }

    private void blockWindow(GuiGraphicsExtractor g, int mx, int my) {
        window(g, left + 8, top + 22, 304, 174, "Blocks (" + PRESETS[preset] + ")");
        String hover = "Left click: add/remove. Right click: change type";
        for (int i = 0; i < PALETTE.size(); i++) {
            int n = i, x = left + 17 + i % 11 * 26, y = top + 46 + i / 11 * 22;
            Mapart.Colour c = PALETTE.get(i);
            boolean on = c.choice >= 0;
            box(g, x, y, 24, 20, 0xFF000000 | c.rgb, on ? 0xFFFFFFFF : EDGE);
            if (!on) g.fill(x + 1, y + 1, x + 23, y + 19, 0xC0101116);
            if (mx >= x && my >= y && mx < x + 24 && my < y + 20)
                hover = on ? c.block() : c.blocks[0] + " (off)";
            zone(x, y, 24, 20, mouse -> {
                if (mouse == 1) { // change block type
                    if (on && c.blocks.length > 1) { c.choice = (c.choice + 1) % c.blocks.length; toCustom(); }
                } else if (preset == 0) flipBlock(n);
                else pending = n;
            });
        }
        g.text(font, hover.replace('_', ' '), left + 17, top + 182, TEXT);
    }

    private void confirmWindow(GuiGraphicsExtractor g) {
        g.nextStratum();
        zones.clear();
        int x = left + 60, y = top + 66;
        g.fill(left, top, left + W, top + H, 0x99000000);
        box(g, x, y, 200, 70, 0xFF14151B, BLUE);
        Mapart.Colour c = PALETTE.get(pending);
        String name = (c.choice >= 0 ? "Remove " + c.block() : "Add " + c.blocks[0]).replace('_', ' ') + "?";
        g.centeredText(font, name, x + 100, y + 10, 0xFFFFFFFF);
        g.centeredText(font, "This switches to Custom.", x + 100, y + 24, TEXT);
        button(g, x + 20, y + 44, 70, "OK", b -> { flipBlock(pending); pending = -1; });
        button(g, x + 110, y + 44, 70, "Cancel", b -> pending = -1);
    }

    private void fileWindow(GuiGraphicsExtractor g, int mx, int my) {
        window(g, left + 8, top + 6, 304, 188, "Select Image");
        String home = System.getProperty("user.home");
        String[] places = {"Downloads", "Pictures", "Desktop"};
        for (int i = 0; i < places.length; i++) {
            String place = places[i];
            button(g, left + 16 + i * 72, top + 28, 68, place, b -> { folder = new File(home, place); scroll = 0; });
        }
        button(g, left + 232, top + 28, 72, "Up", b -> {
            if (folder.getParentFile() != null) folder = folder.getParentFile();
            scroll = 0;
        });
        File[] files = files();
        scroll = Math.max(0, Math.min(scroll, files.length - 11));
        for (int i = scroll; i < Math.min(files.length, scroll + 11); i++) {
            File f = files[i];
            int y = top + 50 + (i - scroll) * 12;
            boolean over = my >= y && my < y + 12 && mx >= left + 16 && mx < left + 304;
            String name = f.isDirectory() ? "[" + f.getName() + "]" : f.getName();
            g.text(font, font.plainSubstrByWidth(name, 280), left + 18, y + 2, over ? 0xFFFFFFFF : TEXT);
            zone(left + 16, y, 288, 12, b -> {
                if (f.isDirectory()) { folder = f; scroll = 0; } else load(f);
            });
        }
        if (files.length == 0) g.text(font, "No pictures here. You can also drag one in.", left + 18, top + 52, TEXT);
    }

    private File[] files() {
        File[] all = folder.listFiles(f -> !f.isHidden()
                && (f.isDirectory() || f.getName().toLowerCase().matches(".*\\.(png|jpe?g|bmp|gif)")));
        if (all == null) return new File[0];
        Arrays.sort(all, (a, b) -> a.isDirectory() != b.isDirectory()
                ? (a.isDirectory() ? -1 : 1) : a.getName().compareToIgnoreCase(b.getName()));
        return all;
    }

    private void picture(GuiGraphicsExtractor g, int x, int y, int[] argb) {
        for (int row = 0; row < SIZE; row++) {
            int start = 0, colour = argb[row * SIZE];
            for (int col = 1; col <= SIZE; col++) {
                int next = col < SIZE ? argb[row * SIZE + col] : ~colour;
                if (next != colour) { // merge runs of one colour
                    g.fill(x + start, y + row, x + col, y + row + 1, colour);
                    start = col;
                    colour = next;
                }
            }
        }
    }

    // ---------- input ----------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        for (int i = zones.size() - 1; i >= 0; i--) {
            Zone z = zones.get(i);
            if (!z.has(event.x(), event.y())) continue;
            if (z.slider() >= 0) { dragging = z.slider(); slide(event.x()); }
            else z.click().accept(event.button() == 0 ? 0 : 1);
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging >= 0) slide(event.x());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = -1;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (open == FILES) scroll -= (int) Math.signum(sy) * 3;
        return true;
    }

    private void slide(double mx) {
        values[dragging] = Math.max(0, Math.min(1, (mx - left - 156) / 148));
        dirty = true;
    }

    // no @Override so a signature change here cannot break the build
    public void onFilesDrop(List<Path> files) {
        if (!files.isEmpty()) load(files.get(0).toFile());
    }

    // ---------- actions ----------

    private void show(int window) { open = window; }

    private void load(File file) {
        try {
            BufferedImage image = ImageIO.read(file);
            if (image == null) { status = "That file is not a picture I can read"; return; }
            source = image;
            sourceName = file.getName().replaceFirst("\\.[^.]*$", "");
            open = NONE;
            dirty = true;
            status = "";
        } catch (Exception e) {
            status = "Could not open it: " + e.getMessage();
        }
    }

    private void choosePreset(int chosen) {
        if (preset == 0) for (int i = 0; i < custom.length; i++) custom[i] = PALETTE.get(i).choice;
        preset = chosen;
        for (int i = 0; i < custom.length; i++) {
            Mapart.Colour c = PALETTE.get(i);
            int r = c.rgb >> 16 & 255, green = c.rgb >> 8 & 255, b = c.rgb & 255;
            int carpet = Arrays.asList(c.blocks).indexOf(c.blocks[0].replace("_wool", "_carpet"));
            boolean hasCarpet = c.blocks[0].endsWith("_wool");
            boolean grey = Math.max(r, Math.max(green, b)) - Math.min(r, Math.min(green, b)) <= 12;
            c.choice = switch (chosen) {
                case 0 -> custom[i];
                case 1 -> -1;
                case 3 -> hasCarpet ? carpet : -1;
                case 4 -> grey ? 0 : -1;
                default -> 0;
            };
        }
        dirty = true;
    }

    /** Any hand edit turns the current selection into the Custom one. */
    private void toCustom() {
        preset = 0;
        for (int i = 0; i < custom.length; i++) custom[i] = PALETTE.get(i).choice;
        dirty = true;
    }

    private void flipBlock(int i) {
        Mapart.Colour c = PALETTE.get(i);
        c.choice = c.choice >= 0 ? -1 : 0;
        toCustom();
    }

    @Override
    public void tick() {
        super.tick();
        if (dirty) { dirty = false; convert(); }
    }

    private void convert() {
        result = null;
        if (source == null) return;
        try {
            int[] pixels = place(turned(source));
            boolean grey = preset == 4;
            if (adjust || grey) {
                pixels = Mapart.adjust(pixels, SIZE, SIZE,
                        adjust ? values[3] * 2 - 1 : 0, adjust ? values[4] * 2 - 1 : 0,
                        grey ? -1 : values[5] * 2 - 1, adjust ? values[6] : 0);
            }
            original = pixels.clone();
            for (int i = 0; i < original.length; i++) original[i] |= 0xFF000000;
            result = Mapart.convert(pixels, SIZE, SIZE, PALETTE, dither);
            status = "";
        } catch (Exception e) {
            status = e.getMessage();
        }
    }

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

    private static int[] place(BufferedImage in) {
        double sx = (double) SIZE / in.getWidth(), sy = (double) SIZE / in.getHeight();
        if (fit == 0) sx = sy = Math.max(sx, sy);
        if (fit == 2) sx = sy = Math.min(sx, sy);
        double zoom = 1 + values[0] * 3;
        int w = (int) Math.round(in.getWidth() * sx * zoom), h = (int) Math.round(in.getHeight() * sy * zoom);
        BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(in, (int) Math.round((SIZE - w) * values[1]), (int) Math.round((SIZE - h) * values[2]), w, h, null);
        g.dispose();
        return out.getRGB(0, 0, SIZE, SIZE, null, 0, SIZE);
    }

    private void save() {
        if (source == null) { status = "Select an image first"; return; }
        convert();
        if (result == null) return;
        try {
            Path game = FabricLoader.getInstance().getGameDir();
            String name = sourceName + "_" + System.currentTimeMillis() / 1000;
            Mapart.writeLitematic(result, game.resolve("schematics").resolve(name + ".litematic"),
                    game.resolve("mapart").resolve(name + "_materials.txt"),
                    SharedConstants.getCurrentVersion().dataVersion().version());
            status = "Saved to schematics: " + name;
        } catch (Exception e) {
            status = "Save failed: " + e.getMessage();
        }
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
