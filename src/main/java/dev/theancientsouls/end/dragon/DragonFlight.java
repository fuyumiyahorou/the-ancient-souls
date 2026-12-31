package dev.theancientsouls.end.dragon;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One clock for flight and one for health. Crossing either health threshold never rewinds a landing. */
final class DragonFlight {
    private static final int AIR=0, DESCEND=1, WALK=2;
    private DragonFlight() {}

    private static Player focus(ServerLevel level,EnderDragon dragon,CompoundTag tag) {
        if (tag.hasUUID("Focus") && level.getEntity(tag.getUUID("Focus")) instanceof Player player
                && DragonArts.eligible(player)) return player;
        if (dragon.tickCount%10!=0) return null;
        var player=level.getNearestPlayer(dragon.getX(),dragon.getY(),dragon.getZ(),170,
                entity->entity instanceof Player candidate && DragonArts.eligible(candidate));
        if (player!=null) tag.putUUID("Focus",player.getUUID());
        return player;
    }

    private static void remember(CompoundTag tag,Vec3 point) {
        tag.putDouble("X",point.x);
        tag.putDouble("Y",point.y);
        tag.putDouble("Z",point.z);
    }

    private static Vec3 destination(CompoundTag tag) {
        return new Vec3(tag.getDouble("X"),tag.getDouble("Y"),tag.getDouble("Z"));
    }

    static void tick(ServerLevel level,EnderDragon dragon,CompoundTag tag,int phase) {
        Player target=focus(level,dragon,tag);
        if (target==null) {
            dragon.setDeltaMovement(Vec3.ZERO);
            tag.remove("Rift");
            return;
        }
        advance(level,dragon,tag,phase,target);
    }

    static void advance(ServerLevel level,EnderDragon dragon,CompoundTag tag,int phase,Player target) {
        int mode=Math.clamp(tag.getInt("Mode"),AIR,WALK);
        int tick=Math.clamp(tag.getInt("Clock"),0,500);
        var manager=dragon.getPhaseManager();
        if (mode==WALK) {
            if (manager.getCurrentPhase().getPhase()!=EnderDragonPhase.SITTING_SCANNING)
                manager.setPhase(EnderDragonPhase.SITTING_SCANNING);
        } else if (manager.getCurrentPhase().getPhase()!=EnderDragonPhase.HOLDING_PATTERN) {
            manager.setPhase(EnderDragonPhase.HOLDING_PATTERN);
        }
        dragon.setDeltaMovement(Vec3.ZERO);
        DragonArts.riftTick(level,dragon,tag);
        if (mode==AIR) {
            if (tick==42 && phase==3) flank(level,dragon,target);
            if (tick==72) {
                Vec3 aim=target.position().add(0,2,0);
                remember(tag,aim);
                dragon.playSound(SoundEvents.ENDER_DRAGON_GROWL,2,.78f);
            }
            if (tick>=72 && tick<138 && tag.contains("X")) {
                var aim=destination(tag);
                face(dragon,aim);
                if (tick>=87) {
                    toward(level,dragon,aim,phase==3?1.8:1.45);
                    if (dragon.distanceToSqr(aim)<9) {
                        DragonArts.swoop(level,dragon);
                        tick=138;
                    }
                }
            } else {
                // Resume tangential flight after a dive. Avoid instant attacks on materialising.
                double angle=Math.atan2(dragon.getZ(),dragon.getX())+.32;
                Vec3 waypoint=new Vec3(28*Math.cos(angle),87+6*Math.sin(angle*2),28*Math.sin(angle));
                face(dragon,tick==168 || phase>=2 && tick==207 ? target.position() : waypoint);
                toward(level,dragon,waypoint,.84);
                if (tick==168 || phase>=2 && tick==207) DragonArts.breath(level,dragon,target);
            }
            if (tick>=235 && tick%10==5) {
                Vec3 floor=landing(level,dragon,target.position(),tick/10);
                if (floor!=null) {
                    remember(tag,floor);
                    mode=DESCEND;
                    tick=-1;
                } else if (tick>=315) tick=-1;
            }
        } else if (mode==DESCEND) {
            Vec3 feet=destination(tag);
            face(dragon,feet);
            toward(level,dragon,feet,.9);
            if (dragon.distanceToSqr(feet)<.05 || tick>120) {
                if (dragon.distanceToSqr(feet)<.05 && valid(level,dragon,feet)) {
                    mode=WALK;
                    dragon.playSound(SoundEvents.ENDER_DRAGON_FLAP,2,.68f);
                } else mode=AIR;
                tick=-1;
            }
        } else {
            walk(level,dragon,target,tag,phase,tick);
            if (tick>=199) {
                dragon.playSound(SoundEvents.ENDER_DRAGON_FLAP,2,1.25f);
                tag.remove("Focus");
                tag.remove("X");
                mode=AIR;
                tick=-1;
            }
        }
        tag.putInt("Clock",tick+1);
        tag.putInt("Mode",mode);
    }

    private static void walk(ServerLevel level,EnderDragon dragon,Player player,CompoundTag tag,int phase,int tick) {
        // Between attacks the body walks towards the victim. The weapon bearing then locks through recovery.
        if (tick<22 || tick>=49 && tick<68 || tick>=126 && tick<147) {
            face(dragon,player.position());
            Vec3 direction=player.position().subtract(dragon.position()).multiply(1,0,1);
            if (direction.lengthSqr()>36 && tick%2==0) {
                Vec3 to=dragon.position().add(direction.normalize().scale(.38));
                if (to.horizontalDistanceSqr()<=32*32) {
                    var ground=surface(level,to.x,to.z);
                    if (ground!=null && Math.abs(ground.y-dragon.getY())<=1.1 && valid(level,dragon,ground))
                        toward(level,dragon,new Vec3(to.x,ground.y,to.z),.38);
                }
            }
        }
        if (tick==22 || tick==68 || tick==101) dragon.playSound(SoundEvents.ENDER_DRAGON_GROWL,1.3f,tick==101?.64f:1);
        if (tick==32) DragonArts.melee(level,dragon,DragonArts.BITE);
        if (tick==80) DragonArts.melee(level,dragon,DragonArts.CLAW);
        if (tick==113) DragonArts.melee(level,dragon,DragonArts.TAIL);
        if (tick==150) DragonArts.breath(level,dragon,player);
        if (phase==3) {
            if (tick==48) DragonArts.rift(level,player,tag);
            if (tick==132) DragonArts.gravity(level,dragon);
        }
    }

    static Vec3 landing(ServerLevel level,EnderDragon dragon,Vec3 player,int start) {
        double axis=Math.atan2(player.z,player.x);
        for (int i=0;i<8;i++) {
            double angle=axis+(start+i)*Math.PI/4;
            double radius=(start&1)==0 ? 14:21;
            var feet=surface(level,radius*Math.cos(angle),radius*Math.sin(angle));
            if (feet!=null && valid(level,dragon,feet)) return feet;
        }
        return null;
    }

    private static Vec3 surface(ServerLevel level,double x,double z) {
        int bx=Mth.floor(x),bz=Mth.floor(z);
        if (level.getChunkSource().getChunkNow(bx>>4,bz>>4)==null) return null;
        int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,bx,bz);
        if (y<32 || y>82) return null;
        return new Vec3(x,y+1.5,z);
    }

    static boolean valid(ServerLevel level,EnderDragon dragon,Vec3 point) {
        var floor=BlockPos.containing(point.add(0,-2,0));
        if (!level.hasChunksAt(floor.offset(-5,0,-5),floor.offset(5,0,5))) return false;
        for (int x=-3;x<=3;x+=3) for (int z=-3;z<=3;z+=3) {
            var at=surface(level,point.x+x,point.z+z);
            if (at==null || Math.abs(at.y-point.y)>1) return false;
            var below=BlockPos.containing(at.add(0,-2,0));
            if (!level.getBlockState(below).isFaceSturdy(level,below,Direction.UP)
                    || !level.getFluidState(below).isEmpty()) return false;
        }
        var volume=new AABB(point.x-4,point.y,point.z-4,point.x+4,point.y+5,point.z+4);
        return level.getWorldBorder().isWithinBounds(volume) && !level.getBlockCollisions(dragon,volume).iterator().hasNext();
    }

    private static void flank(ServerLevel level,EnderDragon dragon,Player target) {
        Vec3 axis=target.position().subtract(dragon.position()).multiply(1,0,1).normalize();
        for (int sign=-1;sign<=1;sign+=2) {
            Vec3 to=dragon.position().add(sign*axis.z*12,0,-sign*axis.x*12);
            var feet=surface(level,to.x,to.z);
            if (feet==null || to.horizontalDistanceSqr()>40*40 || !valid(level,dragon,feet) || to.y<feet.y+6) continue;
            var body=dragon.getBoundingBox().move(to.subtract(dragon.position()));
            if (!level.hasChunksAt(BlockPos.containing(body.minX,body.minY,body.minZ),
                    BlockPos.containing(body.maxX,body.maxY,body.maxZ))
                    || !level.noCollision(dragon,body)) continue;
            dragon.playSound(SoundEvents.ENDERMAN_TELEPORT,2,.6f);
            dragon.teleportTo(to.x,to.y,to.z);
            face(dragon,target.position());
            dragon.playSound(SoundEvents.ENDER_DRAGON_GROWL,2,1.25f);
            return;
        }
    }

    private static void face(EnderDragon dragon,Vec3 to) {
        var line=to.subtract(dragon.position());
        float angle=(float)Math.toDegrees(Math.atan2(line.x,-line.z));
        dragon.setYRot(Mth.approachDegrees(dragon.getYRot(),angle,12));
    }

    private static void toward(ServerLevel level,EnderDragon dragon,Vec3 target,double speed) {
        Vec3 delta=target.subtract(dragon.position());
        if (delta.lengthSqr()>speed*speed) delta=delta.normalize().scale(speed);
        Vec3 at=dragon.position().add(delta);
        if (!level.hasChunkAt(BlockPos.containing(at))) return;
        dragon.setDeltaMovement(delta);
        dragon.setPos(at);
    }
}
