package dev.theancientsouls.food;

import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class FlowerHarvestTests {
    private static final CropBlock FLOWER = (CropBlock) Blocks.TORCHFLOWER_CROP;

    private static void checkYield(GameTestHelper test, BlockPos pos, int expected) {
        var level = test.getLevel();
        var state = level.getBlockState(pos);
        test.assertTrue(state.is(Blocks.TORCHFLOWER), "seedling failed to become a separate flower");
        // Ten ordinary flowers from a custom loot pool remove fractional rounding.
        var drops = new ArrayList<ItemEntity>();
        drops.add(new ItemEntity(level, 0, 0, 0, new ItemStack(Items.TORCHFLOWER, 10)));
        var event = new BlockDropsEvent(level, pos, state, null, drops, null, ItemStack.EMPTY);
        Food.harvest(event);
        Food.harvest(event);
        test.assertTrue(drops.size() == 1 && drops.getFirst().getItem().getCount() == expected,
                "wrong flower yield " + drops.getFirst().getItem() + " expected " + expected);
    }

    @GameTest(template = "site", skyAccess = true, batch = "flower_harvest")
    public static void frostwoodFlowerMaturity(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(12, 4, 12));
        var old = level.getBiome(pos).unwrapKey().orElseThrow();
        long time = level.getDayTime();
        try {
            test.setBiome(ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(MOD_ID, "frostwood")));
            level.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setDayTime(98 * 24000L);
            level.setBlock(pos, FLOWER.getStateForAge(1), Block.UPDATE_CLIENTS);
            var meal = new ItemStack(Items.BONE_MEAL);
            test.assertTrue(BoneMealItem.applyBonemeal(meal, level, pos, null) && meal.isEmpty(), "dispenser failed");
            level.setDayTime((112 + 42) * 24000L);
            Food.reload(new ChunkEvent.Load(level.getChunkAt(pos), false));
            checkYield(test, pos, 8);
            // Exercise both normal flowering and a seasonal bonus crossing the block identity change.
            boolean early = false, regular = false;
            for (int i = 0; i < 64 && !(early && regular); i++) {
                level.setBlock(pos, FLOWER.getStateForAge(1), Block.UPDATE_CLIENTS);
                level.random.setSeed(i);
                CommonHooks.fireCropGrowPost(level, pos, FLOWER.getStateForAge(0));
                if (level.getBlockState(pos).is(Blocks.TORCHFLOWER)) {
                    early = true;
                } else {
                    regular = true;
                    level.setBlock(pos, FLOWER.getStateForAge(2), Block.UPDATE_CLIENTS);
                    CommonHooks.fireCropGrowPost(level, pos, FLOWER.getStateForAge(1));
                }
                level.setDayTime((112 + 98) * 24000L);
                checkYield(test, pos, 12);
                level.setDayTime((112 + 42) * 24000L);
            }
            test.assertTrue(early && regular, "missing one flowering path");
            level.removeBlock(pos, false);
            level.setBlock(pos, Blocks.TORCHFLOWER.defaultBlockState(), Block.UPDATE_CLIENTS);
            checkYield(test, pos, 10);
        } finally {
            level.setDayTime(time);
            test.setBiome(old);
        }
        test.succeed();
    }
}
