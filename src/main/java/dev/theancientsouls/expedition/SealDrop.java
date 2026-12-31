package dev.theancientsouls.expedition;

import dev.theancientsouls.travel.Travel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** One physical prize per battle. Never let the End portal, void or a boss explosion consume it. */
public final class SealDrop {
    private SealDrop() {}

    public static void place(ServerLevel level,Mob mob,ServerPlayer recipient,ItemStack stack) {
        var center=recipient==null ? mob.blockPosition() : recipient.blockPosition();
        var feet=landing(level,center);
        if (feet==null && recipient!=null) feet=landing(level,mob.blockPosition());
        if (feet==null) {
            // An entirely airborne arena has no safe floor. Suspend it in loaded air, never below build height.
            var at=new BlockPos(center.getX(),Math.clamp(center.getY(),level.getMinBuildHeight()+4,
                    level.getMaxBuildHeight()-3),center.getZ());
            feet=at;
            for (var pos:BlockPos.withinManhattan(at,5,5,5)) {
                if (pos.getY()<level.getMinBuildHeight()+2 || level.isOutsideBuildHeight(pos)
                        || !level.getWorldBorder().isWithinBounds(pos)
                        || level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null
                        || !level.isEmptyBlock(pos)) continue;
                feet=pos.immutable();
                break;
            }
        }
        var item=new ItemEntity(level,feet.getX()+.5,feet.getY()+.4,feet.getZ()+.5,stack);
        item.setDeltaMovement(Vec3.ZERO);
        item.setNoGravity(true);
        item.setInvulnerable(true);
        item.setExtendedLifetime();
        item.setDefaultPickUpDelay();
        level.addFreshEntity(item);
    }

    private static BlockPos landing(ServerLevel level,BlockPos center) {
        for (var pos:BlockPos.spiralAround(center,7,Direction.EAST,Direction.SOUTH)) {
            var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if (chunk==null) continue;
            for (int y=0;y<=8;y++) {
                var floor=pos.above((y&1)==0 ? -(y/2) : (y+1)/2);
                if (safe(level,floor)) return floor.immutable();
            }
            if (level.dimension()!=Level.NETHER) {
                int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX()&15,pos.getZ()&15)+1;
                var surface=new BlockPos(pos.getX(),y,pos.getZ());
                if (safe(level,surface)) return surface;
            }
        }
        return null;
    }

    private static boolean safe(ServerLevel level,BlockPos feet) {
        return Travel.clear(level,feet) && !level.getBlockState(feet.below()).is(Blocks.HOPPER);
    }
}
