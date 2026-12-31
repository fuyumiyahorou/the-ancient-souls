import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/** Pale fruiting caps and bifurcated violet blades rooted in End stone. */
final class IslandArt {
    static void generate(Path root) throws IOException {
        sprite(root,"glowcap",
                "................",
                "................",
                "................",
                "................",
                ".......333......",
                "......46554.....",
                ".....4655464....",
                "....354444343...",
                "...33322332223..",
                "....122112111...",
                "......9AB9......",
                "..3443.9A8......",
                ".3554439A8......",
                ".2221129A89.....",
                "...8A..8A989....",
                "..07890788980...");
        sprite(root,"stargrass",
                "................",
                "................",
                "..........F.....",
                ".........DFD....",
                "....C.....E.....",
                "....D...D.C..D..",
                ".D..D..CD.C..C..",
                ".C..C..C..1.C...",
                "..C.1..C.11.C...",
                "..1.1..1.1..1..C",
                "...1.1.1.1.1..1.",
                ".C.1.1.232.1.1..",
                "..1.1323222.2...",
                "...123343222..1.",
                ".1123423322211..",
                "...2121312121...");
        sprite(root,"glowcap_lantern",
                "0088888888888800",
                "08ABBB9999BBBA80",
                "8A922222222229A8",
                "8B233334433332B8",
                "8B234455554432B8",
                "8B234565646432B8",
                "8923455565543298",
                "8924456656544298",
                "8924456556544298",
                "8923455655543298",
                "8B234654655432B8",
                "8B234455554432B8",
                "8B233334433332B8",
                "8A922222222229A8",
                "08ABBB9999BBBA80",
                "0088888888888800");
    }

    private static void sprite(Path root,String id,String... rows) throws IOException {
        int[] colors={0x291c36,0x453361,0x275b66,0x3f9490,0x69d6ba,0xb6f4bd,0xfffbd7,0x423754,
                0x614463,0xa07695,0xd5aaba,0xf9dddb,0x7751b2,0xc083e0,0xedb5f4,0xfff4a8};
        var image=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        for (int y=0;y<16;y++) {
            if (rows[y].length()!=16) throw new IllegalStateException(id+" row "+y);
            for (int x=0;x<16;x++) {
                int index=Character.digit(rows[y].charAt(x),16);
                if (index>=0) image.setRGB(x,y,0xff000000|colors[index]);
            }
        }
        KitArt.png(root,"textures/block/"+id+".png",image);
    }
}
