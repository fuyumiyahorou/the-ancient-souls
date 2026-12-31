package dev.theancientsouls.survival;

import dev.theancientsouls.world.Climate;
import dev.theancientsouls.world.RainBands;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Effective air temperature before clothing. Body temperature still changes gradually in Survival. */
public final class ThermalExposure {
    private static final Predicate<BlockState> HOT = state ->
            CampfireBlock.isLitCampfire(state) || state.getFluidState().is(FluidTags.LAVA);

    private ThermalExposure() {}

    enum Cover { OPEN, CANOPY, ROOF, ENCLOSED, UNKNOWN }
    record Sample(float air, int heat, Cover cover, Biome.Precipitation weather) {}

    public static float environment(Player player) {
        return sample(player).air();
    }

    static Sample sample(Player player) {
        var level = player.level();
        var pos = player.blockPosition();
        float air = Climate.regionalAir(level, player.getX(), player.getY(), player.getZ());
        Cover cover = Cover.UNKNOWN;
        var weather = Biome.Precipitation.NONE;
        if (level.dimension() == Level.OVERWORLD) {
            air -= Math.max(0, pos.getY() - 80) * .09f;
            cover = cover(level,pos);
            if (cover == Cover.OPEN) weather = precipitation(level,pos);
            air = shelter(level, air, cover, weather);
        }
        if (player.isInWater()) air -= 12;
        if (player.isSprinting()) air += 4;
        if (player.isOnFire()) air += 18;
        int heat = heat(level, pos);
        return new Sample(air + heat, heat, cover, weather);
    }

    static float shelter(Level level, BlockPos pos, float air) {
        var cover = cover(level,pos);
        return shelter(level,air,cover,cover == Cover.OPEN ? precipitation(level,pos) : Biome.Precipitation.NONE);
    }

    private static float shelter(Level level, float air, Cover cover, Biome.Precipitation weather) {
        return switch (cover) {
            case ENCLOSED -> Mth.lerp(.86f, air, 19f);
            case ROOF -> Mth.lerp(.35f, air, 19f);
            case CANOPY -> Mth.lerp(.25f, air, 19f) - (level.isDay() ? 0 : 4);
            case OPEN -> air - (weather == Biome.Precipitation.NONE ? 0 : 6) + (level.isDay() ? 4 : -5);
            case UNKNOWN -> air;
        };
    }

    // Water at the player's feet alone is not a roof. A roof below leaves takes precedence.
    static Cover cover(Level level, BlockPos pos) {
        int x = pos.getX(), z = pos.getZ();
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return Cover.UNKNOWN;
        int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        if (top > pos.getY()) {
            if (enclosed(level,pos)) return Cover.ENCLOSED;
            int roof = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (roof > pos.getY() && chunk.getBlockState(pos.atY(roof)).canOcclude()) return Cover.ROOF;
            if (top > roof) return Cover.CANOPY;
            if (!level.canSeeSky(pos)) return Cover.ROOF;
        }
        return Cover.OPEN;
    }

    // A glass roof can pass skylight but still intercept precipitation. Never load a chunk to collect rain.
    static boolean interceptsRain(Level level,BlockPos pos) {
        var chunk=level.getChunkSource().getChunkNow(pos.getX() >> 4,pos.getZ() >> 4);
        return chunk==null || chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,pos.getX(),pos.getZ()) >= pos.getY()
                || !level.canSeeSky(pos);
    }

    static Biome.Precipitation precipitation(Level level, BlockPos pos) {
        if (!level.isRaining() || level.dimension()!=Level.OVERWORLD || interceptsRain(level,pos))
            return Biome.Precipitation.NONE;
        var biome=level.getBiome(pos).value();
        return RainBands.local(level,biome,pos,biome.getPrecipitationAt(pos));
    }

    private static final Direction[] FACES = Direction.values();
    private static final int WIDTH = 11, AREA = WIDTH * WIDTH, HEIGHT = 6;

    // Flood only the air connected to the player's feet. Crossing any boundary, including
    // an unknown chunk or an opening below the floor, fails closed to ordinary roof shade.
    static boolean enclosed(Level level, BlockPos pos) {
        var source = level.getChunkSource();
        var view = new LoadedTerrain(level);
        var cell = new BlockPos.MutableBlockPos();
        var visited = new boolean[AREA * HEIGHT];
        var queue = new int[visited.length];
        int end = 1;
        queue[0] = AREA / 2;
        visited[queue[0]] = true;
        var chunk = source.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        for (int head = 0; head < end; head++) {
            int id = queue[head];
            for (var dir : FACES) {
                int x = id % WIDTH + dir.getStepX(), z = id % AREA / WIDTH + dir.getStepZ();
                int y = id / AREA + dir.getStepY();
                if (x < 0 || z < 0 || x >= WIDTH || z >= WIDTH || y >= HEIGHT) return false;
                int index = y * AREA + z * WIDTH + x;
                if (y >= 0 && visited[index]) continue;
                if (y >= 0) visited[index] = true;
                cell.setWithOffset(pos, x - WIDTH/2, y, z - WIDTH/2);
                if (level.isOutsideBuildHeight(cell)) return false;
                int cx = cell.getX() >> 4, cz = cell.getZ() >> 4;
                if (chunk == null || chunk.getPos().x != cx || chunk.getPos().z != cz)
                    chunk = source.getChunkNow(cx, cz);
                if (chunk == null) return false;
                var state = chunk.getBlockState(cell);
                if (!state.isAir() && !state.is(BlockTags.LEAVES)
                        && (state.getBlock() instanceof DoorBlock ? !state.getValue(DoorBlock.OPEN)
                        : state.isCollisionShapeFullBlock(view,cell))) continue;
                if (y < 0) return false;
                queue[end++] = index;
            }
        }
        return true;
    }

    // Only intervening collisions count. The campfire's own shape must not block
    // its heat, nor should a player standing in a partial block lose all warmth.
    private static boolean exposed(Level level, BlockPos pos, BlockPos source) {
        var from = pos.getCenter();
        var to = source.getCenter();
        return BlockGetter.traverseBlocks(from, to, new LoadedTerrain(level), (view, cell) -> {
            if (cell.equals(pos) || cell.equals(source)) return null;
            var state = view.getBlockState(cell);
            if (state.isAir()) return null;
            return state.getCollisionShape(view, cell).clip(from, to, cell) == null ? null : Boolean.FALSE;
        }, view -> Boolean.TRUE);
    }

    /**
     * Nearest exposed heat source in the original 7 x 5 x 7 Manhattan search.
     * At most four loaded chunks and two sections per chunk. A palette may retain an
     * extinguished fire's old state, so a positive match always requires a live block.
     */
    static int heat(Level level, BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        int low = Math.max(y - 2, level.getMinBuildHeight());
        int high = Math.min(y + 2, level.getMaxBuildHeight() - 1);
        if (low > high) return 0;
        int nearest = 7;
        var source = level.getChunkSource();
        for (int cx = (x - 3) >> 4; cx <= (x + 3) >> 4; cx++) {
            for (int cz = (z - 3) >> 4; cz <= (z + 3) >> 4; cz++) {
                var chunk = source.getChunkNow(cx, cz);
                if (chunk == null) continue;
                int minX = Math.max(x - 3, cx * 16), maxX = Math.min(x + 3, cx * 16 + 15);
                int minZ = Math.max(z - 3, cz * 16), maxZ = Math.min(z + 3, cz * 16 + 15);
                for (int cy = low >> 4; cy <= high >> 4; cy++) {
                    var section = chunk.getSection(chunk.getSectionIndexFromSectionY(cy));
                    if (section.hasOnlyAir() || !section.maybeHas(HOT)) continue;
                    int minY = Math.max(low, cy * 16), maxY = Math.min(high, cy * 16 + 15);
                    for (int by = minY; by <= maxY; by++) for (int bx = minX; bx <= maxX; bx++) {
                        int distance = Math.abs(bx - x) + Math.abs(by - y);
                        int reach = nearest - distance - 1;
                        if (reach < 0) continue;
                        for (int bz = Math.max(minZ, z - reach); bz <= Math.min(maxZ, z + reach); bz++) {
                            int range = distance + Math.abs(bz - z);
                            if (range >= nearest || !HOT.test(section.getBlockState(bx & 15, by & 15, bz & 15))) continue;
                            if (range == 0) return 21;
                            if (range == 1 || exposed(level, pos, new BlockPos(bx, by, bz))) nearest = range;
                        }
                    }
                }
            }
        }
        return 21 - 3 * nearest;
    }
}
