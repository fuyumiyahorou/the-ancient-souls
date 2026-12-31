package dev.theancientsouls.survival;

import dev.theancientsouls.world.Climate;
import dev.theancientsouls.world.RainBands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class SeasonalWeatherTests {
    @GameTest(template = "site", skyAccess = true, batch = "seasonal_weather")
    public static void frostwoodShowersAndSnow(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(12, 4, 12));
        var original = level.getBiome(pos).unwrapKey().orElseThrow();
        var frostwood = ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(MOD_ID, "frostwood"));
        float rain = level.getRainLevel(1), previous = level.oRainLevel;
        long time = level.getDayTime();
        try {
            test.setBiome(frostwood);
            var biome = level.getBiome(pos).value();
            test.assertTrue(level.getBiome(pos).is(frostwood) && level.canSeeSky(pos), "missing open frostwood");
            for (int day : new int[]{42, 98}) {
                level.setDayTime(day * 24000L);
                level.setRainLevel(0);
                float clear = ThermalExposure.shelter(level, pos, 19);
                level.setRainLevel(1);
                var type = RainBands.local(level, biome, pos, biome.getPrecipitationAt(pos));
                test.assertTrue(day == 42
                        ? Climate.season(level, pos) == Climate.Season.SHORT_SUMMER && type == Biome.Precipitation.RAIN
                        : Climate.season(level, pos) == Climate.Season.LONG_WINTER && type == Biome.Precipitation.SNOW,
                        "incorrect frostwood precipitation on day " + (day + 1));
                test.assertTrue(ThermalExposure.shelter(level, pos, 19) == clear - 6, "missing exposure to " + type);
                level.setBlockAndUpdate(pos.above(3), Blocks.STONE.defaultBlockState());
                test.assertTrue(ThermalExposure.shelter(level, pos, 19) == 19, "weather crossed shelter");
                level.removeBlock(pos.above(3), false);
            }
            test.setBiome(Biomes.DESERT);
            float dry = ThermalExposure.shelter(level, pos, 43);
            level.setRainLevel(0);
            test.assertTrue(ThermalExposure.shelter(level, pos, 43) == dry, "storm cooled a dry biome");
        } finally {
            level.setDayTime(time);
            level.setRainLevel(rain);
            level.oRainLevel = previous;
            test.setBiome(original);
        }
        test.succeed();
    }
}
