package dev.theancientsouls;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.food.Food;
import dev.theancientsouls.world.Climate;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class FarmingTests {
    private static final String ATTACHMENT = TheAncientSouls.MOD_ID + ":crop_seasons";
    // Day 41 is favourable in every climate, day 97 is winter or the dry season.
    private static final long SUMMER = 40L * 24000;
    private static final long WINTER = 96L * 24000;

    private static BlockPos plot(GameTestHelper test, CropBlock crop, int age) {
        BlockPos pos = test.absolutePos(new BlockPos(2, 1, 2));
        test.getLevel().setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
        test.getLevel().setBlock(pos, crop.getStateForAge(age), Block.UPDATE_CLIENTS);
        return pos;
    }

    private static String key(BlockPos pos) {
        return Integer.toString(pos.getY() << 8 | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
    }

    private static CompoundTag records(ServerLevel level, BlockPos pos) {
        var tag = level.getChunkAt(pos).writeAttachmentsToNBT(level.registryAccess());
        return tag == null ? new CompoundTag() : tag.getCompound(ATTACHMENT).copy();
    }

    private static int count(Iterable<ItemEntity> drops, Item item) {
        int result = 0;
        for (var drop : drops) if (drop.getItem().is(item)) result += drop.getItem().getCount();
        return result;
    }

    @GameTest(template = "empty")
    public static void fertilizeAndFlush(GameTestHelper test) {
        var world = test.getLevel();
        long originalTime = world.getDayTime();
        try {
            world.setDayTime(WINTER);
            var wheat = (CropBlock) Blocks.WHEAT;
            var pos = plot(test, wheat, 0);
            var meal = new ItemStack(Items.BONE_MEAL, 8);
            test.assertTrue(BoneMealItem.applyBonemeal(meal, world, pos, null), "dispenser meal rejected");
            int age = wheat.getAge(world.getBlockState(pos));
            test.assertTrue(meal.getCount() == 7 && age >= 2 && age <= 5
                    && !records(world, pos).contains(key(pos)), "premature record or double bone meal");
            world.setDayTime(SUMMER);
            test.assertTrue(wheat.getAge(world.getBlockState(pos)) == age, "season reset crop");
            while (!wheat.isMaxAge(world.getBlockState(pos)) && !meal.isEmpty()) {
                int before = meal.getCount();
                test.assertTrue(BoneMealItem.applyBonemeal(meal, world, pos, null)
                        && meal.getCount() == before - 1, "meal did not charge exactly once");
            }
            var saved = records(world, pos);
            var entry = saved.getCompound(key(pos));
            test.assertTrue(entry.getInt("percent") == 120, "wrong ripening season");
            // Round-trip only this attachment, without unloading other tests in the same chunk.
            var chunk = world.getChunkAt(pos);
            var data = new CompoundTag();
            data.put(ATTACHMENT, new CompoundTag());
            chunk.readAttachmentsFromNBT(world.registryAccess(), data);
            test.assertTrue(!records(world, pos).contains(key(pos)), "failed to detach crop records");
            data.put(ATTACHMENT, saved);
            chunk.readAttachmentsFromNBT(world.registryAccess(), data);
            world.setDayTime(WINTER);
            int left = meal.getCount();
            test.assertTrue(!BoneMealItem.applyBonemeal(meal, world, pos, null) && meal.getCount() == left
                    && records(world, pos).equals(saved), "mature wheat rerolled or lost after reload");
            world.setBlock(pos.above(), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
            world.getFluidState(pos.above()).tick(world, pos.above());
            var loot = world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(0.25));
            int amount = entry.getInt("roll") < 20 ? 2 : 1;
            test.assertTrue(world.getBlockState(pos).is(Blocks.WATER) && count(loot, Items.WHEAT) == amount
                    && count(loot, Items.WHEAT_SEEDS) >= 1 && count(loot, Items.WHEAT_SEEDS) <= 4
                    && !records(world, pos).contains(key(pos)), "water harvest lost or duplicated drops");
            world.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            world.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        } finally {
            world.setDayTime(originalTime);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void oldCropAndSeedPerk(GameTestHelper test) {
        var world = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        PlayerState.setPerk(player, "farming", 7);
        var wheat = (CropBlock) Blocks.WHEAT;
        var pos = plot(test, wheat, wheat.getMaxAge());
        var legacy = records(world, pos);
        legacy.putInt(key(pos), 120);
        var data = new CompoundTag();
        data.put(ATTACHMENT, legacy);
        world.getChunkAt(pos).readAttachmentsFromNBT(world.registryAccess(), data);
        var drops = new ArrayList<ItemEntity>();
        drops.add(new ItemEntity(world, 0, 0, 0, new ItemStack(Items.WHEAT, 5)));
        drops.add(new ItemEntity(world, 0, 0, 0, new ItemStack(Items.WHEAT_SEEDS, 3)));
        var event = new BlockDropsEvent(world, pos, world.getBlockState(pos), null, drops, player, ItemStack.EMPTY);
        NeoForge.EVENT_BUS.post(event);
        int seeds = count(drops, Items.WHEAT_SEEDS);
        test.assertTrue(count(drops, Items.WHEAT) == 6 && (seeds == 3 || seeds == 4), "legacy crop or perk lost");
        Food.harvest(event);
        test.assertTrue(count(drops, Items.WHEAT_SEEDS) == seeds && count(drops, Items.WHEAT) == 6
                && !records(world, pos).contains(key(pos)), "replayed player harvest");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void harvestOnce(GameTestHelper test) {
        var world = test.getLevel();
        long originalTime = world.getDayTime();
        try {
            for (var block : new Block[]{Blocks.CARROTS, Blocks.POTATOES, Blocks.BEETROOTS, Blocks.WHEAT}) {
                var crop = (CropBlock) block;
                var pos = plot(test, crop, crop.getMaxAge() - 1);
                var before = world.getBlockState(pos);
                var mature = crop.getStateForAge(crop.getMaxAge());
                world.setDayTime(WINTER);
                int percent = Food.yieldPercent(Climate.season(world, pos));
                world.setBlock(pos, mature, Block.UPDATE_CLIENTS);
                CommonHooks.fireCropGrowPost(world, pos, before);
                test.assertTrue(percent < 100 && records(world, pos).getCompound(key(pos)).getInt("percent") == percent,
                        "last growth step was not recorded");
                world.setDayTime(SUMMER);
                Item seed = crop.getCloneItemStack(world, pos, mature).getItem();
                Item food = block == Blocks.WHEAT ? Items.WHEAT : block == Blocks.BEETROOTS ? Items.BEETROOT : seed;
                var drops = new ArrayList<ItemEntity>();
                drops.add(new ItemEntity(world, 0, 0, 0, new ItemStack(seed)));
                drops.add(new ItemEntity(world, 0, 0, 0, new ItemStack(food, 3)));
                drops.add(new ItemEntity(world, 0, 0, 0, new ItemStack(food, 7)));
                drops.add(new ItemEntity(world, 0, 0, 0, new ItemStack(Items.POISONOUS_POTATO)));
                var event = new BlockDropsEvent(world, pos, mature, null, drops, null, ItemStack.EMPTY);
                NeoForge.EVENT_BUS.post(event);
                int expected = percent / 10 + (seed == food ? 1 : 0);
                test.assertTrue(count(drops, food) == expected && (seed == food || count(drops, seed) == 1)
                        && count(drops, Items.POISONOUS_POTATO) == 1, "wrong split yield or seed count");
                Food.harvest(event);
                test.assertTrue(count(drops, food) == expected && !records(world, pos).contains(key(pos)),
                        "season applied twice");
            }
        } finally {
            world.setDayTime(originalTime);
        }
        test.succeed();
    }
}
