import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;

/** java tools/GenerateFieldIcons.java [--check] [--wild-only] from the project root. */
public final class GenerateFieldIcons {
    private static final Path ROOT = Path.of("src/main/resources/assets/the_ancient_souls");
    private static final String NS = "the_ancient_souls:item/";
    private static final Set<String> ids = new LinkedHashSet<>();
    private static boolean check;

    private static void sprite(String id, String colors, List<String> rows) throws IOException {
        if (!id.matches("[a-z0-9_]+") || !ids.add(id)) throw new IOException("Invalid or duplicate " + id);
        int[] palette = Arrays.stream(colors.split(" ")).mapToInt(c ->
                0xff000000 | Integer.parseInt(c, 16)).toArray();
        var icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        int count = 0;
        for (int y = 0; y < 16; y++) {
            String row = rows.get(y);
            if (!row.matches("[.0-9a-z]{16}")) throw new IOException(id + ": " + row);
            for (int x = 0; x < 16; x++) {
                char c = row.charAt(x);
                if (c == '.') continue;
                icon.setRGB(x, y, palette[Character.digit(c, 36)]);
                count++;
            }
        }
        if (count == 0 || count == 256) throw new IOException("Empty or square sprite " + id);
        Path path = ROOT.resolve("textures/item/" + id + ".png");
        if (!check) ImageIO.write(icon, "png", path.toFile());
        var saved = ImageIO.read(path.toFile());
        if (saved.getWidth() != 16 || saved.getHeight() != 16 ||
                !Arrays.equals(saved.getRGB(0,0,16,16,null,0,16), icon.getRGB(0,0,16,16,null,0,16)))
            throw new IOException("Stale " + path);
    }

    private static void model(String id, String parent, String overrides, String... layers) throws IOException {
        var textures = new StringJoiner(",\n");
        for (int i = 0; i < layers.length; i++) {
            String layer = layers[i];
            if (!layer.startsWith("minecraft:")) {
                if (!ids.contains(layer)) throw new IOException("Missing layer " + layer);
                layer = NS + layer;
            }
            textures.add("    \"layer" + i + "\": \"" + layer + "\"");
        }
        String json = "{\n  \"parent\": \"minecraft:item/" + parent + "\",\n  \"textures\": {\n"
                + textures + "\n  }" + overrides + "\n}\n";
        Path path = ROOT.resolve("models/item/" + id + ".json");
        if (!check) {
            Files.createDirectories(path.getParent());
            Files.writeString(path, json);
        }
        if (!Files.readString(path).replace("\r", "").equals(json)) throw new IOException("Stale " + path);
    }

    private static void compass() throws IOException {
        // Preserve the original angle predicate, seam and default facing. The rim never covers the needle.
        var choices = new StringJoiner(",\n", ",\n  \"overrides\": [\n", "\n  ]");
        for (int n = 0; n < 32; n++) {
            String frame = String.format(Locale.ROOT, "%02d", (n + 17) % 32);
            String id = "immortal_compass/" + frame;
            model(id, "generated", "", "minecraft:item/compass_" + frame, "immortal_compass");
            choices.add("    { \"predicate\": { \"angle\": " + ((n + 0.5) / 32)
                    + " }, \"model\": \"" + NS + id + "\" }");
        }
        model("immortal_compass", "generated", choices.toString(), "minecraft:item/compass_16", "immortal_compass");
    }

    public static void main(String[] args) throws IOException {
        check = Arrays.asList(args).contains("--check");
        boolean wildOnly = Arrays.asList(args).contains("--wild-only");
        if (args.length > (check ? 1 : 0) + (wildOnly ? 1 : 0))
            throw new IOException("Expected [--check] [--wild-only]");
        for (String group : List.of("field", "pendants", "food", "insignia", "wild")) {
            if (wildOnly && !group.equals("wild")) continue;
            var previous = Set.copyOf(ids);
            var rows = Files.readAllLines(Path.of("art/items/" + group + ".pixels"));
            for (int i = 0; i < rows.size();) {
                String header = rows.get(i++);
                if (header.isBlank() || header.startsWith("#")) continue;
                String[] parts = header.split(" ", 2);
                sprite(parts[0], parts[1], rows.subList(i, i + 16));
                i += 16;
            }
            if (group.equals("wild")) {
                for (String id : ids) if (!previous.contains(id)) model(id, "generated", "", id);
                if (ids.size() - previous.size() != 47) throw new IOException("Expected 47 wild foods");
            }
        }
        if (wildOnly) {
            System.out.println("Verified 47 wild food icons and models.");
            return;
        }
        // Layer indices match JavelinRenderer's stone, wood and fibre multipliers.
        model("field_javelin", "handheld", "", "field_javelin", "javelin_shaft", "javelin_binding");
        model("warden_resonance", "generated", "", "warden_resonance");
        compass();
        System.out.println("Verified " + ids.size() + " field icons and 82 models.");
    }
}
