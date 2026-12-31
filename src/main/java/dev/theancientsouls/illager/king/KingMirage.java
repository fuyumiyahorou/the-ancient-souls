package dev.theancientsouls.illager.king;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/** Hittable but never a LivingEntity. Attacks dispel it without health, loot, XP or death events. */
public final class KingMirage extends Entity {
    private static final EntityDataAccessor<Integer> AGE=SynchedEntityData.defineId(KingMirage.class,EntityDataSerializers.INT);
    private WarKing owner;

    KingMirage(EntityType<? extends KingMirage> type,Level level) {
        super(type,level);
        setNoGravity(true);
    }

    void bind(WarKing owner) { this.owner=owner; }
    public int age() { return entityData.get(AGE); }
    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(AGE,0); }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (!(amount>0) || isRemoved()) return false;
        dissolve();
        return true;
    }

    private void dissolve() {
        if (level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.POOF,getX(),getY()+1.3,getZ(),9,.3,.55,.3,.01);
            discard();
        }
    }

    @Override public void tick() {
        super.tick();
        if (!level().isClientSide) {
            if (owner==null || !owner.isAlive() || owner.move()!=WarKing.Move.FEINT || age()>=27) dissolve();
            else entityData.set(AGE,age()+1);
        }
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) { entityData.set(AGE,tag.getInt("Age")); }
    @Override protected void addAdditionalSaveData(CompoundTag tag) { tag.putInt("Age",age()); }
}
