import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Original flint splinter and curved iron striker with independent grip and lash tints. */
public class GenerateStrikerArt {
    private static void coreModel(BufferedImage image) throws Exception {
        int left = 16, top = 16, right = -1, bottom = -1;
        for (int y=0; y<16; y++) for (int x=0; x<16; x++) {
            if ((image.getRGB(x,y) >>> 24) == 0) continue;
            left = Math.min(left,x);
            right = Math.max(right,x);
            top = Math.min(top,y);
            bottom = Math.max(bottom,y);
        }
        if (right < 0) throw new IllegalStateException("Empty striker core");
        // Model Y increases upwards. Only the loose core moves, never the assembled layers.
        var models = Files.createDirectories(Path.of("src/main/resources/assets/the_ancient_souls/models/item"));
        Files.writeString(models.resolve("core_flint_and_steel.json"), """
            {
              "parent": "minecraft:item/generated",
              "display": {"gui": {"translation": [%s, %s, 0]}},
              "textures": {
                "layer0": "the_ancient_souls:item/tools/striker"
              }
            }
            """.formatted((15-left-right)/2.0, (top+bottom-15)/2.0));
    }

    public static void main(String[] args) throws Exception {
        var directory = Files.createDirectories(Path.of("src/main/resources/assets/the_ancient_souls/textures/item/tools"));
        var sprite = new String[]{
            "................",
            "..........0000..",
            ".........054430.",
            "........0430020.",
            ".......0530..00.",
            "......0430......",
            ".....0530...0...",
            "....0430..0610..",
            "....03200676110.",
            "....a027761120..",
            "...adfe021100...",
            "..adbcfe000.....",
            ".adbbaae........",
            ".acba...........",
            "..aa............",
            "................"
        };
        int[] colors = {0x171824,0x373948,0x62677a,0x929eac,0xcad6d8,0xf8fcff,0x505872,0x76829a,
                        0x332e2a,0x766351,0xbdaa95,0xfff8ed,0x574e4e,0xe8e3de};
        var names = new String[]{"striker", "striker_grip", "striker_tie"};
        for (int layer=0; layer<3; layer++) {
            var image = new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
            for (int y=0; y<16; y++) {
                if (sprite[y].length()!=16) throw new IllegalArgumentException("Row " + y);
                for (int x=0; x<16; x++) {
                    char c = sprite[y].charAt(x);
                    if (c=='.' || layer != (c<'a' ? 0 : c<'e' ? 1 : 2)) continue;
                    int id = c<'a' ? c-'0' : 8+c-'a';
                    image.setRGB(x,y,0xff000000 | colors[id]);
                }
            }
            ImageIO.write(image, "png", directory.resolve(names[layer]+".png").toFile());
            if (layer == 0) coreModel(image);
        }
    }
}
