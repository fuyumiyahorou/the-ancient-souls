package dev.theancientsouls.world;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome.Precipitation;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RainBandTests {
    private static final long FIRST_WET_DAWN = 14L * 24_000;
    private static final long FIRST_DRY_DAWN = 70L * 24_000;

    @GameTest(template="empty")
    public static void weatherCycleAndClimates(GameTestHelper test) {
        var pos = new BlockPos(-1203, 80, 198);
        int wet = 0, dry = 0, lessHumid = 0, transitions = 0;
        boolean previous = RainBands.covers(-1, pos, Climate.Season.WET, 0.9f);
        for (int t = 0; t < RainBands.PERIOD; ++t) {
            boolean raining = RainBands.covers(t, pos, Climate.Season.WET, 0.9f);
            if (previous != raining) transitions++;
            previous = raining;
            if (raining) wet++;
            if (RainBands.covers(t, pos, Climate.Season.DRY, 0.9f)) dry++;
            if (RainBands.covers(t, pos, Climate.Season.WET, 0.4f)) lessHumid++;
            if (raining != RainBands.covers(t + RainBands.PERIOD, pos.above(5), Climate.Season.WET, 0.9f))
                test.fail("rain differs vertically or after an entire cycle");
        }
        test.assertTrue(wet == Math.round(0.9f * 0.7f * 1.4f * RainBands.PERIOD)
                && dry == Math.round(0.9f * 0.7f * 0.6f * RainBands.PERIOD)
                && lessHumid < wet && transitions == 2, "seasonal rain coverage or flicker");
        var level = test.getLevel();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key : java.util.List.of(Biomes.DESERT, Biomes.SAVANNA, Biomes.SNOWY_PLAINS, Biomes.PLAINS)) {
            var biome = biomes.getHolderOrThrow(key).value();
            var kind = biome.getPrecipitationAt(pos);
            test.assertTrue(RainBands.local(level,biome,pos,kind) == kind, "changed precipitation in " + key);
        }
        var jungle = biomes.getHolderOrThrow(Biomes.JUNGLE).value();
        test.assertTrue(RainBands.local(level,jungle,pos,Precipitation.SNOW) == Precipitation.SNOW
                && RainBands.local(level,jungle,pos,Precipitation.NONE) == Precipitation.NONE,
                "vanilla snow and dry conditions must take precedence");
        for (var key : java.util.List.of(Level.NETHER, Level.END)) {
            var other = level.getServer().getLevel(key);
            test.assertTrue(other != null && RainBands.local(other,jungle,pos,Precipitation.RAIN) == Precipitation.RAIN,
                    "seasonal override outside overworld");
        }
        test.succeed();
    }

    @GameTest(template="site", skyAccess=true, batch="winter_flurries")
    public static void longWinterInTaiga(GameTestHelper test) {
        var level = test.getLevel();
        var pot = test.absolutePos(new BlockPos(12, 4, 12));
        var pos = pot.above();
        var original = level.getBiome(pos).unwrapKey().orElseThrow();
        float rain = level.getRainLevel(1), oldRain = level.oRainLevel;
        long time = level.getDayTime();
        try {
            test.setBiome(Biomes.TAIGA);
            level.setRainLevel(1);
            level.setBlockAndUpdate(pot, Blocks.CAULDRON.defaultBlockState());
            var taiga = level.getBiome(pos).value();
            level.setDayTime(98L * 24000);
            test.assertTrue(taiga.getPrecipitationAt(pos) == Precipitation.RAIN && !level.isRainingAt(pos)
                    && RainBands.local(level, taiga, pos, Precipitation.RAIN) == Precipitation.SNOW,
                    "cold season did not turn local rain to snow");
            for (int i = 0; i < 2048 && level.getBlockState(pot).is(Blocks.CAULDRON); i++)
                level.tickPrecipitation(pot);
            test.assertTrue(level.getBlockState(pot).is(Blocks.POWDER_SNOW_CAULDRON), "winter cauldron");
            level.setDayTime(42L * 24000);
            test.assertTrue(level.isRainingAt(pos), "summer rain did not return");
        } finally {
            level.setDayTime(time);
            level.setRainLevel(rain);
            level.oRainLevel = oldRain;
            test.setBiome(original);
        }
        test.succeed();
    }

    @GameTest(template="site", skyAccess=true)
    public static void regionalRainReachesBlocksAndPlayers(GameTestHelper test) {
        var level = test.getLevel();
        var data = (ServerLevelData)level.getLevelData();
        long clock = level.getGameTime(), calendar = level.getDayTime();
        float rain = level.getRainLevel(1);
        var pot = test.absolutePos(new BlockPos(12, 4, 12));
        var pos = pot.above();
        var originalBiome = level.getBiome(pos).unwrapKey().orElseThrow();
        try {
            test.setBiome(Biomes.JUNGLE);
            level.setBlockAndUpdate(pot, Blocks.CAULDRON.defaultBlockState());
            var biome = level.getBiome(pos).value();
            test.assertTrue(level.getBiome(pos).is(Biomes.JUNGLE) && level.canSeeSky(pos), "open jungle fixture");
            float humidity = biome.getModifiedClimateSettings().downfall();
            int phase = 0;
            while (phase < RainBands.PERIOD && (!RainBands.covers(phase, pos, Climate.Season.WET, humidity)
                    || RainBands.covers(phase, pos, Climate.Season.DRY, humidity))) ++phase;
            test.assertTrue(phase < RainBands.PERIOD, "missing season-specific shower");
            data.setGameTime(phase);
            level.setRainLevel(1);
            level.setDayTime(FIRST_WET_DAWN - 1);
            test.assertTrue(level.isRaining() && !level.isRainingAt(pos), "local dry spell");
            for (int i = 0; i < 1024; ++i) level.tickPrecipitation(pot);
            test.assertTrue(level.getBlockState(pot).is(Blocks.CAULDRON), "dry cauldron received rain");
            level.setDayTime(FIRST_WET_DAWN);
            test.assertTrue(level.isRainingAt(pos), "sleep or time change did not enter rainy season");
            // Vanilla fills on 5% of rain updates. Exercise the real handler, not a mocked drop.
            for (int i = 0; i < 1024 && level.getBlockState(pot).is(Blocks.CAULDRON); ++i)
                level.tickPrecipitation(pot);
            test.assertTrue(level.getBlockState(pot).is(Blocks.WATER_CAULDRON), "wet cauldron missed rain");
            level.setBlockAndUpdate(pos.above(), Blocks.STONE.defaultBlockState());
            test.assertTrue(!level.isRainingAt(pos), "roof bypassed");
            level.removeBlock(pos.above(), false);
            level.setDayTime(FIRST_DRY_DAWN - 1);
            test.assertTrue(level.isRainingAt(pos), "last wet night");
            level.setDayTime(FIRST_DRY_DAWN);
            test.assertTrue(!level.isRainingAt(pos), "first dry dawn");
            level.setDayTime(112L * 24_000);
            test.assertTrue(!level.isRainingAt(pos), "dry season interrupted on New Year");
            level.setDayTime(112L * 24_000 + FIRST_WET_DAWN);
            test.assertTrue(level.isRainingAt(pos), "next wet season");
            level.setRainLevel(0);
            test.assertTrue(!level.isRainingAt(pos), "rain appeared during clear weather");
        } finally {
            data.setGameTime(clock);
            level.setDayTime(calendar);
            level.setRainLevel(rain);
            test.setBiome(originalBiome);
        }
        test.succeed();
    }
}
