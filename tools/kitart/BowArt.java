import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/** Original 16-pixel bow cores and the three draw frames of each assembled bow. */
final class BowArt {
    private static final String NS = "the_ancient_souls:item/";
    // Each row begins at the first opaque column. The angled grip lies on the arrow axis.
    private static final int[] START = {10, 7, 5, 4, 3, 3, 2, 2, 1, 1, 1, 1, 1, 1};
    private static final String[] STAVE = {
        "01130", "0123431", "013431", "0241", "023", "031", "031",
        "031", "0231", "031", "031", "021", "02", "0"
    };
    private static final int OUTLINE = 0xff1b1820;
    private static final int WRAP_SHADOW = 0xff382b29;
    private static final int WRAP = 0xff805945;
    private static final int WRAP_LIGHT = 0xffc19268;
    private static final int STRING_SHADE = 0xff514c51;
    private static final int STRING_LIGHT = 0xffd7cfbf;
    private static final int SHAFT = 0xffb18c62;
    private static final int FLETCH = 0xffe8dcc5;

    private BowArt() {}

    static void generate(Path root) throws IOException {
        for (String metal : KitArt.RANGED) {
            int[] ramp = KitArt.metal(metal);
            if (ramp.length < 6) throw new IllegalArgumentException("Short metal ramp: " + metal);
            for (boolean fitted : new boolean[]{false, true}) {
                String id = (fitted ? "fitted_" : "core_") + metal + "_bow";
                var image = sprite(ramp, metal, fitted, -1);
                KitArt.png(root, "textures/item/kit/" + id + ".png", image);
                KitArt.json(root, "models/item/" + id + ".json", fitted ? mainModel(id) : KitArt.partModel(id,image));
                if (!fitted) continue;
                for (int draw = 0; draw < 3; draw++) {
                    String frame = id + "_pulling_" + draw;
                    KitArt.png(root, "textures/item/kit/" + frame + ".png", sprite(ramp, metal, fitted, draw));
                    KitArt.json(root, "models/item/kit/" + frame + ".json", stateModel(frame));
                }
            }
        }
    }

    private static String mainModel(String id) {
        String frame = NS + "kit/" + id + "_pulling_";
        return "{\n  \"parent\": \"minecraft:item/bow\",\n"
            + "  \"textures\": {\"layer0\": \"" + NS + "kit/" + id + "\"},\n"
            + "  \"overrides\": [\n"
            + "    {\"predicate\": {\"pulling\": 1}, \"model\": \"" + frame + "0\"},\n"
            + "    {\"predicate\": {\"pulling\": 1, \"pull\": 0.65}, \"model\": \"" + frame + "1\"},\n"
            + "    {\"predicate\": {\"pulling\": 1, \"pull\": 0.9}, \"model\": \"" + frame + "2\"}\n"
            + "  ]\n}\n";
    }

    private static String stateModel(String frame) {
        return "{\n  \"parent\": \"minecraft:item/bow\",\n"
            + "  \"textures\": {\"layer0\": \"" + NS + "kit/" + frame + "\"}\n}\n";
    }

    private static BufferedImage sprite(int[] p, String material, boolean fitted, int draw) {
        var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        stave(image, p, material, fitted);
        grip(image, p, fitted);
        if (fitted) string(image, draw);
        if (draw >= 0) arrow(image, p, draw);
        return image;
    }

    private static void stave(BufferedImage image, int[] p, String material, boolean fitted) {
        for (int row = 0; row < STAVE.length; row++) {
            for (int i = 0; i < STAVE[row].length(); i++) {
                int tone = STAVE[row].charAt(i) - '0';
                if (fitted && tone >= 2) tone++;
                plot(image, START[row] + i, row + 1, p[tone]);
            }
        }
        switch (material) {
            case "frost_iron" -> {
                plot(image, 9, 2, p[5]);
                plot(image, 8, 3, p[5]);
                plot(image, 2, 10, p[5]);
                plot(image, 3, 9, p[5]);
            }
            case "ember_steel" -> {
                plot(image, 11, 1, p[4]);
                plot(image, 10, 2, p[5]);
                plot(image, 7, 3, p[4]);
                plot(image, 2, 11, p[5]);
                plot(image, 2, 13, p[4]);
            }
            case "steel" -> {
                plot(image, 12, 1, p[5]);
                plot(image, 2, 12, p[4]);
            }
            default -> {
                // Keep both tip bindings. Join the upper and lower reflections into bands.
                plot(image, 12, 1, p[KitArt.INLAY]);
                plot(image, 11, 2, p[KitArt.GLINT]);
                plot(image, 10, 2, p[4]);
                plot(image, 9, 2, p[4]);
                plot(image, 8, 3, p[4]);
                plot(image, 3, 9, p[4]);
                plot(image, 2, 10, p[4]);
                plot(image, 2, 11, p[4]);
                plot(image, 2, 12, p[KitArt.GLINT]);
                plot(image, 2, 13, p[KitArt.INLAY]);
            }
        }
    }

    private static void grip(BufferedImage image, int[] p, boolean fitted) {
        for (int i = 0; i < 4; i++) {
            plot(image, 6 - i, 4 + i, OUTLINE);
            plot(image, 6 - i, 5 + i, fitted ? WRAP : WRAP_SHADOW);
            plot(image, 7 - i, 5 + i, fitted ? WRAP_LIGHT : p[1]);
        }
        if (fitted) {
            for (int i = 0; i < 3; i++) {
                plot(image, 6 + i, 3 + i, p[4 - i]);
                plot(image, 2 + i, 7 + i, p[4 - i]);
            }
            plot(image, 7, 4, p[5]);
            plot(image, 3, 8, p[5]);
            plot(image, 4, 6, WRAP_LIGHT);
        }
    }

    private static void string(BufferedImage image, int draw) {
        if (draw < 0) {
            line(image, 14, 1, 1, 14, STRING_LIGHT);
        } else {
            int nock = 8 + draw;
            line(image, 14, 1, nock, nock, STRING_LIGHT);
            line(image, nock, nock, 1, 14, STRING_LIGHT);
        }
        plot(image, 14, 1, STRING_SHADE);
        plot(image, 1, 14, STRING_SHADE);
    }

    private static void arrow(BufferedImage image, int[] p, int draw) {
        int nock = 8 + draw;
        int tip = nock - 7;
        for (int i = tip + 1; i < nock; i++) plot(image, i, i, SHAFT);
        plot(image, tip, tip, p[5]);
        plot(image, tip + 1, tip, p[4]);
        plot(image, tip, tip + 1, p[2]);
        plot(image, nock - 1, nock - 2, FLETCH);
        plot(image, nock - 2, nock - 1, FLETCH);
    }

    private static void line(BufferedImage image, int x0, int y0, int x1, int y1, int argb) {
        int dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
        int dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1;
        int error = dx + dy;
        while (true) {
            plot(image, x0, y0, argb);
            if (x0 == x1 && y0 == y1) break;
            int twice = 2 * error;
            if (twice >= dy) { error += dy; x0 += sx; }
            if (twice <= dx) { error += dx; y0 += sy; }
        }
    }

    private static void plot(BufferedImage image, int x, int y, int argb) {
        if (x >= 0 && x < 16 && y >= 0 && y < 16) image.setRGB(x, y, argb);
    }
}
