package dev.theancientsouls.landmarks;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.landmarks.DrakeDen.SurfaceReason;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.Tags;

import static net.minecraft.world.level.block.Blocks.*;

/** A clipped 11x11 rock shelf or a 13x13 cavern. The perimeter stays inside its own chunk. */
final class DenLayout {
    private final WorldGenLevel world;
    private final BlockPos nest;
    private final boolean deep;
    private final int radius;
    private final RandomSource random;
    private final byte[][] clearance = new byte[13][13];
    private BlockPos obstacle;

    DenLayout(WorldGenLevel world, BlockPos nest, boolean deep) {
        this.world = world;
        this.nest = nest;
        this.deep = deep;
        radius = deep ? 6 : 5;
        random = RandomSource.create(world.getSeed() ^ nest.asLong());
    }

    static boolean cover(BlockState state) {
        return cover(state, false);
    }

    private static boolean cover(BlockState state, boolean deep) {
        // SurfaceForage runs during vegetation, before the shelf. Only its two single-block
        // piles are disposable here. Fallen timber and underground obstructions stay protected.
        if (!deep && (state.is(Materials.LOOSE_STONES.get()) || state.is(Materials.DRY_BRANCHES.get())))
            return !state.hasBlockEntity() && state.getFluidState().isEmpty() && !state.is(Tags.Blocks.ORES);
        return state.is(SNOW) || state.is(SHORT_GRASS) || state.is(TALL_GRASS) || state.is(FERN)
            || state.is(LARGE_FERN) || state.is(BlockTags.FLOWERS);
    }

    static boolean ground(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(DIRT) || state.is(COARSE_DIRT)
            || state.is(GRASS_BLOCK) || state.is(PODZOL) || state.is(GRAVEL) || state.is(SNOW_BLOCK)
            || state.is(RED_SAND) || state.is(SAND) || state.is(BlockTags.BADLANDS_TERRACOTTA);
    }

    private boolean pool(int x, int z) {
        return x == -3 && z == 0 || deep && (x == -4 && z == 0 || x == -3 && z == -1);
    }

    private boolean inside(int x, int z) {
        return Math.max(Math.abs(x), Math.abs(z)) <= radius && Math.abs(x) + Math.abs(z) <= 2 * radius - 3;
    }

    // Lava can probe two steps up and one more block sideways for fuel. Do not clear
    // nearby trees or combustible blocks. Only ground cover inside the shelf is removed.
    private BlockPos ventFuel() {
        var cursor = new BlockPos.MutableBlockPos();
        for (int x = -6; x <= 0; x++) for (int z = -3; z <= 3; z++) for (int y = -2; y <= 1; y++) {
            var state = world.getBlockState(cursor.setWithOffset(nest, x, y, z));
            if (state.isAir() || inside(x, z) && cover(state)) continue;
            if (state.is(BlockTags.LOGS) || state.is(BlockTags.LEAVES) || state.ignitedByLava(world, cursor, Direction.UP)) return cursor;
        }
        return null;
    }

    BlockPos obstacle() { return obstacle; }

    private SurfaceReason reject(SurfaceReason reason, BlockPos at) {
        obstacle = at.immutable();
        return reason;
    }

    /** Validate the entire excavation before placing anything. Leave floor veins intact and
     * lower the vault under exposed ore instead of cutting through it. */
    SurfaceReason validate() {
        obstacle = null;
        var low = nest.offset(-radius, -3, -radius);
        var high = nest.offset(radius, deep ? 6 : 3, radius);
        if (world.isOutsideBuildHeight(low)) return reject(SurfaceReason.BUILD_HEIGHT, low);
        if (world.isOutsideBuildHeight(high)) return reject(SurfaceReason.BUILD_HEIGHT, high);
        if (!world.ensureCanWrite(low)) return reject(SurfaceReason.WRITE_BOUNDS, low);
        if (!world.ensureCanWrite(high)) return reject(SurfaceReason.WRITE_BOUNDS, high);
        if (!world.getWorldBorder().isWithinBounds(low)) return reject(SurfaceReason.WORLD_BORDER, low);
        if (!world.getWorldBorder().isWithinBounds(high)) return reject(SurfaceReason.WORLD_BORDER, high);
        if (!deep) {
            var fuel = ventFuel();
            if (fuel != null) return reject(SurfaceReason.FIRE_RISK, fuel);
        }
        var cursor = new BlockPos.MutableBlockPos();
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            if (!inside(x, z)) continue;
            if (!deep) {
                var bearing = cursor.setWithOffset(nest, x, -3, z);
                if (!world.getBlockState(bearing).isFaceSturdy(world, bearing, Direction.UP))
                    return reject(SurfaceReason.NO_SUPPORT, bearing);
                // Reject overhanging branches even when the trunk stands outside the den.
                int top = world.getHeight(Heightmap.Types.WORLD_SURFACE, nest.getX() + x, nest.getZ() + z);
                for (int y = 4; y <= 12 && nest.getY() + y < top; y++) {
                    var state = world.getBlockState(cursor.setWithOffset(nest, x, y, z));
                    if (!state.isAir()) return reject(ground(state) ? SurfaceReason.SLOPE : SurfaceReason.OVERHEAD, cursor);
                }
            }
            int edge = Math.max(Math.abs(x), Math.abs(z));
            int height = deep ? (edge <= 3 ? 6 : edge <= 5 ? 5 : 4) : 3;
            for (int y = -2; y < height; y++) {
                var state = world.getBlockState(cursor.setWithOffset(nest, x, y, z));
                if (state.hasBlockEntity()) return reject(SurfaceReason.BLOCK_ENTITY, cursor);
                if (!state.getFluidState().isEmpty()) return reject(SurfaceReason.FLUID, cursor);
                if (state.isAir() || cover(state, deep)) {
                    // No more than two layers of fill above a descending bank.
                    if (y == -2 && !ground(world.getBlockState(cursor.below())))
                        return reject(SurfaceReason.UNSTABLE_FILL, cursor.below());
                    continue;
                }
                if (state.is(Tags.Blocks.ORES)) {
                    if (y < 0 && !pool(x, z)) continue;
                    if (!deep || y < 3) return reject(SurfaceReason.ORE, cursor);
                    height = y;
                    break;
                }
                if (!ground(state)) return reject(SurfaceReason.NON_TERRAIN, cursor);
                if (!deep && y >= 2) return reject(SurfaceReason.SLOPE, cursor);
            }
            if (pool(x, z) && !ground(world.getBlockState(cursor.setWithOffset(nest, x, -3, z))))
                return reject(SurfaceReason.POOL_BASE, cursor);
            var roof = world.getBlockState(cursor.setWithOffset(nest, x, height, z));
            if (roof.getBlock() instanceof FallingBlock) return reject(SurfaceReason.FALLING_ROOF, cursor);
            if (!roof.getFluidState().isEmpty()) return reject(SurfaceReason.FLUID, cursor);
            if (!deep && !roof.isAir()) return reject(SurfaceReason.COVERED, cursor);
            clearance[x + 6][z + 6] = (byte)height;
        }
        return SurfaceReason.FITS;
    }

    private void put(int x, int y, int z, Block block) {
        world.setBlock(nest.offset(x, y, z), block.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private int heightAt(int x, int z) {
        return clearance[x + 6][z + 6];
    }

    // Called after validation. Surface roofs are already air at y + 3. In a vault a vein
    // can lower the ceiling to three blocks. Never mine it to fit the 3.55-block adult.
    boolean roomForAdult(Direction facing) {
        if (!deep) return true;
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++)
            if (heightAt(x, z) < 4) return false;
        // The raised head reaches past the hitbox. The trailing tail stays low.
        int dx = facing.getStepX(), dz = facing.getStepZ();
        for (int d = 3; d <= 5; d++) for (int side = -1; side <= 1; side++)
            if (heightAt(dx * d - dz * side, dz * d + dx * side) < 4) return false;
        return true;
    }

    private Block floor(int x, int z) {
        int edge = Math.max(Math.abs(x), Math.abs(z));
        if (x == -3 && Math.abs(z) <= 2 || deep && x == -4 && Math.abs(z) == 1) return MAGMA_BLOCK;
        if (edge <= 2) return x * x + z * z <= 3 ? BROWN_TERRACOTTA : TUFF;
        if (edge == radius && random.nextInt(3) != 0) return SMOOTH_BASALT;
        if (x + z == -3 || x - z == 2 || random.nextInt(4) == 0) return BLACKSTONE;
        return random.nextBoolean() ? TUFF : DEEPSLATE;
    }

    private Block markedFloor(int x, int z, boolean inhabited) {
        // Draw the usual rock first so marks never change later terrain rolls or the barrel.
        Block rock = floor(x, z);
        if (deep || !inhabited || z < 3 || Math.abs(x) > 2) return rock;
        // Three scorched landing tracks on a fan of pale ash. The middle toe reaches the lip.
        if (x == 0 || Math.abs(x) == 2 && z < 5) return BLACKSTONE;
        return TUFF;
    }

    void place(boolean inhabited) {
        for (int x = -radius; x <= radius; x++) for (int z = -radius; z <= radius; z++) {
            int height = heightAt(x, z);
            if (height == 0) continue;
            var foundation = world.getBlockState(nest.offset(x, -2, z));
            if (foundation.isAir() || cover(foundation, deep) || foundation.getBlock() instanceof FallingBlock) put(x, -2, z, TUFF);
            if (!world.getBlockState(nest.offset(x, -1, z)).is(Tags.Blocks.ORES))
                put(x, -1, z, pool(x, z) ? AIR : markedFloor(x, z, inhabited));
            for (int y = 0; y < height; y++) {
                if (!world.isEmptyBlock(nest.offset(x, y, z))) put(x, y, z, AIR);
            }
        }
        // Recessed magma fissure. Its solid lip confines the first upward lava fire probe
        // to the shaft. Even the second probe only reaches bare stone, away from the cache.
        for (int x = -4; x <= -3; x++) for (int z = -1; z <= 0; z++) {
            if (pool(x, z)) {
                put(x, -3, z, BLACKSTONE);
                put(x, -2, z, LAVA);
            }
        }
        for (int side : new int[]{-1, 1}) {
            pillar(-4, 2 * side, side < 0 ? 3 : 2);
            if (deep) pillar(-5, 2 * side, heightAt(-5, 2 * side));
        }
        // Bend the spine around the north lane. The head and tail have three clear
        // columns across the full eleven-block length in either resting orientation.
        horizontal(2, 0, -4, BONE_BLOCK, Direction.Axis.Z);
        for (int x = 2; x <= 4; x++) {
            horizontal(x, 0, -3, BONE_BLOCK, Direction.Axis.X);
            if (x == 2 || x == 4) put(x, 1, -3, BONE_BLOCK);
        }
        if (deep) vault();
        else shelf();
        // Reach the barrel from the east without crossing the drake's central 5x5.
        cacheCrest(inhabited);
        var at = DrakeDen.supplies(nest);
        world.setBlock(at, BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.EAST), Block.UPDATE_CLIENTS);
        if (world.getBlockEntity(at) instanceof BarrelBlockEntity barrel) {
            barrel.getPersistentData().putString(DrakeDen.MARKER, deep ? "deep" : "surface");
            barrel.setItem(5, new ItemStack(Items.RAW_COPPER, 1 + random.nextInt(3)));
            barrel.setItem(12, new ItemStack(Items.BONE, 1 + random.nextInt(2)));
            if (deep) barrel.setItem(16, new ItemStack(Items.RAW_IRON, 1 + random.nextInt(2)));
            if (deep || random.nextBoolean()) barrel.setItem(20, Equipment.guard(deep ? "bronze" : "copper"));
            barrel.setChanged();
        }
    }

    // Two wind-worn ridges curl around the western vent. The low southern end leaves
    // the approach open. The north ridge rises only to the validated three-block limit.
    private void shelf() {
        pillar(-5, -2, 1);
        pillar(-4, -3, 2);
        pillar(-3, -3, 3);
        pillar(-3, -4, 2);
        pillar(-2, -4, 2);
        pillar(-2, -5, 1);
        pillar(-4, 3, 1);
        pillar(-3, 3, 2);
        pillar(-3, 4, 1);
        // A split red basalt horn above the vent, visible from the downhill approach.
        // The shelf's y+3 crown is validated as air. Keep the central flight lane untouched.
        put(-4, 1, -2, RED_TERRACOTTA);
        put(-4, 2, -2, RED_TERRACOTTA);
        put(-4, 3, -2, RED_SANDSTONE);
        put(-4, 1, 2, RED_TERRACOTTA);
        put(-4, 2, 2, RED_SANDSTONE);
        // A weathered pelvis and ribs opposite the vent. Keep the cache
        // approach and the three-column flight lanes completely unobstructed.
        put(3,1,-3,BROWN_TERRACOTTA);
        horizontal(3,2,-3,BONE_BLOCK,Direction.Axis.X);
        put(4,2,-3,BONE_BLOCK);
        horizontal(4,2,-2,BONE_BLOCK,Direction.Axis.Z);
        put(4,0,-2,TUFF);
        put(4,1,-2,SMOOTH_BASALT);
        pillar(-2,4,1);
        put(-2,1,4,RED_TERRACOTTA);
        put(-3,1,4,SMOOTH_RED_SANDSTONE_SLAB);
    }

    private void vault() {
        put(2, 2, -3, BONE_BLOCK);
        horizontal(2, 2, -4, BONE_BLOCK, Direction.Axis.Z);
        pillar(4, -4, heightAt(4, -4));
        pillar(4, -5, 2);
        pillar(-4, -4, heightAt(-4, -4));
        pillar(-3, -4, 3);
        pillar(-2, -4, 2);
        // The exposed hot seam stays capped, off the walkable floor and away from the barrel.
        put(-5, 1, -2, MAGMA_BLOCK);
        put(-4, 1, -4, MAGMA_BLOCK);
        put(-3, 1, -4, BROWN_TERRACOTTA);
        // Exposed layers where a vent has broken through the south wall.
        for (int x=-4;x<=-2;x++) {
            int z=x==-4?4:5;
            pillar(x,z,Math.min(heightAt(x,z),x==-3?4:3));
            put(x,1,z,x==-3?RED_TERRACOTTA:BROWN_TERRACOTTA);
        }
        for (int z=2;z<=4;z++) {
            int height=Math.min(heightAt(-4,z),4);
            if (height>=4) horizontal(-4,3,z,BASALT,Direction.Axis.Z);
        }
        pillar(-4,3,3);
        put(-4,1,3,RED_TERRACOTTA);

        // Never lower the span into an adult's headroom. A low vein leaves a broken rib.
        for (int x = -3; x <= 2; x++) if (heightAt(x, -4) < 5) return;
        put(-3, 3, -4, BASALT);
        put(2, 3, -4, BONE_BLOCK);
        for (int x = -3; x <= 2; x++) horizontal(x, 4, -4, x < 0 ? BASALT : BONE_BLOCK, Direction.Axis.X);
    }

    // A record of the original nest, never a live population indicator. Empty sites have
    // a missing prong and a snapped one lying across the southern stump.
    private void cacheCrest(boolean inhabited) {
        // Turn the fork around the southwest corner of the cache, clear of the east lane.
        pillar(3, 2, 3);
        pillar(2, 3, inhabited ? 2 : 1);
        pillar(3, 3, inhabited ? 3 : 2);
        if (inhabited) {
            put(3, 2, 2, BONE_BLOCK);
            put(2, 2, 3, BONE_BLOCK);
        } else {
            horizontal(3, 1, 3, BONE_BLOCK, Direction.Axis.Z);
        }
    }

    private void horizontal(int x, int y, int z, Block material, Direction.Axis axis) {
        world.setBlock(nest.offset(x, y, z), material.defaultBlockState()
            .setValue(RotatedPillarBlock.AXIS, axis), Block.UPDATE_CLIENTS);
    }

    private void pillar(int x, int z, int height) {
        for (int y = 0; y < height; y++) put(x, y, z, y == height - 1 ? SMOOTH_BASALT : BASALT);
    }
}
