package dev.theancientsouls.check;

import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Survey naturally generated resources without creating or changing any blocks. */
final class ForageCheck {
    private static boolean timber(BlockState state) {
        return (state.is(Blocks.SPRUCE_LOG) || state.is(Blocks.ACACIA_LOG))
                && state.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y;
    }

    private static boolean relevant(BlockState state) {
        return state.is(Materials.LOOSE_STONES.get()) || state.is(Materials.DRY_BRANCHES.get()) || timber(state);
    }

    static void survey(ServerLevel level) {
        for (var region : List.of(Biomes.PLAINS,Biomes.SNOWY_PLAINS,Biomes.DESERT)) find(level, region);
    }

    private static void find(ServerLevel level, ResourceKey<Biome> region) {
        var rng = RandomSource.create(39387);
        for (int i=0; i<50000; i++) {
            int cx = rng.nextInt(1200)-600, cz = rng.nextInt(1200)-600;
            if (!level.getUncachedNoiseBiome(cx*4,17,cz*4).is(region)
                    || !level.getUncachedNoiseBiome(cx*4+7,17,cz*4+7).is(region)) continue;
            int rock = 0, sticks = 0, wood = 0;
            for (int x=-1; x<=2; x++) for (int z=-1; z<=2; z++) {
                var chunk = level.getChunk(cx+x,cz+z);
                for (var section : chunk.getSections()) {
                    if (!section.maybeHas(ForageCheck::relevant)) continue;
                    for (int u=0; u<16; u++) for (int v=0; v<16; v++) for (int w=0; w<16; w++) {
                        var state = section.getBlockState(u,v,w);
                        if (state.is(Materials.LOOSE_STONES.get())) rock++;
                        else if (state.is(Materials.DRY_BRANCHES.get())) sticks++;
                        else if (timber(state)) wood++;
                    }
                }
            }
            System.out.println("TAS_CHECK_FORAGE " + region.location() + " near "+cx*16+","+cz*16 +
                    " rocks="+rock+" branches="+sticks+" horizontalLogs="+wood);
            expect(rock>=2 && sticks>=2 && (region == Biomes.PLAINS || wood>=2),"insufficient forage at " + region);
            return;
        }
        throw new IllegalStateException("Biome not found " + region);
    }
}
