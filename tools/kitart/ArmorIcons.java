import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/** Hand placed, one-pixel armour silhouettes and fittings for the equipment grid. */
final class ArmorIcons {
    private static final String[] PARTS = {"helmet", "chestplate", "leggings", "boots"};
    private static final int STRAP_DARK = 0xff352821;
    private static final int STRAP_MID = 0xff76543a;
    private static final int STRAP_LIT = 0xffaa8056;

    private ArmorIcons() {}

    static void generate(Path root) throws IOException {
        for (String material : KitArt.PLATES) {
            int[] metal = KitArt.metal(material);
            for (String part : PARTS) {
                for (boolean fitted : new boolean[] {false, true}) {
                    String id = (fitted ? "fitted_" : "core_") + material + "_" + part;
                    BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
                    switch (part) {
                        case "helmet" -> helmet(image, metal);
                        case "chestplate" -> chestplate(image, metal);
                        case "leggings" -> leggings(image, metal);
                        case "boots" -> boots(image, metal);
                        default -> throw new IllegalArgumentException(part);
                    }
                    grain(image, metal, material, part);
                    if (fitted) fittings(image, metal, part);
                    else barePlate(image, metal, part);
                    KitArt.png(root, "textures/item/kit/" + id + ".png", image);
                    String model=KitArt.partModel(id,image);
                    if (fitted) {
                        String alternate="heavy/"+id;
                        var shell=GenerateGearArt.heavyArmor(part, metal);
                        KitArt.png(root,"textures/item/kit/"+alternate+".png",shell);
                        KitArt.json(root,"models/item/kit/"+alternate+".json",KitArt.partModel(alternate,shell));
                        model=model.substring(0,model.lastIndexOf('}')).stripTrailing()
                                +",\n  \"overrides\": [\n"+GenerateGearArt.heavyOverride("kit/"+alternate)+"\n  ]\n}\n";
                    }
                    KitArt.json(root,"models/item/"+id+".json",model);
                }
            }
        }
    }

    private static void px(BufferedImage image, int x, int y, int color) {
        if (x >= 0 && x < 16 && y >= 0 && y < 16) image.setRGB(x, y, color);
    }

    private static void box(BufferedImage image, int x0, int y0, int x1, int y1, int color) {
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) px(image, x, y, color);
    }

    private static void tone(BufferedImage image, int[] metal, int x, int y, int shade) {
        if (image.getRGB(x, y) != 0) px(image, x, y, metal[shade]);
    }

    private static void accent(BufferedImage image, int x, int y, int color) {
        if (image.getRGB(x, y) != 0) px(image, x, y, color);
    }

    private static void helmet(BufferedImage image, int[] m) {
        // The bowl widens continuously into the raised brow; two short eye recesses
        // leave a visible bridge instead of one dark horizontal cut.
        box(image, 7, 1, 8, 1, m[0]);
        box(image, 5, 2, 10, 3, m[0]);
        box(image, 4, 4, 11, 4, m[0]);
        box(image, 3, 5, 12, 6, m[0]);
        box(image, 2, 7, 13, 9, m[0]);
        box(image, 3, 10, 12, 10, m[0]);
        box(image, 3, 11, 5, 13, m[0]);
        box(image, 10, 11, 12, 13, m[0]);
        box(image, 7, 2, 8, 2, m[3]);
        box(image, 6, 3, 9, 3, m[3]);
        box(image, 5, 4, 10, 4, m[3]);
        box(image, 4, 5, 11, 6, m[3]);
        box(image, 3, 7, 12, 7, m[4]); // Brow one pixel above the visor.
        box(image, 3, 8, 12, 8, m[2]);
        box(image, 4, 9, 11, 9, m[2]);
        box(image, 4, 10, 5, 12, m[2]);
        box(image, 10, 10, 11, 12, m[2]);
        box(image, 7, 8, 8, 10, m[3]);
        box(image, 5, 9, 6, 9, m[1]);
        box(image, 9, 9, 10, 9, m[1]);
        box(image, 6, 5, 9, 5, m[4]);
        box(image, 7, 3, 8, 5, m[5]);
        px(image, 4, 6, m[4]);
        px(image, 11, 6, m[1]);
    }

    private static void chestplate(BufferedImage image, int[] m) {
        // Broad shoulders and paired breast planes taper into a narrow protected waist.
        box(image, 2, 2, 6, 6, m[0]);
        box(image, 9, 2, 13, 6, m[0]);
        box(image, 3, 5, 12, 11, m[0]);
        box(image, 5, 12, 10, 13, m[0]);
        box(image, 3, 3, 6, 5, m[2]);
        box(image, 9, 3, 12, 5, m[2]);
        box(image, 4, 6, 11, 10, m[2]);
        box(image, 5, 11, 10, 12, m[2]);
        box(image, 4, 5, 7, 8, m[3]);
        box(image, 8, 5, 11, 8, m[3]);
        box(image, 5, 5, 7, 7, m[4]);
        box(image, 8, 5, 9, 7, m[4]);
        box(image, 4, 9, 6, 9, m[1]);
        box(image, 9, 9, 11, 9, m[1]);
        box(image, 7, 9, 8, 11, m[1]);
        box(image, 6, 12, 9, 12, m[3]);
        box(image, 7, 3, 8, 4, 0); // Neck gap.
        px(image, 3, 3, m[5]);
        px(image, 12, 3, m[4]);
    }

    private static void leggings(BufferedImage image, int[] m) {
        // A continuous belt and two independent tapered thigh and shin plates.
        box(image, 3, 2, 12, 5, m[0]);
        box(image, 4, 6, 6, 13, m[0]);
        box(image, 9, 6, 11, 13, m[0]);
        box(image, 4, 3, 11, 4, m[2]);
        box(image, 5, 5, 10, 5, m[3]);
        box(image, 5, 6, 6, 12, m[2]);
        box(image, 9, 6, 10, 12, m[2]);
        box(image, 5, 7, 5, 9, m[4]);
        box(image, 9, 7, 9, 9, m[4]);
        box(image, 5, 11, 6, 11, m[1]);
        box(image, 9, 11, 10, 11, m[1]);
        box(image, 6, 3, 9, 3, m[4]);
        px(image, 7, 4, m[5]);
        px(image, 8, 4, m[1]);
    }

    private static void boots(BufferedImage image, int[] m) {
        // A pair of broad toe caps, each with its own heel and raised shin guard.
        box(image, 4, 3, 6, 11, m[0]);
        box(image, 9, 3, 11, 11, m[0]);
        box(image, 2, 11, 6, 13, m[0]);
        box(image, 9, 11, 13, 13, m[0]);
        box(image, 4, 4, 5, 10, m[2]);
        box(image, 9, 4, 10, 10, m[2]);
        box(image, 3, 11, 6, 12, m[3]);
        box(image, 9, 11, 12, 12, m[3]);
        box(image, 3, 12, 5, 12, m[4]);
        box(image, 9, 12, 11, 12, m[4]);
        box(image, 4, 5, 4, 7, m[4]);
        box(image, 9, 5, 9, 7, m[4]);
        px(image, 4, 4, m[5]);
        px(image, 9, 4, m[5]);
    }

    private static void grain(BufferedImage image, int[] m, String material, String part) {
        // Deliberate, localized metalwork: sparse copper hammer marks, bronze engraving,
        // or a straight forged steel spine. Never a repeated all-over pixel pattern.
        switch (material) {
            case "copper" -> {
                tone(image, m, 5, 6, 2);
                tone(image, m, 10, 7, 1);
                tone(image, m, 6, 8, 4);
                tone(image, m, 9, 5, 1);
                if (part.equals("chestplate")) {
                    tone(image, m, 6, 10, 3);
                    tone(image, m, 9, 10, 4);
                }
                accent(image, 5, 5, 0xff54917e); // A trace of verdigris at plate edges.
                accent(image, 10, 6, 0xff44806f);
            }
            case "bronze" -> {
                tone(image, m, 6, 6, 5);
                tone(image, m, 9, 6, 5);
                tone(image, m, 7, 7, 1);
                tone(image, m, 8, 7, 1);
                tone(image, m, 7, 8, 3);
                tone(image, m, 8, 8, 3);
                accent(image, 5, 5, 0xff568e84);
                accent(image, 10, 6, 0xfff5c76f); // Warm brass on a raised corner.
            }
            case "steel" -> {
                tone(image, m, 7, 5, 5);
                tone(image, m, 7, 6, 4);
                tone(image, m, 7, 7, 4);
                tone(image, m, 8, 8, 1);
                tone(image, m, 8, 9, 1);
                tone(image, m, 7, 10, 5);
                accent(image, 5, 5, 0xffa6d5de);
                accent(image, 10, 6, 0xff729db5);
            }
            default -> inlay(image, m, material, part);
        }
    }

    // Each joint keeps the same metal and edge colors as its worn counterpart.
    // Use the rim above the visor, the collar, the belt and the toe of each boot
    // so the pattern survives both removing the lining and adding straps.
    private static void inlay(BufferedImage image, int[] m, String material, String part) {
        int edge = m[KitArt.INLAY], light = m[KitArt.GLINT];
        boolean electric = material.equals("violet_steel") || material.equals("violet_gold");
        boolean frost = material.equals("white_gold");
        switch (part) {
            case "helmet" -> {
                pair(image, 3, 7, edge);
                pair(image, 4, 7, light);
                pair(image, 5, 7, edge);
                pair(image, 6, 6, frost ? light : m[4]);
                pair(image, 7, 7, light);
            }
            case "chestplate" -> {
                pair(image, 4, 3, light);
                pair(image, 5, 4, edge);
                pair(image, 6, 5, light);
                pair(image, 7, 6, edge);
                pair(image, 4, 8, m[1]);
                pair(image, 5, 8, m[2]);
                pair(image, 6, 8, frost ? light : m[3]);
            }
            case "leggings" -> {
                // One central clasp, then long vertical planes either side of the knee.
                pair(image, 6, 3, edge);
                pair(image, 7, 3, light);
                pair(image, 5, 6, m[4]);
                pair(image, 5, 7, m[4]);
                pair(image, 5, 9, m[3]);
                pair(image, 5, 10, m[3]);
            }
            case "boots" -> {
                pair(image, 5, 4, m[3]);
                pair(image, 5, 5, m[3]);
                pair(image, 5, 10, m[3]);
                pair(image, 3, 12, light);
                pair(image, 4, 12, edge);
                pair(image, 5, 12, edge);
                pair(image, 4, 11, m[3]);
            }
            default -> throw new IllegalArgumentException(part);
        }
        if (electric && (part.equals("helmet") || part.equals("chestplate"))) {
            int offset = part.equals("helmet") ? 0 : 2;
            int arc = material.equals("violet_gold") ? m[5] : light;
            accent(image, 8, 3 + offset, arc);
            accent(image, 7, 4 + offset, arc);
            accent(image, 8, 4 + offset, arc);
            accent(image, 7, 5 + offset, arc);
        }
    }

    private static void pair(BufferedImage image, int x, int y, int color) {
        accent(image, x, y, color);
        accent(image, 15 - x, y, color);
    }

    /** Keep the silhouette of the plate, leaving the strap, joint and lining regions empty. */
    private static void barePlate(BufferedImage image, int[] m, String part) {
        switch (part) {
            case "helmet" -> {
                box(image, 0, 10, 15, 15, 0);
                box(image, 3, 9, 12, 9, m[0]);
                box(image, 6, 8, 9, 8, m[3]);
            }
            case "chestplate" -> {
                box(image, 0, 10, 15, 15, 0);
                box(image, 3, 9, 12, 9, m[0]);
                box(image, 6, 9, 9, 9, m[1]);
            }
            case "leggings" -> {
                box(image, 0, 9, 15, 15, 0);
                box(image, 4, 8, 6, 8, m[0]);
                box(image, 9, 8, 11, 8, m[0]);
            }
            case "boots" -> {
                box(image, 0, 0, 15, 7, 0);
                box(image, 4, 8, 6, 8, m[0]);
                box(image, 9, 8, 11, 8, m[0]);
            }
            default -> throw new IllegalArgumentException(part);
        }
    }

    private static void fittings(BufferedImage image, int[] m, String part) {
        switch (part) {
            case "helmet" -> {
                box(image, 3, 11, 3, 14, STRAP_DARK);
                box(image, 12, 11, 12, 14, STRAP_DARK);
                px(image, 3, 12, STRAP_LIT);
                px(image, 12, 12, STRAP_LIT);
                box(image, 6, 13, 9, 13, STRAP_MID);
                px(image, 5, 12, m[5]);
                px(image, 10, 12, m[5]);
            }
            case "chestplate" -> {
                box(image, 2, 3, 3, 7, STRAP_DARK);
                box(image, 12, 3, 13, 7, STRAP_DARK);
                box(image, 3, 10, 5, 11, STRAP_DARK);
                box(image, 10, 10, 12, 11, STRAP_DARK);
                px(image, 3, 4, STRAP_LIT);
                px(image, 12, 4, STRAP_LIT);
                px(image, 4, 10, STRAP_MID);
                px(image, 11, 10, STRAP_MID);
                px(image, 5, 10, m[5]);
                px(image, 10, 10, m[5]);
            }
            case "leggings" -> {
                box(image, 3, 4, 12, 4, STRAP_DARK);
                box(image, 4, 8, 6, 8, STRAP_DARK);
                box(image, 9, 8, 11, 8, STRAP_DARK);
                box(image, 4, 11, 6, 11, STRAP_MID);
                box(image, 9, 11, 11, 11, STRAP_MID);
                px(image, 5, 4, STRAP_LIT);
                px(image, 10, 4, STRAP_LIT);
                px(image, 5, 8, m[5]);
                px(image, 10, 8, m[5]);
            }
            case "boots" -> {
                box(image, 3, 6, 6, 6, STRAP_DARK);
                box(image, 9, 6, 12, 6, STRAP_DARK);
                box(image, 3, 9, 6, 9, STRAP_MID);
                box(image, 9, 9, 12, 9, STRAP_MID);
                px(image, 4, 6, STRAP_LIT);
                px(image, 9, 6, STRAP_LIT);
                px(image, 5, 9, m[5]);
                px(image, 10, 9, m[5]);
            }
            default -> throw new IllegalArgumentException(part);
        }
    }
}
