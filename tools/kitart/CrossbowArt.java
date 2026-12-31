import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/** Original 16-pixel crossbow art, including every vanilla loading predicate frame. */
final class CrossbowArt {
    private static final String[] STATES = {"pulling_0", "pulling_1", "pulling_2", "arrow", "firework"};
    private static final int STRING_LIGHT = 0xFFE8D8C0;
    private static final int WOOD_DARK = 0xFF493128;
    private static final int WOOD_MID = 0xFF806047;
    private static final int WOOD_LIGHT = 0xFFB39267;
    private static final int RED_DARK = 0xFF75313B;
    private static final int RED = 0xFFC44F43;
    private static final int GOLD = 0xFFF3BB65;

    private CrossbowArt() {}

    static void generate(Path root) throws IOException {
        for (String material : KitArt.RANGED) {
            int[] metal = KitArt.metal(material);
            for (String form : new String[] {"core", "fitted"}) {
                boolean fitted = form.equals("fitted");
                String id = form + "_" + material + "_crossbow";
                var image = draw(metal, material, fitted, "base");
                KitArt.png(root, "textures/item/kit/" + id + ".png", image);
                KitArt.json(root, "models/item/" + id + ".json", fitted ? baseModel(id) : KitArt.partModel(id,image));
                if (!fitted) continue;
                for (String state : STATES) {
                    String frame = id + "_" + state;
                    KitArt.png(root, "textures/item/kit/" + frame + ".png", draw(metal, material, fitted, state));
                    KitArt.json(root, "models/item/kit/" + frame + ".json", stateModel(frame));
                }
            }
        }
    }

    private static String baseModel(String id) {
        StringBuilder json = new StringBuilder();
        json.append("{\n  \"parent\": \"minecraft:item/crossbow\",\n")
            .append("  \"textures\": {\"layer0\": \"the_ancient_souls:item/kit/").append(id)
            .append("\"},\n  \"overrides\": [\n");
        for (int i = 0; i < STATES.length; i++) {
            String predicate = switch (i) {
                case 0 -> "\"pulling\": 1";
                case 1 -> "\"pulling\": 1, \"pull\": 0.58";
                case 2 -> "\"pulling\": 1, \"pull\": 1";
                case 3 -> "\"charged\": 1";
                default -> "\"charged\": 1, \"firework\": 1";
            };
            json.append("    {\"predicate\": {").append(predicate)
                .append("}, \"model\": \"the_ancient_souls:item/kit/")
                .append(id).append('_').append(STATES[i]).append("\"}");
            json.append(i == STATES.length - 1 ? "\n" : ",\n");
        }
        return json.append("  ]\n}\n").toString();
    }

    private static String stateModel(String frame) {
        return "{\n  \"parent\": \"minecraft:item/crossbow\",\n"
            + "  \"textures\": {\"layer0\": \"the_ancient_souls:item/kit/" + frame + "\"}\n}\n";
    }

    private static BufferedImage draw(int[] p, String material, boolean fitted, String state) {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        if (!fitted) {
            limbs(image, p, material, false);
            // A bare pair of limbs has a riveted socket, no stock and no drawn string.
            fill(image, 9, 5, 10, 6, p[0]);
            fill(image, 8, 6, 10, 7, p[3]);
            dot(image, 9, 6, p[5]);
            return image;
        }
        stock(image, p);
        int[] catchPoint = switch (state) {
            case "pulling_0" -> new int[] {7, 9};
            case "pulling_1" -> new int[] {6, 10};
            case "pulling_2", "arrow", "firework" -> new int[] {5, 11};
            default -> new int[] {8, 8};
        };
        int cx = catchPoint[0], cy = catchPoint[1];
        // A single-pixel string stays distinct from the thicker limbs.
        line(image, 2, 2, cx, cy, STRING_LIGHT);
        line(image, 14, 12, cx, cy, STRING_LIGHT);
        limbs(image, p, material, fitted);
        if (state.equals("arrow")) arrow(image, p);
        if (state.equals("firework")) firework(image, p);
        return image;
    }

    private static void stock(BufferedImage im, int[] p) {
        // Hand-plotted diagonal stock. Its butt sits lower left; the bolt points upper right.
        line(im, 2, 14, 10, 3, p[0]);
        line(im, 4, 15, 13, 4, p[0]);
        line(im, 3, 14, 11, 3, WOOD_DARK);
        line(im, 4, 14, 12, 4, WOOD_MID);
        line(im, 3, 14, 5, 15, p[0]);
        dot(im, 4, 12, WOOD_LIGHT);
        dot(im, 5, 11, WOOD_LIGHT);
        dot(im, 6, 10, WOOD_LIGHT);
        dot(im, 7, 9, WOOD_LIGHT);
        line(im, 3, 12, 6, 15, p[0]);
        dot(im, 5, 13, p[3]);
        dot(im, 6, 11, p[4]);
        // A compact metal receiver binds the stock and the two cross limbs.
        dot(im, 9, 4, p[0]);
        fill(im, 9, 5, 11, 6, p[0]);
        fill(im, 8, 6, 10, 7, p[1]);
        dot(im, 9, 6, p[4]);
        dot(im, 10, 5, p[5]);
        dot(im, 11, 4, p[3]);
        dot(im, 12, 3, p[4]);
    }

    private static void limbs(BufferedImage im, int[] p, String material, boolean fitted) {
        // Two broad diagonal arms cross the stock; dark lower edges give them thickness.
        line(im, 9, 5, 6, 2, p[0]);
        line(im, 6, 2, 2, 1, p[0]);
        line(im, 9, 6, 6, 3, p[2]);
        line(im, 6, 3, 2, 2, p[3]);
        line(im, 10, 6, 13, 8, p[0]);
        line(im, 13, 8, 15, 12, p[0]);
        line(im, 9, 7, 12, 9, p[2]);
        line(im, 12, 9, 14, 12, p[3]);
        dot(im, 2, 2, p[4]);
        dot(im, 14, 12, p[4]);
        dot(im, 8, 5, p[3]);
        dot(im, 11, 7, p[3]);
        // Material-specific facets follow the arm direction instead of a repeating grid.
        switch (material) {
            case "frost_iron" -> {
                dot(im, 4, 2, p[5]);
                dot(im, 7, 4, p[5]);
                dot(im, 12, 8, p[5]);
                dot(im, 14, 10, p[5]);
            }
            case "ember_steel" -> {
                dot(im, 3, 2, p[5]);
                dot(im, 6, 3, p[4]);
                dot(im, 12, 9, p[5]);
                dot(im, 14, 11, p[4]);
            }
            case "steel" -> {
                dot(im, 4, 2, p[5]);
                dot(im, 7, 4, p[4]);
                dot(im, 12, 8, p[5]);
                dot(im, 14, 10, p[4]);
            }
            default -> {
                // The ends of the bow and the receiver carry a matching inlaid band.
                dot(im, 3, 2, p[KitArt.GLINT]);
                dot(im, 4, 2, p[KitArt.INLAY]);
                dot(im, 6, 3, p[5]);
                dot(im, 7, 4, p[KitArt.GLINT]);
                dot(im, 12, 8, p[KitArt.GLINT]);
                dot(im, 12, 9, p[5]);
                dot(im, 14, 10, p[KitArt.INLAY]);
                dot(im, 14, 11, p[KitArt.GLINT]);
            }
        }
        if (fitted) {
            dot(im, 8, 5, p[5]);
            dot(im, 11, 8, p[5]);
        } else {
            dot(im, 8, 5, p[1]);
            dot(im, 11, 8, p[1]);
        }
    }

    private static void arrow(BufferedImage im, int[] p) {
        line(im, 5, 11, 11, 4, WOOD_DARK);
        line(im, 6, 11, 12, 4, WOOD_LIGHT);
        dot(im, 13, 1, p[5]);
        dot(im, 12, 1, p[4]);
        dot(im, 12, 2, p[4]);
        dot(im, 13, 2, p[2]);
        dot(im, 12, 3, p[3]);
        dot(im, 11, 3, p[1]);
        dot(im, 4, 10, STRING_LIGHT);
        dot(im, 5, 10, STRING_LIGHT);
        dot(im, 6, 12, STRING_LIGHT);
    }

    private static void firework(BufferedImage im, int[] p) {
        line(im, 6, 10, 10, 6, RED_DARK);
        line(im, 7, 10, 11, 6, RED);
        line(im, 7, 9, 11, 5, RED);
        dot(im, 8, 8, GOLD);
        dot(im, 10, 6, GOLD);
        dot(im, 11, 4, STRING_LIGHT);
        dot(im, 12, 3, STRING_LIGHT);
        fill(im, 11, 2, 13, 4, RED);
        fill(im, 12, 1, 14, 2, RED_DARK);
        dot(im, 14, 1, RED);
        dot(im, 12, 2, STRING_LIGHT);
        dot(im, 13, 3, STRING_LIGHT);
        dot(im, 14, 4, RED_DARK);
        dot(im, 11, 4, GOLD);
        dot(im, 12, 5, RED_DARK);
        dot(im, 6, 9, RED);
        dot(im, 8, 11, RED);
    }

    private static void fill(BufferedImage image, int x0, int y0, int x1, int y1, int color) {
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) dot(image, x, y, color);
    }

    private static void dot(BufferedImage image, int x, int y, int color) {
        // The vanilla hand transform expects the muzzle in the upper left.
        image.setRGB(15 - x, y, color);
    }

    private static void line(BufferedImage image, int x0, int y0, int x1, int y1, int color) {
        int dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
        int dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1;
        int error = dx + dy;
        while (true) {
            dot(image, x0, y0, color);
            if (x0 == x1 && y0 == y1) return;
            int twice = 2 * error;
            if (twice >= dy) { error += dy; x0 += sx; }
            if (twice <= dx) { error += dx; y0 += sy; }
        }
    }
}
