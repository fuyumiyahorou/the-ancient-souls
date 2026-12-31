package dev.theancientsouls.world;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biome.Precipitation;

/** Local showers and flurries inside vanilla wet weather, shared by blocks, entities and rendering. */
public final class RainBands {
    static final int PERIOD = 5_600;
    private RainBands() {}

    /** The caller has already checked the weather, height and precipitation kind appropriate for its context. */
    public static Precipitation local(Level level, Biome biome, BlockPos pos, Precipitation vanilla) {
        if (vanilla != Precipitation.RAIN || level.dimension() != Level.OVERWORLD) return vanilla;
        float temperature = biome.getBaseTemperature();
        long time = level.getDayTime();
        // SeasonalSnow uses the same threshold for surface layers. Ice remains vanilla.
        if (!Climate.tropical(temperature))
            return Climate.winterFlurries(time, temperature) ? Precipitation.SNOW : vanilla;
        Climate.Season season = Climate.seasonAt(time, temperature);
        float humidity = biome.getModifiedClimateSettings().downfall();
        return covers(level.getGameTime(), pos, season, humidity) ? vanilla : Precipitation.NONE;
    }

    static boolean covers(long gameTime, BlockPos pos, Climate.Season season, float humidity) {
        // Reserve room for the 1.4 wet-season multiplier even in the most humid jungle.
        float fraction = 0.70f * Mth.clamp(humidity, 0f, 1f) * (season == Climate.Season.WET ? 1.4f : 0.6f);
        int x = pos.getX(), z = pos.getZ();
        // A moving front with two bends along its length avoids chunk borders and independent per-block rolls.
        // Use elapsed ticks for motion so that a frozen calendar still permits passing showers.
        int along = 4 * x - 7 * z;
        // Float coordinates lose adjacent columns at large distances. Mth.sin also clamps
        // its lookup index at Integer.MAX_VALUE long before the world border.
        int offset = 7 * x + 4 * z + (int) Math.round(192 * Math.sin(along / 800.0) + 48 * Math.sin(along / 173.0));
        int phase = Math.floorMod(Math.floorMod(gameTime, PERIOD) - offset, PERIOD);
        return phase < Math.round(PERIOD * fraction);
    }
}
