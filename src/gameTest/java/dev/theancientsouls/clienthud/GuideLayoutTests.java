package dev.theancientsouls.clienthud;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GuideLayoutTests {
    @GameTest(template = "empty")
    public static void articleAndDiagramBounds(GameTestHelper test) {
        // The article is inset by 47x73 from the panel, itself inset by 8x8 from the viewport.
        for (int width : new int[] {265, 389}) for (int height : new int[] {159, 213}) {
            for (int heading : new int[] {0, 72, 112, 144, 220}) for (int tasks : new int[] {1, 2, 3, 5}) {
                var layout = GuideLayout.measure(width, height, heading, tasks);
                test.assertTrue(layout.longTask() == (tasks > 2) && layout.textWidth() >= 94,
                        "task overlaps the divider or the note lost its reading column");
                test.assertTrue(layout.textStart() + 11 * layout.rows() <= height - 28
                        && layout.pages(0) == 1 && layout.pages(layout.rows()) == 1
                        && layout.pages(2 * layout.rows() + 1) == 3, "page tail lost or covered the links");
                test.assertTrue(layout.overText(10, layout.textStart()) && !layout.overText(10, height - 18)
                        && !layout.overText(0, layout.textStart()), "notes capture unrelated scroll events");
                if (heading == 0) {
                    test.assertTrue(layout.textWidth() == width - 22 && !layout.overRecipe(width - 20, 70),
                            "missing diagram still captures input or space");
                    continue;
                }
                int x = layout.recipeX(), y = layout.recipeY();
                test.assertTrue(x >= 10 + layout.textWidth() + 6 && y > layout.divider()
                        && y + GuideLayout.RECIPE_HEIGHT <= height - 28, "diagram overlaps text or navigation");
                test.assertTrue(layout.overRecipe(x, y) && !layout.overText(x, y)
                        && layout.overRecipe(width - 11, y + 79) && !layout.overRecipe(width - 10, y)
                        && !layout.overRecipe(x, y + 80), "recipe hover and wheel bounds diverged");
            }
        }
        test.succeed();
    }
}
