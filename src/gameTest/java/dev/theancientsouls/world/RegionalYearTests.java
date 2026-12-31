package dev.theancientsouls.world;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.world.Climate.Season;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.FillBiomeCommand;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RegionalYearTests {
    private static final String BATCH = "regional_year";

    private static void band(GameTestHelper test, BlockPos seam, int from, int to, ResourceKey<Biome> key) {
        var level = test.getLevel();
        var biome = level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(key);
        var filled = FillBiomeCommand.fill(level, seam.offset(from,-6,-9), seam.offset(to,6,9), biome);
        test.assertTrue(filled.left().orElse(0) > 0, "missing climate band " + key);
    }

    @GameTest(template = "den_site", batch = BATCH, skyAccess = true)
    public static void oneCalendarAcrossThreeRegions(GameTestHelper test) {
        var level = test.getLevel();
        var data = (ServerLevelData) level.getLevelData();
        long clock = level.getDayTime(), elapsed = level.getGameTime();
        float rain = level.getRainLevel(1);
        var centre = BlockPos.containing(test.getBounds().getCenter());
        var seam = new BlockPos((centre.getX() + 2) & ~3, centre.getY(), centre.getZ());
        var cold = seam.west(9);
        var hot = seam.east(9);
        var old = level.getBiome(seam).unwrapKey().orElseThrow();
        try {
            band(test, seam, -14, -5, Biomes.SNOWY_PLAINS);
            band(test, seam, -4, 3, Biomes.PLAINS);
            band(test, seam, 4, 13, Biomes.JUNGLE);
            test.assertTrue(level.getBiome(cold).is(Biomes.SNOWY_PLAINS)
                    && level.getBiome(seam).is(Biomes.PLAINS) && level.getBiome(hot).is(Biomes.JUNGLE),
                    "wrong regional fixture");
            // Hold the storm at a phase only the wet-season front reaches.
            var jungle = level.getBiome(hot).value();
            float humidity = jungle.getModifiedClimateSettings().downfall();
            int phase = 0;
            while (phase < RainBands.PERIOD && (!RainBands.covers(phase, hot, Season.WET, humidity)
                    || RainBands.covers(phase, hot, Season.DRY, humidity))) phase++;
            test.assertTrue(phase < RainBands.PERIOD, "no wet-only front");
            data.setGameTime(phase);
            level.setRainLevel(1);
            // Cross New Year once, starting on the first day of autumn before year zero.
            for (int elapsedDays = -56; elapsedDays < 56; elapsedDays++) {
                int day = elapsedDays < 0 ? elapsedDays + 113 : elapsedDays + 1;
                var winter = day <= 21 || day >= 64 ? Season.LONG_WINTER : day <= 28 ? Season.THAW : Season.SHORT_SUMMER;
                var central = day <= 28 ? Season.SPRING : day <= 56 ? Season.SUMMER : day <= 84 ? Season.AUTUMN : Season.WINTER;
                boolean wet = day >= 15 && day <= 70;
                for (int tick : new int[]{0, 23_999}) {
                    long time = elapsedDays * 24_000L + tick;
                    level.setDayTime(time);
                    test.assertTrue(Climate.day(level) == day && Climate.season(level, cold) == winter
                            && Climate.season(level, seam) == central && Climate.season(level, hot) == (wet ? Season.WET : Season.DRY),
                            "regional clock on day " + day + " tick " + tick);
                    test.assertTrue(!level.isRainingAt(cold) && level.isRainingAt(seam) && level.isRainingAt(hot) == wet,
                            "weather leaked across climate bands on day " + day);
                    // Four horizontal quart cells have weights 2:6:6:2, with the two central cells temperate.
                    double wave = Math.cos(2 * Math.PI * ((day - 1 + tick / 24000.0) / 112 - .375));
                    double base = (level.getBiome(cold).value().getBaseTemperature()
                            + 6 * level.getBiome(seam).value().getBaseTemperature() + jungle.getBaseTemperature()) / 8;
                    double expected = 10 + 15 * base + (14 + 6 * 10 + 3) * wave / 8;
                    float air = Climate.regionalAir(level, seam.getX(), seam.getY(), seam.getZ());
                    test.assertTrue(Math.abs(air - expected) < .001, "lost local amplitude on day " + day);
                }
            }
            System.out.println("TAS_REGIONAL_YEAR dates=112 regions=3 samples_per_day=2 phase=" + phase);
        } finally {
            level.setDayTime(clock);
            data.setGameTime(elapsed);
            level.setRainLevel(rain);
            band(test, seam, -14, 13, old);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void distantWeatherFront(GameTestHelper test) {
        for (int sign : new int[]{-1, 1}) {
            var origin = new BlockPos(sign * 28_000_000, 72, -sign * 28_000_000);
            // Following (4,-7) leaves the straight-line phase unchanged. Both bends
            // used to flatten completely at these coordinates.
            int changes = 0;
            for (int t = 0; t < RainBands.PERIOD; t++) {
                boolean here = RainBands.covers(t, origin, Season.WET, .9f);
                if (here != RainBands.covers(t, origin.offset(160,0,-280), Season.WET, .9f)) changes++;
                test.assertTrue(here == RainBands.covers(t + RainBands.PERIOD, origin.above(), Season.WET, .9f),
                        "distant front lost periodicity");
            }
            test.assertTrue(changes > 0, "weather front flattened at " + origin);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rangesAcrossClimateBoundaries(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        var preset = access.registryOrThrow(Registries.WORLD_PRESET)
                .getOrThrow(ResourceKey.create(Registries.WORLD_PRESET, GreatRangesGenerator.ID));
        var generator = (GreatRangesGenerator) preset.createWorldDimensions().overworld();
        for (long seed : new long[]{24L, 55L}) {
            var state = RandomState.create(generator.generatorSettings().value(), access.lookupOrThrow(Registries.NOISE), seed);
            int transitions = 0, cold = 0, hot = 0;
            // Follow each consecutive biome cell at sea level. A surface walk and
            // cave/peak boundaries are separate checks, not inferred from this slice.
            for (int z : new int[]{-1024, 0, 1024}) {
                ResourceKey<Biome> prior = null;
                for (int x = -2048; x <= 2048; x++) {
                    var cell = generator.getBiomeSource().getNoiseBiome(x, 16, z, state.sampler());
                    if (prior != null && !cell.is(prior)) {
                        transitions++;
                        if (prior.equals(Biomes.DESERT) && cell.is(Biomes.SNOWY_PLAINS)
                                || prior.equals(Biomes.SNOWY_PLAINS) && cell.is(Biomes.DESERT))
                            test.fail("desert touches snowy plains seed=" + seed + " quart=" + x + "," + z);
                    }
                    prior = cell.unwrapKey().orElseThrow();
                    var temperature = cell.value().getBaseTemperature();
                    if (temperature <= .25f) cold++;
                    if (temperature >= .9f) hot++;
                }
            }
            test.assertTrue(transitions > 0 && cold > 0 && hot > 0, "missing climate coverage for " + seed);
            System.out.println("TAS_RANGES_SLICE seed=" + seed + " cells=12291 cold=" + cold
                    + " tropical=" + hot + " biome_transitions=" + transitions);
        }
        test.succeed();
    }
}
