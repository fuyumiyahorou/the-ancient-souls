package dev.theancientsouls.world;

import static net.minecraft.world.level.block.Blocks.*;

import dev.theancientsouls.materials.Materials;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;

/** Last decoration in Great Ranges. Read only the center chunk and commit one fully checked cut. */
final class TrailCave {
    static boolean place(WorldGenLevel level, ChunkAccess chunk) {
        if (!(level instanceof WorldGenRegion region) || region.getLevel().dimension() != Level.OVERWORLD
                || !region.getCenter().equals(chunk.getPos())) return false;
        long seed = region.getSeed();
        var pos = chunk.getPos();
        if (!candidate(seed, pos, true) || !fresh(chunk)) return false;
        int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 8, 8);
        var biome = chunk.getNoiseBiome(QuartPos.fromBlock(pos.getMiddleBlockX()),
                QuartPos.fromBlock(top), QuartPos.fromBlock(pos.getMiddleBlockZ()));
        if (!sheltered(biome) && !candidate(seed, pos, false)) return false;
        long bits = RandomSupport.mixStafford13(seed ^ pos.toLong());
        var plan = survey(chunk, bits, biome);
        if (plan == null) return false;
        plan.changes.forEach((p, b) -> region.setBlock(p, b.defaultBlockState(),
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
        return true;
    }

    static boolean fresh(ChunkAccess chunk) {
        return !chunk.isUpgrading() && chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                && !chunk.hasAnyStructureReferences() && chunk.getBlockEntitiesPos().isEmpty()
                && chunk.getAllStarts().values().stream().noneMatch(s -> s.isValid());
    }

    static boolean sheltered(Holder<Biome> biome) {
        return biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_JUNGLE)
                || biome.is(BiomeTags.IS_TAIGA) || biome.value().getBaseTemperature() < .15f;
    }

    // Keep the original candidate. In woods and snow, independently jitter one in
    // each of the other three quadrants. No neighboring chunk or biome lookups.
    static boolean candidate(long seed, ChunkPos pos, boolean extra) {
        long bits = RandomSupport.mixStafford13(seed ^ ChunkPos.asLong(pos.x >> 2, pos.z >> 2) ^ 0x545241494c434156L);
        int cell = (pos.x & 3) | (pos.z & 3) << 2;
        int quadrant = cell & 10;
        if ((bits & 10) == quadrant) return (bits & 15) == cell;
        return extra && ((bits >>> (4 + 2 * quadrant)) & 5) == (cell & 5);
    }

    record Site(ChunkPos center, int y, int turn, int offset) {
        BlockPos at(int x, int z, int depth) {
            z += offset;
            if (turn >= 4) z = 15 - z;
            return switch (turn & 3) {
                case 0 -> center.getBlockAt(x, y - depth, z);
                case 1 -> center.getBlockAt(15 - z, y - depth, x);
                case 2 -> center.getBlockAt(15 - x, y - depth, 15 - z);
                default -> center.getBlockAt(z, y - depth, 15 - x);
            };
        }
    }

    static TrailCave survey(ChunkAccess chunk, long bits, Holder<Biome> biome) {
        var plan = survey(chunk, bits, 0);
        if (!sheltered(biome) || biome.value().getBaseTemperature() < .15f) return plan;
        if (plan == null) plan = survey(chunk, bits, 4);
        if (plan != null) plan.widenBend(bits);
        return plan;
    }

    // Widen one side of the lower bend in intact stone only. Never change the
    // treads, the outer mouth or an existing void, even on a steep hillside.
    private void widenBend(long bits) {
        int length = 2 + (int) ((bits >>> 8) & 1);
        for (int z = 10; z > 10 - length; --z) {
            var floor = site.at(13, z, Math.min(z + 3, 12));
            for (int h = 0; h <= 4; ++h) {
                var p = floor.above(h);
                if (!chunk.getBlockState(p).is(BlockTags.BASE_STONE_OVERWORLD)
                        || !chunk.getBlockState(site.at(14, z, Math.min(z + 3, 12)).above(h))
                            .is(BlockTags.BASE_STONE_OVERWORLD) || !dry(p)) return;
            }
            for (int h = 1; h <= 3; ++h) changes.put(floor.above(h), CAVE_AIR);
        }
    }

    private static TrailCave survey(ChunkAccess chunk, long bits, int firstTurn) {
        TrailCave fallback = null;
        for (int i = 0; i < 12; ++i) {
            int turn = firstTurn + (((int) bits + i) & 3);
            int offset = i < 4 ? 0 : i < 8 ? -1 : 1;
            var start = new Site(chunk.getPos(), 0, turn, offset).at(3, 4, 0);
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, start.getX(), start.getZ());
            while (y >= 60 && soft(chunk.getBlockState(start.atY(y)))) --y;
            if (y < 60 || y + 5 >= chunk.getMaxBuildHeight()) continue;
            var plan = new TrailCave(chunk, new Site(chunk.getPos(), y, turn, offset));
            if (!plan.trace()) continue;
            if (plan.connected) return plan;
            if (fallback == null) fallback = plan;
        }
        return fallback;
    }

    final Site site;
    final Map<BlockPos, Block> changes = new LinkedHashMap<>();
    private final ChunkAccess chunk;
    boolean connected;

    TrailCave(ChunkAccess chunk, Site site) {
        this.site = site;
        this.chunk = chunk;
    }

    private static boolean soft(BlockState s) {
        return s.is(SNOW) || s.is(SHORT_GRASS) || s.is(FERN) || s.is(DEAD_BUSH)
                || s.is(Materials.DRY_BRANCHES.get()) || s.is(Materials.LOOSE_STONES.get());
    }

    private boolean ground(BlockPos p) {
        var s = chunk.getBlockState(p);
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(GRASS_BLOCK) || s.is(DIRT)
                || s.is(PODZOL) || s.is(COARSE_DIRT) || s.is(MYCELIUM) || s.is(SNOW_BLOCK)
                || s.is(GRAVEL) || s.is(SAND) || s.is(RED_SAND) || s.is(SANDSTONE)
                || s.is(RED_SANDSTONE) || s.is(TERRACOTTA) || s.is(CALCITE) || s.is(TUFF);
    }

    private boolean dry(BlockPos p) {
        for (Direction d : Direction.values()) {
            var neighbor = chunk.getBlockState(p.relative(d));
            if (!neighbor.getFluidState().isEmpty() || neighbor.hasBlockEntity()
                    || neighbor.is(ICE) || neighbor.is(FROSTED_ICE) || neighbor.is(BlockTags.LOGS)) return false;
        }
        return true;
    }

    // Reject water (including waterlogged neighbors), fragile ceilings and non-terrain blocks.
    private boolean cut(BlockPos floor) {
        if (!ground(floor)) return false;
        for (int h = 1; h <= 3; ++h) {
            var p = floor.above(h);
            var state = chunk.getBlockState(p);
            if (!dry(p)) return false;
            if (state.isAir()) continue;
            if (!soft(state) && !ground(p)) return false;
            changes.put(p, CAVE_AIR);
        }
        var ceiling = floor.above(4);
        var roof = chunk.getBlockState(ceiling);
        if (roof.is(SAND) || roof.is(RED_SAND) || roof.is(GRAVEL)) {
            if (!dry(ceiling)) return false;
            changes.put(ceiling, roof.is(GRAVEL) ? STONE : roof.is(SAND) ? SANDSTONE : RED_SANDSTONE);
        } else if (soft(roof)) {
            if (!dry(ceiling)) return false;
            changes.put(ceiling, AIR);
        } else if (!roof.isAir() && !ground(ceiling)) return false;
        return true;
    }

    private boolean open(BlockPos p) {
        return ground(p) && chunk.getBlockState(p.above()).isAir() && chunk.getBlockState(p.above(2)).isAir();
    }

    private boolean approach(int z) {
        for (int dy = -1; dy <= 1; ++dy) {
            var p = site.at(1, z, dy);
            if (ground(p) && (chunk.getBlockState(p.above()).isAir() || soft(chunk.getBlockState(p.above())))
                    && chunk.getBlockState(p.above(2)).isAir() && chunk.getBlockState(p.above(3)).isAir()) return true;
        }
        return false;
    }

    private boolean mouth() {
        // Include the apron so snow and grass never block the first step.
        if (!cut(site.at(2, 4, 0)) || !cut(site.at(2, 5, 0))) return false;
        if (!approach(4) && !approach(5)) return false;
        var base = site.at(3, 3, 0);
        if (!ground(base) || !dry(base)) return false;
        for (int h = 1; h <= 3; ++h) {
            var p = base.above(h);
            var state = chunk.getBlockState(p);
            if (!dry(p) || (!state.isAir() && !soft(state))) return false;
            changes.put(p, h == 3 ? ANDESITE : COBBLESTONE);
        }
        return true;
    }

    boolean trace() {
        if (!mouth()) return false;
        // Two wide with level corner landings. Three air blocks clear jumping back uphill.
        for (int x = 3; x <= 12; ++x)
            for (int z = 4; z <= 5; ++z)
                if (!cut(site.at(x, z, Math.min(x - 3, 8)))) return false;
        for (int z = 6; z <= 11; ++z)
            for (int x = 11; x <= 12; ++x)
                if (!cut(site.at(x, z, Math.min(z + 3, 12)))) return false;
        for (int x = 10; x >= 3; --x) {
            int depth = 23 - x;
            if (!cut(site.at(x, 10, depth)) || !cut(site.at(x, 11, depth))) return false;
            // Require at least two pre-existing dry steps into an underground void.
            for (int z = 10; z <= 11; ++z) {
                int dz = z == 10 ? -1 : 1;
                if ((open(site.at(x, z + dz, depth)) && open(site.at(x, z + 2 * dz, depth)))
                        || (open(site.at(x - 1, z, depth)) && open(site.at(x - 2, z, depth)))) {
                    connected = true;
                    return true;
                }
            }
        }
        // No accessible cave here. Widen the lowest landing into a dry prospecting room.
        for (int x = 2; x <= 3; ++x)
            for (int z = 9; z <= 12; ++z)
                if (!cut(site.at(x, z, 20))) return false;
        return true;
    }
}

