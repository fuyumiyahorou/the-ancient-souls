package dev.theancientsouls.world;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class SeasonalSnowTests {
    @GameTest(template = "site", batch = "seasonal_snow", skyAccess = true)
    public static void onlySeasonalLayersMelt(GameTestHelper test) {
        var level = test.getLevel();
        var origin = test.absolutePos(new BlockPos(10, 5, 10));
        var original = level.getBiome(origin).unwrapKey().orElseThrow();
        var rule = level.getGameRules().getRule(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT);
        int height = rule.get();
        long time = level.getDayTime();
        float rain = level.getRainLevel(1), oldRain = level.oRainLevel;
        var snow = Blocks.SNOW.defaultBlockState();
        try {
            test.setBiome(Biomes.TAIGA);
            level.setDayTime(98L * 24000);
            level.setRainLevel(1);
            for (int i = 0; i < 4; i++) level.setBlockAndUpdate(origin.east(i).below(), Blocks.STONE.defaultBlockState());
            rule.set(0, level.getServer());
            level.tickPrecipitation(origin);
            test.assertTrue(level.isEmptyBlock(origin), "accumulation disabled");
            rule.set(2, level.getServer());
            level.setBlockAndUpdate(origin.east(), snow);
            for (int i = 0; i < 4; i++) level.tickPrecipitation(origin.east(i));
            test.assertTrue(level.getBlockState(origin) == snow && level.getBlockState(origin.east(2)) == snow
                    && level.getBlockState(origin.east(3)) == snow, "missing winter layers");
            level.tickPrecipitation(origin);
            level.tickPrecipitation(origin.east());
            level.tickPrecipitation(origin);
            var two = snow.setValue(SnowLayerBlock.LAYERS, 2);
            test.assertTrue(level.getBlockState(origin) == two && level.getBlockState(origin.east()) == snow,
                    "snow depth or pre-existing player layer changed");
            level.removeBlock(origin.east(2), false);
            level.setBlockAndUpdate(origin.east(2), snow);
            level.setBlockAndUpdate(origin.east(3), two);
            var chunk = level.getChunkAt(origin);
            var data = chunk.writeAttachmentsToNBT(level.registryAccess());
            test.assertTrue(data != null && data.contains(MOD_ID + ":seasonal_snow"), "seasonal data not saved");
            chunk.readAttachmentsFromNBT(level.registryAccess(), data.copy());
            two.randomTick(level, origin, level.random);
            test.assertTrue(level.getBlockState(origin) == two, "snow melted in winter");
            level.setDayTime((112L + 42) * 24000);
            level.setRainLevel(0);
            for (int i = 0; i < 4; i++) {
                var pos = origin.east(i);
                level.getBlockState(pos).randomTick(level, pos, level.random);
            }
            test.assertTrue(level.getBlockState(origin) == snow, "did not thaw a single layer");
            snow.randomTick(level, origin, level.random);
            test.assertTrue(level.isEmptyBlock(origin) && level.getBlockState(origin.east()) == snow
                    && level.getBlockState(origin.east(2)) == snow && level.getBlockState(origin.east(3)) == two,
                    "thaw removed player snow or left seasonal layers");
        } finally {
            level.setDayTime(time);
            level.setRainLevel(rain);
            level.oRainLevel = oldRain;
            rule.set(height, level.getServer());
            test.setBiome(original);
        }
        test.succeed();
    }
}
