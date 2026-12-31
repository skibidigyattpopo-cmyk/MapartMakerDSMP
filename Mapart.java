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
        public int choice;
        public final int standard; // the block used by the Everything preset
        Colour(int rgb, String standard, String[] blocks) {
            this.rgb = rgb; this.blocks = blocks;
            this.standard = Math.max(0, Arrays.asList(blocks).indexOf(standard));
            choice = this.standard;
        }
        public String block() { return choice < 0 ? null : blocks[choice]; }
    }

    public static List<Colour> palette() {
        List<Colour> p = new ArrayList<>();
        add(p, 0x7FB238, "slime_block", "grass_block slime_block");
        add(p, 0xF7E9A3, "birch_planks", "sand sandstone sandstone_slab birch_log birch_planks birch_slab glowstone end_stone end_stone_bricks end_stone_brick_slab bone_block ochre_froglight");
        add(p, 0xC7C7C7, "mushroom_stem", "cobweb mushroom_stem candle");
        add(p, 0xFF0000, "redstone_block", "tnt redstone_block");
        add(p, 0xA0A0FF, "packed_ice", "ice packed_ice blue_ice");
        add(p, 0xA7A7A7, "iron_block", "iron_block iron_trapdoor heavy_weighted_pressure_plate brewing_stand");
        add(p, 0x007C00, "oak_leaves", "oak_leaves spruce_leaves jungle_leaves acacia_leaves dark_oak_leaves mangrove_leaves azalea_leaves");
        add(p, 0xA4A8B8, "clay", "clay");
        add(p, 0x976D4D, "coarse_dirt", "jungle_log jungle_planks jungle_slab dirt coarse_dirt rooted_dirt granite granite_slab polished_granite jukebox brown_mushroom_block");
        add(p, 0x707070, "cobblestone", "cobblestone cobblestone_slab mossy_cobblestone mossy_cobblestone_slab stone stone_slab smooth_stone_slab stone_bricks stone_brick_slab andesite andesite_slab bedrock gravel");
        add(p, 0x8F7748, "oak_planks", "oak_log oak_planks oak_slab crafting_table oak_pressure_plate");
        add(p, 0xFFFCF5, "quartz_block", "diorite diorite_slab quartz_block quartz_slab sea_lantern");
        add(p, 0xFFFFFF, "white_wool", "white_wool white_carpet white_stained_glass white_concrete white_concrete_powder white_glazed_terracotta snow_block snow");
        add(p, 0xD87F33, "orange_wool", "orange_wool orange_carpet orange_stained_glass orange_concrete orange_concrete_powder orange_glazed_terracotta pumpkin acacia_log acacia_planks acacia_slab red_sand red_sandstone red_sandstone_slab terracotta honey_block honeycomb_block raw_copper_block waxed_copper_block");
        add(p, 0xB24CD8, "magenta_wool", "magenta_wool magenta_carpet magenta_stained_glass magenta_concrete magenta_concrete_powder magenta_glazed_terracotta purpur_block purpur_slab");
        add(p, 0x6699D8, "light_blue_wool", "light_blue_wool light_blue_carpet light_blue_stained_glass light_blue_concrete light_blue_concrete_powder light_blue_glazed_terracotta");
        add(p, 0xE5E533, "yellow_wool", "yellow_wool yellow_carpet yellow_stained_glass yellow_concrete yellow_concrete_powder yellow_glazed_terracotta hay_block sponge bamboo_planks bamboo_slab bamboo_mosaic");
        add(p, 0x7FCC19, "lime_wool", "lime_wool lime_carpet lime_stained_glass lime_concrete lime_concrete_powder lime_glazed_terracotta melon");
        add(p, 0xF27FA5, "pink_wool", "pink_wool pink_carpet pink_stained_glass pink_concrete pink_concrete_powder pink_glazed_terracotta pearlescent_froglight cherry_leaves");
        add(p, 0x4C4C4C, "gray_wool", "gray_wool gray_carpet gray_stained_glass gray_concrete gray_concrete_powder gray_glazed_terracotta tinted_glass acacia_wood");
        add(p, 0x999999, "light_gray_wool", "light_gray_wool light_gray_carpet light_gray_stained_glass light_gray_concrete light_gray_concrete_powder light_gray_glazed_terracotta");
        add(p, 0x4C7F99, "cyan_wool", "cyan_wool cyan_carpet cyan_stained_glass cyan_concrete cyan_concrete_powder cyan_glazed_terracotta prismarine prismarine_slab");
        add(p, 0x7F3FB2, "purple_wool", "purple_wool purple_carpet purple_stained_glass purple_concrete purple_concrete_powder purple_glazed_terracotta mycelium amethyst_block");
        add(p, 0x334CB2, "blue_wool", "blue_wool blue_carpet blue_stained_glass blue_concrete blue_concrete_powder blue_glazed_terracotta");
        add(p, 0x664C33, "brown_wool", "brown_wool brown_carpet brown_stained_glass brown_concrete brown_concrete_powder brown_glazed_terracotta dark_oak_log dark_oak_planks dark_oak_slab soul_sand soul_soil");
        add(p, 0x667F33, "green_wool", "green_wool green_carpet green_stained_glass green_concrete green_concrete_powder green_glazed_terracotta moss_block moss_carpet dried_kelp_block");
        add(p, 0x993333, "red_wool", "red_wool red_carpet red_stained_glass red_concrete red_concrete_powder red_glazed_terracotta bricks brick_slab nether_wart_block shroomlight mangrove_log mangrove_planks mangrove_slab red_mushroom_block");
        add(p, 0x191919, "black_wool", "black_wool black_carpet black_stained_glass black_concrete black_concrete_powder black_glazed_terracotta coal_block obsidian crying_obsidian blackstone blackstone_slab basalt netherite_block sculk");
        add(p, 0xFAEE4D, "gold_block", "gold_block light_weighted_pressure_plate raw_gold_block");
        add(p, 0x5CDBD5, "prismarine_bricks", "diamond_block prismarine_bricks prismarine_brick_slab dark_prismarine dark_prismarine_slab beacon");
        add(p, 0x4A80FF, "lapis_block", "lapis_block");
        add(p, 0x00D93A, "emerald_block", "emerald_block");
        add(p, 0x815631, "spruce_planks", "spruce_log spruce_planks spruce_slab podzol muddy_mangrove_roots");
        add(p, 0x700200, "netherrack", "netherrack nether_bricks nether_brick_slab magma_block red_nether_bricks red_nether_brick_slab");
        add(p, 0xD1B1A1, "white_terracotta", "white_terracotta calcite cherry_planks cherry_slab");
        add(p, 0x9F5224, "orange_terracotta", "orange_terracotta");
        add(p, 0x95576C, "magenta_terracotta", "magenta_terracotta");
        add(p, 0x706C8A, "light_blue_terracotta", "light_blue_terracotta");
        add(p, 0xBA8524, "yellow_terracotta", "yellow_terracotta");
        add(p, 0x677535, "lime_terracotta", "lime_terracotta");
        add(p, 0xA04D4E, "pink_terracotta", "pink_terracotta");
        add(p, 0x392923, "gray_terracotta", "gray_terracotta tuff cherry_log");
        add(p, 0x876B62, "light_gray_terracotta", "light_gray_terracotta waxed_exposed_copper mud_bricks mud_brick_slab");
        add(p, 0x575C5C, "cyan_terracotta", "cyan_terracotta mud");
        add(p, 0x7A4958, "purple_terracotta", "purple_terracotta");
        add(p, 0x4C3E5C, "blue_terracotta", "blue_terracotta");
        add(p, 0x4C3223, "brown_terracotta", "brown_terracotta dripstone_block");
        add(p, 0x4C522A, "green_terracotta", "green_terracotta");
        add(p, 0x8E3C2E, "red_terracotta", "red_terracotta");
        add(p, 0x251610, "black_terracotta", "black_terracotta");
        add(p, 0xBD3031, "crimson_nylium", "crimson_nylium");
        add(p, 0x943F61, "crimson_planks", "crimson_stem crimson_planks crimson_slab");
        add(p, 0x5C191D, "crimson_hyphae", "crimson_hyphae");
        add(p, 0x167E86, "warped_nylium", "warped_nylium waxed_oxidized_copper");
        add(p, 0x3A8E8C, "warped_planks", "warped_stem warped_planks warped_slab waxed_weathered_copper");
        add(p, 0x562C3E, "warped_hyphae", "warped_hyphae");
        add(p, 0x14B485, "warped_wart_block", "warped_wart_block");
        add(p, 0x646464, "cobbled_deepslate", "deepslate cobbled_deepslate cobbled_deepslate_slab");
        add(p, 0xD8AF93, "raw_iron_block", "raw_iron_block");
        add(p, 0x7FA796, "verdant_froglight", "verdant_froglight");
        return p;
    }

    private static void add(List<Colour> p, int rgb, String standard, String blocks) {
        p.add(new Colour(rgb, standard, blocks.split(" ")));
    }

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
        // very dark areas use black wool instead of black terracotta (never applies to carpet)
        int[] blackWool = null;
        for (int[] o : options) if ("black_wool".equals(palette.get(o[3]).block())) blackWool = o;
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
                if (blackWool != null && "black_terracotta".equals(palette.get(best[3]).block())) best = blackWool;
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
                if (n.endsWith("_leaves")) { // stop leaves decaying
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
