package dev.theancientsouls.infernal.wild;

import dev.theancientsouls.infernal.wild.InfernalWilds.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** At most one outcrop per cell. Survey before writing and never reach beyond the generating chunk. */
final class WildFeature extends Feature<NoneFeatureConfiguration> {
    WildFeature() { super(NoneFeatureConfiguration.CODEC); }

    static boolean centered(BlockPos pos) { return (pos.getX()&15)==8 && (pos.getZ()&15)==8; }

    static boolean candidate(long seed,int x,int z) {
        long pick=RandomSupport.mixStafford13(seed^0x6d61676d615f6465L
                ^Math.floorDiv(x,4)*542319971L^Math.floorDiv(z,4)*172177597L);
        return Math.floorMod(x,4)==1+(pick&1) && Math.floorMod(z,4)==1+((pick>>>17)&1);
    }

    static boolean fresh(ChunkStatus status,boolean upgrading,boolean occupied) {
        return !upgrading && !occupied && status.isBefore(ChunkStatus.FEATURES);
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> ctx) {
        if (!(ctx.level() instanceof WorldGenRegion region) || region.getLevel().dimension()!=Level.NETHER) return false;
        var pos=region.getCenter();
        if (ctx.origin().getX()>>4!=pos.x || ctx.origin().getZ()>>4!=pos.z
                || !candidate(region.getSeed(),pos.x,pos.z)) return false;
        var chunk=region.getChunk(pos.x,pos.z);
        if (!fresh(chunk.getPersistedStatus(),chunk.isUpgrading(),chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(start->start.isValid()))) return false;
        int sea=region.getSeaLevel()-1;
        var coast=pos.getBlockAt(8,sea,8);
        // The top of a natural bank commonly sits above the lava surface.
        for (int rise=0;rise<=3;rise++) {
            var bank=coast.above(rise);
            if (region.isEmptyBlock(bank.above()) && build(region,bank,Kind.LAVA,rise)) return true;
        }
        for (int y=Math.min(109,region.getMaxBuildHeight()-8);y>=sea;y--) {
            var floor=coast.atY(y);
            if (!rock(region.getBlockState(floor)) || !region.isEmptyBlock(floor.above())) continue;
            var biome=region.getBiome(floor.above());
            if (biome.is(Biomes.SOUL_SAND_VALLEY) && build(region,floor,Kind.BONE)) return true;
            if (biome.is(Biomes.BASALT_DELTAS) && build(region,floor,Kind.BASIN)) return true;
        }
        return false;
    }

    private static boolean rock(BlockState s) {
        return s.is(Blocks.NETHERRACK) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.BASALT)
                || s.is(Blocks.SOUL_SAND) || s.is(Blocks.SOUL_SOIL) || s.is(Blocks.MAGMA_BLOCK)
                || s.is(Blocks.GRAVEL);
    }

    private static Direction coast(WorldGenLevel world,BlockPos floor) {
        for (var dir:Direction.Plane.HORIZONTAL) {
            var edge=floor.relative(dir,6);
            int lava=0;
            for (int i=-2;i<=2;i++) {
                var p=edge.relative(dir.getClockWise(),i);
                if (world.getBlockState(p).is(Blocks.LAVA) && world.isEmptyBlock(p.above())) lava++;
            }
            if (lava>=3) return dir;
        }
        return null;
    }

    static boolean build(WorldGenLevel world,BlockPos floor,Kind kind) {
        return build(world,floor,kind,0);
    }

    static boolean build(WorldGenLevel world,BlockPos floor,Kind kind,int rise) {
        if (!centered(floor) || !rock(world.getBlockState(floor))) return false;
        var sea=kind==Kind.LAVA?coast(world,floor.below(rise)):null;
        if (kind==Kind.LAVA && sea==null) return false;
        // Survey both sides of the uneven bank before writing. Never fill a fluid, ore or block entity.
        int relief=kind==Kind.BONE?2:3;
        for (int dx=-4;dx<=4;dx++) for (int dz=-4;dz<=4;dz++) {
            int r=dx*dx+dz*dz;
            if (r>20 && !(kind==Kind.BONE && Math.abs(dx)==4 && Math.abs(dz)==3)) continue;
            var p=floor.offset(dx,0,dz);
            int depth=0;
            while (depth<relief && world.isEmptyBlock(p.below(depth))) depth++;
            var base=world.getBlockState(p.below(depth));
            if (!rock(base) && !(kind==Kind.LAVA && depth>0 && depth==rise && base.is(Blocks.LAVA))) return false;
            for (int h=1;h<=6;h++) {
                var state=world.getBlockState(p.above(h));
                if (!state.isAir() && (h>relief || !rock(state))) return false;
            }
        }
        for (int dx=-4;dx<=4;dx++) for (int dz=-4;dz<=4;dz++) {
            int r=dx*dx+dz*dz;
            if (r>20 && !(kind==Kind.BONE && Math.abs(dx)==4 && Math.abs(dz)==3)) continue;
            var p=floor.offset(dx,0,dz);
            for (int h=1;h<=relief;h++) if (!world.isEmptyBlock(p.above(h))) put(world,p.above(h),Blocks.AIR);
            if (world.isEmptyBlock(p)) {
                for (int depth=1;depth<relief && world.isEmptyBlock(p.below(depth));depth++)
                    put(world,p.below(depth),kind==Kind.BONE?Blocks.SOUL_SOIL:Blocks.BASALT);
            }
            int vein=Math.floorMod(dx*7+dz*11+r,9);
            Block surface=switch (kind) {
                case BONE -> vein<3?Blocks.SOUL_SAND:Blocks.SOUL_SOIL;
                case LAVA -> vein==0 && r>9?Blocks.MAGMA_BLOCK:vein<5?Blocks.BLACKSTONE:Blocks.BASALT;
                case BASIN -> r>11 && vein<4?Blocks.MAGMA_BLOCK:vein==6?Blocks.BLACKSTONE:Blocks.SMOOTH_BASALT;
            };
            put(world,p,surface);
            if (kind==Kind.BASIN && r>=15 && dx!=0 && dz!=0) {
                // A split caldera with a high back, four routes through the rim and a cooled spillway.
                int height=1+(vein%2)+(dz<0 ? 2:0)+(dx==-3?1:0);
                for (int i=1;i<=height;i++) put(world,p.above(i),i==height?Blocks.SMOOTH_BASALT:Blocks.BASALT);
                if (height>=4) put(world,p.above(height+1),Blocks.MAGMA_BLOCK);
            } else if (kind==Kind.BASIN && r>8 && dx!=0 && dz!=0) {
                put(world,p,dx<0 && dz<0?Blocks.MAGMA_BLOCK:Blocks.POLISHED_BASALT);
                if (Math.abs(dx)==Math.abs(dz)) put(world,p.above(),Blocks.BLACKSTONE_SLAB);
            }
            if (r==2) put(world,p,kind==Kind.BONE?Blocks.BONE_BLOCK:Blocks.CHISELED_POLISHED_BLACKSTONE);
        }
        if (kind==Kind.BONE) ribs(world,floor);
        if (kind==Kind.LAVA) {
            // Open toward the lava. The tallest chimney marks the landward side of the nest.
            for (int side=-1;side<=1;side+=2) for (int i=-2;i<=2;i++) {
                var foot=floor.relative(sea,i).relative(sea.getClockWise(),side*4);
                int height=3-i-(side<0?1:0);
                for (int y=1;y<=height;y++) put(world,foot.above(y),y==height?Blocks.BLACKSTONE:Blocks.BASALT);
                if (i==-2) put(world,foot.above(height),Blocks.MAGMA_BLOCK);
                var shoulder=foot.relative(sea.getClockWise(),-side);
                if (i==-2) {
                    for (int y=1;y<height;y++) put(world,shoulder.above(y),y%3==0?Blocks.MAGMA_BLOCK:Blocks.BLACKSTONE);
                    put(world,shoulder.above(height),Blocks.SMOOTH_BASALT);
                } else if (i==2) put(world,shoulder.above(),Blocks.BLACKSTONE_SLAB);
            }
            for (int side:new int[]{-1,1}) {
                var tooth=floor.relative(sea,-3).relative(sea.getClockWise(),side*2);
                put(world,tooth.above(),Blocks.BASALT);
                put(world,tooth.above(2),Blocks.BLACKSTONE);
                put(world,tooth.above(3),Blocks.MAGMA_BLOCK);
            }
        }
        put(world,floor,kind.nest());
        world.scheduleTick(floor,kind.nest(),40);
        return true;
    }

    private static void ribs(WorldGenLevel world,BlockPos floor) {
        for (int z=-3;z<=3;z+=3) for (int side=-1;side<=1;side+=2) {
            int height=z==0?5:4;
            for (int y=1;y<=height;y++) put(world,floor.offset(side*4,y,z),Blocks.BONE_BLOCK);
            for (int x=2;x<=3;x++)
                world.setBlock(floor.offset(side*x,height,z),Blocks.BONE_BLOCK.defaultBlockState()
                        .setValue(RotatedPillarBlock.AXIS,Direction.Axis.X),Block.UPDATE_CLIENTS);
            put(world,floor.offset(side*2,height+1,z),Blocks.BONE_BLOCK);
            put(world,floor.offset(side*3,height-1,z),Blocks.BONE_BLOCK);
            put(world,floor.offset(side*3,1,z),Blocks.BONE_BLOCK);
        }
        // The spinal ridge hangs above the clear three-block entrance and the resident's flight path.
        for (int z=-3;z<=3;z++) {
            world.setBlock(floor.offset(0,5,z),Blocks.BONE_BLOCK.defaultBlockState()
                    .setValue(RotatedPillarBlock.AXIS,Direction.Axis.Z),Block.UPDATE_CLIENTS);
            if (z%3==0) {
                for (int side:new int[]{-1,1}) put(world,floor.offset(side,5,z),Blocks.BONE_BLOCK);
                put(world,floor.offset(0,6,z),Blocks.BONE_BLOCK);
            }
        }
    }

    private static void put(WorldGenLevel level,BlockPos p,Block block) {
        level.setBlock(p,block.defaultBlockState(),Block.UPDATE_CLIENTS);
    }
}
