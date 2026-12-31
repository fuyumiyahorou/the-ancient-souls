package dev.theancientsouls.curse.king;

import dev.theancientsouls.bosses.BossRecovery;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.curse.king.UndeadKing.Move;
import dev.theancientsouls.expedition.ThreatLedger;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Only the living caster holds a spell. Re-entering the world never replays a pending hit. */
@EventBusSubscriber(modid=MOD_ID)
public final class Necromancy {
    private static final String OWNER=MOD_ID+":crypt_caster";
    private static final String EXPIRE=MOD_ID+":crypt_until";
    private final Set<UUID> guards=new HashSet<>();
    private final Set<Integer> touched=new HashSet<>();
    private int recovery,summonDelay;
    private boolean engaged,waveNext;
    private Player linked;
    private float facing;

    void save(CompoundTag tag) {
        tag.putInt("SummonDelay",summonDelay);
        tag.putBoolean("InBattle",engaged);
    }

    void load(UndeadKing king,CompoundTag tag) {
        cancel(king);
        summonDelay=Math.clamp(tag.getInt("SummonDelay"),0,260);
        engaged=tag.getBoolean("InBattle");
    }

    void cancel(UndeadKing king) {
        if (king.move()!=Move.IDLE) king.pose(Move.IDLE,0);
        linked=null;
        touched.clear();
        waveNext=false;
        if (king.level() instanceof ServerLevel level && !guards.isEmpty()) {
            for (var id:guards) if (level.getEntity(id) instanceof Skeleton guard) guard.discard();
            guards.clear();
        }
    }

    public static boolean summoned(net.minecraft.world.entity.Mob mob) {
        return mob instanceof Skeleton && mob.getPersistentData().hasUUID(OWNER);
    }

    @SubscribeEvent public static void expiry(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Skeleton guard) || !(guard.level() instanceof ServerLevel level)
                || !guard.getTags().contains(OWNER)) return;
        var tag=guard.getPersistentData();
        if (!tag.hasUUID(OWNER) || !(level.getEntity(tag.getUUID(OWNER)) instanceof UndeadKing king)
                || !king.isAlive() || !king.battle.guards.contains(guard.getUUID())
                || !king.inside(guard.position()) || level.getGameTime()>=tag.getLong(EXPIRE)) {
            event.setCanceled(true);
            guard.discard();
        } else if (guard.getTarget()!=null && !king.canAttack(guard.getTarget())) guard.setTarget(null);
    }

    private static boolean clear(UndeadKing king,Player player) {
        return king.canAttack(player) && king.distanceToSqr(player)<=20*20 &&
                king.level().clip(new ClipContext(king.getEyePosition(),player.getEyePosition(),
                        ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,king)).getType()==HitResult.Type.MISS;
    }

    /** The renderer samples this same moving front. Zero means no damaging surface. */
    public static float radius(float age) {
        float time=age-Move.WAVE.windup;
        return time>=0 && time<32 ? 1+time*.375f : 0;
    }

    /** A forty-eight degree opening to the caster's left, independent of target movement. */
    public static boolean gap(double localAngle) {
        return Math.cos(localAngle-Math.PI/4)>=.91354546;
    }

    private static boolean landing(ServerLevel level,UndeadKing king,BlockPos feet) {
        if (!king.inside(feet.getBottomCenter()) || !level.hasChunksAt(feet.offset(-1,0,-1),feet.offset(1,0,1))
                || !level.getBlockState(feet.below()).isFaceSturdy(level,feet.below(),Direction.UP)) return false;
        var box=king.getBoundingBox().move(feet.getBottomCenter().subtract(king.position()));
        return level.getWorldBorder().isWithinBounds(box) && !level.containsAnyLiquid(box) && level.noCollision(king,box);
    }

    private static void blink(UndeadKing king,Player target) {
        var level=(ServerLevel)king.level();
        var axis=target.position().subtract(king.position()).multiply(1,0,1).normalize();
        if (axis.lengthSqr()<.5) axis=new Vec3(0,0,1);
        int side=king.getRandom().nextBoolean()?1:-1;
        for (int attempt=0;attempt<4;attempt++,side=-side) {
            int distance=attempt<2?7:5;
            var at=BlockPos.containing(target.getX()+axis.z*distance*side,king.home().getY(),
                    target.getZ()-axis.x*distance*side);
            if (!landing(level,king,at)) continue;
            Vec3 point=at.getBottomCenter();
            if (level.clip(new ClipContext(point.add(0,king.getEyeHeight(),0),target.getEyePosition(),
                    ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,king)).getType()!=HitResult.Type.MISS) continue;
            king.playSound(SoundEvents.ENDERMAN_TELEPORT,.75f,.72f);
            king.teleportTo(point.x,point.y,point.z);
            king.playSound(SoundEvents.ENDERMAN_TELEPORT,.75f,.94f);
            return;
        }
    }

    private static void returnHome(UndeadKing king,ServerLevel level) {
        if (king.home().closerToCenterThan(king.position(),1)) {
            king.getNavigation().stop();
            return;
        }
        king.getNavigation().stop();
        for (var offset:BlockPos.spiralAround(BlockPos.ZERO,1,Direction.EAST,Direction.SOUTH)) {
            var at=king.home().offset(offset.getX()*3,0,offset.getZ()*3);
            if (!landing(level,king,at)) continue;
            if (!at.equals(king.blockPosition())) king.teleportTo(at.getX()+.5,at.getY(),at.getZ()+.5);
            return;
        }
    }

    void tick(UndeadKing king) {
        var level=(ServerLevel)king.level();
        if (king.getHealth()<king.getMaxHealth()) engaged=true;
        if (summonDelay>0) summonDelay--;
        if (king.tickCount%20==0 && !guards.isEmpty()) guards.removeIf(id->level.getEntity(id)==null);
        if (!(king.getTarget() instanceof Player target) || !king.canAttack(target) || !king.inside(king.position())) {
            if (king.getTarget()!=null) king.setTarget(null);
            if (king.move()!=Move.IDLE) finish(king);
            if (engaged && BossRecovery.rest(king)) {
                cancel(king);
                engaged=false;
                summonDelay=recovery=0;
                ThreatLedger.resetEncounter(king);
            }
            if (king.tickCount%20==0 && (!engaged || !king.inside(king.position()))) returnHome(king,level);
            return;
        }
        engaged=true;
        BossRecovery.interrupt(king);
        if (king.move()!=Move.IDLE) {
            advance(king,target,level.players());
            return;
        }
        if (recovery>0) { recovery--; return; }
        if (!clear(king,target)) {
            if (king.tickCount%10==0) king.getNavigation().moveTo(target,1);
            return;
        }
        Move next=waveNext ? Move.WAVE : king.phase()>=2 && summonDelay==0 ? Move.SUMMON : Move.DRAIN;
        begin(king,target,next);
    }

    private void face(UndeadKing king) {
        king.setYRot(facing);
        king.setYBodyRot(facing);
        king.setYHeadRot(facing);
    }

    void begin(UndeadKing king,Player target,Move move) {
        king.getNavigation().stop();
        king.setSpeed(0);
        king.setZza(0);
        if (move==Move.WAVE) blink(king,target);
        var axis=target.position().subtract(king.position());
        facing=(float)Math.toDegrees(Math.atan2(-axis.x,axis.z));
        face(king);
        linked=target;
        touched.clear();
        king.pose(move,0);
        king.playSound(move==Move.SUMMON ? SoundEvents.EVOKER_PREPARE_SUMMON :
                move==Move.WAVE ? SoundEvents.WARDEN_SONIC_CHARGE : SoundEvents.EVOKER_PREPARE_ATTACK,.9f,.75f);
    }

    private void finish(UndeadKing king) {
        waveNext=king.move()==Move.DRAIN;
        recovery=king.phase()==3?16:28;
        king.pose(Move.IDLE,0);
        linked=null;
        touched.clear();
    }

    void advance(UndeadKing king,Player target,List<? extends Player> players) {
        var move=king.move();
        if (move==Move.IDLE) return;
        int age=king.moveAge()+1;
        face(king);
        king.pose(move,age);
        switch (move) {
            case DRAIN -> {
                if (linked!=target || !clear(king,target)) {
                    finish(king);
                    return;
                }
                if ((age&1)==0) beam(king,target);
                if (age>=move.windup && (age-move.windup)%12==0) {
                    float old=target.getHealth();
                    if (target.hurt(king.damageSources().mobAttack(king),4)) {
                        float loss=Math.max(0,old-target.getHealth());
                        if (loss>0) king.heal(Math.min(loss,2));
                    }
                }
                if (age>=move.windup+(king.phase()==3?24:12)) finish(king);
            }
            case SUMMON -> {
                if (age==move.windup) {
                    call(king,target);
                    summonDelay=260;
                    finish(king);
                }
            }
            case WAVE -> {
                float reach=radius(age);
                if (reach>0) for (var player:players) hit(king,player,reach);
                if (age>=move.windup+32) finish(king);
            }
            default -> throw new IllegalStateException(move.name());
        }
    }

    private static void beam(UndeadKing king,Player target) {
        var level=(ServerLevel)king.level();
        var start=king.getEyePosition();
        var end=target.getEyePosition();
        int steps=Math.clamp((int)(start.distanceTo(end)*2),4,18);
        for (int i=0;i<steps;i++) {
            var at=start.lerp(end,(i+.5)/steps);
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,at.x,at.y,at.z,1,.018,.018,.018,.003);
        }
    }

    private void hit(UndeadKing king,Player p,float reach) {
        var point=p.position().subtract(king.position());
        if (Math.abs(point.y)>1.5 || Math.abs(point.horizontalDistance()-reach)>.53 || touched.contains(p.getId())
                || gap(Math.atan2(point.x,point.z)+Math.toRadians(facing)) || !clear(king,p)) return;
        touched.add(p.getId());
        if (p.hurt(king.damageSources().mobAttack(king),king.phase()==3?8:6))
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,50,0),king);
    }

    private void call(UndeadKing king,Player target) {
        var level=(ServerLevel)king.level();
        for (int side=-1;side<=1;side+=2) {
            var feet=king.blockPosition().offset(3*side,0,0);
            if (!landing(level,king,feet)) continue;
            var guard=EntityType.SKELETON.create(level);
            guard.setPos(feet.getBottomCenter());
            guard.addTag(OWNER);
            guard.getPersistentData().putUUID(OWNER,king.getUUID());
            guard.getPersistentData().putLong(EXPIRE,level.getGameTime()+200);
            guard.getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
            guard.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.STONE_SWORD));
            guard.setDropChance(EquipmentSlot.MAINHAND,0);
            guard.setCanPickUpLoot(false);
            guard.setTarget(target);
            if (level.addFreshEntity(guard)) guards.add(guard.getUUID());
        }
    }
}
