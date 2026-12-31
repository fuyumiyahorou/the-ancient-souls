package dev.theancientsouls.clientmap;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.Tags;

import static dev.theancientsouls.clientmap.SurveyInk.*;

/** No level lookup, block entity, loot or structure access. One public surface per column. */
final class SurveyTerrain {
    private final BlockPos.MutableBlockPos pos=new BlockPos.MutableBlockPos();
    private final boolean nether,end;

    SurveyTerrain(Level level) {
        nether=level.dimension()==Level.NETHER;
        end=level.dimension()==Level.END;
    }

    boolean sample(LevelChunk chunk,SurveyTile tile,int x,int z) {
        if (nether) return nether(chunk,tile,x,z);
        int top=chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x,z);
        int bottom=chunk.getMinBuildHeight();
        if (top<bottom) return end && tile.put(x,z,VOID,SurveyTile.VOID);
        boolean snow=false;
        // Stop at a roof or a wide air gap. Ignoring a greenhouse pane must not expose its interior.
        for (int y=top;y>=bottom && y>=top-5;y--) {
            var state=chunk.getBlockState(pos.set(x,y,z));
            if (state.isAir()) break;
            if (state.is(Blocks.SNOW) && state.getValue(SnowLayerBlock.LAYERS)<=2) {
                snow=true;
                continue;
            }
            var fluid=state.getFluidState();
            if (fluid.is(FluidTags.LAVA)) return tile.put(x,z,LAVA,y);
            if (fluid.is(FluidTags.WATER)) {
                int depth=1;
                while (depth<10 && y-depth>=bottom &&
                        chunk.getFluidState(pos.set(x,y-depth,z)).is(FluidTags.WATER)) depth++;
                var biome=chunk.getNoiseBiome(x>>2,y>>2,z>>2).value();
                int water=biome.getWaterColor();
                int base=biome.getBaseTemperature()<.4f ? COLD : ((water>>8)&255)>125 ? WARM : WATER;
                return tile.put(x,z,base+(depth>=10?3:depth>=5?2:depth>=2?1:0),y);
            }
            if (state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES)
                    || state.is(BlockTags.FLOWERS) || state.is(Blocks.SHORT_GRASS)
                    || state.is(Blocks.TALL_GRASS) || state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN)
                    || state.is(Blocks.VINE) || state.is(Blocks.CHORUS_PLANT) || state.is(Blocks.CHORUS_FLOWER))
                continue;
            if (end) return tile.put(x,z,state.is(Blocks.OBSIDIAN)?OBSIDIAN:ENDSTONE,y);
            var biome=chunk.getNoiseBiome(x>>2,y>>2,z>>2).value();
            float temp=biome.getBaseTemperature();
            boolean peak=y>=96 && (snow || temp<.2f);
            int ink;
            if (state.is(BlockTags.ICE)) ink=ICE;
            else if (state.is(BlockTags.SNOW) || peak) ink=SNOW;
            else if (state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS))
                ink=temp<.4f ? PINE : temp>.9f ? CANOPY : FOREST;
            else if (state.is(Blocks.RED_SAND) || state.is(BlockTags.TERRACOTTA)) ink=CLAY;
            else if (state.is(BlockTags.SAND) || state.is(Blocks.SANDSTONE)) ink=SAND;
            else if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.MOSS_BLOCK)) {
                int grass=biome.getGrassColor(x,z);
                ink=temp<.3f ? FROST : temp>1f ? SAVANNA : (grass>>16&255)>132 ? MEADOW : GRASS;
            } else if (state.is(BlockTags.DIRT) || state.is(Blocks.DIRT_PATH) || state.is(Blocks.FARMLAND)) ink=EARTH;
            else ink=ROCK; // Stone, ores and artificial blocks share a neutral wash.
            return tile.put(x,z,ink,y);
        }
        return tile.put(x,z,end?ENDSTONE:ROCK,top);
    }

    private boolean nether(LevelChunk chunk,SurveyTile tile,int x,int z) {
        int open=0;
        for (int y=Math.min(126,chunk.getMaxBuildHeight()-1);y>=chunk.getMinBuildHeight();y--) {
            var state=chunk.getBlockState(pos.set(x,y,z));
            if (state.isAir()) { open++; continue; }
            boolean lava=state.getFluidState().is(FluidTags.LAVA);
            if (!lava && !state.blocksMotion() && state.getFluidState().isEmpty()) continue;
            // Ignore pinholes in the bedrock roof and solid layers. Never descend through a lava sea.
            if (open>=3 && !state.is(Blocks.BEDROCK)) {
                int ink=lava ? LAVA :
                        state.is(Blocks.BASALT) || state.is(Blocks.BLACKSTONE) || state.is(Blocks.SMOOTH_BASALT) ? BASALT :
                        state.is(Blocks.SOUL_SAND) || state.is(Blocks.SOUL_SOIL) ? SOUL :
                        state.is(Blocks.WARPED_NYLIUM) || state.is(Blocks.WARPED_WART_BLOCK) ? WARPED :
                        state.is(Blocks.CRIMSON_NYLIUM) || state.is(Blocks.NETHER_WART_BLOCK) ? CRIMSON : NETHERRACK;
                return tile.put(x,z,ink,y);
            }
            if (lava) break;
            open=0;
        }
        return false;
    }
}
