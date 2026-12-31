package dev.theancientsouls.myth.east;

import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.myth.east.EasternMyths.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

import static dev.theancientsouls.myth.east.EasternMyths.Kind.*;
import static net.minecraft.world.level.block.Blocks.*;

/** One surveyed site per candidate chunk. The two roaming species leave the terrain untouched. */
final class EasternFeature extends Feature<NoneFeatureConfiguration> {
    EasternFeature() { super(NoneFeatureConfiguration.CODEC); }

    static boolean candidate(long seed,int x,int z) {
        long bits=RandomSupport.mixStafford13(seed^0x4c4f4e475348454eL
                ^Math.floorDiv(x,6)*341873128712L^Math.floorDiv(z,6)*132897987541L);
        return Math.floorMod(x,6)==1+(bits&3) && Math.floorMod(z,6)==1+((bits>>>9)&3);
    }

    static boolean fresh(ChunkAccess chunk,int stage) {
        return stage>=EasternMyths.STAGE && !chunk.isUpgrading()
                && chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                && !chunk.hasAnyStructureReferences() && chunk.getAllStarts().values().stream().noneMatch(s->s.isValid())
                && chunk.getExistingDataOrNull(EasternMyths.SITE.get())==null;
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        if (!(ctx.level() instanceof WorldGenRegion world) || world.getLevel().dimension()!=Level.OVERWORLD) return false;
        var chunk=world.getCenter();
        if (!chunk.equals(new ChunkPos(ctx.origin())) || !candidate(world.getSeed(),chunk.x,chunk.z)) return false;
        var terrain=world.getChunk(chunk.x,chunk.z);
        if (!fresh(terrain,WorldPressure.generationStage(world.getLevel()))) return false;
        var center=chunk.getBlockAt(8,0,8);
        int top=world.getHeight(Heightmap.Types.WORLD_SURFACE_WG,center.getX(),center.getZ());
        if (top>=world.getMaxBuildHeight()-18 || top<=world.getMinBuildHeight()+10) return false;
        var surface=center.atY(top);
        var biome=world.getBiome(surface);
        if (biome.is(Biomes.MUSHROOM_FIELDS)) return false;
        boolean coast=biome.is(BiomeTags.IS_OCEAN);
        boolean lake=biome.is(BiomeTags.IS_RIVER) || biome.is(Biomes.SWAMP);
        boolean wood=biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_JUNGLE);
        if (coast || lake) {
            if (coast && ctx.random().nextBoolean()) {
                int y=world.getHeight(Heightmap.Types.OCEAN_FLOOR_WG,center.getX(),center.getZ());
                if (top-y>=9 && install(world,center.atY(y),XUANWU)) return true;
            }
            if (install(world,surface.below(3),JIAO)) return true;
        } else if (wood || biome.is(Biomes.MEADOW) || biome.is(Biomes.PLAINS) || biome.is(Biomes.CHERRY_GROVE)) {
            for (int i=0;i<9;i++) {
                var cover=world.getBlockState(surface.below());
                if (!cover.is(BlockTags.LEAVES) && !cover.is(SHORT_GRASS) && !cover.is(FERN)
                        && !cover.is(TALL_GRASS) && !cover.is(SNOW) && !cover.isAir()) break;
                surface=surface.below();
            }
            if (ctx.random().nextBoolean() && install(world,surface,PHOENIX)) return true;
            if (install(world,surface,TIGER)) return true;
        }
        // Require a roof and a large naturally dry chamber, including the full flight lane.
        for (int y=Math.min(30,top-14);y>world.getMinBuildHeight()+6;y--) {
            var at=center.atY(y);
            if (world.isEmptyBlock(at) && world.getBlockState(at.below()).is(BlockTags.BASE_STONE_OVERWORLD)
                    && install(world,at,ZHU)) return true;
        }
        return false;
    }

    static boolean install(WorldGenLevel world,BlockPos floor,Kind kind) {
        if ((floor.getX()&15)!=8 || (floor.getZ()&15)!=8 || world.isOutsideBuildHeight(floor.above(16))
                || world.isOutsideBuildHeight(floor.below(2))) return false;
        var chunk=world.getChunk(floor);
        if (chunk.getExistingDataOrNull(EasternMyths.SITE.get())!=null) return false;
        int radius=switch(kind) { case PHOENIX,ZHU -> 4; case XUANWU -> 3; default -> 2; };
        int height=switch(kind) { case PHOENIX -> 15; case XUANWU -> 5; case ZHU -> 7; default -> 3; };
        for (int x=-radius;x<=radius;x++) for (int z=-radius;z<=radius;z++) {
            var p=floor.offset(x,0,z);
            var ground=world.getBlockState(p.below());
            if ((kind==TIGER || kind==PHOENIX) && Math.abs(x)<2 && Math.abs(z)<2
                    && !(ground.is(BlockTags.DIRT) || ground.is(MOSS_BLOCK))) return false;
            if (kind==XUANWU && (Math.abs(x)==3 || Math.abs(z)==3) && !(ground.is(SAND) || ground.is(GRAVEL)
                    || ground.is(BlockTags.BASE_STONE_OVERWORLD) || ground.is(CLAY) || ground.is(DIRT))) return false;
            if (kind==ZHU && x==0 && z==0 && !ground.is(BlockTags.BASE_STONE_OVERWORLD)) return false;
            for (int h=0;h<height;h++) {
                var s=world.getBlockState(p.above(h));
                if (kind.aquatic()) {
                    if (!s.is(WATER) || !s.getFluidState().isSource()) return false;
                } else if (!s.isAir() && !(kind!=ZHU && (s.is(SHORT_GRASS) || s.is(TALL_GRASS) || s.is(FERN)
                        || s.is(SNOW) || s.is(BlockTags.LEAVES) && (h>=3 || Math.abs(x)>1 || Math.abs(z)>1)))) return false;
            }
        }
        if (kind==PHOENIX) tree(world,floor);
        if (kind==XUANWU) ruins(world,floor);
        if (kind==ZHU) shrine(world,floor);
        var home=switch(kind) {
            case PHOENIX -> floor.above(11);
            case ZHU -> floor.above(2);
            case XUANWU -> floor.above();
            default -> floor;
        };
        chunk.setData(EasternMyths.SITE.get(),EasternTerritory.create(kind,home));
        return true;
    }

    private static void put(WorldGenLevel world,BlockPos p,Block block) {
        var s=block.defaultBlockState();
        if (block instanceof LeavesBlock) s=s.setValue(LeavesBlock.PERSISTENT,true);
        world.setBlock(p,s,Block.UPDATE_CLIENTS);
    }

    private static void tree(WorldGenLevel world,BlockPos c) {
        // A hollow shrine beneath a split crown. Root steps wind from the south to the nest.
        for (int h=0;h<10;h++) {
            put(world,c.above(h),h<3?AIR:h==3?SHROOMLIGHT:BIRCH_LOG);
            if (h<7) for (var d:Direction.Plane.HORIZONTAL)
                if (h>=3 || d!=Direction.SOUTH) put(world,c.above(h).relative(d),STRIPPED_OAK_LOG);
        }
        for (int sx:new int[]{-1,1}) for (int sz:new int[]{-1,1}) {
            for (int n=1;n<=3;n++) {
                var fork=c.offset(sx*n,5+n,sz*n);
                put(world,fork,STRIPPED_BIRCH_LOG);
                put(world,fork.above(),OAK_LEAVES);
            }
            for (int i=0;i<=3;i++) {
                var root=c.offset(sx, i, sz);
                put(world,root,i==2?CHERRY_LOG:STRIPPED_BIRCH_LOG);
            }
            if (sx==1) {
                put(world,c.offset(2,0,2*sz),MOSS_BLOCK);
                put(world,c.offset(2,1,2*sz),FLOWERING_AZALEA);
            }
        }
        for (var d:Direction.Plane.HORIZONTAL) for (int n=1;n<=4;n++) {
            var fork=c.relative(d,n).above(5+n);
            put(world,fork,BIRCH_LOG);
            put(world,fork.below(),STRIPPED_OAK_LOG);
        }
        for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++) {
            int r=x*x+z*z;
            var p=c.offset(x,10,z);
            if (r<=8) put(world,p,r>4?OAK_LOG:HAY_BLOCK);
            if (r>8 && r<=20) {
                put(world,p.below(),OAK_LEAVES);
                if (x!=0 && z!=0) put(world,p,(x+z)%3==0?FLOWERING_AZALEA_LEAVES:AZALEA_LEAVES);
                if (r>=13 && Math.abs(x)>=2 && Math.abs(z)>=2) put(world,p.above(),FLOWERING_AZALEA_LEAVES);
            }
        }
        for (int i=0;i<=10;i++) {
            var step=c.offset(i<3?-i:i<=9?-3:-2,i,i<3?3:Math.max(-3,6-i));
            for (int h=1;h<=3;h++) put(world,step.above(h),AIR);
            put(world,step,i%4==3?SHROOMLIGHT:CHERRY_PLANKS);
            if (i==3 || i==6 || i==9) for (int y=0;y<i;y++)
                put(world,step.below(i-y),y==0?MOSS_BLOCK:CHERRY_LOG);
        }
    }

    private static void ruins(WorldGenLevel world,BlockPos c) {
        for (int x=-3;x<=3;x++) for (int z=-3;z<=3;z++) {
            var p=c.offset(x,0,z);
            int a=Math.abs(x),b=Math.abs(z);
            put(world,p,a==b?DARK_PRISMARINE:a+b==3?SEA_LANTERN:PRISMARINE);
            if (a==3 && b>=2 || b==3 && a>=2) {
                int height=a==b && x!=z?2:4;
                for (int h=1;h<height;h++) put(world,p.above(h),h==3?SEA_LANTERN:PRISMARINE_BRICKS);
                if (height==4) put(world,p.above(4),DARK_PRISMARINE);
            }
            if (a==3 && b<2 || b==3 && a<2) put(world,p.above(4),a+b==3?DARK_PRISMARINE:PRISMARINE_BRICKS);
            if (a==2 && b==2) put(world,p.above(4),DARK_PRISMARINE);
        }
    }

    private static void shrine(WorldGenLevel world,BlockPos c) {
        // Keep the candle dragon's flight path and all four natural cave approaches open.
        for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++) {
            var p=c.offset(x,0,z);
            var ground=world.getBlockState(p.below());
            if (!(ground.is(BlockTags.BASE_STONE_OVERWORLD) || ground.is(TUFF) || ground.is(CALCITE))) continue;
            int ax=Math.abs(x),az=Math.abs(z);
            put(world,p.below(),ax+az==3?RED_TERRACOTTA:ax==az?CHISELED_DEEPSLATE:DEEPSLATE_TILES);
            if (ax>=3 && az>=3) {
                int height=ax==az?6:3;
                for (int i=0;i<height;i++) put(world,p.above(i),
                        i==height-1?SHROOMLIGHT:i==0?POLISHED_DEEPSLATE:RED_TERRACOTTA);
            } else if (ax==4 && az==2 || az==4 && ax==2) {
                put(world,p,CHISELED_DEEPSLATE);
                put(world,p.above(),OCHRE_FROGLIGHT);
            }
        }
    }
}
