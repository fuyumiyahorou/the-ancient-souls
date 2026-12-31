package dev.theancientsouls.check;

import dev.theancientsouls.infernal.wild.InfernalWilds.Kind;
import dev.theancientsouls.infernal.wild.WildGuardian;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Isolated save fixture. Use the actual lair, spawn and one-shot consumption paths. */
final class WildGallery {
    public record Frame(BlockPos floor,int id) {}

    public static Frame stage(ServerPlayer player,String world,Frame previous,Kind kind,float yaw,int beat) {
        var server=player.serverLevel().getServer();
        if (!world.equals(server.getWorldData().getLevelName())) throw new IllegalStateException("foreign world");
        var nether=server.getLevel(Level.NETHER);
        var c=previous==null?player.chunkPosition().getBlockAt(8,180,8):previous.floor;
        // A dimension transfer does not immediately make entities in the destination observable.
        if (previous==null) {
            player.setGameMode(GameType.CREATIVE);
            player.teleportTo(nether,c.getX()+.5,c.getY()+3,c.getZ()+6.5,180,3);
            return new Frame(c,-1);
        }
        if (!nether.isNaturalSpawningAllowed(new ChunkPos(c))) return new Frame(c,-1);
        double height=kind==Kind.BONE?.55:kind==Kind.LAVA?.25:0;
        double aim=kind==Kind.BASIN?(beat==0?1.16:1.35):1.03;
        double distance=kind==Kind.BASIN?5.75:6.25;
        player.setGameMode(GameType.SPECTATOR);
        player.teleportTo(nether,c.getX()+.5,c.getY()+1+height+aim+.42-player.getEyeHeight(),
                c.getZ()+.5+distance,180,(float)Math.toDegrees(Math.atan2(.42,distance)));
        var mob=previous.id<0?null:(WildGuardian)nether.getEntity(previous.id);
        if (mob==null || mob.kind!=kind) {
            if (mob!=null) mob.discard();
            for (int x=-8;x<=8;x++) for (int z=-6;z<=8;z++) {
                nether.setBlock(c.offset(x,-1,z),Blocks.NETHERRACK.defaultBlockState(),2);
                for (int y=0;y<=7;y++) {
                    var block=y==0?Blocks.NETHERRACK:Blocks.AIR;
                    if (z==-6 && y>0) block=Blocks.POLISHED_BLACKSTONE_BRICKS;
                    if (Math.abs(x)==3 && ((y==0 && z==5) || (y==3 && z==-6))) block=Blocks.SHROOMLIGHT;
                    if (kind==Kind.LAVA && y==0 && z==6 && Math.abs(x)<=2) block=Blocks.LAVA;
                    nether.setBlock(c.offset(x,y,z),block.defaultBlockState(),2);
                }
            }
            try {
                var build=Class.forName("dev.theancientsouls.infernal.wild.WildFeature").getDeclaredMethod(
                        "build",WorldGenLevel.class,BlockPos.class,Kind.class);
                var wake=kind.nest().getClass().getDeclaredMethod("wake",ServerLevel.class,BlockPos.class,Kind.class);
                build.setAccessible(true);
                wake.setAccessible(true);
                if (!(boolean)build.invoke(null,nether,c,kind) || !(boolean)wake.invoke(null,nether,c,kind)
                        || (boolean)wake.invoke(null,nether,c,kind))
                    throw new IllegalStateException("one-shot lair failed "+kind);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            var residents=nether.getEntitiesOfClass(WildGuardian.class,new AABB(c).inflate(6));
            if (residents.size()!=1 || residents.getFirst().kind!=kind)
                throw new IllegalStateException("resident count "+kind+" "+residents.size());
            mob=residents.getFirst();
            nether.setBlock(c.south(4),Blocks.SHROOMLIGHT.defaultBlockState(),2);
            mob.setNoAi(true);
            mob.setNoGravity(true);
            mob.moveTo(c.getX()+.5,c.getY()+1+height,c.getZ()+.5,yaw,0);
        }
        mob.setYRot(yaw);
        mob.setYBodyRot(yaw);
        mob.setYHeadRot(yaw);
        try {
            var pose=WildGuardian.class.getDeclaredMethod("pose",int.class);
            pose.setAccessible(true);
            pose.invoke(mob,beat);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return new Frame(c,mob.getId());
    }
}
