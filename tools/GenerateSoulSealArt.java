import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Original soul seal sprites. From the project root: java tools/GenerateSoulSealArt.java */
public final class GenerateSoulSealArt {
    private static final Path ROOT=Path.of("src/main/resources/assets/the_ancient_souls/textures/block/expedition");

    private static void seal(String name,String colors,String mask) throws Exception {
        String[] palette=("171628 "+colors).split(" ");
        String[] rows=mask.strip().split("\\R");
        if (rows.length!=16 || palette.length!=16) throw new IllegalArgumentException(name);
        var image=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        for (int y=0;y<16;y++) {
            if (rows[y].length()!=16) throw new IllegalArgumentException(name+" row "+y);
            for (int x=0;x<16;x++) {
                char key=rows[y].charAt(x);
                if (key=='.') continue;
                int rgb=Integer.parseInt(palette[Character.digit(key,16)],16);
                image.setRGB(x,y,0xff000000|rgb);
            }
        }
        var target=ROOT.resolve(name+"_soul_seal.png");
        if (!ImageIO.write(image,"png",target.toFile())) throw new IllegalStateException("No PNG writer");
        var check=ImageIO.read(target.toFile());
        for (int y=0;y<16;y++) for (int x=0;x<16;x++)
            if (check.getRGB(x,y)!=image.getRGB(x,y)) throw new IllegalStateException("Pixel mismatch "+name);
    }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(ROOT);
        // Mountain ridge and central green crystal in an octagonal brass bezel.
        seal("earth","64432d b47b38 e7b855 fff2bd 103635 145341 207857 32a763 6ad27a b8f595 f6ffd4 30827b 62d9b1 aff3bf fffff0","""
                ......0000......
                ...0004433000...
                ..043222221320..
                .04306676550320.
                .03065565555030.
                .020556ba565020.
                042055bfba550320
                03205bf9aba50120
                0320bf97a9ba0120
                0210f87c77ab0210
                .02076cdd566020.
                .030655dc655030.
                ..023057750320..
                ...0232222210...
                ......0330......
                .......00.......
                """);
        // Crowned flame with a white-hot core.
        seal("infernal","5e2633 a64230 eb8540 ffdda5 35152b 651c37 a12236 e64824 ff8124 ffba35 ffdf70 87527a c66a75 ffbd90 fffbd4","""
                ...00..00..00...
                ..04300a900340..
                ..03239b863230..
                .032069a6650120.
                .041569a8555030.
                .030566a9756010.
                0430576aa6875030
                0325887aaa797520
                0325999bfa999520
                02158a9bff9a8510
                .020689bff97510.
                .032058bb870230.
                ..032005500320..
                ...0232332320...
                .....002200.....
                .......00.......
                """);
        // A cyan four-pointed star in a violet lozenge.
        seal("void","43305f 8251a4 ca83f0 f3d8ff 211742 39215d 62329c 8b41cb ac5bf5 e6a9fe 87eddf 12537b 27b8d6 51dde8 f7ffed","""
                .......00.......
                ......0430......
                .....032230.....
                ....032aa130....
                ...04257b6520...
                ..03256bf95510..
                .032566bf967520.
                042abbbffdeea230
                0329eeeffbbb9230
                .012569fb665210.
                ..01259fb65210..
                ...01256b5720...
                ....012aa210....
                .....012210.....
                ......0230......
                .......00.......
                """);
    }
}
