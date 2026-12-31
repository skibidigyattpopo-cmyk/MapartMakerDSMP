package com.mapart;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/** Image to map art conversion. Plain Java, no Minecraft classes. */
public final class Mapart {
    /** One map colour: its RGB, the blocks that can produce it, and which is picked (-1 = off). */
    public static final class Colour {
        public final int rgb;
        public final String[] blocks;
        public int choice = 0;
        Colour(int rgb, String... blocks) { this.rgb = rgb; this.blocks = blocks; }
        public String block() { return choice < 0 ? null : blocks[choice]; }
    }

    public static List<Colour> palette() {
        List<Colour> p = new ArrayList<>();
        add(p, 0x7FB238, "slime_block"); add(p, 0xF7E9A3, "birch_planks", "sandstone");
        add(p, 0xC7C7C7, "mushroom_stem"); add(p, 0xFF0000, "redstone_block");
        add(p, 0xA0A0FF, "packed_ice", "blue_ice"); add(p, 0xA7A7A7, "iron_block");
        add(p, 0x007C00, "oak_leaves"); add(p, 0xA4A8B8, "clay");
        add(p, 0x976D4D, "coarse_dirt", "jungle_planks"); add(p, 0x707070, "cobblestone", "stone");
        add(p, 0x8F7748, "oak_planks"); add(p, 0xFFFCF5, "quartz_block");
        String[] dye = {"white","orange","magenta","light_blue","yellow","lime","pink","gray",
                "light_gray","cyan","purple","blue","brown","green","red","black"};
        int[] dyeRgb = {0xFFFFFF,0xD87F33,0xB24CD8,0x6699D8,0xE5E533,0x7FCC19,0xF27FA5,0x4C4C4C,
                0x999999,0x4C7F99,0x7F3FB2,0x334CB2,0x664C33,0x667F33,0x993333,0x191919};
        for (int i = 0; i < 16; i++) add(p, dyeRgb[i], dye[i] + "_wool", dye[i] + "_concrete", dye[i] + "_carpet");
        add(p, 0xFAEE4D, "gold_block"); add(p, 0x5CDBD5, "prismarine_bricks");
        add(p, 0x4A80FF, "lapis_block"); add(p, 0x00D93A, "emerald_block");
        add(p, 0x815631, "spruce_planks"); add(p, 0x700200, "netherrack");
        int[] clay = {0xD1B1A1,0x9F5224,0x95576C,0x706C8A,0xBA8524,0x677535,0xA04D4E,0x392923,
                0x876B62,0x575C5C,0x7A4958,0x4C3E5C,0x4C3223,0x4C522A,0x8E3C2E,0x251610};
        for (int i = 0; i < 16; i++) add(p, clay[i], dye[i] + "_terracotta");
        add(p, 0xBD3031, "crimson_nylium"); add(p, 0x943F61, "crimson_planks");
        add(p, 0x5C191D, "crimson_hyphae"); add(p, 0x167E86, "warped_nylium");
        add(p, 0x3A8E8C, "warped_planks"); add(p, 0x562C3E, "warped_hyphae");
        add(p, 0x14B485, "warped_wart_block"); add(p, 0x646464, "cobbled_deepslate", "deepslate");
        add(p, 0xD8AF93, "raw_iron_block"); add(p, 0x7FA796, "verdant_froglight");
        return p;
    }

    private static void add(List<Colour> p, int rgb, String... blocks) { p.add(new Colour(rgb, blocks)); }

    public static final class Result {
        public int width, height;
        public int[] argb;        // preview, width*height
        String[] block;           // block id per pixel
        public final Map<String, Integer> materials = new LinkedHashMap<>();
    }

    public static final String[] DITHERS = {"None", "Floyd-Steinberg", "Bayer (4x4)", "Bayer (2x2)",
            "Ordered (3x3)", "Min. average error", "Burkes", "Sierra-Lite", "Stucki", "Atkinson"};
    // error diffusion kernels: {divisor}, then {dx, dy, weight}
    private static final int[][][] KERNELS = {
        null,
        {{16},{1,0,7},{-1,1,3},{0,1,5},{1,1,1}},
        null, null, null,
        {{48},{1,0,7},{2,0,5},{-2,1,3},{-1,1,5},{0,1,7},{1,1,5},{2,1,3},{-2,2,1},{-1,2,3},{0,2,5},{1,2,3},{2,2,1}},
        {{32},{1,0,8},{2,0,4},{-2,1,2},{-1,1,4},{0,1,8},{1,1,4},{2,1,2}},
        {{4},{1,0,2},{-1,1,1},{0,1,1}},
        {{42},{1,0,8},{2,0,4},{-2,1,2},{-1,1,4},{0,1,8},{1,1,4},{2,1,2},{-2,2,1},{-1,2,2},{0,2,4},{1,2,2},{2,2,1}},
        {{8},{1,0,1},{2,0,1},{-1,1,1},{0,1,1},{1,1,1},{0,2,1}}};
    private static final int[][] BAYER4 = {{0,8,2,10},{12,4,14,6},{3,11,1,9},{15,7,13,5}};
    private static final int[][] BAYER2 = {{0,2},{3,1}};
    private static final int[][] ORDERED3 = {{0,7,3},{6,5,2},{4,1,8}};

    /** Returns a new image. brightness/contrast/saturation: -1..1, sharpness: 0..1. */
    public static int[] adjust(int[] src, int w, int h, double brightness, double contrast,
                               double saturation, double sharpness) {
        int[] out = new int[src.length];
        float[] c = new float[3];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                for (int k = 0; k < 3; k++) {
                    int shift = 16 - 8 * k;
                    int v = src[i] >> shift & 255;
                    int around = (x > 0 ? src[i - 1] >> shift & 255 : v) + (x < w - 1 ? src[i + 1] >> shift & 255 : v)
                            + (y > 0 ? src[i - w] >> shift & 255 : v) + (y < h - 1 ? src[i + w] >> shift & 255 : v);
                    double n = v + sharpness * (v - around / 4.0) * 2;
                    n = (n - 128) * (1 + contrast) + 128 + brightness * 128;
                    c[k] = (float) n;
                }
                float grey = 0.299f * c[0] + 0.587f * c[1] + 0.114f * c[2];
                int argb = src[i] & 0xFF000000;
                for (int k = 0; k < 3; k++) {
                    argb |= Math.round(clamp((float) (grey + (c[k] - grey) * (1 + saturation)))) << (16 - 8 * k);
                }
                out[i] = argb;
            }
        }
        return out;
    }

    /** Flat (single layer) conversion. pixels: ARGB, width*height. dither: index into DITHERS. */
    public static Result convert(int[] pixels, int width, int height, List<Colour> palette, int dither) {
        List<int[]> options = new ArrayList<>(); // r, g, b, colour index
        for (int i = 0; i < palette.size(); i++) {
            Colour c = palette.get(i);
            if (c.block() == null) continue;
            options.add(new int[]{(c.rgb >> 16 & 255) * 220 / 255,
                    (c.rgb >> 8 & 255) * 220 / 255, (c.rgb & 255) * 220 / 255, i});
        }
        if (options.isEmpty()) throw new IllegalStateException("Pick at least one block");
        float[][] work = new float[3][width * height];
        for (int i = 0; i < width * height; i++) {
            int a = pixels[i] >>> 24;
            for (int k = 0; k < 3; k++) { // transparent areas are blended onto white
                int v = pixels[i] >> (16 - 8 * k) & 255;
                work[k][i] = (v * a + 255 * (255 - a)) / 255f;
            }
        }
        Result res = new Result();
        res.width = width; res.height = height;
        res.argb = new int[width * height];
        res.block = new String[width * height];
        int[][] matrix = dither == 2 ? BAYER4 : dither == 3 ? BAYER2 : dither == 4 ? ORDERED3 : null;
        for (int z = 0; z < height; z++) {
            for (int x = 0; x < width; x++) {
                int i = z * width + x;
                float bias = 0;
                if (matrix != null) {
                    int n = matrix.length;
                    bias = ((matrix[z % n][x % n] + .5f) / (n * n) - .5f) * 64;
                }
                float r = clamp(work[0][i] + bias), g = clamp(work[1][i] + bias), b = clamp(work[2][i] + bias);
                int[] best = null;
                float bestD = Float.MAX_VALUE;
                for (int[] o : options) {
                    float dr = r - o[0], dg = g - o[1], db = b - o[2], mean = (r + o[0]) / 2;
                    float d = (2 + mean / 256) * dr * dr + 4 * dg * dg + (2 + (255 - mean) / 256) * db * db;
                    if (d < bestD) { bestD = d; best = o; }
                }
                res.argb[i] = 0xFF000000 | best[0] << 16 | best[1] << 8 | best[2];
                res.block[i] = palette.get(best[3]).block();
                res.materials.merge(res.block[i], 1, Integer::sum);
                int[][] kernel = KERNELS[dither];
                if (kernel == null) continue;
                float[] err = {r - best[0], g - best[1], b - best[2]};
                for (int j = 1; j < kernel.length; j++) {
                    int tx = x + kernel[j][0], tz = z + kernel[j][1];
                    if (tx < 0 || tx >= width || tz >= height) continue;
                    for (int k = 0; k < 3; k++) work[k][tz * width + tx] += err[k] * kernel[j][2] / kernel[0][0];
                }
            }
        }
        return res;
    }

    private static float clamp(float v) { return Math.max(0, Math.min(255, v)); }

    public static String materialList(Result r) {
        StringBuilder s = new StringBuilder();
        r.materials.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).forEach(e ->
                s.append(e.getKey()).append(": ").append(e.getValue()).append(" (")
                 .append(e.getValue() / 64).append(" stacks + ").append(e.getValue() % 64).append(")\n"));
        return s.toString();
    }

    /** Writes a Litematica schematic (.litematic) and a material list next to it. */
    public static void writeLitematic(Result r, Path file, Path materialFile, int dataVersion) throws IOException {
        List<String> names = new ArrayList<>();
        names.add("air"); // palette entry 0 must be air
        names.addAll(r.materials.keySet());
        int sx = r.width, sy = 1, sz = r.height;
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(names.size() - 1));
        long volume = (long) sx * sy * sz;
        long[] states = new long[(int) ((volume * bits + 63) / 64)];
        for (int z = 0; z < sz; z++) {
            for (int x = 0; x < sx; x++) {
                String n = r.block[z * sx + x];
                long bit = ((long) z * sx + x) * bits;
                long value = names.indexOf(n);
                int word = (int) (bit >>> 6), offset = (int) (bit & 63);
                states[word] |= value << offset;
                if (offset + bits > 64) states[word + 1] |= value >>> (64 - offset); // spans two longs
            }
        }
        long now = System.currentTimeMillis();
        Files.createDirectories(file.getParent());
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(Files.newOutputStream(file))))) {
            o.writeByte(10); o.writeUTF("");
            tagInt(o, "MinecraftDataVersion", dataVersion);
            tagInt(o, "Version", 7);
            tagInt(o, "SubVersion", 1);
            open(o, "Metadata");
            tagString(o, "Name", file.getFileName().toString().replace(".litematic", ""));
            tagString(o, "Author", "Mapart Maker");
            tagString(o, "Description", "Map art " + r.width + "x" + r.height);
            tagInt(o, "RegionCount", 1);
            tagInt(o, "TotalVolume", (int) volume);
            tagInt(o, "TotalBlocks", sx * sz);
            tagLong(o, "TimeCreated", now);
            tagLong(o, "TimeModified", now);
            vector(o, "EnclosingSize", sx, sy, sz);
            o.writeByte(0);
            open(o, "Regions");
            open(o, "mapart");
            vector(o, "Position", 0, 0, 0);
            vector(o, "Size", sx, sy, sz);
            o.writeByte(9); o.writeUTF("BlockStatePalette"); o.writeByte(10); o.writeInt(names.size());
            for (String n : names) {
                tagString(o, "Name", "minecraft:" + n);
                if (n.equals("oak_leaves")) { // stop leaves decaying
                    open(o, "Properties");
                    tagString(o, "persistent", "true");
                    o.writeByte(0);
                }
                o.writeByte(0);
            }
            o.writeByte(12); o.writeUTF("BlockStates"); o.writeInt(states.length);
            for (long l : states) o.writeLong(l);
            for (String list : new String[]{"Entities", "TileEntities", "PendingBlockTicks", "PendingFluidTicks"}) {
                o.writeByte(9); o.writeUTF(list); o.writeByte(10); o.writeInt(0);
            }
            o.writeByte(0); // region
            o.writeByte(0); // Regions
            o.writeByte(0); // root
        }
        Files.createDirectories(materialFile.getParent());
        Files.writeString(materialFile, materialList(r), StandardCharsets.UTF_8);
    }

    private static void open(DataOutputStream o, String name) throws IOException { o.writeByte(10); o.writeUTF(name); }
    private static void tagInt(DataOutputStream o, String name, int v) throws IOException {
        o.writeByte(3); o.writeUTF(name); o.writeInt(v);
    }
    private static void tagLong(DataOutputStream o, String name, long v) throws IOException {
        o.writeByte(4); o.writeUTF(name); o.writeLong(v);
    }
    private static void tagString(DataOutputStream o, String name, String v) throws IOException {
        o.writeByte(8); o.writeUTF(name); o.writeUTF(v);
    }
    private static void vector(DataOutputStream o, String name, int x, int y, int z) throws IOException {
        open(o, name); tagInt(o, "x", x); tagInt(o, "y", y); tagInt(o, "z", z); o.writeByte(0);
    }
}
