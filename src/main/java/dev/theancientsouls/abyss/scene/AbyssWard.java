package dev.theancientsouls.abyss.scene;

import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.equipment.Equipment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A pair guards each causeway. The second pair cannot engage anyone before the hero's boundary. */
public final class AbyssWard extends Monster {
    final boolean cantor;
    private BlockPos origin,home;
    private int cooldown,windup;
    private Vec3 aim;

    AbyssWard(EntityType<? extends AbyssWard> type,Level level,boolean cantor) {
        super(type,level);
        this.cantor=cantor;
        setPersistenceRequired();
        setCanPickUpLoot(false);
        getPersistentData().putBoolean(Elites.ELITE,true);
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        xpReward=0;
    }

    static AttributeSupplier attributes(boolean cantor) {
        return createMonsterAttributes().add(Attributes.MAX_HEALTH,cantor?60:85)
                .add(Attributes.ATTACK_DAMAGE,cantor?10:7).add(Attributes.ARMOR,cantor?7:14)
                .add(Attributes.MOVEMENT_SPEED,cantor?.26:.32).add(Attributes.FOLLOW_RANGE,22)
                .add(Attributes.KNOCKBACK_RESISTANCE,.55).build();
    }

    void guard(BlockPos origin,BlockPos home) {
        this.origin=origin.immutable();
        this.home=home.immutable();
        moveTo(home.getX()+.5,home.getY(),home.getZ()+.5,180,0);
        equip(EquipmentSlot.MAINHAND,cantor ? new ItemStack(Items.ECHO_SHARD) : Equipment.create("spear","dark_steel"));
        equip(EquipmentSlot.OFFHAND,new ItemStack(cantor ? Items.SOUL_LANTERN : Items.SHIELD));
        equip(EquipmentSlot.HEAD,new ItemStack(cantor ? Items.CHAINMAIL_HELMET : Items.NETHERITE_HELMET));
    }

    private void equip(EquipmentSlot slot,ItemStack item) {
        setItemSlot(slot,item);
        setDropChance(slot,0);
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (origin==null) return;
        tag.putLong("Procession",origin.asLong());
        tag.putLong("Watch",home.asLong());
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (!tag.contains("Procession") || !tag.contains("Watch")) return;
        origin=BlockPos.of(tag.getLong("Procession"));
        home=BlockPos.of(tag.getLong("Watch"));
    }

    @Override protected boolean shouldDropLoot() { return false; }
    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override public boolean canChangeDimensions(Level from,Level to) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.SKELETON_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.SKELETON_DEATH; }

    boolean within(Vec3 at) {
        if (origin==null) return false;
        var p=at.subtract(origin.getBottomCenter());
        if (Math.abs(p.x)>15 || p.y< -2 || p.y>9) return false;
        return home.getZ()<origin.getZ() ? p.z>=-58 && p.z< -40 : p.z>=14.5 && p.z<24;
    }

    @Override public boolean canAttack(LivingEntity actor) {
        return actor instanceof Player p && !p.isCreative() && !p.isSpectator() && p.isAlive()
                && p.level()==level() && level().getDifficulty()!=Difficulty.PEACEFUL
                && within(p.position()) && !isAlliedTo(p) && super.canAttack(p);
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (source.getEntity() instanceof Player p && !canAttack(p)) return false;
        return super.hurt(source,amount);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (!(level() instanceof ServerLevel level) || origin==null || level.dimension()!=AbyssGates.ABYSS) return;
        if (!within(position())) {
            teleportTo(home.getX()+.5,home.getY(),home.getZ()+.5);
            setDeltaMovement(Vec3.ZERO);
            getNavigation().stop();
            setTarget(null);
            fallDistance=0;
            windup=0;
        }
        if (cooldown>0) cooldown--;
        if (getTarget()!=null && !canAttack(getTarget())) setTarget(null);
        if (getTarget()==null) {
            windup=0;
            if (tickCount%8==0) setTarget(level.getNearestPlayer(getX(),getY(),getZ(),21,
                    e->e instanceof Player p && canAttack(p) && hasLineOfSight(p)));
        }
        var target=getTarget();
        if (target==null) {
            if (tickCount%20==0 && distanceToSqr(home.getBottomCenter())>3)
                getNavigation().moveTo(home.getX()+.5,home.getY(),home.getZ()+.5,1);
            return;
        }
        getLookControl().setLookAt(target,30,30);
        if (windup>0) {
            if (--windup%4==0) telegraph(level);
            if (windup==0) strike(level);
            return;
        }
        if (distanceToSqr(target)>(cantor?144:13) || !hasLineOfSight(target)) {
            if (tickCount%6==0) getNavigation().moveTo(target,1.1);
            return;
        }
        getNavigation().stop();
        if (cooldown!=0) return;
        windup=cantor?28:13;
        aim=target.position();
        playSound(cantor?SoundEvents.AMETHYST_BLOCK_CHIME:SoundEvents.SHIELD_BLOCK,.9f,.8f);
        telegraph(level);
    }

    private void telegraph(ServerLevel level) {
        if (!cantor) {
            var vector=aim.subtract(position()).normalize();
            for (int i=1;i<=6;i++) level.sendParticles(ParticleTypes.CRIT,getX()+vector.x*i*.65,
                    getY()+1+vector.y*i*.65,getZ()+vector.z*i*.65,1,0,0,0,.01);
            return;
        }
        for (int i=0;i<12;i++) {
            double a=i*Math.PI/6;
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,aim.x+Math.cos(a)*2.4,aim.y+.15,
                    aim.z+Math.sin(a)*2.4,1,0,0,0,0);
        }
    }

    private void strike(ServerLevel level) {
        cooldown=cantor?52:25;
        swing(InteractionHand.MAIN_HAND);
        var forward=aim.subtract(position()).normalize();
        if (cantor) level.sendParticles(ParticleTypes.SOUL,aim.x,aim.y+1,aim.z,18,1,.55,1,.05);
        for (var p:level.players()) {
            if (!canAttack(p) || !hasLineOfSight(p)) continue;
            var offset=p.position().subtract(position());
            if (cantor ? aim.distanceToSqr(p.position())>2.4*2.4
                    : offset.lengthSqr()>16 || forward.dot(offset.normalize())<.83) continue;
            if (!p.hurt(damageSources().mobAttack(this),(float)getAttributeValue(Attributes.ATTACK_DAMAGE))) continue;
            if (cantor) p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,65,0),this);
            else p.knockback(.5,-offset.x,-offset.z);
        }
    }
}
