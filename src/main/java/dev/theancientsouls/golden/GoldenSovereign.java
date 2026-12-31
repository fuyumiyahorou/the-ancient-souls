package dev.theancientsouls.golden;

import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.golden.court.Succession;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The throne owns succession. Armor and the double axe are integral to this mob, never equipment drops. */
public final class GoldenSovereign extends Monster {
    public static final String ID="golden_sovereign";
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<EntityType<GoldenSovereign>> TYPE=TYPES.register(ID,id->
            EntityType.Builder.<GoldenSovereign>of(GoldenSovereign::new,MobCategory.MONSTER)
                    .sized(1.75f,3.45f).eyeHeight(2.78f).fireImmune().clientTrackingRange(8)
                    .updateInterval(2).build(id.toString()));
    private static final EntityDataAccessor<Integer> POSE=SynchedEntityData.defineId(
            GoldenSovereign.class,EntityDataSerializers.INT);
    private final SovereignCombat combat=new SovereignCombat();
    private final ServerBossEvent bar;
    private final Set<ServerPlayer> tracking=new HashSet<>();

    public static Mob create(ServerLevel level) { return TYPE.get().create(level); }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,ID),
                new BossIdentities.Identity(ID,5,Level.NETHER,true));
        bus.addListener((EntityAttributeCreationEvent e)->e.put(TYPE.get(),createMonsterAttributes()
                .add(Attributes.MAX_HEALTH,240).add(Attributes.FOLLOW_RANGE,28)
                .add(Attributes.MOVEMENT_SPEED,.26).add(Attributes.ATTACK_DAMAGE,10)
                .add(Attributes.ARMOR,22).add(Attributes.ARMOR_TOUGHNESS,12)
                .add(Attributes.KNOCKBACK_RESISTANCE,.9).build()));
    }

    private GoldenSovereign(EntityType<? extends GoldenSovereign> type,Level level) {
        super(type,level);
        xpReward=80;
        identify();
        bar=level.isClientSide?null:new ServerBossEvent(getDisplayName(),BossEvent.BossBarColor.YELLOW,
                BossEvent.BossBarOverlay.PROGRESS);
    }

    private void identify() {
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
    }

    public enum Move {
        IDLE(0), CHARGE(20), CLEAVE(22), STOMP(18), GRAB(15);
        public final int windup;
        Move(int windup) { this.windup=windup; }
        private static final Move[] ALL=values();
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(POSE,0);
    }

    void pose(Move move,int age) { entityData.set(POSE,move.ordinal()<<8 | age); }
    public Move move() { return Move.ALL[entityData.get(POSE)>>>8]; }
    public int moveAge() { return entityData.get(POSE)&255; }

    @Override protected void registerGoals() {
        targetSelector.addGoal(1,new NearestAttackableTargetGoal<>(this,Player.class,true));
    }

    boolean inCourt(Vec3 point) {
        var home=Succession.home(this);
        return home==null || home.closerToCenterThan(point,28);
    }

    @Override public boolean canAttack(LivingEntity victim) {
        return victim instanceof Player player && player.level()==level() && player.isAlive()
                && !player.isSpectator() && !player.isCreative() && !player.isAlliedTo(this)
                && inCourt(player.position()) && super.canAttack(victim);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (getTarget()!=null && (!canAttack(getTarget()) || !inCourt(position()))) setTarget(null);
        combat.tick(this);
    }

    @Override public void setNoAi(boolean disabled) {
        super.setNoAi(disabled);
        if (disabled && move()!=Move.IDLE) combat.reset(this);
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        // Skirmishes filters cross-army incidents. Other creatures keep their ordinary damage rules.
        if (level().getDifficulty()==Difficulty.PEACEFUL) return false;
        return super.hurt(source,amount);
    }

    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean canChangeDimensions(Level source,Level destination) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.PIGLIN_BRUTE_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.PIGLIN_BRUTE_DEATH; }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        identify();
        // Start a fresh windup after unloading. Never resolve a hit against a new player session.
        combat.reset(this);
    }

    @Override public void tick() {
        super.tick();
        if (bar==null) return;
        bar.setProgress(Math.clamp(getHealth()/getMaxHealth(),0f,1f));
        if (tickCount%5!=0 && isAlive()) return;
        bar.setName(getDisplayName());
        for (var player:tracking) {
            if (isAlive() && canAttack(player) && distanceToSqr(player)<=28*28
                    && (getTarget()==player || hasLineOfSight(player))) bar.addPlayer(player);
            else bar.removePlayer(player);
        }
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
