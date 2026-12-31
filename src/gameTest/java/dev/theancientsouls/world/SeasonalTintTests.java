package dev.theancientsouls.world;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class SeasonalTintTests {
    @GameTest(template = "empty", batch = "seasonal_tint")
    public static void colorsFollowLocalSeasons(GameTestHelper test) {
        int base = 0xff58963c;
        int transitions = 0;
        var last = SeasonalTint.at(-1);
        for (int i = 0; i < Climate.DAYS_PER_YEAR; i++) {
            var palette = SeasonalTint.at(i * 24000L);
            if (!last.equals(palette)) transitions++;
            for (float temperature : new float[]{.18f, .25f, .26f, .6f, .89f, .9f, 2}) {
                var season = Climate.seasonAt(i * 24000L, temperature);
                int leaves = palette.apply(base, temperature, true);
                int grass = palette.apply(base, temperature, false);
                boolean summer = season == Climate.Season.SUMMER || season == Climate.Season.SHORT_SUMMER;
                test.assertTrue((leaves == base) == summer && (grass == base) == summer && leaves >>> 24 == 255
                        && (season != Climate.Season.AUTUMN || leaves != grass), "day " + (i+1) + " " + season);
            }
            last = palette;
        }
        test.assertTrue(transitions == 8 && SeasonalTint.NONE.apply(base, .5f, false) == base,
                "unexpected palette transitions " + transitions);
        test.succeed();
    }
}
