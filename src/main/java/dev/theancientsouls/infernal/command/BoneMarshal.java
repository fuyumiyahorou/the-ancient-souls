package dev.theancientsouls.infernal.command;

import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.ThreatLedger;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** One fortress guardian. The wyrm is the vehicle root in vanilla's passenger save tree. */
public final class BoneMarshal extends Monster {
    private static final String SITE = MOD_ID + ":marshal_site";
    private static final String ID = "bone_marshal";
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<EntityType<BoneMarshal>> TYPE = TYPES.register(ID,id ->
            EntityType.Builder.<BoneMarshal>of(BoneMarshal::new,MobCategory.MONSTER)
                    .sized(.86f,2.6f).eyeHeight(2.19f).fireImmune().clientTrackingRange(8)
                    .updateInterval(2).build(id.toString()));
    public static final Supplier<EntityType<MarshalWyrm>> WYRM = TYPES.register("marshal_wyrm",id ->
            EntityType.Builder.<MarshalWyrm>of(MarshalWyrm::new,MobCategory.MONSTER)
                    .sized(4f,2.6f).eyeHeight(2.35f).fireImmune().clientTrackingRange(8)
                    .updateInterval(2).build(id.toString()));
    private final Set<ServerPlayer> tracking = new HashSet<>();
    private final ServerBossEvent bar;
    private boolean onFoot;
    private int recovery, strikes;
    private DamageSource lastPhaseHit;
    private long landedAt;

    public static Mob create(ServerLevel level) { return TYPE.get().create(level); }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        MarshalRelics.register(bus);
        BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,ID),
                new BossIdentities.Identity(ID,3,Level.NETHER,false));
        bus.addListener((EntityAttributeCreationEvent event) -> {
            event.put(TYPE.get(), createMonsterAttributes().add(Attributes.MAX_HEALTH,120)
                    .add(Attributes.FOLLOW_RANGE,32).add(Attributes.MOVEMENT_SPEED,.31)
                    .add(Attributes.ATTACK_DAMAGE,10).add(Attributes.ARMOR,12)
                    .add(Attributes.STEP_HEIGHT,1).add(Attributes.KNOCKBACK_RESISTANCE,.7).build());
            event.put(WYRM.get(), createMonsterAttributes().add(Attributes.MAX_HEALTH,160)
                    .add(Attributes.ATTACK_DAMAGE,9).add(Attributes.ARMOR,6)
                    .add(Attributes.KNOCKBACK_RESISTANCE,1).build());
        });
    }

    private BoneMarshal(EntityType<? extends BoneMarshal> type, Level level) {
        super(type,level);
        xpReward=48;
        identify();
        bar = level.isClientSide ? null : new ServerBossEvent(getDisplayName(), BossEvent.BossBarColor.PURPLE,
                BossEvent.BossBarOverlay.PROGRESS);
    }

    private void identify() {
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":boss",true);
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
    }

    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override public boolean canChangeDimensions(Level from, Level to) { return false; }
    @Override protected boolean canAddPassenger(Entity entity) { return false; }
    @Override public boolean canRide(Entity vehicle) { return !onFoot && vehicle instanceof MarshalWyrm; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.WITHER_SKELETON_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.WITHER_SKELETON_DEATH; }

    BlockPos home() {
        var tag=getPersistentData();
        if (!tag.contains(SITE)) tag.putLong(SITE,blockPosition().asLong());
        return BlockPos.of(tag.getLong(SITE));
    }

    boolean onPlatform(Vec3 pos) {
        var origin=home().getBottomCenter();
        return Math.abs(pos.x-origin.x)<=16 && Math.abs(pos.z-origin.z)<=16
                && pos.y>=origin.y-1 && pos.y<=origin.y+17;
    }

    @Override public boolean canAttack(LivingEntity victim) {
        return victim instanceof Player p && p.level()==level() && p.isAlive() && !p.isSpectator()
                && !p.isCreative() && !isAlliedTo(p) && onPlatform(p.position())
                && level().getDifficulty()!=Difficulty.PEACEFUL && super.canAttack(p);
    }

    private boolean bind(ServerLevel level) {
        if (onFoot || !isAddedToLevel() || !isAlive()) return false;
        if (getVehicle() instanceof MarshalWyrm dragon) return dragon.isAlive();
        if (isPassenger()) stopRiding();
        var wyrm=WYRM.get().create(level);
        if (wyrm==null) return false;
        var spawn=onPlatform(position()) ? position() : home().getBottomCenter();
        wyrm.moveTo(spawn.add(0,.15,0),getYRot(),0);
        if (!level.addFreshEntity(wyrm)) return false;
        if (startRiding(wyrm,true)) return true;
        wyrm.discard();
        return false;
    }

    public boolean onFoot() { return onFoot; }

    void engaged() { BossRecovery.interrupt(this); }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (!(level() instanceof ServerLevel server) || !isAlive() || level().getDifficulty()==Difficulty.PEACEFUL
                || source.getEntity() instanceof Monster || !(amount>0) || !Float.isFinite(amount)) return false;
        if (!onFoot) return bind(server) && getVehicle() instanceof MarshalWyrm dragon
                && dragon.preciseHit(source,amount);
        if (landedAt==server.getGameTime() && lastPhaseHit==source) return false;
        boolean accepted=super.hurt(source,amount);
        if (accepted && source.getEntity() instanceof Player) engaged();
        return accepted;
    }

    void dismount(MarshalWyrm dragon, DamageSource source) {
        if (onFoot || !isAlive() || getVehicle()!=dragon) return;
        onFoot=true;
        engaged();
        landedAt=level().getGameTime();
        lastPhaseHit=source;
        stopRiding();
        setHealth(getMaxHealth());
        invulnerableTime=0;
        recovery=12;
        land();
    }

    // Never manufacture a replacement platform. Search outwards if the original centre was mined.
    private void land() {
        var origin=home();
        for (var pos : BlockPos.withinManhattan(origin,15,2,15)) {
            if (!level().hasChunkAt(pos) || !level().getBlockState(pos.below()).isFaceSturdy(level(),pos.below(),Direction.UP)
                    || !level().getFluidState(pos).isEmpty() || !level().getFluidState(pos.above()).isEmpty()) continue;
            var feet=pos.getBottomCenter();
            if (!level().noCollision(this,getDimensions(getPose()).makeBoundingBox(feet))) continue;
            setNoGravity(false);
            relocate(feet);
            return;
        }
        setNoGravity(true);
        relocate(origin.getBottomCenter().add(0,1,0));
    }

    private void relocate(Vec3 pos) {
        getNavigation().stop();
        teleportTo(pos.x,pos.y,pos.z);
        setDeltaMovement(Vec3.ZERO);
        fallDistance=0;
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel server)) return;
        if (!isAlive()) {
            bar.removeAllPlayers();
            return;
        }
        if (lastPhaseHit!=null && landedAt!=server.getGameTime()) lastPhaseHit=null;
        if (!onFoot && !bind(server)) return;
        var vehicle=getVehicle() instanceof MarshalWyrm d ? d : null;
        if (!isNoAi()) {
            if (getTarget()!=null && !canAttack(getTarget())) setTarget(null);
            if (getTarget()==null && tickCount%10==0 && server.getDifficulty()!=Difficulty.PEACEFUL)
                setTarget(server.getNearestPlayer(getX(),getY(),getZ(),34,p->p instanceof Player player && canAttack(player)));
            if (onFoot && (!onPlatform(position()) || (isNoGravity() ? tickCount%20==0 : isInLava()))) land();
            if (getTarget()!=null) {
                BossRecovery.interrupt(vehicle==null ? this : vehicle);
                if (onFoot) melee(getTarget());
            } else {
                if (onFoot) getNavigation().stop();
                if (BossRecovery.rest(vehicle==null ? this : vehicle)) resetEncounter(vehicle);
            }
        }
        if (tickCount%5==0) {
            LivingEntity focus=vehicle==null ? this : vehicle;
            bar.setName(focus.getDisplayName());
            bar.setProgress(Math.clamp(focus.getHealth()/focus.getMaxHealth(),0f,1f));
            for (var p : tracking) {
                if (canAttack(p)) bar.addPlayer(p);
                else bar.removePlayer(p);
            }
        }
    }

    private void melee(LivingEntity target) {
        lookAt(target,30,25);
        if (tickCount%6==0) getNavigation().moveTo(target,1.1);
        if (recovery>0) { recovery--; return; }
        if (distanceToSqr(target)>10 || !hasLineOfSight(target)) return;
        swing(InteractionHand.MAIN_HAND);
        if (++strikes%3==0) {
            playSound(SoundEvents.WITHER_SKELETON_STEP,1.4f,.65f);
            for (var p : level().getEntitiesOfClass(Player.class,getBoundingBox().inflate(4,1,4),this::canAttack))
                if (distanceToSqr(p)<=16 && hasLineOfSight(p) && doHurtTarget(p))
                    p.addEffect(new MobEffectInstance(MobEffects.WITHER,80),this);
            recovery=36;
        } else {
            if (doHurtTarget(target)) target.addEffect(new MobEffectInstance(MobEffects.WITHER,50),this);
            recovery=22;
        }
    }

    private void resetEncounter(MarshalWyrm vehicle) {
        ThreatLedger.resetEncounter(this);
        strikes=recovery=0;
        if (vehicle!=null) vehicle.reset(home());
        else {
            land();
            onFoot=false;
            setNoGravity(false);
            bind((ServerLevel)level());
        }
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("MarshalOnFoot",onFoot);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        identify();
        onFoot=tag.getBoolean("MarshalOnFoot");
    }

    @Override public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        tracking.add(player);
    }

    @Override public void stopSeenByPlayer(ServerPlayer player) {
        tracking.remove(player);
        bar.removePlayer(player);
        super.stopSeenByPlayer(player);
    }

    @Override public void onRemovedFromLevel() {
        if (bar!=null) bar.removeAllPlayers();
        tracking.clear();
        super.onRemovedFromLevel();
    }
}
