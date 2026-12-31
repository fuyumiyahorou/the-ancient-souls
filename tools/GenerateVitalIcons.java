import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Original pixel drawings on the same 9 x 9 grid used by vanilla HUD icons.
 * Regenerate from the project root with JDK 21: java tools/GenerateVitalIcons.java
 */
public final class GenerateVitalIcons {
    private static final Path ROOT = Path.of("src/main/resources/assets/the_ancient_souls/textures/gui/sprites/hud");
    private static final int[] EMPTY = {0x0c0d10,0x282528,0x3a3539,0x464146,0x514a50};

    public static void main(String[] args) throws Exception {
        Files.createDirectories(ROOT);
        draw("water", new int[]{0x071020,0x134da4,0x218bfa,0x52c7ff,0xc6f5ff},
                "....0....",
                "...030...",
                "..03320..",
                "..04320..",
                ".0432220.",
                ".0422210.",
                ".0322110.",
                "..01110..",
                "...000...");
        draw("stamina", new int[]{0x071507,0x327f19,0x6dd323,0xa5f748,0xe2ffab},
                "...00000.",
                "..043310.",
                "..03310..",
                ".0433000.",
                ".0222220.",
                ".000210..",
                "...0310..",
                "..0210...",
                "..000....");
    }

    private static void draw(String name, int[] palette, String... art) throws Exception {
        for (int stage = 0; stage <= 2; stage++) {
            var image = new BufferedImage(9,9,BufferedImage.TYPE_INT_ARGB);
            for (int y=0; y<9; y++) for (int x=0; x<9; x++) {
                char cell = art[y].charAt(x);
                if (cell == '.') continue;
                boolean lit = stage == 2 || stage == 1 && y >= 4;
                image.setRGB(x,y,0xff000000 | (lit ? palette : EMPTY)[cell - '0']);
            }
            String suffix = stage == 2 ? "_full" : stage == 1 ? "_half" : "_empty";
            ImageIO.write(image,"png",ROOT.resolve(name + suffix + ".png").toFile());
        }
    }
}
