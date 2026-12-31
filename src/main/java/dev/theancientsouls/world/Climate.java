package dev.theancientsouls.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;

/** The same calendar is used by temperature, agriculture and the HUD, without a second clock. */
public final class Climate {
    public static final int DAYS_PER_YEAR = 112;
    private static final int DAY = 24_000;
    private static final int YEAR = DAYS_PER_YEAR * DAY;

    public enum Season {
        SPRING(28), SUMMER(56), AUTUMN(84), WINTER(112), WET(70), DRY(14),
        THAW(28), SHORT_SUMMER(63), LONG_WINTER(21), NONE(0);

        private final int lastDay;

        Season(int lastDay) {
            this.lastDay = lastDay;
        }

        /** Count sunrises, including dry seasons and long winters spanning New Year. */
        public int daysUntilChange(int day) {
            return this == NONE ? 0 : 1 + Math.floorMod(lastDay - day, DAYS_PER_YEAR);
        }
    }

    private Climate() {}

    private static long time(Level level) {
        var server = level.getServer();
        return server == null ? level.getDayTime() : server.overworld().getDayTime();
    }

    /** One-based day for display, including negative time and multi-year worlds. */
    public static int day(Level level) {
        return dayAt(time(level));
    }

    public static int dayAt(long time) {
        return 1 + Math.floorMod(time, YEAR) / DAY;
    }

    public static Season season(Level level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD) return Season.NONE;
        return seasonAt(time(level), level.getBiome(pos).value().getBaseTemperature());
    }

    static boolean tropical(float base) {
        return base >= 0.9f;
    }

    private static boolean cold(float base) {
        return base <= 0.25f;
    }

    public static Season seasonAt(long time, float base) {
        int day = dayAt(time);
        if (tropical(base))
            return day > Season.DRY.lastDay && day <= Season.WET.lastDay ? Season.WET : Season.DRY;
        if (cold(base)) {
            if (day <= Season.LONG_WINTER.lastDay || day > Season.SHORT_SUMMER.lastDay) return Season.LONG_WINTER;
            return day <= Season.THAW.lastDay ? Season.THAW : Season.SHORT_SUMMER;
        }
        if (day <= Season.SPRING.lastDay) return Season.SPRING;
        if (day <= Season.SUMMER.lastDay) return Season.SUMMER;
        return day <= Season.AUTUMN.lastDay ? Season.AUTUMN : Season.WINTER;
    }

    /** Degrees Celsius relative to the local biome's baseline. No seasonal term outside the Overworld. */
    public static float offset(Level level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD) return 0;
        return offsetAt(time(level), level.getBiome(pos).value().getBaseTemperature());
    }

    public static float offsetAt(long time, float base) {
        return seasonalOffset(annualWave(time), base);
    }

    private static double annualWave(long time) {
        double phase = Math.floorMod(time, YEAR) / (double) YEAR;
        return Math.cos(2 * Math.PI * (phase - 0.375));
    }

    private static float seasonalOffset(double wave, float base) {
        return (float) ((tropical(base) ? 3 : cold(base) ? 14 : 10) * wave);
    }

    private static float cellAir(double wave, float base) {
        return 10 + base * 15 + seasonalOffset(wave, base);
    }

    // Use the unblended cell so a neighbouring biome cannot move the snow line.
    // Vanilla already accounts for altitude before this test runs.
    static boolean winterFlurries(long time, float base) {
        return cold(base) && seasonAt(time, base) == Season.LONG_WINTER && cellAir(annualWave(time), base) <= 0;
    }

    /**
     * Local air before sunlight, shelter, altitude and heat sources. Biome cells are
     * four blocks wide, centred at 4q + 2. Blend their temperatures, including each
     * cell's own seasonal amplitude, without moving the actual season or rain border.
     */
    public static float regionalAir(Level level, double x, double y, double z) {
        if (level.dimension() == Level.NETHER) {
            var feet = BlockPos.containing(x, y, z);
            var chunk = level.getChunkSource().getChunkNow(feet.getX() >> 4, feet.getZ() >> 4);
            return chunk != null && shelteredBasalt(chunk, feet) ? 35 : 43;
        }
        if (level.dimension() != Level.OVERWORLD)
            return 10 + level.getBiome(BlockPos.containing(x, y, z)).value().getBaseTemperature() * 15;

        double wave = annualWave(time(level));
        int firstX = QuartPos.fromBlock(Mth.floor(x - 2)) - 1;
        int firstZ = QuartPos.fromBlock(Mth.floor(z - 2)) - 1;
        int lowY = QuartPos.fromBlock(Mth.floor(y - 2));
        float vertical = (float) ((y - QuartPos.toBlock(lowY) - 2) / 4);
        double total = 0, weight = 0;
        // Four by four cells, two heights, at most four already-loaded chunks.
        for (int cx = QuartPos.toSection(firstX); cx <= QuartPos.toSection(firstX + 3); cx++) {
            for (int cz = QuartPos.toSection(firstZ); cz <= QuartPos.toSection(firstZ + 3); cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                int startX = Math.max(firstX, QuartPos.fromSection(cx));
                int endX = Math.min(firstX + 4, QuartPos.fromSection(cx + 1));
                int startZ = Math.max(firstZ, QuartPos.fromSection(cz));
                int endZ = Math.min(firstZ + 4, QuartPos.fromSection(cz + 1));
                for (int qx = startX; qx < endX; qx++) {
                    double wx = 8 - Math.abs(x - (QuartPos.toBlock(qx) + 2));
                    for (int qz = startZ; qz < endZ; qz++) {
                        double w = wx * (8 - Math.abs(z - (QuartPos.toBlock(qz) + 2)));
                        if (w == 0) continue;
                        float lower = chunk.getNoiseBiome(qx, lowY, qz).value().getBaseTemperature();
                        float upper = chunk.getNoiseBiome(qx, lowY + 1, qz).value().getBaseTemperature();
                        total += w * Mth.lerp(vertical, cellAir(wave, lower), cellAir(wave, upper));
                        weight += w;
                    }
                }
            }
        }
        return weight == 0 ? 19 : (float) (total / weight);
    }

    // A low blackstone vault shelters the smooth basalt path. Breaking the roof
    // removes the benefit; nearby exposed lava still contributes its usual heat.
    static boolean shelteredBasalt(ChunkAccess chunk, BlockPos feet) {
        return chunk.getBlockState(feet.below()).is(Blocks.SMOOTH_BASALT)
                && chunk.getBlockState(feet.above(3)).is(Blocks.BLACKSTONE);
    }
}
