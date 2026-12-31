import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/** Hand-drawn faces for the 64x32 HumanoidArmorModel. Left limbs mirror the right limb UVs. */
final class WornArmor {
    // A single set of fittings runs from the brow through the breast and knee to the boot.
    // Each design has its own silhouette around the face, plate seams and maker's mark.
    private enum Suit {
        ROCK_SHELL(
            "43233234/34x34x43/211XX112/2......2/3......3/2......2/31....13/1......1",
            "332xx233/432XX234/433xx334/33322333/23x44x32/222xx222/11111111",
            "4334/2xx2/1331/3XX3/2112",
            "4323/1xX2/2343/1101"),
        COPPER(
            "23444332/34X33X32/21122112/2......2/1......1/2......2/1......1/........",
            "3X2112X3/44322344/44333344/333XX333/222xx222/12222221/11111111",
            "3443/4XX3/3xx2/2221/0110",
            "2332/4Xx3/3222/0110"),
        BRONZE(
            "23455432/34411443/11xXXx11/2......2/2......2/3......3/22....22/.1....1.",
            "34X11X43/34433443/33344333/23344332/22x33x22/12233221/11122111",
            "3443/4xx3/3XX2/1221/3113",
            "3443/2xx2/1XX1/2112"),
        STEEL(
            "23344332/34522543/112XX211/2......2/1......1/3......3/32....23/11....11",
            "32100123/44322344/443XX344/333xx333/22244222/22233222/11122111",
            "4553/3322/2112/3XX3/0110",
            "2442/31X2/2331/1221"),
        FROST_IRON(
            "234XX432/34355343/14233241/2......2/1......1/4......4/32....23/.2....2.",
            "43100134/44422444/344XX443/33355333/233XX332/22244222/11133111",
            "3443/3XX4/2453/1421/0310",
            "2442/3XX3/2442/1221"),
        EMBER_STEEL(
            "12133121/23144132/122XX221/1......1/1......1/2......2/31....13/1......1",
            "22100122/33211233/33233233/222X4222/2225X222/12243221/11122111",
            "2332/1213/1X21/24X1/1221",
            "1221/2311/14X2/0121"),
        VIOLET_STEEL(
            "23455X32/3432X432/12xXXx21/2......2/3......3/4......4/3......3/.1....1.",
            "43100134/44322344/4433X344/333X3333/233XX332/222X3222/11122111",
            "3453/34X2/2Xx2/21X1/0110",
            "3553/2X32/13X1/0210"),
        DARK_STEEL(
            "23244232/35433453/11233211/2......2/3......3/2......2/21....12/12....21",
            "33100133/43X22X34/43322334/33344333/23333332/22222222/11111111",
            "3453/4322/2111/3X32/0110",
            "2442/3X43/1221/0110"),
        WHITE_GOLD(
            "344XX443/45X44X54/2x3443x2/4......4/3......3/4......4/.3....3./........",
            "43100134/44433444/4xX44Xx4/33xXXx33/333xx333/22244222/11133111",
            "4XX4/5x34/3432/1Xx2/0110",
            "4XX3/3xx4/2552/1221"),
        RED_GOLD(
            "23344332/3X3553X3/x2XxxX2x/2......2/3......3/4......4/X2....2X/.x....x.",
            "3X1001X3/44322344/X433334X/3X3443X3/23x55x32/222XX222/111xx111",
            "X44X/3543/x32x/2XX2/0110",
            "3XX3/2442/x32x/1xx1"),
        VIOLET_GOLD(
            "2X3443X2/34X55X43/12xXXx21/2......2/3......3/x......x/3......3/.2....2.",
            "X310013X/4x334x44/44x44333/333XX333/2334x332/22233x22/X211112X",
            "45X3/3X43/2xX2/1221/xXXx",
            "3XX3/2542/1152/2xx2"),
        DARK_GOLD(
            "23344332/3X2112X3/x3xXXx3x/1......1/2......2/3......3/X1....1X/x2....2x",
            "X210012X/3x2222x3/33X33X33/333xx333/22233222/2x2222x2/X211112X",
            "X33X/x22x/3223/2XX2/1xx1",
            "XxxX/2332/1221/xXXx"),
        REGAL(
            "12X33X21/23x44x32/141XX141/2......2/3......3/x......x/41....14/1......1",
            "43100134/4X3223X4/44X33X44/333XX333/2x3553x2/22244222/11122111",
            "X34X/4xx4/2332/1XX1/1221",
            "3223/2XX2/1xx1/2112"),
        ROYAL(
            "X43XX34X/34X55X43/21xXXx12/3......3/2......2/1......1/42....24/x1....1x",
            "X410014X/44X22X44/44xXXx44/333xx333/3X3553X3/222XX222/X222222X",
            "X44X/5XX5/2xx2/1331/X21X",
            "4XX4/3xx3/2112/X44X");

        final String visor, breast, shoulder, knee;

        Suit(String visor, String breast, String shoulder, String knee) {
            this.visor = visor;
            this.breast = breast;
            this.shoulder = shoulder;
            this.knee = knee;
        }
    }

    private final Suit suit;
    private final int[] ramp;
    private final BufferedImage outer = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
    private final BufferedImage inner = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);

    private WornArmor(Suit suit, String material) {
        this.suit = suit;
        ramp = KitArt.metal(material);
    }

    static int sets() { return Suit.values().length; }

    static void generate(Path root) throws IOException {
        for (Suit suit : Suit.values()) {
            String material = suit.name().toLowerCase(java.util.Locale.ROOT);
            var armor = new WornArmor(suit, material);
            armor.helmet();
            armor.cuirass();
            armor.leggings();
            armor.boots();
            String base = "textures/models/armor/" + material + "_layer_";
            KitArt.png(root, base + "1.png", armor.outer);
            KitArt.png(root, base + "2.png", armor.inner);
        }
    }

    private int color(char pixel) {
        return switch (pixel) {
            case '.' -> 0;
            case '0', '1', '2', '3', '4', '5' -> ramp[pixel - '0'];
            case 'x' -> ramp[KitArt.INLAY];
            case 'X' -> ramp[KitArt.GLINT];
            case 'b' -> 0xff38232a; // leather seam
            case 'l' -> 0xff684033;
            case 't' -> 0xffa16a44;
            default -> throw new IllegalArgumentException("Bad armor pixel: " + pixel);
        };
    }

    private void face(BufferedImage sheet, int u, int v, int width, int height, String grid) {
        String[] rows = grid.split("/", -1);
        if (rows.length != height) throw new IllegalArgumentException("Bad height: " + grid);
        for (int y = 0; y < height; y++) {
            if (rows[y].length() != width) throw new IllegalArgumentException("Bad width: " + rows[y]);
            for (int x = 0; x < width; x++) sheet.setRGB(u + x, v + y, color(rows[y].charAt(x)));
        }
        KitArt.checkPaint(sheet, u, v, width, height, suit.name());
    }

    private void sides(BufferedImage sheet, int u, int v, int width, int height, int frontWidth, String grid) {
        face(sheet, u, v, width, height, grid);
        int opposite = u + width + frontWidth;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) sheet.setRGB(opposite + width - x - 1, v + y, sheet.getRGB(u + x, v + y));
        }
    }

    private void helmet() {
        // Leave the chin and hat UVs open. A folded brow frames the player's eyes.
        face(outer, 8, 0, 8, 8, "22222222/23333332/23344332/23444332/23444332/23344332/23333332/23455432");
        face(outer, 8, 8, 8, 8, suit.visor);
        sides(outer, 0, 8, 8, 8, 8,
            "23334443/23334443/11111111/22223X32/22223332/111b2222/111bl111/.10b..10");
        face(outer, 24, 8, 8, 8,
            "23333332/23344332/22233222/22233222/222XX222/111xx111/22222222/01111110");
    }

    private void cuirass() {
        // Collar, breast, overlapping faulds, and a clear lower edge above the inner belt.
        face(outer, 20, 16, 8, 4, "33211233/43bbbb34/33bbbb33/22100122");
        face(outer, 20, 20, 8, 7, suit.breast);
        face(outer, 20, 27, 8, 3, "23333332/12222221/11111111");
        sides(outer, 16, 20, 4, 10, 8, "2332/2222/1111/bllb/lXtb/bllb/2222/2222/1111/0110");
        face(outer, 32, 20, 8, 10,
            "32100123/3t2222t3/33l33l33/333ll333/233XX332/22lxxl22/2l2222l2/22233222/22222222/11111111");

        // The sleeve stops below the pauldron. A leather cuff leaves the hand free.
        face(outer, 44, 16, 4, 4, "2332/3442/3442/2332");
        face(outer, 40, 20, 4, 5, suit.shoulder);
        face(outer, 44, 20, 4, 5, "3442/3442/2331/22x1/1111");
        face(outer, 48, 20, 4, 5, "2221/2332/1221/1111/0110");
        face(outer, 52, 20, 4, 5, "2332/2332/2221/1x11/1111");
        face(outer, 40, 25, 16, 2, "bllbbllbbllbbllb/0bb00bb00bb00bb0");
        face(outer, 40, 28, 16, 3, "btlbbllbbllbbllb/lXtl233211122221/bllb1221bllb1111");
    }

    private void leggings() {
        // Belt wraps around the bottom of the torso. The legs share one 4x12 wrap.
        face(inner, 20, 29, 8, 3, "bllbbllb/lt3XX3tl/bll11llb");
        sides(inner, 16, 29, 4, 3, 8, "bllb/tXll/bllb");
        face(inner, 32, 29, 8, 3, "bllbbllb/ltl22ltl/bll11llb");
        face(inner, 28, 16, 8, 4, "bb1111bb/b222222b/b211112b/bb1111bb");
        face(inner, 4, 16, 4, 4, "1221/2221/2221/1111");
        face(inner, 4, 20, 4, 4, "2331/2331/2221/1llb");
        face(inner, 4, 24, 4, 4, suit.knee);
        face(inner, 4, 28, 4, 2, "bllb/0110");
        face(inner, 0, 20, 4, 10, "2332/2332/1221/bXlb/1221/22x2/2222/1111/bllb/0110");
        face(inner, 8, 20, 4, 10, "1221/1221/1111/bllb/1111/1221/1221/1111/bllb/0110");
        face(inner, 12, 20, 4, 10, "1222/1222/1111/bllb/1111/1ll1/bllb/1221/bllb/0110");
    }

    private void boots() {
        face(outer, 4, 27, 4, 5, "3XX2/1221/2332/3443/0110");
        face(outer, 0, 27, 4, 5, "2333/btlb/1Xl2/1233/0010");
        face(outer, 8, 27, 4, 5, "2222/bllb/21l1/3221/0100");
        face(outer, 12, 27, 4, 5, "2332/bllb/1221/2112/0000");
        face(outer, 8, 16, 4, 4, "0000/0110/1111/0110");
    }
}
