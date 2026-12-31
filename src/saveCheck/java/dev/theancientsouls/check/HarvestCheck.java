package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.phys.AABB;

import static dev.theancientsouls.check.SaveCheck.BASE;
import static dev.theancientsouls.check.SaveCheck.expect;

/** A 4 by 4 plot across four real chunks. The independent copy of the rolls travels with the player. */
final class HarvestCheck {
    private static final String SNAPSHOT = "tas_save_check:harvest";
    private static final CropBlock WHEAT = (CropBlock) Blocks.WHEAT;

    private static BlockPos plot(int i) {
        return BASE.offset(i % 4 - 2, 190, i / 4 - 2);
    }

    private static Tag record(ServerLevel level, BlockPos pos) {
        var data = level.getChunkAt(pos).writeAttachmentsToNBT(level.registryAccess());
        var key = Integer.toString((pos.getY() << 8) | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
        return data == null ? null : data.getCompound("the_ancient_souls:crop_seasons").get(key);
    }

    static void adopt(ServerPlayer player) {
        var level = player.serverLevel();
        long previous = level.getDayTime();
        try {
            level.setDayTime(40L * 24000); // Summer, short summer or wet season.
            var records = new CompoundTag();
            var meal = new ItemStack(Items.BONE_MEAL, 16);
            for (int i = 0; i < 16; i++) {
                var pos = plot(i);
                var soil = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
                level.setBlock(pos.below(), soil, Block.UPDATE_CLIENTS);
                level.setBlock(pos, WHEAT.getStateForAge(6), Block.UPDATE_CLIENTS);
                expect(BoneMealItem.applyBonemeal(meal, level, pos, null)
                    && WHEAT.isMaxAge(level.getBlockState(pos)), "cannot mature " + pos);
                var saved = record(level, pos);
                expect(saved instanceof CompoundTag crop && crop.getString("crop").equals("minecraft:wheat")
                    && crop.getInt("percent") == 120 && crop.contains("roll", Tag.TAG_INT)
                    && crop.getInt("roll") >= 0 && crop.getInt("roll") < 100, "bad harvest " + pos);
                records.put(Integer.toString(i), saved.copy());
            }
            expect(meal.isEmpty(), "bone meal charge");
            PlayerState.permanent(player).put(SNAPSHOT, records);
            System.out.println("TAS_CHECK_HARVEST planted=16 chunks=4 day=41");
        } finally {
            level.setDayTime(previous);
        }
    }

    static void recover(ServerPlayer player) {
        var level = player.serverLevel();
        long previous = level.getDayTime();
        try {
            level.setDayTime((112L + 96L) * 24000); // Next year's winter or dry season.
            var records = PlayerState.permanent(player).getCompound(SNAPSHOT);
            expect(records.size() == 16, "missing independent crop snapshot");
            var trader = level.getEntitiesOfClass(Villager.class, new AABB(BASE).inflate(5)).getFirst();
            int total = 0, seeds = 0;
            for (int i = 0; i < 16; i++) {
                var pos = plot(i);
                var expected = records.getCompound(Integer.toString(i));
                expect(expected.equals(record(level, pos)) && level.getBlockState(pos).is(WHEAT)
                    && WHEAT.isMaxAge(level.getBlockState(pos)), "reroll on load " + pos);
                // Match HarvestFarmland's drop path on alternate rows. The villager never enters the plot.
                expect(level.destroyBlock(pos, true, i % 8 < 4 ? trader : null), "harvest failed " + pos);
                int count = 0, replants = 0;
                for (var item : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos))) {
                    if (item.getItem().is(Items.WHEAT)) count += item.getItem().getCount();
                    if (item.getItem().is(Items.WHEAT_SEEDS)) replants += item.getItem().getCount();
                    item.discard();
                }
                expect(count == (expected.getInt("roll") < 20 ? 2 : 1) && replants >= 1 && replants <= 4
                    && record(level, pos) == null, "lost/doubled yield or stale harvest " + pos);
                total += count;
                seeds += replants;
            }
            System.out.println("TAS_CHECK_HARVEST_OK day=97 year=2 wheat=" + total + " seeds=" + seeds);
        } finally {
            level.setDayTime(previous);
        }
    }

    static void audit(ServerPlayer player) {
        var level = player.serverLevel();
        for (int i = 0; i < 16; i++) {
            var pos = plot(i);
            expect(record(level, pos) == null && !level.getBlockState(pos).is(WHEAT), "revived harvest " + pos);
        }
        PlayerState.permanent(player).remove(SNAPSHOT);
        System.out.println("TAS_CHECK_HARVEST_OK cleared=16 chunks=4");
    }
}
