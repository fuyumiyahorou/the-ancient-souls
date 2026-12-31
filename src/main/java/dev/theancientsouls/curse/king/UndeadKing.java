package dev.theancientsouls.curse.king;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.expedition.BossIdentities;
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
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/** One avatar per royal tomb. No other chamber, relic or phylactery controls its health. */
public final class UndeadKing extends Monster {
    public static final String ID="undead_king";
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<EntityType<UndeadKing>> TYPE=TYPES.register(ID,id->
            EntityType.Builder.<UndeadKing>of(UndeadKing::new,MobCategory.MONSTER)
                    .sized(1.25f,3.15f).eyeHeight(2.56f).fireImmune().clientTrackingRange(8).updateInterval(2).build(id.toString()));
    private static final EntityDataAccessor<Integer> POSE=SynchedEntityData.defineId(UndeadKing.class,EntityDataSerializers.INT);
    private final ServerBossEvent bar;
    private final Set<ServerPlayer> tracking=new HashSet<>();
    final Necromancy battle=new Necromancy();
    private BlockPos home;

    public static Mob create(ServerLevel level) { return TYPE.get().create(level); }

    /** A nearby alternate spawn must not shift the tomb boundary. Bind only before first entry. */
    public static void bind(Mob mob,BlockPos throne) {
        if (!(mob instanceof UndeadKing king) || king.isAddedToLevel() || king.home!=null)
            throw new IllegalStateException("Expected a new undead king");
        king.home=throne.immutable();
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        KingRelics.register(bus);
        BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,ID),
                new BossIdentities.Identity(ID,5,Level.NETHER,true));
        bus.addListener((EntityAttributeCreationEvent e)->e.put(TYPE.get(),createMonsterAttributes()
                .add(Attributes.MAX_HEALTH,220).add(Attributes.FOLLOW_RANGE,24)
                .add(Attributes.MOVEMENT_SPEED,.28).add(Attributes.ATTACK_DAMAGE,12)
                .add(Attributes.ARMOR,14).add(Attributes.ARMOR_TOUGHNESS,8)
                .add(Attributes.KNOCKBACK_RESISTANCE,.85).build()));
    }

    private UndeadKing(EntityType<? extends UndeadKing> type,Level level) {
        super(type,level);
        xpReward=80;
        identify();
        bar=level.isClientSide?null:new ServerBossEvent(getDisplayName(),BossEvent.BossBarColor.BLUE,
                BossEvent.BossBarOverlay.PROGRESS);
    }

    private void identify() {
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
    }

    public enum Move {
        IDLE(0),DRAIN(20),SUMMON(24),WAVE(16);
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
    @Override public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(move()==Move.WAVE?13:1,.75,move()==Move.WAVE?13:1);
    }
    public int phase() { return getHealth()<=getMaxHealth()*.45f?3:getHealth()<=getMaxHealth()*.75f?2:1; }
    BlockPos home() { return home==null?blockPosition():home; }
    boolean inside(Vec3 at) {
        Vec3 offset=at.subtract(home().getBottomCenter());
        return Math.abs(offset.x)<=15.5 && Math.abs(offset.z)<=15.5 && Math.abs(offset.y)<=11;
    }

    @Override protected void registerGoals() {
        targetSelector.addGoal(1,new NearestAttackableTargetGoal<>(this,Player.class,true));
    }

    @Override public boolean isAlliedTo(Entity other) {
        return super.isAlliedTo(other) || other instanceof Mob mob && mob instanceof Enemy && Affinity.CURSE.matches(mob);
    }

    @Override public boolean canAttack(LivingEntity victim) {
        return level().getDifficulty()!=Difficulty.PEACEFUL && victim instanceof Player p && p.level()==level() && p.isAlive()
                && !p.isSpectator() && !p.isCreative() && inside(p.position()) && super.canAttack(p);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        battle.tick(this);
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (level().getDifficulty()==Difficulty.PEACEFUL || isAlliedToSource(source)) return false;
        return super.hurt(source,amount);
    }

    private boolean isAlliedToSource(DamageSource source) {
        return source.getEntity() instanceof Mob mob && isAlliedTo(mob);
    }

    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean canChangeDimensions(Level source,Level destination) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.WITHER_SKELETON_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.WITHER_SKELETON_DEATH; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putLong("Crypt",home().asLong());
        battle.save(tag);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        identify();
        home=tag.contains("Crypt")?BlockPos.of(tag.getLong("Crypt")):null;
        battle.load(this,tag);
    }

    @Override public void tick() {
        if (home==null && !level().isClientSide) home=blockPosition();
        super.tick();
        if (bar==null) return;
        if (!isAlive() || isNoAi()) battle.cancel(this);
        bar.setProgress(Math.clamp(getHealth()/getMaxHealth(),0f,1f));
        if (tickCount%5!=0 && isAlive()) return;
        bar.setName(getDisplayName());
        for (var player:tracking) {
            if (isAlive() && canAttack(player) && distanceToSqr(player)<=24*24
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
