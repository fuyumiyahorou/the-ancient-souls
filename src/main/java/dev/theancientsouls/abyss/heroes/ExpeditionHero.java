package dev.theancientsouls.abyss.heroes;

import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.abyss.heroes.ExpeditionHeroes.Hero;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class ExpeditionHero extends Monster {
    private static final EntityDataAccessor<Integer> STANCE=SynchedEntityData.defineId(ExpeditionHero.class,EntityDataSerializers.INT);
    private final Hero hero;
    private final HeroDuel duel=new HeroDuel();
    private final ServerBossEvent bar;
    private BlockPos start;
    private int scan;

    ExpeditionHero(EntityType<? extends ExpeditionHero> type,Level level,Hero hero) {
        super(type,level);
        this.hero=hero;
        xpReward=0;
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        bar=level.isClientSide?null:new ServerBossEvent(getDisplayName(),BossEvent.BossBarColor.PURPLE,BossEvent.BossBarOverlay.NOTCHED_12);
    }
    void place(BlockPos at) {
        start=at.immutable();
        setPos(start.getBottomCenter());
    }
    public Hero hero() { return hero; }
    @Override protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(STANCE,0);
    }
    public int stance() { return entityData.get(STANCE); }
    void stance(int stage) { entityData.set(STANCE,stage); }
    public boolean injured() { return getHealth()<=getMaxHealth()*.5f; }
    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(2); }
    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean canChangeDimensions(Level source,Level destination) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.SKELETON_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.WITHER_SKELETON_DEATH; }

    @Override public void stopSeenByPlayer(ServerPlayer p) {
        super.stopSeenByPlayer(p);
        if (bar!=null) bar.removePlayer(p);
    }

    @Override public boolean canAttack(LivingEntity entity) {
        return entity instanceof Player p && level().getDifficulty()!=Difficulty.PEACEFUL && isAlive()
                && !p.isRemoved() && p.isAlive() && !p.isCreative() && !p.isSpectator() && !p.getAbilities().invulnerable
                && p.level()==level() && !isAlliedTo(p) && start!=null
                && (p instanceof ServerPlayer server?AbyssGates.engaged(this,server):p.distanceToSqr(start.getBottomCenter())<=36*36);
    }
    @Override public boolean hurt(DamageSource source,float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurt(source,amount);
        if (!(source.getEntity() instanceof Player p) || !canAttack(p)) return false;
        if (hero==Hero.GENERAL && duel.blocking(this,p)) {
            amount*=.35f;
            playSound(SoundEvents.SHIELD_BLOCK,1,.7f);
        }
        return super.hurt(source,amount);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (start==null) return;
        var level=(ServerLevel)level();
        if (--scan<=0 || getTarget()!=null && !canAttack(getTarget())) {
            scan=8;
            for (var prior:List.copyOf(bar.getPlayers())) if (!canAttack(prior)) bar.removePlayer(prior);
            double best=Double.POSITIVE_INFINITY;
            Player nearest=null;
            for (var p:level.players()) if (canAttack(p)) {
                bar.addPlayer(p);
                double score=distanceToSqr(p)+(hasLineOfSight(p)?0:6400);
                if (score<best) { best=score; nearest=p; }
            }
            setTarget(nearest);
        }
        if (!(getTarget() instanceof Player target)) {
            getNavigation().stop();
            duel.cancel(this);
            return;
        }
        bar.setProgress(getHealth()/getMaxHealth());
        getLookControl().setLookAt(target,50,55);
        if (duel.tick(this,target)) getNavigation().stop();
        else if (tickCount%10==0) getNavigation().moveTo(target,1.08);
    }

    boolean onFloor(Vec3 feet) {
        if (start==null || Math.abs(feet.y-start.getY())>3 || feet.distanceToSqr(start.getBottomCenter())>34*34) return false;
        var floor=BlockPos.containing(feet.add(0,-.25,0));
        return level().isLoaded(floor) && level().getBlockState(floor).isFaceSturdy(level(),floor,net.minecraft.core.Direction.UP);
    }
}
