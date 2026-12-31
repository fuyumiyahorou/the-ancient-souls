package dev.theancientsouls.world;

import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.RandomSupport;

/** An irregular recessed spring with a sealed clay bed and a shaded, dry outer bank. */
final class OasisBank {
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    // 1 is a shallow source above clay; 2 has a second source over the spring's deeper bed.
    private static final String[] POOL = {
        "..11...",
        ".11111.",
        "111111.",
        "1112211",
        ".112211",
        "..1111.",
        "...11.."
    };
    // Each offset uses the spring as (0, 0, 0). The second arm leans over the south bank.
    private static final int[][] LOGS = {
        {-3, 2, 3}, {-3, 3, 3}, {-3, 4, 3}, {-3, 5, 3},
        {-2, 5, 3}, {-1, 5, 3}, {-3, 5, 2}
    };

    private OasisBank() {}

    private static int depth(int x, int z, long variant) {
        if (Math.abs(x) > 3 || Math.abs(z) > 3) return 0;
        // Vary only the shallows, keeping both deep spring vents and the eastern ramp clear.
        if (x == -2 && z == 2 && (variant & 1) != 0) return 1;
        if (x == 3 && z == 1 && (variant & 2) != 0) return 0;
        if (x == 1 && z == -3 && (variant & 4) != 0) return 1;
        if (x == -1 && z == 3 && (variant & 8) != 0) return 1;
        char cell = POOL[z + 3].charAt(x + 3);
        return cell == '1' ? 1 : cell == '2' ? 2 : 0;
    }

    private static boolean shore(int x, int z, long variant) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++)
            if (depth(x + dx, z + dz, variant) > 0) return true;
        return false;
    }

    private static boolean grassPocket(int x, int z) {
        return x == -3 && z == -2 || x == 2 && z == 3;
    }

    private static boolean step(int x, int z) {
        return grassPocket(x, z) || x == -2 && z == -3 || (x == 3 || x == 4) && z == -2 || x == 3 && z == -1;
    }

    private static long variation(WorldGenLevel world, BlockPos spring) {
        return RandomSupport.mixStafford13(world.getSeed() ^ spring.asLong() ^ 0x4F4153495342414EL);
    }

    // The whole spring rotates as one layout, including ground samples and log axes.
    // A chunk has one orientation so the locator can check the second vent without a seed.
    private static Rotation turn(BlockPos spring) {
        long key = net.minecraft.world.level.ChunkPos.asLong(spring);
        return switch ((int) RandomSupport.mixStafford13(key) & 3) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    static BlockPos vent(BlockPos spring) {
        return spring.relative(turn(spring).rotate(Direction.EAST));
    }

    private static void put(WorldGenLevel world, BlockPos spring, int x, int y, int z, BlockState state) {
        if (Math.abs(x) > 5 || Math.abs(z) > 5 || y < -2 || y > 8)
            throw new IllegalArgumentException("Oasis block outside its bounded footprint");
        var rotation = turn(spring);
        BlockPos pos = spring.offset(new BlockPos(x,y,z).rotate(rotation));
        state = state.rotate(rotation);
        if ((pos.getX() >> 4) != (spring.getX() >> 4) || (pos.getZ() >> 4) != (spring.getZ() >> 4))
            throw new IllegalArgumentException("Oasis crossed its origin chunk");
        if (world.getBlockState(pos) != state) world.setBlock(pos, state, QUIET);
    }

    private static void put(WorldGenLevel world, BlockPos spring, int x, int y, int z, Block block) {
        put(world, spring, x, y, z, block.defaultBlockState());
    }

    private static Block sediment(BlockState original, int x, int z, long variant) {
        if (x == -3 && z == 3) return Blocks.COARSE_DIRT;
        if (grassPocket(x, z) || x == -2 && z == -3 || x == -2 && z == 3 || x == -3 && z == 2) return Blocks.GRASS_BLOCK;
        boolean red = original.is(Blocks.RED_SAND) || original.is(BlockTags.BADLANDS_TERRACOTTA);
        int vein = Math.floorMod(variant + x * 13 + z * 7 + x * z, 11);
        if (vein == 1 || vein == 8) return Blocks.GRAVEL;
        if (vein == 4) return red ? Blocks.RED_SANDSTONE : Blocks.SANDSTONE;
        return red ? Blocks.RED_SAND : Blocks.SAND;
    }

    /** The plot has already checked the eleven-by-eleven footprint and its support. */
    static void build(WorldGenLevel world, OasisPlot.Site site) {
        BlockPos spring = site.spring();
        long variant = variation(world, spring);
        Rotation rotation = turn(spring);

        // Shape all dry cells before placing water. Every source then faces a full solid wall
        // at its own Y and a natural, prechecked layer beneath the clay floor.
        for (int z = -4; z <= 4; z++) for (int x = -4; x <= 4; x++) {
            if (depth(x, z, variant) > 0) continue;
            boolean bush = x == 4 && z == -3 || x == -4 && z == -2 || x == 3 && z == 4;
            boolean branches = x == -4 && z == 0;
            boolean grove = x >= -3 && x <= -2 && z >= 2 && z <= 3;
            if (!step(x, z) && !grove && !bush && !branches && !shore(x, z, variant)) continue;
            var offset = new BlockPos(x,0,z).rotate(rotation);
            int old = site.ground(offset.getX(), offset.getZ()) - spring.getY();
            int target = step(x, z) ? 0 : 1;
            var original = world.getBlockState(spring.offset(offset).above(old));
            Block top = sediment(original, x, z, variant);
            if (bush) top = original.is(Blocks.RED_SAND) || original.is(BlockTags.BADLANDS_TERRACOTTA)
                ? Blocks.RED_SAND : Blocks.SAND;
            for (int y = old + 1; y > target; y--) put(world, spring, x, y, z, Blocks.AIR);
            for (int y = old + 1; y < target; y++) put(world, spring, x, y, z, Blocks.SANDSTONE);
            put(world, spring, x, target, z, top);
            if (bush) put(world, spring, x, target + 1, z, Blocks.DEAD_BUSH);
            if (branches) put(world, spring, x, target + 1, z, Materials.DRY_BRANCHES.get());
            if (grassPocket(x, z)) put(world, spring, x, target + 1, z, Blocks.SHORT_GRASS);
        }

        for (int z = -3; z <= 3; z++) for (int x = -3; x <= 3; x++) {
            int deep = depth(x, z, variant);
            if (deep <= 0) continue;
            var offset = new BlockPos(x,0,z).rotate(rotation);
            int old = site.ground(offset.getX(), offset.getZ()) - spring.getY();
            for (int y = old + 1; y > -deep; y--) put(world, spring, x, y, z, Blocks.AIR);
            Block bed = x == 0 && z == 0 ? Blocks.CLAY
                : x == 1 && z == 0 ? Blocks.CALCITE
                : Math.abs(x) + Math.abs(z) <= 2 ? Blocks.CLAY
                : Math.floorMod(variant + x * 5 + z * 3, 4) == 0
                    ? Blocks.GRAVEL : Blocks.SANDSTONE;
            put(world, spring, x, -deep, z, bed);
            if (deep == 2) put(world, spring, x, -1, z, Blocks.WATER);
            put(world, spring, x, 0, z, Blocks.WATER);
        }

        // An exposed drinking ramp to the east stays clear of vegetation.
        for (int h = 1; h <= 2 + ((variant >>> 21) & 1); h++)
            put(world, spring, -2, h, -3, Blocks.SUGAR_CANE);
        if ((variant & 16) != 0)
            put(world, spring, -3, 1, -2, Blocks.SUGAR_CANE);
        tree(world, spring, variant);
    }

    private static boolean log(int x, int y, int z) {
        for (int[] at : LOGS) if (at[0] == x && at[1] == y && at[2] == z) return true;
        return false;
    }

    private static int distanceToLog(int x, int y, int z) {
        int result = 7;
        for (int[] at : LOGS)
            result = Math.min(result, Math.abs(x - at[0]) + Math.abs(y - at[1]) + Math.abs(z - at[2]));
        return result;
    }

    private static void tree(WorldGenLevel world, BlockPos spring, long variation) {
        for (int[] at : LOGS) {
            Direction.Axis axis = at[0] == -3 ? Direction.Axis.Y : Direction.Axis.X;
            if (at[0] == -3 && at[2] == 2) axis = Direction.Axis.Z;
            put(world, spring, at[0], at[1], at[2],
                Blocks.ACACIA_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis));
        }
        // Fan the crown over the trunk as well as the forward branch.
        for (int z = 1; z <= 4; z++) for (int x = -5; x <= -3; x++) {
            int reach = Math.abs(z-2) + Math.abs(x+3);
            if (reach <= 2) leaf(world, spring, x, 5, z);
            if (reach <= 1 || reach == 2 && (variation & 32) != 0) leaf(world, spring, x, 6, z);
        }
        for (int z = 1; z <= 5; z++) for (int x = -3; x <= 1; x++) {
            int reach = Math.abs(x + 1) + Math.abs(z - 3);
            int bit = (x + 3) * 5 + z - 1;
            if (reach <= 3 && !(x == 1 && z == 1)
                    && (reach < 3 || (variation >>> bit & 3) != 0)) leaf(world, spring, x, 5, z);
            if (reach <= 2 && Math.floorMod(x + z + (int)(variation & 3), 3) != 0)
                leaf(world, spring, x, 6, z);
            if (reach <= 1 && x >= -2) leaf(world, spring, x, 4, z);
        }
    }

    private static void leaf(WorldGenLevel world, BlockPos spring, int x, int y, int z) {
        if (log(x, y, z)) return;
        int distance = distanceToLog(x, y, z);
        put(world, spring, x, y, z, Blocks.ACACIA_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.DISTANCE, Math.clamp(distance, 1, 6))
            .setValue(LeavesBlock.PERSISTENT, false));
    }
}
