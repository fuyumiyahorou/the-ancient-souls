import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Aether ore, block model and block item. The crystal and amulet are drawn by GenerateGearArt. */
public final class GenerateAetherArt {
    private GenerateAetherArt() {}

    private static void writeJson(Path root, String relative, String content) throws IOException {
        Path path = root.resolve(relative);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }

    public static void generate(Path assetsRoot) throws IOException {
        try {
            int status = new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
                    "tools/GenerateWorkshopArt.java","--assets",assetsRoot.toString(),"--aether").inheritIO().start().waitFor();
            if(status!=0) throw new IOException("Aether artwork exit "+status);
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException(ex);
        }
        writeJson(assetsRoot, "blockstates/aether_ore.json",
            """
            {"variants":{"":[
              {"model":"the_ancient_souls:block/aether_ore"},
              {"model":"the_ancient_souls:block/aether_ore","x":90,"y":90},
              {"model":"the_ancient_souls:block/aether_ore","x":180,"y":270},
              {"model":"the_ancient_souls:block/aether_ore","x":270,"y":180}
            ]}}
            """);
        writeJson(assetsRoot, "models/block/aether_ore.json",
            "{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\"the_ancient_souls:block/aether_ore\"}}\n");
        writeJson(assetsRoot, "models/item/aether_ore.json",
            "{\"parent\":\"the_ancient_souls:block/aether_ore\"}\n");
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Usage: GenerateAetherArt <assets root>");
        generate(Path.of(args[0]));
    }
}
