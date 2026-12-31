import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/** Standalone Java 21 generator. The argument is the resource root above assets/. */
public final class KitArt {
    private KitArt() {}

    private static final List<String> ALLOYS = List.of("violet_steel", "dark_steel", "white_gold",
            "red_gold", "violet_gold", "dark_gold");
    // Frost iron and ember steel armor icons already belong to GenerateGearArt.
    static final List<String> PLATES = Stream.concat(Stream.of("copper", "bronze", "steel", "rock_shell", "royal", "regal"), ALLOYS.stream()).toList();
    static final List<String> RANGED = Stream.concat(Stream.of("steel", "frost_iron", "ember_steel"), ALLOYS.stream()).toList();

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Usage: KitArt <outputRoot>");
        Path root = Path.of(args[0]).resolve("assets/the_ancient_souls");
        WornArmor.generate(root);
        ArmorIcons.generate(root);
        BowArt.generate(root);
        CrossbowArt.generate(root);
        drakeScale(root);
        LifeArt.generate(root);
        MarshalArt.generate(root);
        DepositArt.generate(root);
        IslandArt.generate(root);
        var crystal = GenerateGearArt.potentialCrystal();
        png(root,"textures/item/kit/potential_crystal.png",crystal);
        json(root,"models/item/potential_crystal.json",partModel("potential_crystal",crystal));
        Path sprites = root.resolve("textures/item/kit");
        int pairs = 0;
        try (var cores = Files.newDirectoryStream(sprites, "core_*.png")) {
            for (Path path : cores) {
                var core = ImageIO.read(path.toFile());
                var product = ImageIO.read(sprites.resolve("fitted_" + path.getFileName().toString().substring(5)).toFile());
                boolean extra = false;
                for (int y = 0; y < 16; ++y) for (int x = 0; x < 16; ++x) {
                    boolean part = (core.getRGB(x, y) >>> 24) != 0;
                    boolean whole = (product.getRGB(x, y) >>> 24) != 0;
                    if (part && !whole) throw new IllegalStateException(path + " exceeds assembled silhouette at " + x + "," + y);
                    extra |= whole && !part;
                }
                if (!extra) throw new IllegalStateException(path + " lacks a separate part silhouette");
                ++pairs;
            }
        }
        int expected = 4 * PLATES.size() + 2 * RANGED.size();
        if (pairs != expected) throw new IllegalStateException("Expected " + expected + " pairs, saw " + pairs);
        System.out.println("Kit art checked: " + pairs + " silhouettes, " + WornArmor.sets() + " armor sets");
    }

    // Compare opaque pixels only. Visor openings do not count as a contrasting color.
    static void checkPaint(BufferedImage sheet, int u, int v, int width, int height, String name) {
        int opaque = 0, spread = 0;
        for (int channel = 0; channel < 24; channel += 8) {
            int low = 255, high = 0;
            for (int y = v; y < v + height; ++y) for (int x = u; x < u + width; ++x) {
                int pixel = sheet.getRGB(x, y);
                if (pixel >>> 24 == 0) continue;
                if (pixel >>> 24 != 255) throw new IllegalStateException("Unexpected transparency " + name);
                if (channel == 0) ++opaque;
                int value = pixel >>> channel & 255;
                low = Math.min(low, value);
                high = Math.max(high, value);
            }
            spread = Math.max(spread, high - low);
        }
        if (opaque == 0 || opaque >= 12 && spread < 12)
            throw new IllegalStateException("Insufficient detail in " + name + " at " + u + "," + v);
    }

    private static void drakeScale(Path root) throws IOException {
        String[] rows = {
            "................",
            ".........0000...",
            ".......001540...",
            "......0156430...",
            ".....01564310...",
            "....014552210...",
            "...0144323210...",
            "..01332243410...",
            "..01233432210...",
            "..0125522210....",
            "..012332310.....",
            "..01122310......",
            "..0013310.......",
            "...01210........",
            "...0100.........",
            "...00..........."
        };
        int[] tones = {0xff231425,0xff471d29,0xff692932,0xff9c382f,0xffd15b32,0xfff69b51,0xffffdb89};
        var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y=0; y<16; y++) for (int x=0; x<16; x++) {
            char c = rows[y].charAt(x);
            if (c != '.') image.setRGB(x, y, tones[c-'0']);
        }
        png(root,"textures/item/kit/redcrag_scale.png",image);
        json(root,"models/item/redcrag_scale.json",partModel("redcrag_scale",image));
    }

    // Six metal tones from cut edge to glint, then two inlay colors shared across all views.
    static final int INLAY = 6, GLINT = 7;
    static int[] metal(String material) {
        return switch (material) {
            case "copper" -> new int[]{0xff491f28, 0xff7e362c, 0xffb65236, 0xffe57c4e, 0xffffac70, 0xffffdea4, 0xff307064, 0xff76d5af};
            case "rock_shell" -> new int[]{0xff221f24, 0xff3b3034, 0xff514442, 0xff746158, 0xffa18d77, 0xffd6c8aa, 0xffa14f2f, 0xffffa965};
            case "bronze" -> new int[]{0xff362128, 0xff694028, 0xff99602c, 0xffc88c40, 0xffefb85e, 0xffffe49a, 0xff32615d, 0xff8ed4aa};
            case "steel" -> new int[]{0xff161b2b, 0xff2c3a52, 0xff4c6581, 0xff7896af, 0xffb5d0df, 0xffe7fbff, 0xff925437, 0xfff3bd68};
            case "frost_iron" -> new int[]{0xff14254e, 0xff284687, 0xff3874bc, 0xff5cb6ec, 0xff94e7ff, 0xffecffff, 0xff4673d0, 0xffd3fffa};
            case "ember_steel" -> new int[]{0xff310f20, 0xff691e2c, 0xffaa3026, 0xffe35424, 0xffff9630, 0xffffe18a, 0xff8b2822, 0xffffc54a};
            case "violet_steel" -> new int[]{0xff160f32, 0xff372360, 0xff5735a2, 0xff9878f5, 0xffbda1ff, 0xffece1ff, 0xff754fda, 0xff80eaff};
            case "dark_steel" -> new int[]{0xff090d16, 0xff161c2b, 0xff252f40, 0xff344358, 0xff506379, 0xff869db4, 0xff506379, 0xffbfd2dc};
            case "white_gold" -> new int[]{0xff223244, 0xff465961, 0xff6a989f, 0xff96d2d9, 0xffc4f5ef, 0xffecfff5, 0xff38a1b3, 0xffffffff};
            case "red_gold" -> new int[]{0xff480e26, 0xff7c1e32, 0xffb82e3c, 0xffe94e42, 0xffff8161, 0xffffb577, 0xffc47d25, 0xffffdb47};
            case "violet_gold" -> new int[]{0xff381038, 0xff631e61, 0xff903292, 0xffbe4bc3, 0xffe37dec, 0xfff6adff, 0xffc17432, 0xffffdf63};
            case "dark_gold" -> new int[]{0xff09080f, 0xff171017, 0xff221f28, 0xff343039, 0xff514b53, 0xff807578, 0xffad813b, 0xffffe09a};
            case "royal" -> new int[]{0xff210d1c, 0xff521829, 0xff923327, 0xffcc6824, 0xfff4a734, 0xffffed90, 0xffad1235, 0xfffffbd6};
            case "regal" -> new int[]{0xff160f26, 0xff2d284a, 0xff535383, 0xff707fac, 0xff81bec3, 0xff88ffd1, 0xff75e8b6, 0xffe7fff2};
            default -> throw new IllegalArgumentException("Unknown metal: " + material);
        };
    }

    static String partModel(String id, BufferedImage image) {
        return "{\n  \"parent\": \"minecraft:item/generated\",\n"
                + GenerateGearArt.centerPart(id,image).display()
                + "  \"textures\": {\"layer0\": \"the_ancient_souls:item/kit/" + id + "\"}\n}\n";
    }

    static void png(Path root, String relative, BufferedImage image) throws IOException {
        if (relative.startsWith("textures/item/")) {
            if (image.getWidth() != 16 || image.getHeight() != 16) throw new IllegalStateException(relative);
            checkPaint(image, 0, 0, 16, 16, relative);
        }
        Path path = root.resolve(relative);
        Files.createDirectories(path.getParent());
        if (!ImageIO.write(image, "png", path.toFile())) throw new IOException("PNG encoder unavailable");
    }

    static void json(Path root, String relative, String text) throws IOException {
        Path path = root.resolve(relative);
        Files.createDirectories(path.getParent());
        Files.writeString(path, text);
    }
}
