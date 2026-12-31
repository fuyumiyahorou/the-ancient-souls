package dev.theancientsouls.illager.raid;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/** A bounded search of already simulated surface chunks. Never flatten terrain or bypass walls. */
final class SiegeGround {
    private SiegeGround() {}

    @Nullable static BlockPos rally(ServerLevel level,BlockPos center,int attempt) {
        int start=level.random.nextInt(16);
        // Interleave rays on successive retries so narrow banks between samples can be found.
        double phase=(attempt*7 % SiegeData.MAX_MUSTERS)/(double)SiegeData.MAX_MUSTERS;
        for (int i=0;i<48;i++) {
            double angle=(start+i+phase)*Math.PI/8;
            int radius=44+8*(i/16);
            int x=center.getX()+(int)Math.round(radius*Math.cos(angle));
            int z=center.getZ()+(int)Math.round(radius*Math.sin(angle));
            var p=surface(level,x,z);
            if (p==null || Math.abs(p.getY()-center.getY())>14 || level.isVillage(p)
                    || level.getNearestPlayer(x+.5,p.getY(),z+.5,10,false)!=null) continue;
            if (safe(level,p,1.5,3)) return p;
        }
        return null;
    }

    @Nullable static BlockPos surface(ServerLevel level,int x,int z) {
        var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
        if (chunk==null) return null;
        int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)+1;
        var pos=new BlockPos(x,y,z);
        if (y<=level.getMinBuildHeight() || level.isOutsideBuildHeight(y+3)
                || !level.getWorldBorder().isWithinBounds(pos) || !level.isPositionEntityTicking(pos)) return null;
        var floor=chunk.getBlockState(pos.below());
        if (!floor.isSolid() || !floor.getFluidState().isEmpty() || !chunk.getBlockState(pos).getFluidState().isEmpty()
                || floor.is(BlockTags.LEAVES)
                || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CACTUS) || floor.is(Blocks.CAMPFIRE)
                || floor.is(Blocks.SOUL_CAMPFIRE) || floor.hasBlockEntity()) return null;
        return pos;
    }

    private static AABB box(BlockPos pos,double width,double height) {
        double r=width*.5;
        return new AABB(pos.getX()+.5-r,pos.getY(),pos.getZ()+.5-r,
                pos.getX()+.5+r,pos.getY()+height,pos.getZ()+.5+r);
    }

    static boolean safe(ServerLevel level,BlockPos pos,double width,double height) {
        var space=box(pos,width,height);
        if (!level.getWorldBorder().isWithinBounds(space) || !level.isPositionEntityTicking(pos)
                || level.isOutsideBuildHeight(pos.getY()+(int)Math.ceil(height))) return false;
        // noCollision also reads a one-block border around the bounding box.
        for (int x=((int)Math.floor(space.minX)-1)>>4;x<=((int)Math.floor(space.maxX)+1)>>4;x++)
            for (int z=((int)Math.floor(space.minZ)-1)>>4;z<=((int)Math.floor(space.maxZ)+1)>>4;z++)
                if (level.getChunkSource().getChunkNow(x,z)==null) return false;
        return level.noCollision(space) && !level.containsAnyLiquid(space) && level.getEntities(null,space).isEmpty();
    }

    /** Plan all positions before adding the first entity. A cramped or unloaded site postpones the whole muster. */
    @Nullable static List<BlockPos> formation(ServerLevel level,BlockPos rally,List<? extends Mob> roots) {
        var positions=new ArrayList<BlockPos>();
        var occupied=new ArrayList<AABB>();
        for (var mob:roots) {
            double width=mob.getSelfAndPassengers().mapToDouble(e->e.getBbWidth()).max().orElse(1);
            double height=mob.getSelfAndPassengers().mapToDouble(e->e.getBbHeight()).sum();
            if (width>5 || height>9) return null;
            BlockPos found=null;
            for (int ring=0;ring<=4 && found==null;ring++) {
                for (int dx=-ring;dx<=ring && found==null;dx++) for (int dz=-ring;dz<=ring;dz++) {
                    if (Math.max(Math.abs(dx),Math.abs(dz))!=ring) continue;
                    var p=surface(level,rally.getX()+3*dx,rally.getZ()+3*dz);
                    if (p==null || Math.abs(p.getY()-rally.getY())>4 || level.isVillage(p)) continue;
                    var bounds=box(p,width,height).inflate(.25);
                    if (occupied.stream().anyMatch(bounds::intersects) || !safe(level,p,width,height)) continue;
                    found=p;
                    occupied.add(bounds);
                    break;
                }
            }
            if (found==null) return null;
            positions.add(found);
        }
        return positions;
    }
}
