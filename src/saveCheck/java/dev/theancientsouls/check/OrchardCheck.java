package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.food.Food;
import dev.theancientsouls.world.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Outside the test cabin. Each fruit grows through vanilla code on day 60.
 * Keep an independent copy of maturity values in the test player's save. */
final class OrchardCheck {
    private static final String KEY = "tas_save_check:fruit";
    private static final int[] ROWS = {-2, 0, 2};

    private static CompoundTag read(ServerLevel level, BlockPos pos) {
        var tag = level.getChunkAt(pos).writeAttachmentsToNBT(level.registryAccess());
        String key = Integer.toString(pos.getY() << 8 | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
        return tag == null ? new CompoundTag() : tag.getCompound("the_ancient_souls:crop_seasons").getCompound(key).copy();
    }

    static void grow(ServerPlayer player, BlockPos bed) {
        var level = player.serverLevel();
        var path = bed.east(5);
        var soil = Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7);
        for (int x = 0; x <= 8; x++) for (int z = -6; z <= 6; z++) {
            var p = path.offset(x, 0, z);
            level.setBlock(p.below(), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
            boolean corner = (x == 2 || x == 8) && Math.abs(z) == 5;
            if (corner) {
                level.setBlockAndUpdate(p, Blocks.OAK_LOG.defaultBlockState());
                level.setBlockAndUpdate(p.above(), Blocks.LANTERN.defaultBlockState());
            } else if (x == 8 || Math.abs(z) == 6) {
                level.setBlockAndUpdate(p, Blocks.OAK_FENCE.defaultBlockState());
            } else if (x == 6 || x == 7 || (x >= 3 && Math.abs(z) == 4)) {
                level.setBlock(p.below(), soil, 2);
                level.setBlock(p, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7), 2);
            }
        }
        var snapshot = new CompoundTag();
        for (int z : ROWS) {
            var fruit = path.offset(3, 0, z);
            level.setBlock(fruit.below(), Blocks.DIRT.defaultBlockState(), 2);
            if (z == 0) {
                level.setBlock(fruit, Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(SweetBerryBushBlock.AGE, 2), 2);
                expect(BoneMealItem.applyBonemeal(new ItemStack(Items.BONE_MEAL), level, fruit, null), "no fruit on bush");
            } else {
                var stem = fruit.east();
                var block = z < 0 ? Blocks.PUMPKIN_STEM : Blocks.MELON_STEM;
                level.setBlock(stem.below(), soil, 2);
                level.setBlock(stem, block.defaultBlockState().setValue(StemBlock.AGE, 7), 2);
                var source = RandomSource.create(5300 + z);
                for (int i = 0; i < 1024 && level.getBlockState(stem).is(block); i++)
                    level.getBlockState(stem).randomTick(level, stem, source);
                expect(level.getBlockState(fruit).is(z < 0 ? Blocks.PUMPKIN : Blocks.MELON), "stem failed to bear fruit");
            }
            var tag = read(level, fruit);
            expect(tag.getInt("percent") == Food.yieldPercent(Climate.season(level, fruit)) && tag.contains("roll"),
                    "wrong seasonal fruit record " + tag);
            snapshot.put(Integer.toString(z), tag);
        }
        PlayerState.permanent(player).put(KEY, snapshot);
    }

    static void check(ServerPlayer p, BlockPos bed, int day) {
        var saved = PlayerState.permanent(p).getCompound(KEY);
        var level = p.serverLevel();
        expect(saved.size() == 3, "lost fruit control");
        for (int z : ROWS) {
            var pos = bed.offset(8, 0, z);
            var tag = read(level, pos);
            expect(!tag.isEmpty() && tag.equals(saved.getCompound(Integer.toString(z))), "maturity changed at " + pos);
            if (day == 1) expect(tag.getInt("percent") != Food.yieldPercent(Climate.season(level, pos)),
                    "expected a season change at " + pos);
        }
        System.out.println("TAS_CHECK_YEAR_FRUIT day=" + day + " matched=3 berry=" +
                read(level, bed.east(8)).getInt("percent") + " local=" +
                Food.yieldPercent(Climate.season(level, bed.east(8))));
    }

    static void visit(ServerPlayer p, BlockPos bed) {
        p.teleportTo(p.serverLevel(), bed.getX()+5.65, bed.getY(), bed.getZ()+.5, -90, 15);
    }

    static void harvest(ServerPlayer p, BlockPos bed) {
        var level = p.serverLevel();
        for (int z : ROWS) {
            var pos = bed.offset(8, 0, z);
            var expected = z == 0 ? Items.SWEET_BERRIES : z < 0 ? Items.PUMPKIN : Items.MELON_SLICE;
            if (z == 0) {
                var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
                expect(level.getBlockState(pos).useWithoutItem(level, p, hit).consumesAction()
                        && level.getBlockState(pos).getValue(SweetBerryBushBlock.AGE) == 1, "failed to pick ripe berries");
            } else expect(level.destroyBlock(pos, true), "gourd not harvested");
            int count = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(.45)).stream()
                    .map(ItemEntity::getItem).filter(s -> s.is(expected)).mapToInt(ItemStack::getCount).sum();
            expect(count > 0 && read(level, pos).isEmpty(), "unsettled crop " + expected);
            System.out.println("TAS_CHECK_YEAR_PICKED item=" + expected + " count=" + count + " record=consumed");
        }
    }
}
