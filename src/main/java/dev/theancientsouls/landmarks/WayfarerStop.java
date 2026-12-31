package dev.theancientsouls.landmarks;

import dev.theancientsouls.adventure.cache.CachePlacement;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.storage.loot.LootTable;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

/** Small abandoned worksites. No separate placement roll, map registration or waystone. */
final class WayfarerStop {
    enum Kind {
        BARK("bark"), CAMP("camp"), DIG("dig");

        final String name;
        final ResourceKey<LootTable> table;

        Kind(String name) {
            this.name=name;
            table=ResourceKey.create(Registries.LOOT_TABLE,
                    ResourceLocation.fromNamespaceAndPath(MOD_ID,"chests/wayfarer_stop_"+name));
        }
    }

    private WayfarerStop() {}

    static Kind theme(Holder<Biome> biome,BlockState floor) {
        if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER)
                || biome.is(Biomes.MUSHROOM_FIELDS) || biome.is(Biomes.DEEP_DARK)) return null;
        if (floor.is(STONE) || floor.is(ANDESITE) || floor.is(DIORITE) || floor.is(GRANITE)
                || floor.is(GRAVEL) || floor.is(SANDSTONE) || floor.is(RED_SANDSTONE)
                || floor.is(BlockTags.BADLANDS_TERRACOTTA) || biome.is(BiomeTags.IS_MOUNTAIN)
                || biome.is(BiomeTags.IS_BADLANDS) || biome.is(Biomes.DESERT)) return Kind.DIG;
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_JUNGLE)
                || biome.is(Biomes.CHERRY_GROVE) || floor.is(PODZOL)) return Kind.BARK;
        return Kind.CAMP;
    }

    static boolean place(WorldGenLevel world,ChunkPos chunk,int[] heights) {
        // A canopy may hide a clear 3x3 forest floor. Recheck only rejected columns under
        // leaves, keeping all original main-site heights and the feature RNG untouched.
        for (int x=1;x<=14;x++) for (int z=1;z<=14;z++) {
            int i=x+16*z;
            if (heights[i]!=0) continue;
            var column=chunk.getBlockAt(x,0,z);
            int y=world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,column.getX(),column.getZ())-1;
            for (int h=0;h<3 && y>=world.getSeaLevel()-1;h++,y--) {
                var state=world.getBlockState(column.atY(y));
                if (soil(state)) { heights[i]=y; break; }
                if (!brush(state)) break;
            }
        }
        int start=Math.floorMod(RandomSupport.mixStafford13(world.getSeed()^chunk.toLong()),144);
        // Preserve the flat-shelf preference. On a slope, raise the low side by at most one
        // course. Never excavate a bank or expose water behind it.
        for (int rise=0;rise<=1;rise++) for (int i=0;i<144;i++) {
            int index=(start+i)%144,x=2+index%12,z=2+index/12;
            int y=shelf(heights,x,z,rise);
            if (y==0) continue;
            var base=chunk.getBlockAt(x,y,z);
            var kind=theme(world.getBiome(base.above()),world.getBlockState(base.atY(heights[x+16*z])));
            if (kind!=null && build(world,base,kind)) return true;
        }
        return false;
    }

    static int shelf(int[] heights,int x,int z,int rise) {
        int low=heights[x+16*z],high=low;
        for (int u=x-1;u<=x+1;u++) for (int v=z-1;v<=z+1;v++) {
            int y=heights[u+16*v];
            low=Math.min(low,y);
            high=Math.max(high,y);
            if (low==0 || high-low>rise) return 0;
        }
        return high-low==rise ? high : 0;
    }

    private static boolean soil(BlockState state) {
        return WayfarerRuin.ground(state) || state.is(CLAY) || state.is(ROOTED_DIRT)
                || state.is(MOSS_BLOCK) || state.is(MUD);
    }

    private static boolean brush(BlockState state) {
        if (state.hasBlockEntity() || !state.getFluidState().isEmpty()) return false;
        return WayfarerRuin.cover(state) || state.is(VINE) || state.is(MOSS_CARPET)
                || state.is(BlockTags.LEAVES) && state.hasProperty(LeavesBlock.PERSISTENT)
                && !state.getValue(LeavesBlock.PERSISTENT);
    }

    static boolean build(WorldGenLevel world,BlockPos base,Kind kind) {
        int x=base.getX()&15,z=base.getZ()&15;
        if (x<2 || x>13 || z<2 || z>13 || world.isOutsideBuildHeight(base.below(2))
                || world.isOutsideBuildHeight(base.above(3))) return false;
        for (int u=-1;u<=1;u++) for (int v=-1;v<=1;v++) {
            var p=base.offset(u,0,v);
            if (!world.getWorldBorder().isWithinBounds(p) || !world.ensureCanWrite(p)
                    || !soil(world.getBlockState(p.below())))
                return false;
            var floor=world.getBlockState(p);
            if (!soil(floor) && (!brush(floor) || !soil(world.getBlockState(p.below(2))))) return false;
            for (int h=1;h<=3;h++) if (!brush(world.getBlockState(p.above(h)))) return false;
        }

        // The camp still has a ration barrel. The two workshops expose their materials directly.
        var pos=base.north().above();
        if (kind==Kind.CAMP) {
            var barrel=CachePlacement.create(world,pos,Direction.SOUTH);
            if (barrel==null) return false;
            var title=Component.translatable("container."+MOD_ID+".wayfarer_stop_"+kind.name);
            barrel.applyComponents(DataComponentMap.EMPTY,DataComponentPatch.builder().set(DataComponents.CUSTOM_NAME,title).build());
            barrel.setLootTable(kind.table,CachePlacement.seed(world.getSeed()^pos.asLong()));
            barrel.getPersistentData().putString(MOD_ID+":wayfarer_stop",kind.name);
            barrel.setChanged();
        }

        for (int u=-1;u<=1;u++) for (int v=-1;v<=1;v++) {
            var foot=base.offset(u,0,v);
            for (int h=3;h>0;h--) {
                var at=foot.above(h);
                if (!at.equals(pos) && !world.isEmptyBlock(at)) put(world,at,AIR.defaultBlockState());
            }
            if (!soil(world.getBlockState(foot))) {
                var support=world.getBlockState(foot.below());
                put(world,foot,(support.is(SAND) ? SANDSTONE : support.is(RED_SAND) ? RED_SANDSTONE
                        : kind==Kind.BARK ? OAK_PLANKS : COBBLESTONE).defaultBlockState());
            }
        }
        var west=base.west().above();
        var east=base.east().above();
        switch (kind) {
            case BARK -> {
                put(world,pos,Materials.DRY_BRANCHES.get().defaultBlockState());
                put(world,west.north(),OAK_LOG.defaultBlockState());
                var timber=STRIPPED_OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS,Direction.Axis.Z);
                put(world,east.north(),timber);
                put(world,east,timber);
                put(world,west,CRAFTING_TABLE.defaultBlockState());
                put(world,west.south(),STRIPPED_OAK_LOG.defaultBlockState());
                // Stripping bench with a bark rack above the horizontal stock.
                put(world,west.north().above(),OAK_FENCE.defaultBlockState());
                put(world,east.north().above(),OAK_FENCE.defaultBlockState());
                for(int dx=-1;dx<=1;dx++)put(world,pos.offset(dx,2,0),
                        STRIPPED_OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS,Direction.Axis.X));
                put(world,east.above(),OAK_SLAB.defaultBlockState());
                put(world,west.south().above(),OAK_SLAB.defaultBlockState());
            }
            case CAMP -> {
                put(world,west.north(),SPRUCE_LOG.defaultBlockState());
                put(world,west,CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT,false));
                put(world,east.north(),SPRUCE_LOG.defaultBlockState());
                put(world,east,ORANGE_CARPET.defaultBlockState());
                put(world,east.south(),ORANGE_CARPET.defaultBlockState());
                // A half-tent shades the sleeping mat while keeping the fire open to the sky.
                put(world,east.north().above(),SPRUCE_FENCE.defaultBlockState());
                put(world,west.north().above(),SPRUCE_FENCE.defaultBlockState());
                put(world,west.north().above(2),SPRUCE_SLAB.defaultBlockState());
                put(world,pos.above(2),WHITE_WOOL.defaultBlockState());
                put(world,east.north().above(2),ORANGE_WOOL.defaultBlockState());
                put(world,east.above(2),WHITE_WOOL.defaultBlockState());
                put(world,east.south().above(2),ORANGE_WOOL.defaultBlockState());
            }
            case DIG -> {
                put(world,pos,Materials.LOOSE_STONES.get().defaultBlockState());
                put(world,base,AIR.defaultBlockState());
                put(world,base.below(),COBBLESTONE.defaultBlockState());
                put(world,west.north(),COBBLESTONE.defaultBlockState());
                put(world,west.north().above(),COBBLESTONE_SLAB.defaultBlockState());
                put(world,west,COBBLESTONE_SLAB.defaultBlockState());
                put(world,east.north(),OAK_FENCE.defaultBlockState());
                put(world,east.north().above(),OAK_FENCE.defaultBlockState());
                put(world,east,GRAVEL.defaultBlockState());
                // Timber derrick, a hanging plumb line, and the exposed cut at its foot.
                for(int dx=0;dx<=1;dx++)put(world,pos.offset(dx,2,0),
                        OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS,Direction.Axis.X));
                put(world,pos.above(2).south(),OAK_LOG.defaultBlockState()
                        .setValue(RotatedPillarBlock.AXIS,Direction.Axis.Z));
                put(world,pos.above(),CHAIN.defaultBlockState());
                put(world,west.south(),ANDESITE_SLAB.defaultBlockState());
            }
        }
        return true;
    }

    private static void put(WorldGenLevel world,BlockPos pos,BlockState state) {
        world.setBlock(pos,state,Block.UPDATE_CLIENTS);
    }
}
