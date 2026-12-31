import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** Independent pixel masters for crop leaves, expedition ores and the worn oath wings.
 *  The inventory icon belongs to GenerateGearArt. Call with the same root as GenerateAetherArt. */
public final class GenerateFieldArt {
    private GenerateFieldArt() {}

    private static void paint(Path root, String id, String swatches, String pixels) throws IOException {
        int[] colors = Arrays.stream(swatches.split(" "))
                .mapToInt(rgb -> 0xff000000 | Integer.parseInt(rgb, 16)).toArray();
        boolean wing = id.equals("entity/oath_wings");
        var image = new BufferedImage(wing ? 64 : 16, wing ? 32 : 16, BufferedImage.TYPE_INT_ARGB);
        // Crop sprites grow up from row 15. The two elytra faces and their sides occupy U=22..45.
        String[] rows = pixels.strip().split("\\R");
        int width = wing ? 24 : 16;
        int left = wing ? 22 : 0;
        int top = wing ? 0 : 16 - rows.length;
        if (top < 0 || wing && rows.length != 22 || id.endsWith("_ore") && top != 0)
            throw new IllegalArgumentException("Invalid sprite height for " + id);
        for (int y = 0; y < rows.length; ++y) {
            if (rows[y].length() != width) throw new IllegalArgumentException(id + " row " + y);
            for (int x = 0; x < width; ++x) {
                char token = rows[y].charAt(x);
                if (token == '.') continue;
                int index = Character.digit(token, 16);
                if (index < 0 || index >= colors.length) throw new IllegalArgumentException(id + " color " + token);
                image.setRGB(x + left, y + top, colors[index]);
            }
        }
        Path output = root.resolve("textures/" + id + ".png");
        Files.createDirectories(output.getParent());
        if (!ImageIO.write(image, "png", output.toFile())) throw new IOException("PNG encoder unavailable");
        System.out.printf("%s 0x%08x%n", id, Arrays.hashCode(image.getRGB(0, 0, image.getWidth(),
                image.getHeight(), null, 0, image.getWidth())));
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Usage: GenerateFieldArt <assets root>");
        Path root = Path.of(args[0]);

        // Keep the small seedling sprites as drawn. Stages 1–3 have broad leaves, stalks and seed heads.
        paint(root, "block/cabbage_stage1", "BFDA71 81AC49 39815B 25472C", """
                .0........0...0.
                11201.....210112
                ..22100..20.321.
                ...21122011122..
                ...321.211.122..
                ...21...21..21..
                ...32...32..32..
                """);
        paint(root, "block/cabbage_stage2", "BFDA71 25472C 39815B 81AC49", """
                .....00...0.....
                ...12332.33212..
                .0.123.23.03320.
                33022..033223332
                .30032200033300.
                .33322333333221.
                .32211222122211.
                ..131..131.131..
                ...12...12..12..
                """);
        paint(root, "block/cabbage_stage3", "BFDA71 81AC49 39815B 25472C C6DE90 87B36A 4A8652 31533F", """
                .0........0...0.
                11232.....213221
                ..22100..20.321.
                ...21112211122..
                .04551.45504550.
                1445564455445561
                5555055555555066
                5515655155515667
                5566655665566677
                .66177661766177.
                ..777..777.777..
                """);
        paint(root, "block/leek_stage1", "BFDA71 81AC49 306853 25472C", """
                .....00.010.....
                ...01111322101..
                .0.321.22101120.
                11221...22111222
                ..221...321.321.
                ...21...21..21..
                ...32...32..32..
                """);
        paint(root, "block/leek_stage2", "63AB6E 25472C 306853 BFDA71 81AC49", """
                ........0.......
                ...0....112.0...
                .3.112..112.112.
                442112..11241124
                ..24123.113.112.
                ...214422244412.
                .3.433.24332433.
                44223...43244322
                ..243...433.433.
                ..432..432.432..
                ..432..432.432..
                """);
        paint(root, "block/leek_stage3", "63AB6E 25472C 36765C BFDA71 81AC49 306853 DEEAA0", """
                ........0.......
                ...0....120.0...
                ...120..120.120.
                ...1203.123.120.
                ...124451445120.
                .3.120.54204420.
                445520..52045204
                ..54203.203.120.
                ...20445244520..
                .3.604.56035603.
                44560...60546054
                ..560...604.604.
                ..600..600.600..
                ..605..605.605..
                """);
        paint(root, "block/maize_stage1", "BFDA71 81AC49 25472C 688934", """
                ...0100...0.01..
                ...23113.11323..
                .0.231.30011130.
                11331...33111333
                ..331...231.231.
                ...31...31..31..
                ...23...23..23..
                """);
        paint(root, "block/maize_stage2", "BFDA71 688934 81AC49 25472C", """
                ...0........0...
                ...120......120.
                .0.120..0.0.120.
                221120..12002211
                ..11200.1202222.
                ..120022111120..
                .0.312.12202210.
                22112..120122111
                ..112...312.312.
                ...12...12..12..
                ...31...31..31..
                """);
        paint(root, "block/maize_stage3", "FFE970 D1871F FAC236 BFDA71 81AC49 688934 25472C", """
                ...0........0...
                ...120......120.
                ...110..0...110.
                ...1203.123.120.
                ..121445145121..
                .31204.51201203.
                44554..121544555
                ..554331203.654.
                ...54445544455..
                .3.654.55434453.
                44554...55444555
                ..554...654.654.
                ...54...54..54..
                ...65...65..65..
                """);
        paint(root, "block/oat_stage1", "BFDA71 81AC49 839841 25472C", """
                .....00...0.....
                .....1110022....
                .0.011.22102100.
                11221...22111222
                ..221...321.321.
                ...21...21..21..
                ...32...32..32..
                """);
        paint(root, "block/oat_stage2", "BFDA71 839841 81AC49 25472C", """
                ........0.......
                .0.0....120.0.0.
                221120..12002211
                ..11200.120.120.
                ...122112221110.
                .01222.12001220.
                21120...11112011
                ..112...312.312.
                ...12...12..12..
                ...31...31..31..
                """);
        paint(root, "block/oat_stage3", "F5DE94 B28A41 DAB660 BFDA71 81AC49 839841 25472C", """
                ........0.......
                ...0....120.0...
                ...1203.113.120.
                ...114451445110.
                .3.120.12135120.
                45121..120512154
                ..12033.6531204.
                ...54445544455..
                .3.654.55434453.
                44554...55444555
                ..554...654.654.
                ...54...54..54..
                ...65...65..65..
                """);
        paint(root, "block/onion_stage1", "BFDA71 81AC49 417F47 25472C", """
                .0......010...0.
                11201...32210112
                ..22100.320.321.
                ...21112211122..
                ...321.211.122..
                ...21...21..21..
                ...32...32..32..
                """);
        paint(root, "block/onion_stage2", "25472C 417F47 BFDA71 81AC49", """
                ........01......
                ...01232012.01..
                .32013332332011.
                .32213.32233212.
                33311...12231111
                ..11222.322.123.
                ...33311313332..
                ...213.122.122..
                ..330..330.330..
                ...01...01..01..
                """);
        paint(root, "block/onion_stage3", "25472C 417F47 81AC49 BFDA71 F7D7B3 E3967E AE6660 7D4143", """
                ........01......
                ...01.23011.01..
                .23011.23123011.
                22231..231123111
                ..23333.1332221.
                ...11322221113..
                .3.233.11232233.
                22112...11222111
                ..11233.013.012.
                ..455214521455..
                .44556445544556.
                .55567555655567.
                .66677666766677.
                """);
        paint(root, "block/pea_stage1", "BFDA71 81AC49 3E7A39 25472C", """
                .....00.010.....
                ...01111322101..
                .0.321.22101120.
                11221...22111222
                ..221...321.321.
                ...21...21..21..
                ...32...32..32..
                """);
        paint(root, "block/pea_stage2", "25472C 3E7A39 BFDA71 81AC49 F6DDAC", """
                ........01......
                .2.01...012.012.
                33101..421130113
                ..42122.0124213.
                ...13331133311..
                .2.013.11323312.
                33113...14233111
                ..1342..013.042.
                ...13...13..13..
                ...01...01..01..
                """);
        paint(root, "block/pea_stage3", "25472C 3E7A39 BFDA71 6F9E38 A2C54C 81AC49 D2E878", """
                ........01......
                ...01...01..01..
                ...01223412.01..
                ..341156451341..
                .26415345126412.
                53455.3455341551
                .345122.0334015.
                ...135551151134.
                .2.064.13421564.
                55134...34153415
                ..134...015.345.
                ...15...15..15..
                ...01...01..01..
                """);
        paint(root, "block/radish_stage1", "BFDA71 81AC49 55812B 25472C", """
                .0.01.....0.010.
                11232.....213221
                ..22100.010.321.
                ...21112211122..
                ...321.211.122..
                ...21...21..21..
                ...32...32..32..
                """);
        paint(root, "block/radish_stage2", "25472C 55812B 81AC49 BFDA71", """
                ...01.......01..
                .230113...23011.
                ..231221022231..
                .23312232112331.
                22111..331123311
                ..123332233.233.
                ...12221122211..
                ...312.123.133..
                ..220..220.220..
                ...01...01..01..
                """);
        paint(root, "block/radish_stage3", "25472C 55812B 81AC49 BFDA71 FFEFCD FF9B91 E85861 A43D55", """
                ...01.......01..
                .23011....23011.
                .2331...0122331.
                22221.3301122111
                ..113332233.132.
                ...22211222223..
                .3.012.11332213.
                22112...22122111
                ..11233.013.012.
                ..455214521455..
                .44556445544556.
                .55567555655567.
                .66677666766677.
                """);
        paint(root, "block/tomato_stage1", "BFDA71 81AC49 347435 25472C", """
                .0........0...0.
                112.....0112..21
                ..21000.320.011.
                ...21112211122..
                ...321.211.122..
                ...21...21..21..
                ...32...32..32..
                """);
        paint(root, "block/tomato_stage2", "BFDA71 25472C 347435 81AC49 F6DDAC", """
                .....00.120.....
                ...12332133212..
                .0.123.40203320.
                33403...22340332
                ..22300.120.123.
                ...23332233322..
                ...123.2340322..
                ...240..23..240.
                ...12...12..12..
                """);
        paint(root, "block/tomato_stage3", "25472C 347435 BFDA71 FFA350 81AC49 EB6335 852D2D", """
                ........01......
                .2.01..3012.012.
                41301.5561130114
                .55612260155614.
                ..614441144614..
                .2.014.14324112.
                44113...55641314
                ..15562.062.556.
                ...16441444116..
                ...014.144.411..
                ...14...14..14..
                ...01...01..01..
                """);

        // Preserve each crystal pocket against larger, contiguous planes of stone.
        // Use the same source as the other stone, Nether and End ore faces.
        try {
            int status = new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
                    "tools/GenerateWorkshopArt.java","--assets",root.toString(),"--field").inheritIO().start().waitFor();
            if(status!=0) throw new IOException("Expedition artwork exit "+status);
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException(ex);
        }

        // Purple folds run down both faces, with the cyan inlay and edge lighting on the original UVs.
        paint(root, "entity/oath_wings", "765AA5 8D6ABB B287D4 CEA3FC 208897 264A68 5C4085 392950 81E5CE 43C5C4 4A316F 2A2041 201432", """
                ..01123451670112345167..
                ..61238994566123899456..
                010112345167017615432110
                616123899456616549983216
                A0A015840640A0046048510A
                A0A01986A740A0047A68910A
                7676094AB11676611BA49067
                7777655AA44A77A44AA55677
                7777A2952177777712592A77
                7777A1981677777761891A77
                BBBB6540667BBBB7660456BB
                BBBB094AA77BBBB77AA490BB
                BBBB656AA77BBBB77AA656BB
                BBBB05AA7BBBBBBBB7AA50BB
                BABA240A7BBBBABBB7A042AB
                AAAA34AA7BBBAABBB7AA43AA
                666630AA777B66B777AA0366
                616156AA7777617777AA6516
                11114A77777711777777A411
                151596AA7AA6156AA7AA6951
                383891666660380666661983
                545420666001541006660245
                """);
    }
}
