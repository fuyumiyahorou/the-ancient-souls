package dev.theancientsouls;

import dev.theancientsouls.food.Food;
import dev.theancientsouls.world.Climate;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.behavior.HarvestFarmland;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class FarmSeasonTests {
    private static final long SUMMER = 40L * 24000;
    private static final long NEXT_WINTER = (112L + 96L) * 24000;
    private static final BlockPos PLOT = new BlockPos(3, 1, 2);

    private static CompoundTag saved(ServerLevel world, BlockPos pos) {
        var tag = world.getChunkAt(pos).writeAttachmentsToNBT(world.registryAccess());
        String key = Integer.toString((pos.getY() << 8) | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
        return tag == null ? new CompoundTag() : tag.getCompound("the_ancient_souls:crop_seasons").getCompound(key).copy();
    }

    private static CompoundTag ripen(GameTestHelper test, BlockPos pos) {
        var world = test.getLevel();
        long before = world.getDayTime();
        try {
            world.setDayTime(SUMMER);
            world.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
            world.setBlock(pos, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 6), Block.UPDATE_CLIENTS);
            var meal = new ItemStack(Items.BONE_MEAL);
            test.assertTrue(BoneMealItem.applyBonemeal(meal, world, pos, null) && meal.isEmpty(), "failed ripening");
            var record = saved(world, pos);
            test.assertTrue(record.getInt("percent") == 120, "wrong growth date");
            return record;
        } finally {
            world.setDayTime(before);
        }
    }

    private static int count(ServerLevel world, BlockPos pos, Item item) {
        return world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.5)).stream()
            .map(ItemEntity::getItem).filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    @GameTest(template = "empty")
    public static void annualClimateTransitions(GameTestHelper test) {
        for (float base : new float[] {0.25f, 0.6f, 0.9f}) {
            for (int day = 1; day <= 112; day++) {
                long time = (day - 1L) * 24000;
                var now = Climate.seasonAt(time, base);
                int remaining = now.daysUntilChange(day);
                int actual = 1;
                while (actual <= 112 && Climate.seasonAt(time + actual * 24000L, base) == now) actual++;
                test.assertTrue(actual == remaining && now == Climate.seasonAt(time - 112L * 24000, base)
                    && now == Climate.seasonAt(time + 23999, base), "calendar " + base + " day " + day);
            }
        }
        test.assertTrue(Climate.Season.LONG_WINTER.daysUntilChange(112) == 22
            && Climate.Season.DRY.daysUntilChange(112) == 15
            && Climate.Season.WINTER.daysUntilChange(112) == 1, "regional year boundaries");
        var nether = test.getLevel().getServer().getLevel(Level.NETHER);
        test.assertTrue(nether != null && Climate.season(nether, PLOT) == Climate.Season.NONE
            && Food.yieldPercent(Climate.Season.NONE) == 100, "nether grew seasons");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void cocoaInspection(GameTestHelper test) {
        var world = test.getLevel();
        long previous = world.getDayTime();
        var pos = test.absolutePos(PLOT);
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        try {
            world.setDayTime(SUMMER);
            world.setBlock(pos.west(), Blocks.JUNGLE_LOG.defaultBlockState(), Block.UPDATE_CLIENTS);
            var pod = Blocks.COCOA.defaultBlockState().setValue(CocoaBlock.FACING, Direction.WEST);
            world.setBlock(pos, pod, Block.UPDATE_CLIENTS);
            var meal = new ItemStack(Items.BONE_MEAL, 2);
            test.assertTrue(BoneMealItem.applyBonemeal(meal, world, pos, null)
                    && saved(world, pos).isEmpty() && meal.getCount() == 1, "early cocoa snapshot");
            player.setShiftKeyDown(true);
            var inspect = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit);
            Food.inspect(inspect);
            test.assertTrue(inspect.isCanceled() && saved(world, pos).isEmpty(), "growing preview");
            test.assertTrue(BoneMealItem.applyBonemeal(meal, world, pos, null) && meal.isEmpty()
                && world.getBlockState(pos).getValue(CocoaBlock.FACING) == Direction.WEST, "pod rotated");
            var original = saved(world, pos);
            test.assertTrue(original.getInt("percent") == 120, "cocoa season");
            world.setDayTime(NEXT_WINTER);
            CommonHooks.fireCropGrowPost(world, pos, pod.setValue(CocoaBlock.AGE, 1));
            Food.inspect(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit));
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.BONE_MEAL));
            var offhand = new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit);
            Food.inspect(offhand);
            test.assertTrue(!offhand.isCanceled() && saved(world, pos).equals(original), "replay or inspection reroll");
            world.destroyBlock(pos, true);
            test.assertTrue(count(world, pos, Items.COCOA_BEANS) == (original.getInt("roll") < 40 ? 4 : 3)
                && saved(world, pos).isEmpty(), "cocoa harvest");
        } finally {
            world.setDayTime(previous);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void wartGrowthAndCleanup(GameTestHelper test) {
        var world = test.getLevel();
        long previous = world.getDayTime();
        var pos = test.absolutePos(PLOT);
        try {
            world.setDayTime(SUMMER);
            world.setBlock(pos.below(), Blocks.SOUL_SAND.defaultBlockState(), Block.UPDATE_CLIENTS);
            world.setBlock(pos, Blocks.NETHER_WART.defaultBlockState().setValue(NetherWartBlock.AGE, 2),
                Block.UPDATE_CLIENTS);
            var random = RandomSource.create(4926L);
            for (int i = 0; i < 128 && world.getBlockState(pos).getValue(NetherWartBlock.AGE) < 3; i++)
                world.getBlockState(pos).randomTick(world, pos, random);
            var record = saved(world, pos);
            test.assertTrue(record.getInt("percent") == 120, "wart post-event missed");
            world.setDayTime(NEXT_WINTER);
            Food.reload(new ChunkEvent.Load(world.getChunkAt(pos), false));
            test.assertTrue(saved(world, pos).equals(record), "load changed ripe wart");
            world.destroyBlock(pos, false);
            Food.reload(new ChunkEvent.Load(world.getChunkAt(pos), false));
            test.assertTrue(saved(world, pos).isEmpty(), "no-drop removal retained season");
        } finally {
            world.setDayTime(previous);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void harvestOverflowAndCancellation(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(PLOT);
        var record = ripen(test, pos);
        var drops = new ArrayList<ItemEntity>();
        drops.add(new ItemEntity(world, 0, 0, 0, new ItemStack(Items.WHEAT, 64)));
        var event = new BlockDropsEvent(world, pos, world.getBlockState(pos), null, drops, null, ItemStack.EMPTY);
        Food.harvest(event);
        Food.harvest(event);
        test.assertTrue(drops.size() == 2 && drops.getFirst().getItem().getCount() == 64
            && drops.getLast().getItem().getCount() == (record.getInt("roll") < 80 ? 13 : 12)
            && saved(world, pos).isEmpty(), "lost or duplicated overflow");
        ripen(test, pos);
        var canceled = new BlockDropsEvent(world, pos, world.getBlockState(pos), null, drops, null, ItemStack.EMPTY);
        canceled.setCanceled(true);
        Food.harvest(canceled);
        test.assertTrue(saved(world, pos).isEmpty() && drops.size() == 2
            && drops.getFirst().getItem().getCount() == 64, "canceled drop changed harvest");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void villagerHarvestAndReplant(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(PLOT);
        var record = ripen(test, pos);
        Villager farmer = EntityType.VILLAGER.create(world);
        farmer.setVillagerData(farmer.getVillagerData().setProfession(VillagerProfession.FARMER));
        farmer.getInventory().setItem(0, new ItemStack(Items.WHEAT_SEEDS, 2));
        farmer.setPos(pos.getCenter());
        // Step the real AI twice without scheduling other goals or item collection.
        new HarvestFarmland() {
            void work() {
                test.assertTrue(checkExtraStartConditions(world, farmer), "farmer could not find ripe wheat");
                start(world, farmer, 100L);
                tick(world, farmer, 101L);
                tick(world, farmer, 102L);
                stop(world, farmer, 103L);
            }
        }.work();
        test.assertTrue(world.getBlockState(pos).is(Blocks.WHEAT)
            && world.getBlockState(pos).getValue(CropBlock.AGE) == 0 && saved(world, pos).isEmpty()
            && farmer.getInventory().getItem(0).getCount() == 1, "farmer failed to replant");
        test.assertTrue(count(world, pos, Items.WHEAT) == (record.getInt("roll") < 20 ? 2 : 1), "farmer yield");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void pistonHarvest(GameTestHelper test) {
        var pos = test.absolutePos(PLOT);
        var world = test.getLevel();
        test.setBlock(PLOT.west(), Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        var record = ripen(test, pos);
        test.setBlock(PLOT.west(2), Blocks.REDSTONE_BLOCK);
        test.runAfterDelay(5, () -> {
            test.assertTrue(!world.getBlockState(pos).is(Blocks.WHEAT) && saved(world, pos).isEmpty()
                && count(world, pos, Items.WHEAT) == (record.getInt("roll") < 20 ? 2 : 1)
                && count(world, pos, Items.WHEAT_SEEDS) >= 1, "piston lost or duplicated harvest");
            test.succeed();
        });
    }
}
