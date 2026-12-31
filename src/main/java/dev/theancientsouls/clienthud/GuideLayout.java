package dev.theancientsouls.clienthud;

/** Coordinates are relative to the dark article panel. Drawing and input share the same bounds. */
record GuideLayout(int width, int height, int recipeWidth, boolean longTask) {
    static final int RECIPE_HEIGHT = 80;

    static GuideLayout measure(int width, int height, int headingWidth, int taskLines) {
        // Keep at least 94 pixels for the note, even with a wider resource-pack font.
        int recipe = headingWidth == 0 ? 0 : Math.clamp(headingWidth + 2, 106, Math.max(106, width - 120));
        return new GuideLayout(width, height, recipe, taskLines > 2);
    }

    int divider() { return longTask ? 33 : 41; }
    int textStart() { return divider() + 7; }
    int textWidth() { return width - (recipeWidth == 0 ? 22 : recipeWidth + 26); }
    int rows() { return Math.max(1, (height - 28 - textStart()) / 11); }
    int pages(int lines) { return Math.max(1, Math.ceilDiv(lines, rows())); }
    int recipeX() { return width - recipeWidth - 10; }
    int recipeY() { return (divider() + height - 26 - RECIPE_HEIGHT) / 2; }

    boolean overRecipe(double x, double y) {
        return recipeWidth > 0 && x >= recipeX() && x < recipeX() + recipeWidth
                && y >= recipeY() && y < recipeY() + RECIPE_HEIGHT;
    }

    boolean overText(double x, double y) {
        return x >= 6 && x < (recipeWidth == 0 ? width - 6 : recipeX() - 4)
                && y > divider() && y < height - 28;
    }
}
