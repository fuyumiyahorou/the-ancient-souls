package dev.theancientsouls.curse.retinue;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** A friendly mob, with its own melee damage source. Never proxy damage as a player attack. */
public final class GraveGuard extends PathfinderMob {
    private UUID owner;
    private long expires;
    private int slot=-1;

    GraveGuard(EntityType<? extends GraveGuard> type,Level level) {
        super(type,level);
        setPersistenceRequired();
        setCanPickUpLoot(false);
    }

    void bind(ServerPlayer player,int index,long end) {
        owner=player.getUUID();
        slot=index;
        expires=end;
        setItemSlot(EquipmentSlot.MAINHAND,Equipment.create("sword","iron"));
        setDropChance(EquipmentSlot.MAINHAND,0);
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(1,new FloatGoal(this));
        goalSelector.addGoal(2,new MeleeAttackGoal(this,1.12,true));
    }

    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override public boolean canChangeDimensions(Level from,Level to) { return false; }
    @Override protected boolean shouldDropLoot() { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource src) { return SoundEvents.SKELETON_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.SKELETON_DEATH; }

    @Override public boolean isAlliedTo(Entity e) {
        return e instanceof GraveGuard || e instanceof Player || super.isAlliedTo(e);
    }

    private ServerPlayer master() {
        return owner!=null && level() instanceof ServerLevel level
                ? level.getServer().getPlayerList().getPlayer(owner) : null;
    }

    private boolean claimed(ServerPlayer p) {
        var state=PlayerState.permanent(p);
        return state.getLong(Retinue.END+slot)==expires && state.hasUUID(Retinue.SLOT+slot)
                && state.getUUID(Retinue.SLOT+slot).equals(getUUID());
    }

    private boolean expired() {
        return owner==null || slot<0 || slot>=Retinue.LIMIT
                || level() instanceof ServerLevel server && Retinue.now(server)>=expires;
    }

    private boolean present(ServerPlayer p) {
        return p!=null && p.level()==level() && p.isAlive() && !p.isSpectator() && !p.hasDisconnected();
    }

    @Override public boolean canAttack(LivingEntity enemy) {
        var p=master();
        if (!present(p) || expired() || !(enemy instanceof Mob target) || !target.isAlive()
                || target.level()!=level() || !(target instanceof Enemy || target.getTarget()==p || target.getTarget()==this)
                || isAlliedTo(target) || target.isAlliedTo(this) || target.isAlliedTo(p) || p.isAlliedTo(target)
                || distanceToSqr(p)>20*20 || target.distanceToSqr(p)>16*16) return false;
        return super.canAttack(target);
    }

    @Override public boolean doHurtTarget(Entity enemy) {
        return enemy instanceof LivingEntity target && canAttack(target)
                && claimed(master()) && super.doHurtTarget(enemy);
    }

    // Assist actual fights. Do not initiate combat against nearby neutral or unaware creatures.
    private LivingEntity threat(ServerPlayer p) {
        if (p.tickCount-p.getLastHurtMobTimestamp()<200 && canAttack(p.getLastHurtMob())) return p.getLastHurtMob();
        if (p.tickCount-p.getLastHurtByMobTimestamp()<200 && canAttack(p.getLastHurtByMob())) return p.getLastHurtByMob();
        Mob best=null;
        double distance=Double.MAX_VALUE;
        for (var mob : level().getEntitiesOfClass(Mob.class,p.getBoundingBox().inflate(16,8,16),
                m->(m.getTarget()==p || m.getTarget()==this) && canAttack(m))) {
            double d=distanceToSqr(mob);
            if (d<distance) { distance=d; best=mob; }
        }
        return best;
    }

    @Override public void tick() {
        if (level() instanceof ServerLevel && isAlive()) {
            var p=master();
            if (expired() || p!=null && !claimed(p)) { discard(); return; }
            if (!present(p)) {
                if (getTarget()!=null) setTarget(null);
                getNavigation().stop();
            } else if (!isNoAi()) {
                if (getTarget()!=null && !canAttack(getTarget())) setTarget(null);
                if ((tickCount+getId())%10==0) {
                    if (getTarget()==null) setTarget(threat(p));
                    if (getTarget()==null) {
                        if (distanceToSqr(p)>9) getNavigation().moveTo(p,1.05);
                        else getNavigation().stop();
                    }
                }
            }
        }
        super.tick();
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (!isAlive() || level().isClientSide) return false;
        if (expired()) { discard(); return false; }
        var p=master();
        return present(p) && claimed(p) && (source.getEntity()==null || !isAlliedTo(source.getEntity()))
                && super.hurt(source,amount);
    }

    @Override public void die(DamageSource source) {
        if (!level().isClientSide && expired()) { discard(); return; }
        super.die(source);
        if (!dead || level().isClientSide) return;
        var p=master();
        if (p!=null && claimed(p)) {
            var state=PlayerState.permanent(p);
            state.remove(Retinue.SLOT+slot);
            state.remove(Retinue.END+slot);
        }
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (owner!=null) tag.putUUID("GuardOwner",owner);
        tag.putInt("GuardSlot",slot);
        tag.putLong("GuardUntil",expires);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        owner=tag.hasUUID("GuardOwner") ? tag.getUUID("GuardOwner") : null;
        slot=tag.getInt("GuardSlot");
        expires=tag.getLong("GuardUntil");
        setPersistenceRequired();
        setCanPickUpLoot(false);
    }
}
