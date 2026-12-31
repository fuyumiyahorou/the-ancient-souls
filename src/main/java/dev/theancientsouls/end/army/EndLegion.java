package dev.theancientsouls.end.army;

import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.BossRewards;
import java.util.Locale;
import java.util.UUID;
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
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class EndLegion extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final EntityDataAccessor<Integer> MOVE=SynchedEntityData.defineId(EndLegion.class,EntityDataSerializers.INT);

    public enum Kind {
        MONARCH(.94f,2.85f,320,12,10), SOLDIER(.8f,2.45f,42,6,4), CONSTRUCT(1.35f,2.45f,96,9,12);
        public final String id="end_"+name().toLowerCase(Locale.ROOT);
        final int hp,damage,armor;
        private final Supplier<EntityType<EndLegion>> type;
        Kind(float width,float height,int health,int damage,int armor) {
            this.hp=health;
            this.damage=damage;
            this.armor=armor;
            type=TYPES.register(id,key->EntityType.Builder.<EndLegion>of(
                    (entity,level)->new EndLegion(entity,level,this),MobCategory.MONSTER)
                    .sized(width,height).eyeHeight(height>2.5f?2.34f:2.09f).clientTrackingRange(9).build(key.toString()));
        }
        public EntityType<EndLegion> type() { return type.get(); }
    }

    public static void register(IEventBus bus) {
        var all=Kind.values();
        TYPES.register(bus);
        LegionRelics.register(bus);
        BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,Kind.MONARCH.id),
                new BossIdentities.Identity(Kind.MONARCH.id,5,Level.END,true));
        BossRewards.register(Kind.MONARCH.id,LegionRelics::reward);
        bus.addListener((EntityAttributeCreationEvent event)->{
            for (var k:all) event.put(k.type(),Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH,k.hp)
                    .add(Attributes.ARMOR,k.armor).add(Attributes.ATTACK_DAMAGE,k.damage)
                    .add(Attributes.MOVEMENT_SPEED,k==Kind.CONSTRUCT?.22:.30)
                    .add(Attributes.FOLLOW_RANGE,28).add(Attributes.KNOCKBACK_RESISTANCE,k==Kind.SOLDIER?.2:.8).build());
        });
        bus.addListener((RegisterSpawnPlacementsEvent event)->event.register(Kind.SOLDIER.type(),
                SpawnPlacementTypes.ON_GROUND,Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                (type,level,spawn,pos,rng)->level.getLevel().dimension()==Level.END && outer(pos)
                        && level.getDifficulty()!=Difficulty.PEACEFUL && level.getBlockState(pos.below()).is(Blocks.END_STONE)
                        && level.canSeeSky(pos) && road(level.getLevel().getSeed(),pos),RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    public static EndLegion create(ServerLevelAccessor level,BlockPos pos,String id) {
        for (var kind:Kind.values()) if (kind.id.equals(id)) {
            var soldier=kind.type().create(level.getLevel());
            if (soldier==null) return null;
            soldier.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            soldier.setPersistenceRequired();
            setHome(soldier,pos);
            EventHooks.finalizeMobSpawn(soldier,level,level.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,null);
            return soldier.isSpawnCancelled()?null:soldier;
        }
        return null;
    }

    public static boolean officer(Mob mob) { return mob instanceof EndLegion l && l.kind==Kind.MONARCH; }
    public static BlockPos home(Mob mob) { return mob instanceof EndLegion l?l.home:null; }
    public static void setHome(Mob mob,BlockPos pos) {
        if (mob instanceof EndLegion l) {
            l.home=pos.immutable();
            l.restrictTo(pos,16);
        }
    }

    public final Kind kind;
    private BlockPos home;
    private final ServerBossEvent bar;
    final BladeDance sword=new BladeDance();
    private UUID enemy;
    private int anger,rest;
    private boolean patrol;

    private EndLegion(EntityType<? extends EndLegion> type,Level level,Kind kind) {
        super(type,level);
        this.kind=kind;
        xpReward=kind==Kind.MONARCH?110:12;
        setCanPickUpLoot(false);
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        bar=kind!=Kind.MONARCH || level.isClientSide?null:new ServerBossEvent(getDisplayName(),
                BossEvent.BossBarColor.PURPLE,BossEvent.BossBarOverlay.PROGRESS);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MOVE,0);
    }

    public enum Move { IDLE, FLANK, GUARD, RIPOSTE, CUT, RECOVER;
        static final Move[] ALL=values();
    }
    public Move move() { return Move.ALL[entityData.get(MOVE)>>>8]; }
    public int age() { return entityData.get(MOVE)&255; }
    void pose(Move action,int age) { entityData.set(MOVE,(action.ordinal()<<8)|age); }

    static boolean outer(BlockPos p) { return (long)p.getX()*p.getX()+(long)p.getZ()*p.getZ()>=1040L*1040; }
    // Share one sparse route decision across the pair, rather than rejecting each soldier independently.
    static boolean road(long seed,BlockPos p) {
        long cell=net.minecraft.util.Mth.getSeed(p.getX()>>6,31,p.getZ()>>6);
        return Math.floorMod((cell^seed)*0x9e3779b97f4a7c15L,7)==0;
    }
    boolean inside(Vec3 point) {
        if (home==null) return true;
        var delta=point.subtract(home.getBottomCenter());
        if (kind==Kind.MONARCH) return Math.abs(delta.x)<=15.5 && Math.abs(delta.z)<=15.5 && delta.y>=-1 && delta.y<=10;
        return delta.horizontalDistanceSqr()<=24*24 && Math.abs(delta.y)<12
                && (level().dimension()!=Level.END || !outer(home) || outer(BlockPos.containing(point)));
    }

    private boolean eligible(Player p) {
        return p.level()==level() && p.isAlive() && !p.isRemoved() && !p.isCreative() && !p.isSpectator()
                && inside(p.position()) && super.canAttack(p);
    }

    @Override public boolean canAttack(LivingEntity target) {
        return target instanceof Player p && eligible(p) && (kind==Kind.MONARCH || p.getUUID().equals(enemy));
    }
    @Override public void setTarget(LivingEntity target) {
        super.setTarget(target!=null && canAttack(target)?target:null);
    }

    boolean gaze(Player p) {
        if (distanceToSqr(p)>625 || !eligible(p)) return false;
        var eye=p.getEyePosition();
        var gaze=p.getViewVector(1);
        var hit=new AABB(getEyePosition(),getEyePosition()).inflate(.28,.15,.25).clip(eye,eye.add(gaze.scale(24)));
        if (hit.isEmpty() || !p.hasLineOfSight(this)) return false;
        for (var block:level().getEntitiesOfClass(LivingEntity.class,new AABB(eye,hit.get()).inflate(.1),
                e->e!=this && e!=p && e.isAlive() && !e.isSpectator()))
            if (block.getBoundingBox().clip(eye,hit.get()).isPresent()) return false;
        return true;
    }

    void provoke(Player p) {
        if (!eligible(p)) return;
        enemy=p.getUUID();
        anger=600;
        setTarget(p);
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (level().isClientSide || isDeadOrDying()) return false;
        if (kind==Kind.MONARCH && sword.avoid(this,source)) return false;
        boolean hit=super.hurt(source,amount);
        if (hit && kind!=Kind.MONARCH && source.getEntity() instanceof Player p) provoke(p);
        return hit;
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        ServerLevel world=(ServerLevel)level();
        if (home==null) {
            patrol=getSpawnType()==MobSpawnType.NATURAL;
            setHome(this,blockPosition());
        }
        if (bar!=null && tickCount%10==0) {
            bar.setProgress(Math.clamp(getHealth()/getMaxHealth(),0f,1f));
            for (var p:world.players()) {
                if (eligible(p) && hasLineOfSight(p)) bar.addPlayer(p); else bar.removePlayer(p);
            }
        }
        if (!inside(position()) || world.getDifficulty()==Difficulty.PEACEFUL) {
            setTarget(null);
            sword.cancel(this);
            getNavigation().stop();
            if (tickCount%10==0 && !inside(position())) sword.land(this,home.getBottomCenter());
            return;
        }
        if (anger>0 && --anger==0) enemy=null;
        LivingEntity target=getTarget();
        if (target!=null && !canAttack(target)) { setTarget(null); target=null; }
        if (target==null && tickCount%5==0) {
            if (kind==Kind.MONARCH) {
                double nearest=Double.POSITIVE_INFINITY;
                for (var p:world.players()) if (eligible(p) && hasLineOfSight(p) && distanceToSqr(p)<nearest) {
                    target=p;
                    nearest=distanceToSqr(p);
                }
            } else {
                if (enemy!=null) {
                    var p=world.getPlayerByUUID(enemy);
                    if (p!=null && eligible(p)) target=p;
                }
                if (target==null) for (var p:world.players()) if (gaze(p)) { provoke(p); target=p; break; }
            }
            setTarget(target);
        }
        if (kind==Kind.MONARCH) { sword.step(this,target); return; }
        if (rest>0) rest--;
        if (target==null) {
            if (tickCount%100==0) {
                int dx=patrol?((world.getGameTime()/200)%2==0?7:-7):0;
                var dest=home.offset(dx,0,0);
                if (inside(dest.getCenter()) && world.hasChunkAt(dest) && world.getBlockState(dest.below()).isSolid())
                    getNavigation().moveTo(dest.getX()+.5,dest.getY(),dest.getZ()+.5,.8);
            }
            return;
        }
        getLookControl().setLookAt(target,35,35);
        if (tickCount%10==0) getNavigation().moveTo(target,1.08);
        if (rest==0 && distanceToSqr(target)<(kind==Kind.CONSTRUCT?10:6) && hasLineOfSight(target)) {
            swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            if (doHurtTarget(target) && kind==Kind.CONSTRUCT) target.knockback(.7,getX()-target.getX(),getZ()-target.getZ());
            rest=kind==Kind.CONSTRUCT?38:23;
        }
    }

    @Override public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        if (bar!=null) bar.removePlayer(player);
    }

    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean canChangeDimensions(Level from,Level to) { return false; }
    @Override public void move(MoverType type,Vec3 motion) {
        if (level().isClientSide || home==null || !inside(position())) { super.move(type,motion); return; }
        var next=position().add(motion);
        if (inside(next)) { super.move(type,motion); return; }
        // A missing floor must never strand a king below the chamber, even if every landing is mined.
        if (kind==Kind.MONARCH && next.y<home.getY()-1) {
            if (tickCount%10==0 && sword.land(this,home.getBottomCenter())) return;
            resetFallDistance();
        }
        setDeltaMovement(Vec3.ZERO);
        getNavigation().stop();
        if (inside(position().add(0,motion.y,0))) super.move(type,new Vec3(0,motion.y,0));
    }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float fallDistance) { return false; }
    @Override protected boolean shouldDespawnInPeaceful() { return !isPersistenceRequired(); }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (home!=null) tag.putLong("Station",home.asLong());
        tag.putBoolean("Patrol",patrol);
        if (enemy!=null) tag.putUUID("Focus",enemy);
        tag.putInt("Anger",anger);
        tag.putInt("Sequence",sword.sequence);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Station",net.minecraft.nbt.Tag.TAG_LONG)) setHome(this,BlockPos.of(tag.getLong("Station")));
        patrol=tag.getBoolean("Patrol");
        anger=Math.clamp(tag.getInt("Anger"),0,600);
        enemy=anger>0 && tag.hasUUID("Focus")?tag.getUUID("Focus"):null;
        sword.sequence=Math.floorMod(tag.getInt("Sequence"),4);
        sword.cancel(this);
    }
}
