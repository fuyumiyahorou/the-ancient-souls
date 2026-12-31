package dev.theancientsouls.myth.west.beasts;

import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.expedition.ThreatLedger;
import dev.theancientsouls.myth.west.beasts.WesternBeasts.Kind;
import dev.theancientsouls.myth.west.sites.WesternSites;
import java.util.LinkedHashSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Guard identity is assigned once by the site generator. Proximity cannot turn a wanderer into a guard. */
public final class WesternBoss extends Monster {
    private static final EntityDataAccessor<Integer> POSE=SynchedEntityData.defineId(WesternBoss.class,EntityDataSerializers.INT);
    private final Kind kind;
    private final LinkedHashSet<UUID> attackers=new LinkedHashSet<>();
    private final WesternArts battle=new WesternArts();
    private final ServerBossEvent bar;
    private BlockPos origin;
    private boolean sentinel,engaged;
    private int absent,scan,roam;
    private Vec3 heading=Vec3.ZERO;

    WesternBoss(EntityType<? extends WesternBoss> type,Level level,Kind kind) {
        super(type,level);
        this.kind=kind;
        xpReward=kind.grade*9;
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        bar=level.isClientSide?null:new ServerBossEvent(getDisplayName(),
                kind.sea()?BossEvent.BossBarColor.BLUE:kind==Kind.CERBERUS?BossEvent.BossBarColor.RED:BossEvent.BossBarColor.YELLOW,
                BossEvent.BossBarOverlay.NOTCHED_10);
    }

    public static WesternBoss create(ServerLevel level,BlockPos home,String id,boolean guardian) {
        for (var kind:Kind.values()) if (kind.id.equals(id)) {
            var mob=kind.type().create(level);
            if (mob==null) return null;
            mob.origin=home.immutable();
            mob.sentinel=guardian && !kind.wild();
            mob.setPos(home.getBottomCenter());
            return mob;
        }
        throw new IllegalArgumentException("Unknown western boss "+id);
    }

    public Kind kind() { return kind; }
    public String species() { return kind.id; }
    public BlockPos home() { return origin==null?blockPosition():origin; }
    public boolean guardian() { return sentinel; }
    public boolean inDomain(Vec3 at) {
        return sentinel?WesternSites.inside(home(),species(),at):home().getBottomCenter().distanceToSqr(at)<=32*32;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(POSE,0);
    }
    void pose(int ticks) { entityData.set(POSE,ticks); }
    public int windup() { return entityData.get(POSE); }
    public boolean enraged() { return getHealth()<=getMaxHealth()*.5f; }
    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(4); }
    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean canChangeDimensions(Level source,Level destination) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource source) {
        return kind.sea()?SoundEvents.ELDER_GUARDIAN_HURT:SoundEvents.RAVAGER_HURT;
    }
    @Override protected SoundEvent getDeathSound() {
        return kind.sea()?SoundEvents.ELDER_GUARDIAN_DEATH:SoundEvents.RAVAGER_DEATH;
    }

    private boolean intruder(Player p) {
        return p!=null && p.level()==level() && p.isAlive() && !p.isRemoved() && !(p instanceof FakePlayer)
                && !p.isCreative() && !p.isSpectator() && !p.getAbilities().invulnerable
                && !isAlliedTo(p) && inDomain(p.position());
    }
    @Override public boolean canAttack(LivingEntity entity) {
        return entity instanceof Player p && level().getDifficulty()!=Difficulty.PEACEFUL && intruder(p)
                && (sentinel || attackers.contains(p.getUUID())) && super.canAttack(p);
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurt(source,amount);
        if (level().getDifficulty()==Difficulty.PEACEFUL || !inDomain(position())) return false;
        Player p=source.getEntity() instanceof Player a ? a : null;
        if (p!=null ? !intruder(p) : !engaged) return false;
        // PressureCombat can refresh maximum health during LivingIncomingDamageEvent.
        // Compare fractions so a pressure increase cannot erase a legitimate provocation.
        float before=getHealth()/getMaxHealth(),shield=getAbsorptionAmount();
        boolean ok=super.hurt(source,amount);
        if (ok && p!=null && isAlive() && (before>getHealth()/getMaxHealth() || shield>getAbsorptionAmount())) {
            if (attackers.size()>=64) attackers.removeFirst();
            attackers.add(p.getUUID());
            engaged=true;
            absent=0;
            setTarget(p);
        }
        return ok;
    }

    @Override public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        if (bar!=null) bar.removePlayer(player);
    }

    private void resetFight() {
        battle.reset(this);
        attackers.clear();
        setTarget(null);
        engaged=false;
        absent=0;
        bar.removeAllPlayers();
        getNavigation().stop();
        setDeltaMovement(Vec3.ZERO);
        ThreatLedger.resetEncounter(this);
    }

    private void rest(ServerLevel level) {
        if (!engaged) return;
        if (absent==0) battle.interrupt(this);
        absent=1;
        if (BossRecovery.rest(this)) {
            resetFight();
            returnHome(level);
        }
    }

    private boolean clear(ServerLevel level,AABB box,boolean water) {
        if (!level.getWorldBorder().isWithinBounds(box)) return false;
        var cell=new BlockPos.MutableBlockPos();
        for (int x=Mth.floor(box.minX);x<=Mth.floor(box.maxX-.0001);x++)
            for (int z=Mth.floor(box.minZ);z<=Mth.floor(box.maxZ-.0001);z++) {
                var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
                if (chunk==null) return false;
                for (int y=Mth.floor(box.minY);y<=Mth.floor(box.maxY-.0001);y++) {
                    var state=chunk.getBlockState(cell.set(x,y,z));
                    if (!state.getCollisionShape(level,cell).isEmpty() || state.getFluidState().is(FluidTags.LAVA)
                            || water && !state.getFluidState().is(FluidTags.WATER)) return false;
                }
            }
        return true;
    }

    private void returnHome(ServerLevel level) {
        if (!level.isLoaded(home())) return;
        for (var pos:BlockPos.withinManhattan(home(),4,3,4)) {
            var dest=pos.getBottomCenter();
            if (!inDomain(dest) || !level.isLoaded(pos)) continue;
            if (!kind.sea() && !level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),net.minecraft.core.Direction.UP)
                    && !(kind==Kind.HYDRA && level.getFluidState(pos).is(FluidTags.WATER))) continue;
            var box=getBoundingBox().move(dest.subtract(position()));
            if (!clear(level,box,kind.sea()) || !level.noCollision(this,box)) continue;
            teleportTo(dest.x,dest.y,dest.z);
            getNavigation().stop();
            setDeltaMovement(Vec3.ZERO);
            fallDistance=0;
            break;
        }
    }

    private void moveToward(Player target) {
        if (kind.sea()) {
            if (target==null) {
                if (--roam<=0) {
                    roam=40+random.nextInt(50);
                    var patrol=home().getBottomCenter().add((random.nextDouble()-.5)*(sentinel?10:32),
                            random.nextDouble()*5-1,(random.nextDouble()-.5)*(sentinel?10:32));
                    heading=patrol.subtract(position()).normalize().scale(.11);
                }
            } else heading=target.position().subtract(getBoundingBox().getCenter()).normalize().scale(.23);
            setDeltaMovement(getDeltaMovement().lerp(heading,.4));
        } else if (target!=null) {
            if (tickCount%15==0) getNavigation().moveTo(target,1.0);
        } else if (--roam<=0) {
            roam=90+random.nextInt(90);
            var dest=home().offset(random.nextInt(13)-6,0,random.nextInt(13)-6);
            if (level().isLoaded(dest) && inDomain(dest.getBottomCenter())) getNavigation().moveTo(dest.getX()+.5,dest.getY(),dest.getZ()+.5,.65);
        }
    }

    @Override public void travel(Vec3 input) {
        if (kind.sea() && level() instanceof ServerLevel level && isInWater()) {
            var delta=getDeltaMovement();
            if (!clear(level,getBoundingBox().move(delta),true)) {
                delta=delta.multiply(1,0,1);
                if (!clear(level,getBoundingBox().move(delta),true)) { delta=Vec3.ZERO; roam=0; }
            }
            move(MoverType.SELF,delta);
            setDeltaMovement(delta.scale(.85));
        } else super.travel(input);
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        var level=(ServerLevel)level();
        if (origin==null) origin=blockPosition();
        if (!inDomain(position()) || level.getDifficulty()==Difficulty.PEACEFUL) {
            setTarget(null);
            bar.removeAllPlayers();
            rest(level);
            getNavigation().stop();
            if (tickCount%20==0 && !inDomain(position())) returnHome(level);
            return;
        }
        if (kind==Kind.HYDRA && isInWater()) getJumpControl().jump();
        if (getTarget()!=null && !canAttack(getTarget())) setTarget(null);
        if ((sentinel || engaged) && --scan<=0) {
            scan=10;
            for (var prior:java.util.List.copyOf(bar.getPlayers())) if (!canAttack(prior)) bar.removePlayer(prior);
            double best=Double.MAX_VALUE;
            Player nearest=null;
            for (var p:level.players()) if (canAttack(p)) {
                bar.addPlayer(p);
                if (distanceToSqr(p)<best) { best=distanceToSqr(p); nearest=p; }
            }
            setTarget(nearest);
        }
        if (!(getTarget() instanceof Player p)) {
            rest(level);
            if (!engaged) moveToward(null);
            return;
        }
        absent=0;
        BossRecovery.interrupt(this);
        engaged=true;
        bar.setProgress(getHealth()/getMaxHealth());
        getLookControl().setLookAt(p,50,45);
        if (battle.tick(this,p)) {
            getNavigation().stop();
            if (kind.sea()) setDeltaMovement(Vec3.ZERO);
        } else moveToward(p);
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putLong("Lair",home().asLong());
        tag.putBoolean("Guard",sentinel);
        tag.putBoolean("Battling",engaged);
        tag.putInt("Absent",absent);
        var list=new ListTag();
        for (var id:attackers) {
            var entry=new CompoundTag();
            entry.putUUID("Id",id);
            list.add(entry);
        }
        tag.put("Provoked",list);
        battle.save(tag);
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Lair",Tag.TAG_LONG)) origin=BlockPos.of(tag.getLong("Lair"));
        sentinel=tag.getBoolean("Guard") && !kind.wild() && origin!=null;
        engaged=tag.getBoolean("Battling");
        absent=Math.clamp(tag.getInt("Absent"),0,100);
        attackers.clear();
        var list=tag.getList("Provoked",Tag.TAG_COMPOUND);
        for (int i=0;i<Math.min(64,list.size());i++) if (list.getCompound(i).hasUUID("Id"))
            attackers.add(list.getCompound(i).getUUID("Id"));
        battle.read(tag);
    }
}
