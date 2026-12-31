import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Original 16 px sprites. Invoke from the project root with java tools/GeneratePrimitiveArt.java. */
public class GeneratePrimitiveArt {
    static final String STONE = "282734 434352 626274 878897 abaeb3 d8dad5";
    static final String WOOD = "38211e 633823 915630 b57641 e4ac5d ffda8e";
    static final String CLAY = "4a3027 80523a a56f4a cb9267 eabb89 ffe0b1";

    static void draw(String id, String colors, String pixels) throws Exception {
        var dir = Files.createDirectories(Path.of("src/main/resources/assets/the_ancient_souls/textures/item/primitive"));
        var palette = colors.split(" ");
        var rows = pixels.strip().split("\\R");
        var icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        int width = rows[0].length();
        for (int y = 0; y < rows.length; y++) {
            if (rows[y].length() != width) throw new IllegalArgumentException(id + " row " + y);
            for (int x = 0; x < width; x++) {
                char c = rows[y].charAt(x);
                if (c != '.') icon.setRGB(x + (16-width)/2, y + (16-rows.length)/2,
                        0xff000000 | Integer.parseInt(palette[c-'0'],16));
            }
        }
        ImageIO.write(icon, "png", dir.resolve(id+".png").toFile());
    }

    public static void main(String[] args) throws Exception {
        draw("bark_strip", WOOD, """
            .........00...
            .......00430..
            .......045310.
            ......0432310.
            .....045213210
            .....042132210
            ....043123310.
            ...045213210..
            ...04213210...
            ..04313410....
            .04521210.....
            04531210......
            0432110.......
            .00000........
            """);
        draw("bark_cord", WOOD, """
            ....000000....
            ..0045244300..
            .045331253420.
            .032000003510.
            0450......0220
            0320..000.0420
            0530.043200310
            0230.051045210
            .042003252210.
            .05234321000..
            ..0332100430..
            .042000.05210.
            05310....0010.
            0000.......0..
            """);
        draw("rough_axe_edge", STONE, """
            .....0000...
            ...0054430..
            ..054433220.
            .05533224310
            .04332433110
            05423223110.
            0433442100..
            .03443210...
            .0432110....
            ..03210.....
            ...010......
            ....0.......
            """);
        draw("rough_pick_edge", STONE, """
            .00000000.....
            05445544300...
            .03433323220..
            ..00123243120.
            ....003431120.
            ......02143120
            .......0212310
            ........021320
            ........030210
            .........00210
            ...........010
            ............0.
            """);
        draw("dry_flask", CLAY, """
            ...000000...
            ...0544430..
            ...0322210..
            ....04310...
            ...0544120..
            ..055441330.
            .0544413330.
            054444113320
            054431441320
            044344334120
            043343333210
            .0333222210.
            ..02211110..
            ...000000...
            """);
    }
}
