package dev.theancientsouls.enchant;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PieceCursorTests {
    private static final int GX = 19, GY = 37;

    @GameTest(template = "empty", batch = "piece_cursor")
    public static void everyRotatedPlacementIsReachable(GameTestHelper test) {
        for (int pitch : new int[]{11, 17}) for (var piece : EnchantmentGrid.Piece.values())
            for (int turns = 0; turns < 4; turns++) {
                int shape = EnchantmentGrid.mask(piece, turns, 0, 0, 3, 3);
                int sx = 0, sy = 0;
                for (var point : piece.cells) {
                    sx = Math.max(sx, 1 + point[turns % 2]);
                    sy = Math.max(sy, 1 + point[1 - turns % 2]);
                }
                for (int w = 1; w <= 5; w++) for (int h = 1; h <= 5; h++)
                    for (int x = -1; x <= w-sx+1; x++) for (int y = -1; y <= h-sy+1; y++) {
                        int mx = GX + pitch*x + pitch*sx/2, my = GY + pitch*y + pitch*sy/2;
                        var preview = PieceCursor.at(shape, mx, my, GX, GY, pitch, w, h);
                        var click = PieceCursor.at(shape, mx+.99, my+.99, GX, GY, pitch, w, h);
                        int server = EnchantmentGrid.mask(piece, turns, x, y, w, h);
                        if (!preview.equals(click) || preview.col()!=x || preview.row()!=y
                                || preview.fits() != (server != 0) || server != 0 && preview.mask()!=server)
                            test.fail(piece + " turn=" + turns + " pitch=" + pitch + " grid=" + w + "x" + h
                                    + " anchor=" + x + "," + y + " server=" + server + " preview=" + preview);
                    }
            }
        test.succeed();
    }

    // Enumerate possible centers independently, including centers outside the valid placement range.
    private static int nearest(int pixel, int span, int pitch) {
        int anchor = -3;
        double distance = Double.POSITIVE_INFINITY;
        for (int i = -3; i <= 5; i++) {
            double d = Math.abs(pixel - (i + span/2.0)*pitch);
            if (d <= distance) {
                anchor = i;
                distance = d;
            }
        }
        return anchor;
    }

    @GameTest(template = "empty", batch = "piece_cursor")
    public static void nearestCenterThroughEachPixelAndGap(GameTestHelper test) {
        for (int pitch : new int[]{11, 17}) for (int span = 1; span <= 3; span++) {
            int shape = 0;
            for (int i = 0; i < span; i++) shape |= (1 << i) | (1 << (5*i));
            for (int pixel = -1; pixel <= 5*pitch; pixel++) {
                int anchor = nearest(pixel, span, pitch);
                int opposite = 5*pitch - 1 - pixel;
                var point = PieceCursor.at(shape, GX+pixel, GY+opposite, GX, GY, pitch, 5, 5);
                var click = PieceCursor.at(shape, GX+pixel+.95, GY+opposite+.95, GX, GY, pitch, 5, 5);
                test.assertTrue(point.col()==anchor && point.row()==nearest(opposite, span, pitch)
                                && point.equals(click), "center snap " + pitch + "/" + span + " pixel " + pixel);
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "piece_cursor")
    public static void clippedPreviewNeverWrapsOrMovesOntoBoard(GameTestHelper test) {
        int square = EnchantmentGrid.previewMask("square");
        for (int pitch : new int[]{11, 17}) {
            int end = 4*pitch - 1;
            for (int dx : new int[]{0, end}) for (int dy : new int[]{0, end}) {
                var corner = PieceCursor.at(square, GX+dx, GY+dy, GX, GY, pitch, 4, 4);
                int bit = (dx == 0 ? 0 : 3) + (dy == 0 ? 0 : 15);
                test.assertTrue(!corner.fits() && corner.mask()==1<<bit, "clipped square wrapped " + corner);
            }
            var old = PieceCursor.at(square, GX+4*pitch, GY+4*pitch, GX, GY, pitch, 3, 3);
            test.assertTrue(!old.fits() && old.mask()==0, "legacy extension became usable");
        }
        var hook = EnchantmentGrid.mask(EnchantmentGrid.Piece.HOOK, 1, 0, 0, 3, 3);
        var rotated = PieceCursor.at(hook, -25, 31, -58, 15, 11, 4, 4);
        test.assertTrue(rotated.equals(new PieceCursor(2, 0, 8460, true)), "anvil right-edge hook " + rotated);
        test.assertTrue(!PieceCursor.at(hook, -31, 20, -58, 15, 11, 4, 4).fits(), "old top-left click aliased");
        test.assertTrue(!PieceCursor.at(0, GX, GY, GX, GY, 11, 4, 4).fits(), "empty cursor");
        test.succeed();
    }
}
