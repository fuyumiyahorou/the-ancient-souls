package dev.theancientsouls.food;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static net.minecraft.world.level.block.SweetBerryBushBlock.AGE;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BerryHarvestTests {
    private static final String BATCH = "berry_harvest";
    private static final long SUMMER = 40L * 24000, WINTER = 96L * 24000;

    private static BlockPos plot(GameTestHelper test, int age) {
        var pos = test.absolutePos(new BlockPos(2, 1, 2));
        test.getLevel().setBlock(pos.below(), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
        test.getLevel().setBlock(pos, Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(AGE, age), Block.UPDATE_CLIENTS);
        return pos;
    }

    private static CompoundTag record(ServerLevel level, BlockPos pos) {
        var tag = level.getChunkAt(pos).writeAttachmentsToNBT(level.registryAccess());
        String key = Integer.toString(pos.getY() << 8 | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
        return tag == null ? new CompoundTag() : tag.getCompound(TheAncientSouls.MOD_ID + ":crop_seasons")
            .getCompound(key).copy();
    }

    private static int collect(ServerLevel level, BlockPos pos) {
        int count = 0;
        for (var drop : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.25))) {
            if (!drop.isAlive() || !drop.getItem().is(Items.SWEET_BERRIES)) continue;
            count += drop.getItem().getCount();
            drop.discard();
        }
        return count;
    }

    private static BlockHitResult hit(BlockPos pos) {
        return new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
    }

    private static void pick(GameTestHelper test, Player player, BlockPos pos, long seed) {
        var level = test.getLevel();
        var state = level.getBlockState(pos);
        var saved = record(level, pos);
        level.random.setSeed(seed);
        int count = (state.getValue(AGE) == 3 ? 2 : 1) + level.random.nextInt(2);
        if (!saved.isEmpty()) {
            int edible = (count - 1) * saved.getInt("percent");
            count = 1 + Math.max(1, edible / 100 + (saved.getInt("roll") < edible % 100 ? 1 : 0));
        }
        level.random.setSeed(seed);
        test.assertTrue(state.useWithoutItem(level, player, hit(pos)).consumesAction(), "berry picking did not succeed");
        test.assertTrue(level.getBlockState(pos).getValue(AGE) == 1 && record(level, pos).isEmpty(),
            "picking kept a stale season or failed to reset the bush");
        int actual = collect(level, pos);
        test.assertTrue(actual == count, "berry yield expected " + count + " got " + actual);
        state.useWithoutItem(level, player, hit(pos));
        test.assertTrue(collect(level, pos) == 0, "stale picking duplicated berries");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void maturePickAndRegrowth(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 1, 2));
        level.setBlock(pos.above().east(), Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        // Wait for block light before invoking the real random tick in the winter trial.
        test.runAfterDelay(8, () -> {
            long previous = level.getDayTime();
            try {
                var player = test.makeMockPlayer(GameType.SURVIVAL);
                level.setDayTime(SUMMER);
                // Prepare the stage in this tick so natural ticking during lighting cannot ripen it.
                plot(test, 2);
                var meal = new ItemStack(Items.BONE_MEAL);
                test.assertTrue(BoneMealItem.applyBonemeal(meal, level, pos, player) && meal.isEmpty(),
                    "bone meal did not ripen the bush");
                var summer = record(level, pos);
                test.assertTrue(summer.getInt("percent") == 120, "berry summer maturity was not recorded");
                level.setDayTime(WINTER);
                var stale = level.getBlockState(pos).setValue(AGE, 2);
                stale.useWithoutItem(level, player, hit(pos));
                test.assertTrue(collect(level, pos) == 0 && record(level, pos).equals(summer)
                    && level.getBlockState(pos).getValue(AGE) == 3, "outdated pick spent a later harvest");
                player.setShiftKeyDown(true);
                var inspect = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit(pos));
                Food.inspect(inspect);
                test.assertTrue(inspect.isCanceled() && summer.equals(record(level, pos)) && collect(level, pos) == 0,
                    "inspection consumed the crop");
                player.setShiftKeyDown(false);
                pick(test, player, pos, 713);
                var random = RandomSource.create(77113L);
                for (int n = 0; n < 128 && level.getBlockState(pos).getValue(AGE) < 3; n++)
                    level.getBlockState(pos).randomTick(level, pos, random);
                test.assertTrue(record(level, pos).getInt("percent") == 80, "regrowth reused the summer harvest");
                level.setDayTime(SUMMER);
                pick(test, player, pos, 817);
            } finally {
                level.setDayTime(previous);
            }
            test.succeed();
        });
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void seedBonusOnlyOnce(GameTestHelper test) {
        var level = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        dev.theancientsouls.core.PlayerState.setPerk(player, "farming", 7);
        var pos = plot(test, 2);
        long time = level.getDayTime();
        try {
            level.setDayTime(WINTER);
            BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL), level, pos, player);
            var ripe = level.getBlockState(pos);
            int seed = 0;
            do { level.random.setSeed(++seed); } while (level.random.nextInt(100) >= 50);
            level.random.setSeed(seed);
            test.assertTrue(Food.pickedBerries(level, pos, ripe, 2, player) == 3, "seed perk ignored");
            level.random.setSeed(seed);
            test.assertTrue(Food.pickedBerries(level, pos, ripe, 2, player) == 2, "seed perk paid twice");
        } finally { level.setDayTime(time); }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void earlyAndUntrackedBerries(GameTestHelper test) {
        var level = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var pos = plot(test, 1);
        test.assertTrue(!level.getBlockState(pos).useWithoutItem(level, player, hit(pos)).consumesAction()
            && collect(level, pos) == 0, "young bush produced berries");
        plot(test, 2);
        var meal = new ItemStack(Items.BONE_MEAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, meal);
        test.assertTrue(level.getBlockState(pos).useItemOn(meal, level, player, InteractionHand.MAIN_HAND, hit(pos))
            == ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION && collect(level, pos) == 0,
            "bone meal triggered premature picking");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        pick(test, player, pos, 42);
        plot(test, 3);
        pick(test, player, pos, 43);
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void breakUsesOnlyBlockDrops(GameTestHelper test) {
        var level = test.getLevel();
        var pos = plot(test, 2);
        long previous = level.getDayTime();
        try {
            level.setDayTime(SUMMER);
            BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL), level, pos, null);
            test.assertTrue(record(level, pos).getInt("percent") == 120, "missing summer harvest");
            level.setDayTime(WINTER);
            test.assertTrue(level.destroyBlock(pos, true), "could not break the bush");
            int count = collect(level, pos);
            test.assertTrue(count >= 2 && count <= 4 && record(level, pos).isEmpty(),
                "breaking the ripe bush lost or duplicated a harvest");
        } finally {
            level.setDayTime(previous);
        }
        test.succeed();
    }
}
