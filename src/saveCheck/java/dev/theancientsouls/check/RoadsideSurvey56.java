package dev.theancientsouls.check;

import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import static net.minecraft.world.level.block.Blocks.*;

/** Count new barrel-free sites using their actual arrangements, without touching adjacent chunks. */
final class RoadsideSurvey56 {
    private RoadsideSurvey56() {}

    private static boolean marker(BlockState s) {
        return s.is(LOOM) || s.is(COMPOSTER) || s.is(CAMPFIRE) || s.is(SMOKER) || s.is(FURNACE)
                || s.is(CRAFTING_TABLE) || s.is(CHAIN);
    }

    static int harvestSites(LevelChunk chunk) {
        int count=0;
        var sections=chunk.getSections();
        for (int i=0;i<sections.length;i++) {
            var section=sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(RoadsideSurvey56::marker)) continue;
            int bottom=chunk.getSectionYFromSectionIndex(i)*16;
            for (int x=1;x<=13;x++) for (int z=1;z<=13;z++) for (int y=0;y<16;y++) {
                var block=section.getBlockState(x,y,z);
                if (!marker(block)) continue;
                var p=chunk.getPos().getBlockAt(x,bottom+y,z);
                if (match(chunk,p,block)) count++;
            }
        }
        return count;
    }

    private static boolean match(LevelChunk chunk,BlockPos p,BlockState block) {
        if (block.is(CRAFTING_TABLE))
            return chunk.getBlockState(p.east().north()).is(Materials.DRY_BRANCHES.get())
                    && chunk.getBlockState(p.north()).is(OAK_LOG)
                    && chunk.getBlockState(p.east(2)).is(STRIPPED_OAK_LOG);
        if (block.is(CHAIN))
            return chunk.getBlockState(p.below()).is(Materials.LOOSE_STONES.get())
                    && chunk.getBlockState(p.above()).is(OAK_LOG)
                    && chunk.getBlockState(p.below().east().south()).is(GRAVEL);
        var supply=chunk.getBlockState(p.south().east());
        var other=chunk.getBlockState(p.south().west());
        return block.is(LOOM) && supply.is(LIGHT_BLUE_WOOL) && other.is(WHITE_WOOL)
                || block.is(COMPOSTER) && supply.is(PUMPKIN) && other.is(MELON)
                || block.is(CAMPFIRE) && supply.is(HAY_BLOCK) && other.is(CRAFTING_TABLE)
                || block.is(SMOKER) && supply.is(HAY_BLOCK) && other.is(CAMPFIRE)
                || block.is(FURNACE) && supply.is(CLAY) && other.is(CLAY);
    }
}
