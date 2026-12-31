import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/** A rose-coloured pulse in blown glass or a gold and verdigris reliquary. */
final class LifeArt {
    private static final int[] COLORS = {
        0xff21172d, 0xff5d1638, 0xff982342, 0xffcb284a, 0xffef5261, 0xffff9290, 0xffffc3ae,
        0xff438e89, 0xff295866, 0xff203345, 0xff56332b, 0xff8b4d23, 0xffbc752d, 0xffedae47,
        0xffffdf87, 0xffffffdc
    };

    static void generate(Path root) throws IOException {
        sprite(root, "life_essence",
                ".......00.......",
                "......0DD0......",
                ".....0DFFD0.....",
                ".....0ECCB0.....",
                "......0AB0......",
                ".....07FE80.....",
                ".....07EE80.....",
                "....07F99880....",
                "...07F5554280...",
                "..07F533443280..",
                "..075434F53280..",
                "..074235543180..",
                "..083123331190..",
                "...0821111290...",
                "....08999990....",
                ".....000000.....");
        sprite(root, "ancient_heart_fragment",
                "................",
                "..........00....",
                ".........0D0....",
                ".......00FE0....",
                "......0DFEA0....",
                ".....0DDEBA0....",
                "....0D567CB0....",
                "...0F5423C0.....",
                "..0FE4321B0.....",
                "..0ED432C0......",
                "...0BE51B0......",
                "....0CEB0.......",
                "....0DB0........",
                "....0B0.........",
                "....00..........",
                "................");
        sprite(root, "ancient_life_core",
                "......0000......",
                "...000DFED000...",
                "..0BEDB77ADEB0..",
                ".0DEF977778DED0.",
                ".0EB75511547AC0.",
                ".0A754F544237B0.",
                "0D9745F6554239D0",
                "0F87445FF64237E0",
                "0E973345544237C0",
                "0D872324432127B0",
                ".0C8712232117A0.",
                ".0EB77111117BC0.",
                ".0DEBA7777ACEB0.",
                "..0CDEB99ACC90..",
                "...000CCCC000...",
                "......0000......");
    }

    private static void sprite(Path root, String id, String... pixels) throws IOException {
        if (pixels.length != 16) throw new IllegalStateException(id);
        var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            if (pixels[y].length() != 16) throw new IllegalStateException(id + " row " + y);
            for (int x = 0; x < 16; x++) {
                char tone = pixels[y].charAt(x);
                if (tone != '.') image.setRGB(x, y, COLORS[Character.digit(tone, 16)]);
            }
        }
        KitArt.png(root, "textures/item/kit/" + id + ".png", image);
        KitArt.json(root, "models/item/" + id + ".json", KitArt.partModel(id, image));
    }
}
