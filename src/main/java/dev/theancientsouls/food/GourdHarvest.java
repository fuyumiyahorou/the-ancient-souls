package dev.theancientsouls.food;

import dev.theancientsouls.world.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Seasonal stem attempts and one birth record at the newly grown fruit, never at a placed block. */
@EventBusSubscriber(modid = MOD_ID)
public final class GourdHarvest {
    private GourdHarvest() {}

    public static int growthPercent(Climate.Season season) {
        return Food.growthPercent(season);
    }

    /** Operate on the stem's actual random gate, both for age and for a mature fruiting attempt. */
    public static int seasonalRoll(int roll, int bound, RandomSource random, Climate.Season season) {
        int percent = growthPercent(season);
        if (roll == 0 && percent < 100) {
            return random.nextInt(100) < percent ? 0 : 1;
        }
        // Given an original miss, one hit in 5*(bound-1) adds exactly 20% of
        // the original 1/bound chance without forcing growth through another mod's veto.
        if (roll != 0 && percent == 120 && bound > 1
                && random.nextInt(5 * (bound - 1)) == 0) return 0;
        return roll;
    }

    @SubscribeEvent
    public static void fruitBorn(CropGrowEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockState old = event.getOriginalState();
        Block attached;
        Block fruit;
        if (old.is(Blocks.MELON_STEM)) {
            attached = Blocks.ATTACHED_MELON_STEM;
            fruit = Blocks.MELON;
        } else if (old.is(Blocks.PUMPKIN_STEM)) {
            attached = Blocks.ATTACHED_PUMPKIN_STEM;
            fruit = Blocks.PUMPKIN;
        } else return;
        if (old.getValue(StemBlock.AGE) != StemBlock.MAX_AGE) return;

        BlockPos stemPos = event.getPos();
        var stemChunk = Food.loaded(level, stemPos);
        if (stemChunk == null) return;
        BlockState grown = stemChunk.getBlockState(stemPos);
        if (grown != event.getState() || !grown.is(attached)) return;
        BlockPos fruitPos = stemPos.relative(grown.getValue(AttachedStemBlock.FACING));
        Food.fruitMatured(level, fruitPos, fruit.defaultBlockState());
    }
}
