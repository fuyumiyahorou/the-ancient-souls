package dev.theancientsouls.myth.east;

import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.expedition.ThreatLedger;
import dev.theancientsouls.myth.east.EasternMyths.Kind;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidType;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.myth.east.EasternMyths.Kind.*;

/** Anger is shared across the arena. Only the central damage ledger records a contributor. */
public final class EasternBeast extends Monster {
    private static final EntityDataAccessor<Integer> ACTION=SynchedEntityData.defineId(
            EasternBeast.class,EntityDataSerializers.INT);
    static final int FIRE=48, SHED=12000;
    public final Kind kind;
    private final ServerBossEvent bar;
    private final Set<ServerPlayer> tracking=new HashSet<>();
    private final EasternArts arts=new EasternArts();
    BlockPos home;
    private long nextGift;
    private int ashes;
    private boolean fighting;

    EasternBeast(EntityType<? extends EasternBeast> type,Level level,Kind kind) {
        super(type,level);
        this.kind=kind;
        xpReward=45;
        setPersistenceRequired();
        setNoGravity(kind!=TIGER);
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        bar=level.isClientSide?null:new ServerBossEvent(getDisplayName(),kind.color,BossEvent.BossBarOverlay.PROGRESS);
    }

    void bind(BlockPos home) {
        this.home=home.immutable();
        restrictTo(home,6);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ACTION,0);
    }
    public boolean reborn() { return (entityData.get(ACTION)&256)!=0; }
    public boolean burning() { return (entityData.get(ACTION)&512)!=0; }
    public int beat() { return entityData.get(ACTION)&255; }
    public boolean fighting() { return fighting; }
    void pose(int age,boolean second,boolean fire) {
        entityData.set(ACTION,(age&255)|(second?256:0)|(fire?512:0));
    }

    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override protected boolean canAddPassenger(Entity passenger) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override public boolean canChangeDimensions(Level from,Level to) { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override public boolean isPushedByFluid(FluidType type) { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource source) {
        return switch (kind) {
            case PHOENIX -> SoundEvents.PARROT_HURT;
            case TIGER -> SoundEvents.RAVAGER_HURT;
            case XUANWU -> SoundEvents.TURTLE_HURT;
            case JIAO -> SoundEvents.ELDER_GUARDIAN_HURT;
            case ZHU -> SoundEvents.WARDEN_HURT;
        };
    }
    @Override protected SoundEvent getDeathSound() {
        return kind==PHOENIX && !reborn()?SoundEvents.FIRECHARGE_USE:SoundEvents.RAVAGER_DEATH;
    }

    boolean inWaterAt(BlockPos p) {
        return level().getFluidState(p).is(FluidTags.WATER) && level().getFluidState(p.above()).is(FluidTags.WATER);
    }

    private boolean visitor(LivingEntity target) {
        if (!(target instanceof ServerPlayer player) || !(level() instanceof ServerLevel level)
                || home==null || level.getDifficulty()==Difficulty.PEACEFUL
                || !ThreatLedger.validParticipant(player,level,this)) return false;
        var delta=player.position().subtract(home.getBottomCenter());
        return delta.horizontalDistanceSqr()<=16*16 && Math.abs(delta.y)<=10;
    }

    @Override public boolean canAttack(LivingEntity other) {
        return fighting && visitor(other) && super.canAttack(other);
    }

    @Override public void setTarget(LivingEntity target) {
        super.setTarget(target!=null && canAttack(target)?target:null);
    }

    @Override public InteractionResult mobInteract(Player player,InteractionHand hand) {
        var offer=player.getItemInHand(hand);
        if (player.isShiftKeyDown() && hand==InteractionHand.MAIN_HAND && offer.isEmpty()) {
            if (level().isClientSide) return InteractionResult.SUCCESS;
            if (!fighting && visitor(player) && distanceToSqr(player)<=25 && hasLineOfSight(player)) {
                player.displayClientMessage(Component.translatable("tooltip."+MOD_ID+"."+kind.id+"_offer"),true);
                return InteractionResult.CONSUME;
            }
            return InteractionResult.PASS;
        }
        if (!player.isShiftKeyDown() || !offer.is(kind.offering)) return super.mobInteract(player,hand);
        if (level().isClientSide) return InteractionResult.SUCCESS;
        long now=level().getGameTime();
        if (!visitor(player) || !isAlive() || fighting || now<nextGift || !EasternTerritory.current(this)
                || distanceToSqr(player)>25 || !hasLineOfSight(player)) return InteractionResult.PASS;
        offer.consume(1,player);
        nextGift=now+SHED;
        var shed=kind.shed.get().getDefaultInstance();
        if (!player.getInventory().add(shed)) player.drop(shed,false);
        playSound(SoundEvents.AMETHYST_BLOCK_CHIME,1,.9f);
        return InteractionResult.CONSUME;
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (!(source.getEntity() instanceof ServerPlayer player) || !visitor(player)
                || !EasternTerritory.current(this) || !isAlive()) return false;
        if (kind==XUANWU && beat()>=25 && beat()<48
                && getLookAngle().dot(player.position().subtract(position()).normalize())>0) amount*=.35f;
        if (ashes>0 || !super.hurt(source,amount)) return false;
        if (isAlive()) {
            fighting=true;
            BossRecovery.interrupt(this);
            setTarget(player);
        }
        return true;
    }

    @Override public void die(DamageSource source) {
        if (kind==PHOENIX && !reborn() && source.getEntity() instanceof ServerPlayer player
                && visitor(player) && EasternTerritory.current(this)) {
            // This is still the same entity and the same hunt. No death event, experience or loot.
            setHealth(1);
            ashes=FIRE;
            fighting=true;
            BossRecovery.interrupt(this);
            arts.clear();
            pose(0,true,true);
            setDeltaMovement(Vec3.ZERO);
            playSound(SoundEvents.FIRECHARGE_USE,1.2f,.7f);
            return;
        }
        super.die(source);
        if (dead && source.getEntity() instanceof ServerPlayer player && visitor(player)) EasternTerritory.finish(this);
    }

    private void rest() {
        if (BossRecovery.rest(this)) {
            fighting=false;
            ashes=0;
            setTarget(null);
            setLastHurtByMob(null);
            setLastHurtByPlayer(null);
            arts.clear();
            pose(0,false,false);
            removeAllEffects();
            setDeltaMovement(Vec3.ZERO);
            ThreatLedger.resetEncounter(this);
            if (bar!=null) bar.removeAllPlayers();
        }
    }

    void advance(ServerLevel level) {
        ServerPlayer nearest=null;
        double best=Double.MAX_VALUE;
        if (fighting) {
            if (tickCount%40==0) ThreatLedger.retainEncounter(this);
            for (var player:level.players()) if (canAttack(player) && distanceToSqr(player)<best) {
                nearest=player;
                best=distanceToSqr(player);
            }
            if (nearest!=null || ashes>0) BossRecovery.interrupt(this);
            else rest();
            if (getTarget()!=nearest) setTarget(nearest);
        }
        if (ashes>0) {
            setDeltaMovement(Vec3.ZERO);
            if (ashes%3==0) level.sendParticles(ParticleTypes.FLAME,getX(),getY(.45),getZ(),12,.56,.44,.56,.035);
            setHealth(getMaxHealth()*(FIRE+1-ashes)/FIRE);
            if (--ashes==0) {
                pose(0,true,false);
                playSound(SoundEvents.BLAZE_SHOOT,1.15f,.66f);
            }
        } else arts.step(this,level,nearest);
    }

    @Override public void tick() {
        if (level() instanceof ServerLevel level && isAlive()) {
            if (!EasternTerritory.current(this) || !chunkPosition().equals(new net.minecraft.world.level.ChunkPos(home))) {
                discard();
                return;
            }
            if (!isNoAi()) advance(level);
        }
        super.tick();
        if (bar==null) return;
        bar.setProgress(Math.clamp(getHealth()/getMaxHealth(),0f,1f));
        if (tickCount%5!=0 && isAlive()) return;
        bar.setName(getDisplayName());
        for (var viewer:tracking) {
            if (isAlive() && canAttack(viewer)) bar.addPlayer(viewer);
            else bar.removePlayer(viewer);
        }
    }

    @Override public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        tracking.add(player);
    }
    @Override public void stopSeenByPlayer(ServerPlayer player) {
        tracking.remove(player);
        if (bar!=null) bar.removePlayer(player);
        super.stopSeenByPlayer(player);
    }
    @Override public void onRemovedFromLevel() {
        if (bar!=null) bar.removeAllPlayers();
        tracking.clear();
        super.onRemovedFromLevel();
    }

    @Override public void travel(Vec3 input) {
        if (kind!=TIGER && !level().isClientSide && isAlive()) move(MoverType.SELF,getDeltaMovement());
        else super.travel(input);
    }

    @Override public void move(MoverType type,Vec3 motion) {
        if (home!=null && !level().isClientSide) {
            var center=home.getBottomCenter();
            var delta=position().add(motion).subtract(center);
            double span=delta.horizontalDistance();
            double k=span>5?5/span:1;
            var dest=center.add(delta.x*k,Math.clamp(delta.y,-1.25,4),delta.z*k);
            if (kind.aquatic() && !inWaterAt(BlockPos.containing(dest))) dest=position();
            motion=dest.subtract(position());
        }
        super.move(type,motion);
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (home!=null) tag.putLong("EastHome",home.asLong());
        tag.putLong("EastGift",nextGift);
        tag.putBoolean("EastAngry",fighting);
        tag.putBoolean("EastReborn",reborn());
        tag.putInt("EastAshes",ashes);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        home=null;
        if (tag.contains("EastHome")) {
            var at=BlockPos.of(tag.getLong("EastHome"));
            if ((at.getX()&15)==8 && (at.getZ()&15)==8 && !level().isOutsideBuildHeight(at)) bind(at);
        }
        nextGift=Math.max(0,tag.getLong("EastGift"));
        fighting=tag.getBoolean("EastAngry");
        boolean second=kind==PHOENIX && fighting && tag.getBoolean("EastReborn");
        ashes=second?Math.clamp(tag.getInt("EastAshes"),0,FIRE):0;
        pose(0,second,ashes>0);
        arts.clear();
        setNoGravity(kind!=TIGER);
        setPersistenceRequired();
        setDeltaMovement(Vec3.ZERO);
    }
}
