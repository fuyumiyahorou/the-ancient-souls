package dev.theancientsouls.world;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.survival.Survival;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.commands.FillBiomeCommand;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ClimateBoundaryTests {
    private static final long DAY = 24_000L;
    private static final long YEAR = 112 * DAY;

    private static void fill(GameTestHelper test, BlockPos origin, int left, int right, ResourceKey<Biome> key) {
        var level = test.getLevel();
        var biome = level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(key);
        var result = FillBiomeCommand.fill(level, origin.offset(left, -6, -9), origin.offset(right, 6, 9), biome);
        test.assertTrue(result.left().orElse(0) > 0, "failed to fill " + key);
    }

    private static BlockPos boundary(GameTestHelper test) {
        var centre = BlockPos.containing(test.getBounds().getCenter());
        return new BlockPos((centre.getX() + 2) & ~3, centre.getY(), centre.getZ());
    }

    @GameTest(template = "den_site", batch = "climate_boundary", skyAccess = true)
    public static void winterFrontAndPlayerTemperature(GameTestHelper test) {
        var level = test.getLevel();
        var origin = boundary(test);
        var old = level.getBiome(origin).unwrapKey().orElseThrow();
        long clock = level.getDayTime();
        float rain = level.getRainLevel(1);
        try {
            fill(test, origin, -14, -1, Biomes.SNOWY_PLAINS);
            fill(test, origin, 0, 13, Biomes.DESERT);
            level.setRainLevel(0);
            level.setDayTime(98 * DAY);
            test.assertTrue(Climate.day(level) == 99
                    && Climate.season(level, origin.west(6)) == Climate.Season.LONG_WINTER
                    && Climate.season(level, origin.east(6)) == Climate.Season.DRY, "season leaked across boundary");

            var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "Traveller"),
                    ClientInformation.createDefault());
            float first = 0, last = 0, middle = 0, maxStep = 0;
            for (int dx = -6; dx <= 6; dx++) {
                player.setPos(origin.getX() + dx, origin.getY(), origin.getZ() + .5);
                float air = Climate.regionalAir(level, player.getX(), player.getY(), player.getZ());
                if (dx == -6) first = air;
                else {
                    test.assertTrue(air >= last, "non-monotone air at " + dx);
                    maxStep = Math.max(maxStep, air - last);
                }
                if (dx == 0) middle = air;
                last = air;
                var vitals = PlayerState.vitals(player);
                vitals.putFloat("temperature", 37);
                player.tickCount = 20;
                Survival.tick(new PlayerTickEvent.Post(player));
                float target = Survival.nextTemperature(37, air + (level.isDay() ? 4 : -5));
                test.assertTrue(level.canSeeSky(player.blockPosition())
                        && Math.abs(vitals.getFloat("temperature") - target) < .0001, "body integration at " + dx);
            }
            test.assertTrue(Math.abs(first + 4) < .001 && Math.abs(last - 37) < .001
                    && Math.abs(middle - 16.5) < .001 && maxStep < 6, "winter front lost extremes or sharp seam");

            var source = level.getChunkSource();
            int loaded = source.getLoadedChunksCount();
            float absent = Climate.regionalAir(level, origin.getX() / 2 + 9600, 72, origin.getZ() / 2 - 9600);
            test.assertTrue(absent == 19 && loaded == source.getLoadedChunksCount(), "sample loaded missing chunks");
            System.out.println("TAS_CLIMATE_BOUNDARY day=99 cold=" + first + " seam=" + middle + " hot=" + last
                    + " max_step=" + maxStep + " player_samples=13 extra_chunks=0");
        } finally {
            level.setDayTime(clock);
            level.setRainLevel(rain);
            fill(test, origin, -14, 13, old);
        }
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "climate_boundary", skyAccess = true)
    public static void precipitationStaysLocal(GameTestHelper test) {
        var level = test.getLevel();
        var origin = boundary(test);
        var old = level.getBiome(origin).unwrapKey().orElseThrow();
        var data = (ServerLevelData) level.getLevelData();
        long clock = level.getDayTime(), elapsed = level.getGameTime();
        float rain = level.getRainLevel(1);
        try {
            fill(test, origin, -14, -1, Biomes.PLAINS);
            fill(test, origin, 0, 13, Biomes.JUNGLE);
            var jungle = origin.west(6);
            while (jungle.getX() < origin.getX() + 6 && !level.getBiome(jungle).is(Biomes.JUNGLE)) jungle = jungle.east();
            var plain = jungle.west();
            test.assertTrue(level.getBiome(jungle).is(Biomes.JUNGLE) && level.getBiome(plain).is(Biomes.PLAINS),
                    "missing neighbouring rain columns");
            float humidity = level.getBiome(jungle).value().getModifiedClimateSettings().downfall();
            int phase = 0;
            while (phase < RainBands.PERIOD && (!RainBands.covers(phase, jungle, Climate.Season.WET, humidity)
                    || RainBands.covers(phase, jungle, Climate.Season.DRY, humidity))) phase++;
            test.assertTrue(phase < RainBands.PERIOD, "missing wet-only weather");
            data.setGameTime(phase);
            level.setRainLevel(1);
            for (int day : new int[]{14, 15, 70, 71, 112, 113, 127}) {
                level.setDayTime((day - 1L) * DAY);
                boolean wet = day == 15 || day == 70 || day == 127;
                test.assertTrue(Climate.season(level, jungle) == (wet ? Climate.Season.WET : Climate.Season.DRY)
                        && level.isRainingAt(jungle) == wet && level.isRainingAt(plain), "rain spill on day " + day);
            }
            System.out.println("TAS_CLIMATE_BOUNDARY adjacent_rain_columns=2 dates=7");
        } finally {
            data.setGameTime(elapsed);
            level.setDayTime(clock);
            level.setRainLevel(rain);
            fill(test, origin, -14, 13, old);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "climate_frozen")
    public static void frozenYearAndDimensions(GameTestHelper test) {
        var level = test.getLevel();
        var daylight = level.getGameRules().getRule(GameRules.RULE_DAYLIGHT);
        boolean running = daylight.get();
        long clock = level.getDayTime(), elapsed = level.getGameTime();
        var pos = test.absolutePos(new BlockPos(2, 2, 2));
        daylight.set(false, level.getServer());
        level.setDayTime(YEAR - 1);
        float offset = Climate.offset(level, pos);
        test.runAfterDelay(4, () -> {
            try {
                test.assertTrue(level.getGameTime() > elapsed && level.getDayTime() == YEAR - 1
                        && Climate.day(level) == 112 && offset == Climate.offset(level, pos), "calendar drifted");
                level.setDayTime(YEAR);
                test.assertTrue(Climate.day(level) == 1 && Math.abs(offset - Climate.offset(level, pos)) < .001,
                        "temperature jumped at New Year");
                for (var key : java.util.List.of(Level.NETHER, Level.END)) {
                    var other = level.getServer().getLevel(key);
                    test.assertTrue(other != null && Climate.day(other) == 1 && Climate.offset(other, pos) == 0
                            && Climate.season(other, pos) == Climate.Season.NONE, "seasonal dimension " + key);
                    if (key == Level.NETHER) test.assertTrue(Climate.regionalAir(other, 0, 64, 0) == 43, "nether air");
                }
                level.setDayTime(YEAR + 63 * DAY);
                test.assertTrue(Climate.day(level) == 64 && Climate.seasonAt(level.getDayTime(), 0) == Climate.Season.LONG_WINTER,
                        "time skip missed long winter");
                level.setDayTime(0);
                test.assertTrue(Climate.day(level) == 1, "absolute reset");
                System.out.println("TAS_CLIMATE_BOUNDARY frozen=true rollover=112->1 skipped_to=64 dimensions=3");
            } finally {
                level.setDayTime(clock);
                daylight.set(running, level.getServer());
            }
            test.succeed();
        });
    }
}
