package dev.theancientsouls.food;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.world.Climate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FarmAutomationTests {
    private static final String BATCH = "farm_automation";
    private static final String CROPS = TheAncientSouls.MOD_ID + ":crop_seasons";
    private static final long NEW_YEAR = Climate.DAYS_PER_YEAR * 24000L;
    private static final CropBlock WHEAT = (CropBlock) Blocks.WHEAT;

    private static String key(BlockPos pos) {
        return Integer.toString(pos.getY() << 8 | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
    }

    private static CompoundTag records(LevelChunk chunk) {
        var root = chunk.writeAttachmentsToNBT(chunk.getLevel().registryAccess());
        return root == null ? new CompoundTag() : root.getCompound(CROPS).copy();
    }

    private static void ripen(GameTestHelper test, BlockPos pos) {
        var level = test.getLevel();
        level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(pos, WHEAT.getStateForAge(6), Block.UPDATE_CLIENTS);
        var meal = new ItemStack(Items.BONE_MEAL);
        test.assertTrue(BoneMealItem.applyBonemeal(meal, level, pos, null) && meal.isEmpty()
                && WHEAT.isMaxAge(level.getBlockState(pos)), "one dispenser dose failed to ripen wheat");
    }

    @GameTest(template = "den_site", batch = BATCH)
    public static void fieldStraddlesNewYear(GameTestHelper test) {
        ServerLevel level = test.getLevel();
        long before = level.getDayTime();
        try {
            var plots = new ArrayList<BlockPos>();
            var saved = new HashMap<LevelChunk, CompoundTag>();
            for (int side = 0; side <= 1; side++) {
                level.setDayTime(NEW_YEAR - 1 + side);
                for (int x = 0; x < 18; x++) for (int z = 0; z < 18; z++) {
                    if (((x + z) & 1) != side) continue;
                    BlockPos pos = test.absolutePos(new BlockPos(6+x, 5, 6+z));
                    ripen(test, pos);
                    plots.add(pos);
                }
            }
            int expected = 0;
            for (int i = 0; i < plots.size(); i++) {
                var pos = plots.get(i);
                var entry = saved.computeIfAbsent(level.getChunkAt(pos), FarmAutomationTests::records)
                        .getCompound(key(pos));
                int rate = i < plots.size() / 2 ? 80 : 120;
                test.assertTrue(entry.getInt("percent") == rate, "wrong ripening season at " + pos);
                expected += rate == 120 && entry.getInt("roll") < 20 ? 2 : 1;
            }
            test.assertTrue(saved.size() >= 4 && expected > plots.size(), "missing cross-chunk or spring coverage");
            // Round-trip each chunk's crop records, leaving all other test attachments intact.
            level.setDayTime(2 * NEW_YEAR - 1);
            saved.forEach((chunk, data) -> {
                var root = new CompoundTag();
                root.put(CROPS, data.copy());
                chunk.readAttachmentsFromNBT(level.registryAccess(), root);
                Food.reload(new ChunkEvent.Load(chunk, false));
                test.assertTrue(records(chunk).equals(data), "chunk reload changed the maturity rolls");
            });
            for (var pos : plots) test.assertTrue(level.destroyBlock(pos, true), "automatic harvest failed");
            var bounds = new AABB(plots.getFirst()).minmax(new AABB(test.absolutePos(new BlockPos(23, 5, 23))))
                    .inflate(0.4);
            int actual = 0, seeds = 0;
            for (var entity : level.getEntitiesOfClass(ItemEntity.class, bounds)) {
                var stack = entity.getItem();
                if (stack.is(Items.WHEAT)) actual += stack.getCount();
                if (stack.is(Items.WHEAT_SEEDS)) seeds += stack.getCount();
                entity.discard();
            }
            saved.replaceAll((chunk, old) -> records(chunk));
            for (var pos : plots)
                test.assertTrue(!saved.get(level.getChunkAt(pos)).contains(key(pos)), "stale crop after harvest");
            test.assertTrue(actual == expected && seeds >= plots.size(), "cross-year yield " + actual + "/" + expected);
            System.out.println("TAS_FARM_AUTOMATION wheat=" + actual + " seeds=" + seeds
                    + " crops=" + plots.size() + " chunks=" + saved.size());
        } finally {
            level.setDayTime(before);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void ageResetWithoutDropEvent(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 1, 2));
        var chunk = level.getChunkAt(pos);
        long before = level.getDayTime();
        try {
            level.setDayTime(NEW_YEAR);
            ripen(test, pos);
            level.setDayTime(NEW_YEAR - 1);
            // A harvester resets age without destroying the crop or posting a drop event.
            ripen(test, pos);
            test.assertTrue(records(chunk).getCompound(key(pos)).getInt("percent") == 80,
                    "dispenser inherited the previous spring roll");
            level.setDayTime(NEW_YEAR);
            var young = WHEAT.getStateForAge(6);
            level.setBlock(pos, young, Block.UPDATE_CLIENTS);
            Food.grow(new CropGrowEvent.Pre(level, pos, young));
            level.setBlock(pos, WHEAT.getStateForAge(7), Block.UPDATE_CLIENTS);
            CommonHooks.fireCropGrowPost(level, pos, young);
            var fresh = records(chunk).getCompound(key(pos));
            test.assertTrue(fresh.getInt("percent") == 120, "growth inherited the previous winter roll");
            Food.grow(new CropGrowEvent.Pre(level, pos, young));
            for (var stale : List.of(young, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, 7))) {
                Food.harvest(new BlockDropsEvent(level, pos, stale, null, new ArrayList<>(), null, ItemStack.EMPTY));
                test.assertTrue(records(chunk).getCompound(key(pos)).equals(fresh), "stale event spent new crop");
            }
            level.destroyBlock(pos, true);
        } finally {
            level.setDayTime(before);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void mixedAutomatedLoot(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 1, 2));
        var bot = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "farm_machine"));
        PlayerState.setSkill(bot, "farming", 20);
        PlayerState.setPerk(bot, "farming", 7);
        test.assertTrue(Food.bonemealBonusPercent(bot) == 0, "machine inherited a growth bonus");
        long before = level.getDayTime();
        try {
            for (int trial = 0; trial < 12; trial++) {
                level.setDayTime(NEW_YEAR - (trial % 2));
                ripen(test, pos);
                var ordinary = new ItemStack(Items.WHEAT, 10);
                var reward = new ItemStack(Items.WHEAT, 5);
                reward.set(DataComponents.CUSTOM_NAME, Component.literal("Unique cultivar"));
                var drops = new ArrayList<ItemEntity>();
                drops.add(new ItemEntity(level, 0, 0, 0, ordinary));
                drops.add(new ItemEntity(level, 0, 0, 0, reward));
                var event = new BlockDropsEvent(level, pos, level.getBlockState(pos), null, drops, bot, ItemStack.EMPTY);
                Food.harvest(event);
                Food.harvest(event);
                test.assertTrue(drops.size() == 2 && reward.getCount() == 5
                        && ordinary.getCount() == (trial % 2 == 0 ? 12 : 8),
                        "machine changed custom loot, gained seeds or rerolled yield");
            }
        } finally {
            level.setDayTime(before);
        }
        test.succeed();
    }
}
