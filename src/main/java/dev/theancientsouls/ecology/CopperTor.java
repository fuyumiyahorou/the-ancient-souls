package dev.theancientsouls.ecology;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import static net.minecraft.world.level.block.Blocks.*;

/** A wind-cut stone overhang. Only the existing den block can wake a Copperback. */
public final class CopperTor extends Feature<NoneFeatureConfiguration> {
    private static final DeferredRegister<Feature<?>> FEATURES =
        DeferredRegister.create(Registries.FEATURE, TheAncientSouls.MOD_ID);

    public CopperTor() { super(NoneFeatureConfiguration.CODEC); }

    public static void register(IEventBus bus) {
        FEATURES.register("copper_tor", CopperTor::new);
        FEATURES.register(bus);
    }

    // Leave at least two chunks between candidate columns of adjacent regions.
    public static boolean candidate(long seed, int cx, int cz) {
        long hash = RandomSupport.mixStafford13(seed ^ 0x436f70706572L ^
            Math.floorDiv(cx,5) * 491982511L ^ Math.floorDiv(cz,5) * 126511627L);
        return Math.floorMod(cx,5)==1+Math.floorMod(hash,3) && Math.floorMod(cz,5)==1+Math.floorMod(hash>>>18,3);
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        if (!(ctx.level() instanceof WorldGenRegion world) || world.getLevel().dimension()!=Level.OVERWORLD) return false;
        var chunk=world.getCenter();
        if (chunk.x!=ctx.origin().getX()>>4 || chunk.z!=ctx.origin().getZ()>>4
            || !candidate(world.getSeed(),chunk.x,chunk.z)) return false;
        var access=world.getChunk(chunk.x,chunk.z);
        if (!access.getPersistedStatus().isBefore(ChunkStatus.FEATURES) || access.hasAnyStructureReferences()
                || access.getAllStarts().values().stream().anyMatch(start->start.isValid())) return false;
        int start=ctx.random().nextInt(4);
        var center=chunk.getBlockAt(8,0,8);
        // Shift within the same chunk on rough ground, never clear a sapling or a forage pile.
        for(int distance=0;distance<=3;distance++) {
            for(int dx=-distance;dx<=distance;dx++) for(int dz=-distance;dz<=distance;dz++) {
                if(Math.abs(dx)+Math.abs(dz)!=distance || dx>2 || dz>2) continue;
                int x=center.getX()+dx, z=center.getZ()+dz;
                int floor=world.getHeight(Heightmap.Types.OCEAN_FLOOR,x,z)-1;
                if (floor<world.getSeaLevel()-1 || floor>175) continue;
                var c=new BlockPos(x,floor,z);
                var biome=world.getBiome(c);
                if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER) || biome.is(Biomes.MUSHROOM_FIELDS)
                        || biome.is(Biomes.DEEP_DARK)) continue;
                for(int i=0;i<4;i++) {
                    var out=Direction.from2DDataValue((start+i)&3);
                    if (build(world,c,out,ctx.random())) return true;
                }
            }
        }
        return false;
    }

    private static boolean earth(BlockState s) {
        return !s.hasBlockEntity() && s.getFluidState().isEmpty()
            && (s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.TERRACOTTA)
                || s.is(STONE) || s.is(ANDESITE) || s.is(GRANITE) || s.is(DIORITE) || s.is(SANDSTONE)
                || s.is(RED_SANDSTONE) || s.is(GRAVEL) || s.is(SNOW_BLOCK));
    }

    private static boolean soft(BlockState s) {
        return s.isAir() || s.is(SNOW) || s.is(SHORT_GRASS) || s.is(TALL_GRASS) || s.is(FERN) || s.is(LARGE_FERN);
    }

    private static boolean fits(WorldGenLevel world,BlockPos c,Direction out) {
        var right=out.getClockWise();
        for (int d=-4; d<=5; d++) for (int side=-4; side<=4; side++) {
            if (d<=4 && Math.abs(d)+Math.abs(side)>6 || d==5 && Math.abs(side)>1) continue;
            var p=c.relative(out,d).relative(right,side);
            // A supported floor and an unobstructed entrance. Do not replace wood, ores, ruins or liquids.
            if(!earth(world.getBlockState(p.below()))) return false;
            boolean entrance=d>=4 && Math.abs(side)<=1;
            for(int y=0;y<=7;y++) {
                var state=world.getBlockState(p.above(y));
                if (y==0 && earth(state) || y==1 && !entrance && earth(state)) continue;
                if (!soft(state)) return false;
            }
            if (entrance && !earth(world.getBlockState(p))) return false;
        }
        return true;
    }

    static boolean build(WorldGenLevel world,BlockPos c,Direction out,RandomSource random) {
        if (!out.getAxis().isHorizontal() || world.isOutsideBuildHeight(c.below()) || world.isOutsideBuildHeight(c.above(7))
                || (c.getX()&15)<5 || (c.getX()&15)>10 || (c.getZ()&15)<5 || (c.getZ()&15)>10
                || !world.getWorldBorder().isWithinBounds(c.offset(-5,-1,-5))
                || !world.getWorldBorder().isWithinBounds(c.offset(5,7,5))
                || !world.ensureCanWrite(c.offset(-5,-1,-5)) || !world.ensureCanWrite(c.offset(5,7,5))
                || world.getBiome(c.above()).is(Biomes.DEEP_DARK)
                || !fits(world,c,out)) return false;
        var right=out.getClockWise();
        // Preserve the silhouette and the walkable throat. Weather only the exposed crown.
        var surface=world.getBlockState(c);
        boolean snow=surface.is(SNOW_BLOCK) || world.getBlockState(c.above()).is(SNOW);
        Block cap=surface.is(RED_SAND) || surface.is(RED_SANDSTONE) ? RED_SANDSTONE
            : surface.is(SAND) || surface.is(SANDSTONE) ? SANDSTONE : surface.is(GRASS_BLOCK) ? GRASS_BLOCK : null;
        int tilt=random.nextBoolean()?1:-1;
        for (int d=-4; d<=4; d++) for (int side=-4; side<=4; side++) {
            int edge=Math.abs(side)+Math.abs(d);
            if (edge>6 || d==4 && Math.abs(side)<=1) continue;
            var p=c.relative(out,d).relative(right,side);
            // The den bends around a central fin. A side alcove and a
            // second low exit cut across the vein without exposing the nest.
            boolean gallery=d==0 && side*tilt>=2 || d==1 && side==tilt*2;
            boolean tunnel=d>=-1 && Math.abs(side)<=1 || gallery;
            int height=6-Math.max(Math.abs(d+1),Math.abs(side-tilt))-random.nextInt(2);
            if (edge>=5) height-=1;
            if (tunnel) height=Math.max(4,height);
            else if (d>=-2 && d<=2 && Math.abs(side)<=2) height=Math.max(height,4);
            else if (Math.abs(side)==2 && d==3) height=3;
            else height=Math.max(height,1);
            if (d==-2 && side*tilt>=0 && side*tilt<=2) height=side==tilt?6:5;
            if (d==-3 && side*tilt==-2) height=5;
            if (d==3 && Math.abs(side)==2) height=side==tilt*2?5:4;
            if (d==2 && Math.abs(side)==2) height=Math.max(height,5);
            for(int y=0;y<=7;y++) {
                Block material;
                if (y==0) material=STONE;
                else if (snow && y==height+1) material=SNOW;
                else if (y>height || tunnel && y<=(gallery?2:3)) material=AIR;
                else if (d==-2 && y==2 || gallery && y==3 || d==3 && Math.abs(side)==2 && y==3) material=GRANITE;
                else if (d==-2 && side==tilt && y>=4) material=DRIPSTONE_BLOCK;
                else if (d>=1 && Math.abs(side)==2 && y<=2) material=COBBLED_DEEPSLATE;
                else if (d>=1 && y==4 && Math.abs(side)<=2 && (side*tilt+d)%3!=0) material=DRIPSTONE_BLOCK;
                else if (y==height && edge>=4 && random.nextInt(3)==0) material=GRANITE;
                else material=random.nextInt(4)==0?TUFF:STONE;
                if (cap!=null && y==height && !tunnel && material==STONE && (edge>=4 || side*tilt<0))
                    material=cap;
                var pos=p.above(y);
                if(!world.getBlockState(pos).is(material)) world.setBlock(pos,material.defaultBlockState(),2);
            }
        }
        return DenFeature.inset(world,c,random);
    }
}
