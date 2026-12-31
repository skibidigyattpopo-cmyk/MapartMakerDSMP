package com.mapart;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import com.mojang.blaze3d.platform.NativeImage;
import java.util.List;
import java.util.function.IntConsumer;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;

/** The whole menu is drawn and clicked by hand so it can look like the reference design. */
public class MapartScreen extends Screen {
    private static final String DISCORD_LINK = "https://discord.gg/xqHyz5GmgR";
    private static final Identifier LOGO = Identifier.fromNamespaceAndPath("mapartmaker", "logo");
    private static final Identifier DISCORD = Identifier.fromNamespaceAndPath("mapartmaker", "discord");
    private static final String[] THEMES = {"Blue", "Red", "Green", "Purple"};
    private static final float[] HUES = {0.60f, 0.99f, 0.36f, 0.76f};
    private static int theme = loadTheme();
    private static boolean artLoaded;
    private static int BG, BOX, EDGE, TEXT, BLUE, LIGHT;
    static { applyTheme(); }
    private static final int W = 320, H = 200, SIZE = 128;
    private static final String[] PRESETS = {"Custom", "None", "Everything", "Carpets", "Greyscale"};
    private static final String[] FITS = {"Crop", "Stretch", "Borders"};
    private static final int NONE = 0, RESIZE = 1, BLOCKS = 3, PRESET_LIST = 4, DITHER_LIST = 5;

    // kept between openings of the menu
    private static final List<Mapart.Colour> PALETTE = Mapart.palette();
    private static final int[] custom = new int[PALETTE.size()];
    private static int preset = 2, dither = 1, fit = 0, turns = 0, scroll = 0;
    private static final Identifier PICTURE = Identifier.fromNamespaceAndPath("mapartmaker", "preview");
    private static final Map<String, ItemStack> ICONS = new HashMap<>();
    private static DynamicTexture texture;
    private static volatile BufferedImage picked; // handed over by the file picker thread
    private static volatile String pickedName;
    private static volatile boolean picking;
    private static boolean preview = true, adjust = false, flip = false;
    // zoom 0..1, move x, move y, brightness, contrast, saturation, sharpness
    private static final double[] DEFAULTS = {0, .5, .5, .5, .5, .5, 0};
    private static final double[] values = DEFAULTS.clone();
    private static BufferedImage source;
    private static String sourceName = "map";

    private int open = NONE, pending = -1, pendingChoice, left, top;
    private boolean dirty = true;
    private int listScroll, listRows;
    private EditBox nameBox; // not null while asking for the schematic name
    private Zone held;       // slider being dragged
    private int[] original;
    private Mapart.Result result;
    private String status = "";
    private final List<Zone> zones = new ArrayList<>();

    private record Zone(int x, int y, int w, int h, int slider, IntConsumer click) {
        boolean has(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }
    }

    /** Turns one of the blue colours into the chosen theme's colour. */
    private static int tint(int argb) {
        float[] hsb = java.awt.Color.RGBtoHSB(argb >> 16 & 255, argb >> 8 & 255, argb & 255, null);
        int rgb = java.awt.Color.HSBtoRGB(HUES[theme] + hsb[0] - HUES[0], hsb[1], hsb[2]);
        return argb & 0xFF000000 | rgb & 0xFFFFFF;
    }

    private static void applyTheme() {
        BG = tint(0xFA05070D);
        BOX = tint(0xFF0B1020);
        EDGE = tint(0xFF1B2A52);
        TEXT = tint(0xFFAFC4F5);
        BLUE = tint(0xFF2F7BFF);
        LIGHT = tint(0xFF7FB0FF);
    }

    private static Path themeFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("mapartmaker_theme.txt");
    }

    private static int loadTheme() {
        try {
            int saved = Integer.parseInt(Files.readString(themeFile()).strip());
            return saved >= 0 && saved < 4 ? saved : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private void setTheme(int chosen) {
        theme = chosen;
        applyTheme();
        try {
            Files.writeString(themeFile(), String.valueOf(chosen));
        } catch (Exception e) {
            status = "Could not remember the theme";
        }
    }

    private void loadArt() {
        if (artLoaded) return;
        artLoaded = true;
        register(LOGO, Art.LOGO);
        register(DISCORD, Art.DISCORD);
    }

    private void register(Identifier id, String data) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(data)));
            DynamicTexture art = new DynamicTexture(() -> "mapart art",
                    new NativeImage(image.getWidth(), image.getHeight(), false));
            for (int y = 0; y < image.getHeight(); y++)
                for (int x = 0; x < image.getWidth(); x++) art.getPixels().setPixel(x, y, image.getRGB(x, y));
            art.upload();
            minecraft.getTextureManager().register(id, art);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void openDiscord() {
        String os = System.getProperty("os.name").toLowerCase();
        try {
            if (os.contains("win")) new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", DISCORD_LINK).start();
            else new ProcessBuilder(os.contains("mac") ? "open" : "xdg-open", DISCORD_LINK).start();
        } catch (Exception e) {
            status = "Open this yourself: " + DISCORD_LINK;
        }
    }

    public MapartScreen() { super(Component.literal("Mapart Studio")); }

    @Override
    protected void init() {
        nameBox = null; // the window was resized, so close the name popup
    }

    // ---------- drawing ----------

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xA0000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        super.extractRenderState(g, mx, my, delta);
        zones.clear();
        left = (width - W - 24) / 2; // leaves room for the buttons outside the box
        // an open dropdown pushes the rows below it down, so nothing gets covered
        int items = open == PRESET_LIST ? PRESETS.length : open == DITHER_LIST ? Mapart.DITHERS.length : 0;
        listRows = Math.min(items, Math.max(3, (height - 182) / 12));
        listScroll = Math.max(0, Math.min(listScroll, items - listRows));
        int extra = items == 0 ? 0 : listRows * 12 + 4;
        boolean colours = adjust && (open == NONE || open == BLOCKS);
        int resizeExtra = open == RESIZE ? 44 : 0, colourExtra = colours ? 44 : 0;
        int presetExtra = open == PRESET_LIST ? extra : 0;
        int panel = Math.max(H, 174 + extra + resizeExtra + colourExtra);
        top = (height - panel) / 2;
        box(g, left, top, W, panel, BG, EDGE);
        loadArt();
        g.text(font, "Mapart Studio", left + 30, top + 8, 0xFFFFFFFF);
        g.fill(left + 110, top + 17, left + W - 24, top + 18, EDGE);
        g.blit(RenderPipelines.GUI_TEXTURED, LOGO, left + 8, top + 3, 0, 0, 18, 18, 18, 18);
        g.text(font, "x", left + W - 15, top + 7, TEXT);
        zone(left + W - 20, top + 3, 16, 16, b -> onClose());

        // picture / upload box
        int px = left + 12, py = top + 30;
        box(g, px - 3, py - 3, SIZE + 6, SIZE + 6, BOX, EDGE);
        if (source == null) {
            icon(g, px + 56, py + 40, BLUE, "...##...", "..####..", ".######.", "...##...", "...##...", "########");
            g.centeredText(font, "Click to upload", px + 64, py + 68, TEXT);
            g.centeredText(font, "or drag a file here", px + 64, py + 80, tint(0xFF51639A));
        } else if (result != null) {
            g.blit(RenderPipelines.GUI_TEXTURED, PICTURE, px, py, 0, 0, SIZE, SIZE, SIZE, SIZE);
        }
        zone(px, py, SIZE, SIZE, b -> pickFile());
        button(g, left + 9, top + 166, SIZE + 6, "Blocks...", b -> show(BLOCKS));
        g.text(font, font.plainSubstrByWidth(status, W - 16), left + 8, top + panel - 12, LIGHT);
        // Discord and the theme colours sit just outside the box, on the right
        int side = left + W + 4;
        g.blit(RenderPipelines.GUI_TEXTURED, DISCORD, side, top, 0, 0, 20, 20, 20, 20);
        zone(side, top, 20, 20, b -> openDiscord());
        for (int i = 0; i < THEMES.length; i++) {
            int n = i, ty = top + 26 + i * 18;
            int swatch = java.awt.Color.HSBtoRGB(HUES[i], 0.8f, 1f);
            box(g, side + 3, ty, 14, 14, swatch, i == theme ? 0xFFFFFFFF : EDGE);
            zone(side + 3, ty, 14, 14, b -> setTheme(n));
        }

        int x = left + 150, y = top + 28;
        row(g, x, y, "Preview", b -> { preview = !preview; upload(); });
        toggle(g, x + 136, y + 4, preview);
        y += 22;
        dropdown(g, x, y, "Blocks: " + PRESETS[preset], b -> toggleList(PRESET_LIST, preset));
        if (open == PRESET_LIST) list(g, PRESETS, preset, y + 20, this::choosePreset);
        y += 22 + presetExtra;
        dropdown(g, x, y, Mapart.DITHERS[dither], b -> toggleList(DITHER_LIST, dither));
        if (open == DITHER_LIST) list(g, Mapart.DITHERS, dither, y + 20, i -> { dither = i; dirty = true; });
        y += 22 + extra - presetExtra;
        row(g, x, y, "Adjust colors", b -> { adjust = !adjust; dirty = true; open = NONE; });
        checkbox(g, x + 142, y + 4, adjust);
        if (colours) colorMenu(g, x, y + 22);
        y += 22 + colourExtra;
        row(g, x, y, "Resize", b -> open = open == RESIZE ? NONE : RESIZE);
        arrow(g, x + 144, y + 8);
        if (open == RESIZE) resizeMenu(g, x, y + 22);
        y += 22 + resizeExtra;
        box(g, x, y, 160, 20, BOX, BLUE);
        icon(g, x + 8, y + 6, BLUE, "...##...", "...##...", ".######.", "..####..", "...##...", "########");
        g.text(font, "Save Map Art", x + 30, y + 6, LIGHT);
        zone(x, y, 160, 20, b -> askName());

        if (open == BLOCKS) {
            g.nextStratum();
            zones.clear(); // only the open window can be clicked
            blockWindow(g, mx, my);
        }
        if (pending >= 0) confirmWindow(g);
        if (nameBox != null) nameWindow(g, mx, my, delta);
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
        g.text(font, label, x + 8, y + 6, LIGHT);
        zone(x, y, 160, 20, click);
    }

    private void toggle(GuiGraphicsExtractor g, int x, int y, boolean on) {
        g.fill(x, y + 1, x + 20, y + 11, on ? tint(0xFF153A80) : EDGE);
        int k = on ? x + 10 : x;
        g.fill(k + 1, y, k + 9, y + 12, on ? BLUE : tint(0xFF51639A));
    }

    private void dropdown(GuiGraphicsExtractor g, int x, int y, String label, IntConsumer click) {
        box(g, x, y, 160, 20, BOX, EDGE);
        g.text(font, label, x + 8, y + 6, LIGHT);
        arrow(g, x + 144, y + 8);
        zone(x, y, 160, 20, click);
    }

    private void list(GuiGraphicsExtractor g, String[] items, int chosen, int y, IntConsumer pick) {
        int x = left + 150;
        box(g, x, y, 160, listRows * 12 + 4, BOX, EDGE);
        for (int row = 0; row < listRows; row++) {
            int n = row + listScroll;
            if (n == chosen) g.fill(x + 2, y + 2 + row * 12, x + 154, y + 14 + row * 12, EDGE);
            g.text(font, items[n], x + 8, y + 4 + row * 12, LIGHT);
            zone(x, y + 2 + row * 12, 160, 12, b -> { open = NONE; pick.accept(n); });
        }
        if (items.length > listRows) { // scroll bar
            int bar = listRows * 12 * listRows / items.length;
            int at = y + 2 + (listRows * 12 - bar) * listScroll / (items.length - listRows);
            g.fill(x + 156, at, x + 158, at + bar, BLUE);
        }
    }

    private void toggleList(int which, int chosen) {
        open = open == which ? NONE : which;
        listScroll = chosen - 1;
    }

    private void arrow(GuiGraphicsExtractor g, int x, int y) {
        icon(g, x, y, TEXT, "#######", ".#####.", "..###..", "...#...");
    }

    private void checkbox(GuiGraphicsExtractor g, int x, int y, boolean on) {
        box(g, x, y, 12, 12, BG, EDGE);
        if (on) g.fill(x + 3, y + 3, x + 9, y + 9, BLUE);
    }

    private void small(GuiGraphicsExtractor g, int x, int y, int w, String label, IntConsumer click) {
        box(g, x, y, w, 13, BOX, EDGE);
        g.centeredText(font, label, x + w / 2, y + 3, LIGHT);
        zone(x, y, w, 13, click);
    }

    private void slider(GuiGraphicsExtractor g, int x, int y, int w, String name, int index, boolean centred) {
        box(g, x, y, w, 13, BOX, EDGE);
        int knob = x + 1 + (int) (values[index] * (w - 5));
        g.fill(knob, y + 1, knob + 3, y + 12, BLUE);
        long shown = Math.round(values[index] * 100);
        g.centeredText(font, name + " " + (centred ? shown * 2 - 100 : shown), x + w / 2, y + 3, LIGHT);
        zones.add(new Zone(x, y, w, 13, index, b -> {}));
    }

    private void resizeMenu(GuiGraphicsExtractor g, int x, int y) {
        small(g, x, y, 79, FITS[fit], b -> { fit = (fit + 1) % 3; dirty = true; });
        small(g, x + 81, y, 79, "Rotate " + turns * 90, b -> { turns = (turns + 1) % 4; dirty = true; });
        small(g, x, y + 14, 79, flip ? "Mirrored" : "Mirror", b -> { flip = !flip; dirty = true; });
        slider(g, x + 81, y + 14, 79, "Zoom", 0, false);
        small(g, x, y + 28, 160, "Reset", b -> {
            values[0] = 0; fit = 0; turns = 0; flip = false; dirty = true;
        });
    }

    private void colorMenu(GuiGraphicsExtractor g, int x, int y) {
        slider(g, x, y, 79, "Bright", 3, true);
        slider(g, x + 81, y, 79, "Contrast", 4, true);
        slider(g, x, y + 14, 79, "Color", 5, true);
        slider(g, x + 81, y + 14, 79, "Sharp", 6, false);
        small(g, x, y + 28, 160, "Reset colors", b -> {
            System.arraycopy(DEFAULTS, 3, values, 3, 4);
            dirty = true;
        });
    }

    private void askName() {
        if (source == null) { status = "Select an image first"; return; }
        open = NONE;
        nameBox = new EditBox(font, width / 2 - 90, height / 2 - 9, 180, 18, Component.literal("Schematic name"));
        nameBox.setMaxLength(60);
        nameBox.setValue(sourceName);
        addWidget(nameBox);
        setFocused(nameBox);
    }

    private void closeName() {
        removeWidget(nameBox);
        setFocused(null);
        nameBox = null;
    }

    private void nameWindow(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.nextStratum();
        zones.clear();
        int x = width / 2 - 100, y = height / 2 - 35;
        g.fill(0, 0, width, height, 0x99000000);
        box(g, x, y, 200, 70, tint(0xFF070A14), BLUE);
        g.centeredText(font, "Name your schematic", x + 100, y + 10, 0xFFFFFFFF);
        nameBox.extractRenderState(g, mx, my, delta);
        button(g, x + 20, y + 48, 70, "Save", b -> {
            String name = nameBox.getValue().replaceAll("[\\\\/:*?\"<>|]", "").strip();
            if (name.isEmpty()) return;
            closeName();
            save(name);
        });
        button(g, x + 110, y + 48, 70, "Cancel", b -> closeName());
    }

    private void blockWindow(GuiGraphicsExtractor g, int mx, int my) {
        box(g, 2, 2, width - 4, height - 4, tint(0xFF070A14), BLUE);
        g.text(font, "Blocks (" + PRESETS[preset] + ")", 10, 9, 0xFFFFFFFF);
        button(g, width - 50, 5, 42, "Done", b -> open = NONE);
        int columns = Math.max(1, (width - 56) / 17);
        int view = height - 38, total = 0;
        for (Mapart.Colour c : PALETTE) total += (c.blocks.length + columns - 1) / columns * 18;
        scroll = Math.max(0, Math.min(scroll, total - view));
        String hover = "Scroll to see all colours";
        int y = 24 - scroll;
        for (int i = 0; i < PALETTE.size(); i++) {
            Mapart.Colour c = PALETTE.get(i);
            int n = i, lines = (c.blocks.length + columns - 1) / columns;
            for (int j = -1; j < c.blocks.length; j++) {
                int x = j < 0 ? 28 : 46 + j % columns * 17;
                int iy = j < 0 ? y : y + j / columns * 18;
                if (iy < 22 || iy + 16 > height - 16) continue; // off screen
                int choice = j;
                boolean chosen = c.choice == j;
                box(g, x, iy, 17, 17, chosen ? tint(0xFF16336E) : BOX, chosen ? LIGHT : EDGE);
                if (j < 0) {
                    g.centeredText(font, "X", x + 9, iy + 5, 0xFFFF5555);
                    for (int k = 0; k < 3; k++) { // the colour as it looks on a map
                        int shade = 255 - k * 37;
                        g.fill(10, iy + k * 5 + 1, 24, iy + k * 5 + 6, 0xFF000000
                                | (c.rgb >> 16 & 255) * shade / 255 << 16
                                | (c.rgb >> 8 & 255) * shade / 255 << 8 | (c.rgb & 255) * shade / 255);
                    }
                } else {
                    ItemStack stack = stack(c.blocks[j]);
                    if (stack.isEmpty()) g.text(font, "?", x + 6, iy + 5, TEXT);
                    else g.item(stack, x, iy);
                }
                if (mx >= x && my >= iy && mx < x + 17 && my < iy + 17)
                    hover = j < 0 ? "No block for this colour" : c.blocks[j];
                zone(x, iy, 17, 17, mouse -> {
                    int wanted = c.choice == choice ? -1 : choice;
                    if (wanted == c.choice) return;
                    if (preset == 0) setBlock(n, wanted);
                    else { pending = n; pendingChoice = wanted; }
                });
            }
            y += lines * 18;
        }
        g.text(font, hover.replace('_', ' '), 10, height - 13, TEXT);
    }

    private ItemStack stack(String name) {
        if (minecraft.level == null) return ItemStack.EMPTY; // item icons need a loaded world
        return ICONS.computeIfAbsent(name, key -> new ItemStack(
                BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(key))));
    }

    private void confirmWindow(GuiGraphicsExtractor g) {
        g.nextStratum();
        zones.clear();
        int x = width / 2 - 100, y = height / 2 - 35;
        g.fill(0, 0, width, height, 0x99000000);
        box(g, x, y, 200, 70, tint(0xFF070A14), BLUE);
        Mapart.Colour c = PALETTE.get(pending);
        String name = (pendingChoice < 0 ? "Remove " + c.block() : "Use " + c.blocks[pendingChoice]).replace('_', ' ') + "?";
        g.centeredText(font, name, x + 100, y + 10, 0xFFFFFFFF);
        g.centeredText(font, "This switches to Custom.", x + 100, y + 24, TEXT);
        button(g, x + 20, y + 44, 70, "OK", b -> { setBlock(pending, pendingChoice); pending = -1; });
        button(g, x + 110, y + 44, 70, "Cancel", b -> pending = -1);
    }

    // ---------- input ----------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (nameBox != null && nameBox.isMouseOver(event.x(), event.y()))
            return super.mouseClicked(event, doubleClick); // lets the cursor move inside the text
        for (int i = zones.size() - 1; i >= 0; i--) {
            Zone z = zones.get(i);
            if (!z.has(event.x(), event.y())) continue;
            if (z.slider() >= 0) { held = z; slide(event.x()); }
            else z.click().accept(event.button() == 0 ? 0 : 1);
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (held != null) slide(event.x());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        held = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (open == BLOCKS) scroll -= (int) Math.signum(sy) * 36;
        if (open == PRESET_LIST || open == DITHER_LIST) listScroll -= (int) Math.signum(sy);
        return true;
    }

    private void slide(double mx) {
        values[held.slider()] = Math.max(0, Math.min(1, (mx - held.x() - 2) / (held.w() - 5)));
        dirty = true;
    }

    // no @Override so a signature change here cannot break the build
    public void onFilesDrop(List<Path> files) {
        if (!files.isEmpty()) read(files.get(0).toFile());
    }

    // ---------- actions ----------

    private void show(int window) { open = window; }

    /** Opens the computer's own file window without freezing the game. */
    private void pickFile() {
        if (picking) return;
        picking = true;
        status = "Choose a picture in the window that opened";
        Thread thread = new Thread(() -> {
            try {
                String os = System.getProperty("os.name").toLowerCase();
                ProcessBuilder command;
                if (os.contains("win")) {
                    command = new ProcessBuilder("powershell.exe", "-NoProfile", "-STA", "-Command",
                            "Add-Type -AssemblyName System.Windows.Forms;"
                            + "[Console]::OutputEncoding=[Text.Encoding]::UTF8;"
                            + "$o=New-Object System.Windows.Forms.Form;$o.TopMost=$true;"
                            + "$d=New-Object System.Windows.Forms.OpenFileDialog;"
                            + "$d.Filter='Pictures|*.png;*.jpg;*.jpeg;*.bmp;*.gif';"
                            + "if($d.ShowDialog($o) -eq 'OK'){[Console]::Write($d.FileName)}");
                } else if (os.contains("mac")) {
                    command = new ProcessBuilder("osascript", "-e", "POSIX path of (choose file)");
                } else {
                    command = new ProcessBuilder("zenity", "--file-selection");
                }
                Process process = command.redirectError(ProcessBuilder.Redirect.DISCARD).start();
                String chosen = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                process.waitFor();
                if (!chosen.isEmpty()) read(new File(chosen));
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                picking = false;
            }
        }, "mapart-file-picker");
        thread.setDaemon(true);
        thread.start();
    }

    /** Reads and shrinks a picture. tick() picks it up. */
    private static void read(File file) {
        try {
            BufferedImage image = ImageIO.read(file);
            if (image == null) return;
            double scale = Math.min(1, 1024.0 / Math.max(image.getWidth(), image.getHeight()));
            int w = Math.max(1, (int) (image.getWidth() * scale)), h = Math.max(1, (int) (image.getHeight() * scale));
            BufferedImage small = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = small.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, 0, 0, w, h, null);
            g.dispose();
            pickedName = file.getName().replaceFirst("\\.[^.]*$", "");
            picked = small;
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /** Sends the picture to the graphics card once, instead of drawing 16,000 squares every frame. */
    private void upload() {
        if (result == null) return;
        if (texture == null) {
            texture = new DynamicTexture(() -> "mapart preview", new NativeImage(SIZE, SIZE, false));
            minecraft.getTextureManager().register(PICTURE, texture);
        }
        int[] argb = preview ? result.argb : original;
        for (int i = 0; i < argb.length; i++) texture.getPixels().setPixel(i % SIZE, i / SIZE, argb[i]);
        texture.upload();
    }

    private void choosePreset(int chosen) {
        if (preset == 0) for (int i = 0; i < custom.length; i++) custom[i] = PALETTE.get(i).choice;
        preset = chosen;
        for (int i = 0; i < custom.length; i++) {
            Mapart.Colour c = PALETTE.get(i);
            int r = c.rgb >> 16 & 255, green = c.rgb >> 8 & 255, b = c.rgb & 255;
            int carpet = -1;
            for (int j = c.blocks.length - 1; j >= 0; j--) if (c.blocks[j].endsWith("_carpet")) carpet = j;
            boolean grey = Math.max(r, Math.max(green, b)) - Math.min(r, Math.min(green, b)) <= 12;
            c.choice = switch (chosen) {
                case 0 -> custom[i];
                case 1 -> -1;
                case 3 -> carpet;
                case 4 -> grey ? c.standard : -1;
                default -> c.standard;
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

    private void setBlock(int i, int choice) {
        PALETTE.get(i).choice = choice;
        toCustom();
    }

    @Override
    public void tick() {
        super.tick();
        if (picked != null) {
            source = picked;
            sourceName = pickedName;
            picked = null;
            dirty = true;
        }
        if (dirty) { dirty = false; convert(); upload(); }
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

    private void save(String name) {
        convert();
        if (result == null) return;
        try {
            Path game = FabricLoader.getInstance().getGameDir();
            String typed = name; // never overwrite an older schematic
            for (int n = 2; Files.exists(game.resolve("schematics").resolve(name + ".litematic")); n++)
                name = typed + "_" + n;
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
