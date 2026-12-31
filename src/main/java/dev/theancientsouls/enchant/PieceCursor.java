package dev.theancientsouls.enchant;

/** Converts a rotated, origin-relative five-bit-row glyph to a menu anchor.
 * The mask contains only visible, usable cells. A clipped mask is for error previews only. */
public record PieceCursor(int col, int row, int mask, boolean fits) {
    public static PieceCursor at(int shape, double mx, double my, int gx, int gy,
                                 int cell, int width, int height) {
        if (shape == 0) return new PieceCursor(0, 0, 0, false);
        int spanX = 0, spanY = 0;
        for (int bits = shape; bits != 0; bits &= bits - 1) {
            int i = Integer.numberOfTrailingZeros(bits);
            spanX = Math.max(spanX, i % 5 + 1);
            spanY = Math.max(spanY, i / 5 + 1);
        }
        int col = anchor(mx, gx, cell, spanX);
        int row = anchor(my, gy, cell, spanY);
        int mask = 0;
        for (int bits = shape; bits != 0; bits &= bits - 1) {
            int i = Integer.numberOfTrailingZeros(bits);
            int x = col + i % 5, y = row + i / 5;
            if (x >= 0 && y >= 0 && x < width && y < height) mask |= 1 << (x + 5*y);
        }
        return new PieceCursor(col, row, mask, col >= 0 && row >= 0 && col + spanX <= width && row + spanY <= height);
    }

    private static int anchor(double mouse, int origin, int cell, int span) {
        // Screen.render receives integral GUI pixels, mouseClicked receives doubles.
        // Use the rendered pixel for both. Half-cell boundaries matter for even spans.
        int pixel = (int)Math.floor(mouse) - origin;
        return Math.floorDiv(2*pixel - (span-1)*cell, 2*cell);
    }
}
