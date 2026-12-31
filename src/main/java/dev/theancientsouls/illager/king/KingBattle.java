package dev.theancientsouls.illager.king;

import dev.theancientsouls.bosses.BossRecovery;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.expedition.ThreatLedger;
import dev.theancientsouls.illager.king.WarKing.Move;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

@EventBusSubscriber(modid=MOD_ID)
public final class KingBattle {
    private static final String OWNER=MOD_ID+":king_summoner";
    private static final String UNTIL=MOD_ID+":king_expiry";
    private final Set<UUID> summons=new HashSet<>();
    private final Set<Integer> witnesses=new HashSet<>();
    private Vec3 heading=Vec3.ZERO;
    private int vexDelay,recovery;
    private boolean engaged;

    void save(CompoundTag tag) {
        tag.putBoolean("InBattle",engaged);
        tag.putInt("VexDelay",vexDelay);
    }

    void load(WarKing king,CompoundTag tag) {
        cancel(king);
        engaged=tag.getBoolean("InBattle");
        vexDelay=Math.clamp(tag.getInt("VexDelay"),0,240);
    }

    void cancel(WarKing king) {
        if (king.move()!=Move.IDLE) king.pose(Move.IDLE,0);
        witnesses.clear();
        if (king.level() instanceof ServerLevel level && !summons.isEmpty()) {
            for (var uuid:summons) {
                var entity=level.getEntity(uuid);
                if (entity!=null && owned(entity,king)) entity.discard();
            }
            summons.clear();
        }
    }

    private static boolean owned(Entity entity,WarKing king) {
        var tag=entity.getPersistentData();
        return tag.hasUUID(OWNER) && tag.getUUID(OWNER).equals(king.getUUID());
    }

    /** A loaded summon cannot outlive its encounter, leave the court or act while the owner is unloaded. */
    @SubscribeEvent
    public static void guard(EntityTickEvent.Pre event) {
        Entity entity=event.getEntity();
        if (!(entity instanceof Vex || entity instanceof EvokerFangs) || !(entity.level() instanceof ServerLevel level)) return;
        var data=entity.getPersistentData();
        if (!data.hasUUID(OWNER)) return;
        if (!(level.getEntity(data.getUUID(OWNER)) instanceof WarKing king) || !king.isAlive()
                || !king.battle.summons.contains(entity.getUUID()) || !king.inside(entity.position())
                || level.getGameTime()>=data.getLong(UNTIL)) {
            entity.discard();
            event.setCanceled(true);
        } else if (entity instanceof Vex vex) {
            if (vex.getOwner()!=king) vex.setOwner(king);
            if (vex.getTarget()!=null && !king.canAttack(vex.getTarget())) vex.setTarget(null);
        }
    }

    private void spawn(WarKing king,Entity summon,int lifespan) {
        var data=summon.getPersistentData();
        data.putUUID(OWNER,king.getUUID());
        data.putLong(UNTIL,king.level().getGameTime()+lifespan);
        if (king.level().addFreshEntity(summon)) summons.add(summon.getUUID());
    }

    void tick(WarKing king) {
        var level=(ServerLevel)king.level();
        if (king.getHealth()<king.getMaxHealth()) engaged=true;
        if (vexDelay>0) vexDelay--;
        if (!summons.isEmpty() && king.tickCount%20==0) summons.removeIf(id->level.getEntity(id)==null);
        if (!(king.getTarget() instanceof Player target) || !king.canAttack(target) || !king.inside(king.position())) {
            if (king.getTarget()!=null) king.setTarget(null);
            if (king.move()!=Move.IDLE) {
                king.pose(Move.IDLE,0);
                witnesses.clear();
            }
            if (engaged && BossRecovery.rest(king)) {
                cancel(king);
                engaged=false;
                vexDelay=recovery=0;
                ThreatLedger.resetEncounter(king);
            }
            if (king.tickCount%20==0 && level.hasChunkAt(king.home())) returnToCourt(level,king);
            return;
        }
        engaged=true;
        BossRecovery.interrupt(king);
        if (king.move()!=Move.IDLE) {
            advance(king,level.players());
            return;
        }
        if (recovery>0) { recovery--; return; }
        double range=king.distanceToSqr(target);
        if (king.onGround() && king.hasLineOfSight(target)) {
            Move move=king.phase()>=2 && vexDelay==0 ? Move.SUMMON :
                    king.phase()==3 && range<=14*14 ? Move.FEINT :
                    range<4*4 ? Move.CLEAVE : Move.IDLE;
            if (move!=Move.IDLE) {
                begin(king,target,move,level.players());
                return;
            }
        }
        king.getLookControl().setLookAt(target,25,25);
        if (king.tickCount%10==0) king.getNavigation().moveTo(target,1);
    }

    private void returnToCourt(ServerLevel level,WarKing king) {
        Vec3 home=king.home().getBottomCenter();
        if (king.position().distanceToSqr(home)<1) {
            king.getNavigation().stop();
            return;
        }
        if (engaged && king.inside(king.position())) {
            king.getNavigation().moveTo(home.x,home.y,home.z,1);
            return;
        }
        // A mined-out or occupied throne is not a landing pad. Try the eight nearby floor columns.
        king.getNavigation().stop();
        for (var offset:BlockPos.spiralAround(BlockPos.ZERO,1,Direction.EAST,Direction.SOUTH)) {
            var feet=king.home().offset(offset.getX()*3,0,offset.getZ()*3);
            if (!level.hasChunksAt(feet.offset(-1,0,-1),feet.offset(1,0,1))
                    || !level.getBlockState(feet.below()).isFaceSturdy(level,feet.below(),Direction.UP)
                    || !level.getFluidState(feet).isEmpty()) continue;
            var at=feet.getBottomCenter();
            var box=king.getBoundingBox().move(at.subtract(king.position()));
            if (!level.getWorldBorder().isWithinBounds(box) || !level.noCollision(king,box)) continue;
            if (at.distanceToSqr(king.position())>1) king.teleportTo(at.x,at.y,at.z);
            return;
        }
    }

    private void face(WarKing king) {
        float yaw=(float)Math.toDegrees(Math.atan2(-heading.x,heading.z));
        king.setYRot(yaw);
        king.setYHeadRot(yaw);
        king.setYBodyRot(yaw);
    }

    void begin(WarKing king,Player target,Move move,List<? extends Player> players) {
        king.getNavigation().stop();
        king.setSpeed(0);
        king.setZza(0);
        heading=target.position().subtract(king.position()).multiply(1,0,1).normalize();
        if (heading.lengthSqr()<.5) heading=Vec3.directionFromRotation(0,king.getYRot());
        face(king);
        witnesses.clear();
        for (var p:players) if (king.canAttack(p) && king.distanceToSqr(p)<=36 && king.hasLineOfSight(p))
            witnesses.add(p.getId());
        king.pose(move,0);
        if (move==Move.FEINT) images(king);
        king.playSound(move==Move.SUMMON ? SoundEvents.EVOKER_PREPARE_SUMMON :
                move==Move.FEINT ? SoundEvents.EVOKER_PREPARE_ATTACK : SoundEvents.VINDICATOR_CELEBRATE,1,.78f);
    }

    private void images(WarKing king) {
        for (int side=-1;side<=1;side+=2) {
            var image=WarKing.MIRAGE.get().create(king.level());
            var at=king.position().add(heading.z*side*3,0,-heading.x*side*3);
            if (!king.inside(at) || !king.level().hasChunkAt(BlockPos.containing(at))) continue;
            image.moveTo(at.x,at.y,at.z,king.getYRot()-side*14,0);
            if (!king.level().noCollision(image)) continue;
            image.bind(king);
            spawn(king,image,28);
        }
    }

    void advance(WarKing king,List<? extends Player> players) {
        var move=king.move();
        if (move==Move.IDLE) return;
        int t=king.moveAge()+1;
        face(king);
        if (t==move.windup) {
            if (move==Move.SUMMON) call(king);
            else {
                for (var p:players) strike(king,p);
                if (move==Move.FEINT) fangs(king);
                king.playSound(SoundEvents.ANVIL_LAND,.65f,.76f);
            }
        }
        if (t>=move.windup+20) {
            king.pose(Move.IDLE,0);
            recovery=8;
            witnesses.clear();
        } else king.pose(move,t);
    }

    private void strike(WarKing king,Player player) {
        if (!witnesses.contains(player.getId()) || !king.canAttack(player) || !king.hasLineOfSight(player)) return;
        Vec3 delta=player.position().subtract(king.position());
        double forward=heading.dot(delta);
        if (forward<0 || forward>4.5 || Math.abs(delta.y)>1.8 || Math.abs(delta.x*heading.z-delta.z*heading.x)>1.15) return;
        var ray=new ClipContext(king.position().add(0,1,0),player.position().add(0,1,0),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,king);
        if (king.level().clip(ray).getType()==HitResult.Type.MISS)
            player.hurt(king.damageSources().mobAttack(king),(float)king.getAttributeValue(Attributes.ATTACK_DAMAGE));
    }

    private void call(WarKing king) {
        vexDelay=240;
        for (int side=-1;side<=1;side+=2) {
            var vex=EntityType.VEX.create(king.level());
            Vec3 at=king.position().add(heading.z*side*1.6,1.8,-heading.x*side*1.6);
            if (!king.inside(at) || !king.level().hasChunkAt(BlockPos.containing(at))) continue;
            vex.setPos(at);
            if (!king.level().noCollision(vex)) continue;
            vex.setOwner(king);
            vex.setBoundOrigin(king.home());
            vex.setLimitedLife(200);
            vex.getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
            vex.setTarget(king.getTarget());
            spawn(king,vex,200);
        }
        king.playSound(SoundEvents.EVOKER_CAST_SPELL,1,1);
    }

    private void fangs(WarKing king) {
        var world=king.level();
        int y=king.blockPosition().getY();
        float angle=(float)Math.atan2(heading.z,heading.x);
        Vec3 last=king.position().add(0,.5,0);
        for (int i=0;i<11;i++) {
            var point=king.position().add(heading.scale(1.45+i*1.2));
            if (!king.inside(point)) break;
            var column=BlockPos.containing(point.x,y,point.z);
            if (!world.hasChunkAt(column)) break;
            var next=point.add(0,.5,0);
            if (world.clip(new ClipContext(last,next,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,king))
                    .getType()!=HitResult.Type.MISS) break;
            last=next;
            if (!world.getBlockState(column).getCollisionShape(world,column).isEmpty()) break;
            var floor=column.below();
            if (!world.getBlockState(floor).isFaceSturdy(world,floor,Direction.UP)) break;
            spawn(king,new EvokerFangs(world,point.x,y,point.z,angle,2*i,king),55);
        }
    }
}
