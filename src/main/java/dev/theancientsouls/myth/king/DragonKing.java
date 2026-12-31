package dev.theancientsouls.myth.king;

import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.BossRewards;
import dev.theancientsouls.expedition.ThreatLedger;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class DragonKing extends Monster {
    static final String ID="elemental_dragon_king";
    static final int RANGE=48;
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<EntityType<DragonKing>> TYPE=TYPES.register(ID,key->
            EntityType.Builder.<DragonKing>of(DragonKing::new,MobCategory.MONSTER).sized(3.2f,3.1f)
                    .eyeHeight(2.7f).fireImmune().clientTrackingRange(10).build(key.toString()));
    private static final List<EntityDataAccessor<Float>> HEALTH=List.of(fraction(),fraction(),fraction());
    private static final List<EntityDataAccessor<Integer>> AIM=List.of(angle(),angle(),angle());
    private static EntityDataAccessor<Float> fraction() {
        return SynchedEntityData.defineId(DragonKing.class,EntityDataSerializers.FLOAT);
    }
    private static EntityDataAccessor<Integer> angle() {
        return SynchedEntityData.defineId(DragonKing.class,EntityDataSerializers.INT);
    }
    public static void register(IEventBus bus) {
        TYPES.register(bus);
        KingRelics.register(bus);
        DragonCourt.register(bus);
        BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,ID),
                new BossIdentities.Identity(ID,5,Level.OVERWORLD,true));
        BossRewards.register(ID,KingRelics::reward);
        bus.addListener((EntityAttributeCreationEvent e)->e.put(TYPE.get(),Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH,540).add(Attributes.ATTACK_DAMAGE,11).add(Attributes.ARMOR,9)
                .add(Attributes.FOLLOW_RANGE,RANGE).add(Attributes.KNOCKBACK_RESISTANCE,1).build()));
    }

    private final KingPart[] pieces={
            new KingPart(this,0,-2.25,2,2.5,1.6f,1.45f),
            new KingPart(this,1,0,3,2.75,1.6f,1.45f),
            new KingPart(this,2,2.25,2,2.5,1.6f,1.45f),
            new KingPart(this,-1,-2.9,2.5,-.6,2.8f,1.25f),
            new KingPart(this,-1,2.9,2.5,-.6,2.8f,1.25f),
            new KingPart(this,-1,-5.1,2.6,-1.1,1.8f,1.5f),
            new KingPart(this,-1,5.1,2.6,-1.1,1.8f,1.5f),
            new KingPart(this,-1,0,1.15,-2.3,1.6f,1.25f),
            new KingPart(this,-1,0,.84,-3.65,1.25f,.9f),
            new KingPart(this,-1,0,.48,-4.75,1.05f,.85f)};
    private static ServerBossEvent bar(String name,BossEvent.BossBarColor color) {
        return new ServerBossEvent(Component.translatable("boss."+MOD_ID+".triune."+name),color,BossEvent.BossBarOverlay.PROGRESS);
    }
    private final ServerBossEvent[] bars={bar("fire",BossEvent.BossBarColor.RED),bar("frost",BossEvent.BossBarColor.BLUE),
            bar("storm",BossEvent.BossBarColor.YELLOW)};
    private final Breath[] breaths={new Breath(0),new Breath(1),new Breath(2)};
    private boolean engaged;
    private int struck=-1;
    private final Set<UUID> attackers=new HashSet<>();
    private long lastHit=-1;

    private DragonKing(EntityType<? extends DragonKing> type,Level level) {
        super(type,level);
        setId(ENTITY_COUNTER.getAndAdd(pieces.length+1)+1);
        setPersistenceRequired();
        setNoGravity(true);
    }
    @Override public boolean isMultipartEntity() { return true; }
    @Override public PartEntity<?>[] getParts() { return pieces; }
    @Override public void setId(int id) {
        super.setId(id);
        if (pieces!=null) for (int i=0;i<pieces.length;i++) pieces[i].setId(id+i+1);
    }
    @Override protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        HEALTH.forEach(key->b.define(key,1f));
        AIM.forEach(key->b.define(key,0));
    }
    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override public boolean canChangeDimensions(Level oldLevel,Level newLevel) { return false; }
    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override public boolean isPushable() { return false; }
    @Override protected boolean canRide(Entity vehicle) { return false; }
    @Override protected boolean canAddPassenger(Entity passenger) { return false; }
    @Override public void travel(Vec3 movement) { setDeltaMovement(Vec3.ZERO); }
    @SubscribeEvent public static void healing(net.neoforged.neoforge.event.entity.living.LivingHealEvent event) {
        // Do not let regeneration restore the body independently of the three crowns.
        if (event.getEntity() instanceof DragonKing) event.setCanceled(true);
    }

    // Fractional health survives pressure changes, including the first post-load attribute refresh.
    public float hp(int i) { return getEntityData().get(HEALTH.get(i))*(getMaxHealth()/3f); }
    public int survivors() { return (hp(0)>0?1:0)+(hp(1)>0?1:0)+(hp(2)>0?1:0); }
    public boolean engaged() { return engaged; }
    public int posture(int i) { return getEntityData().get(AIM.get(i)); }
    void aim(int i,int data) { getEntityData().set(AIM.get(i),data); }
    Vec3 mouth(int i) { return pieces[i].position().add(0,.72,0); }
    void placeParts() { for (var part:pieces) part.follow(); }
    boolean targetable(ServerPlayer player) {
        return distanceToSqr(player)<=RANGE*RANGE && level() instanceof ServerLevel world
                && ThreatLedger.validParticipant(player,world,this);
    }

    @Override public boolean hurt(DamageSource source,float amount) { return hit(-1,source,amount); }
    boolean hit(int head,DamageSource source,float amount) {
        if (!(level() instanceof ServerLevel world) || !(source.getEntity() instanceof ServerPlayer player)
                || !targetable(player) || !isAlive() || world.getDifficulty()==Difficulty.PEACEFUL
                || !Float.isFinite(amount) || amount<=0 || (head>=0 && hp(head)<=0)) return false;
        long now=world.getGameTime();
        if (lastHit!=now) { attackers.clear(); lastHit=now; }
        if (!attackers.add(player.getUUID())) return false;
        // Share vanilla immunity within a swing, never between distinct simultaneous attackers.
        if (attackers.size()>1) invulnerableTime=0;
        struck=head;
        try { return super.hurt(source,amount); }
        finally { struck=-1; }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void split(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof DragonKing king) || !(king.level() instanceof ServerLevel world)) return;
        float raw=event.getNewDamage();
        if (!(raw>0) || !Float.isFinite(raw)) return;
        float damage=king.struck<0?raw*.60f:raw;
        float absorbed=Math.min(king.getAbsorptionAmount(),damage);
        float applied=king.apply(king.struck,damage-absorbed);
        event.setNewDamage(absorbed+applied);
        if (applied>0) {
            king.engaged=true;
            DragonCourt.data(world).provoke(king);
        }
    }
    /** Snapshot the divisor before removing any heads. Excess damage never spills into another target. */
    float apply(int head,float amount) {
        int live=survivors();
        if (amount<=0 || live==0) return 0;
        float share=head<0?amount/live:amount,loss=0;
        for (int i=0;i<3;i++) if ((head<0 || head==i) && hp(i)>0) {
            float old=hp(i),remain=Math.max(0,old-share);
            loss+=old-remain;
            getEntityData().set(HEALTH.get(i),Mth.clamp(remain/(getMaxHealth()/3f),0,1));
            if (remain==0) breaths[i].clear(this);
        }
        return survivors()==0?getHealth():Math.min(loss,Math.max(0,getHealth()-Math.ulp(getHealth())));
    }

    boolean recoverCrowns() {
        // Regeneration effects are deliberately blocked for this boss. Repair
        // the three independent pools first and derive the body from their sum.
        float sum=0;
        for (var key:HEALTH) {
            float next=Math.min(1f,getEntityData().get(key)+BossRecovery.FRACTION);
            getEntityData().set(key,next);
            sum+=next;
        }
        setHealth(getMaxHealth()*(sum/3f));
        if (sum<3f) return false;
        restore();
        return true;
    }

    void restore() {
        engaged=false;
        attackers.clear();
        invulnerableTime=0;
        removeAllEffects();
        setAbsorptionAmount(0);
        setTarget(null);
        setLastHurtByMob(null);
        setLastHurtByPlayer(null);
        for(int i=0;i<3;i++) {
            getEntityData().set(HEALTH.get(i),1f);
            breaths[i].clear(this);
        }
        setHealth(getMaxHealth());
        ThreatLedger.resetEncounter(this);
    }
    @Override public void tick() {
        super.tick();
        placeParts();
        if (!(level() instanceof ServerLevel world) || !isAlive()) return;
        var court=DragonCourt.data(world);
        if (court.owns(this)) court.checkRetreat(world,this);
        for (int i=0;i<3;i++) {
            bars[i].setProgress(getEntityData().get(HEALTH.get(i)));
            bars[i].setVisible(engaged);
        }
        if (!engaged || isNoAi() || world.getDifficulty()==Difficulty.PEACEFUL) return;
        if (tickCount%80==0) ThreatLedger.retainEncounter(this);
        var nearby=world.players().stream().filter(this::targetable).toList();
        if (nearby.isEmpty()) return;
        for(int i=0;i<3;i++) if (hp(i)>0) breaths[i].step(this,world,nearby);
    }
    @Override public void startSeenByPlayer(ServerPlayer p) {
        super.startSeenByPlayer(p);
        for(var bar:bars) { bar.setVisible(engaged); bar.addPlayer(p); }
    }
    @Override public void stopSeenByPlayer(ServerPlayer p) {
        super.stopSeenByPlayer(p);
        for(var bar:bars) bar.removePlayer(p);
    }
    @Override public void addAdditionalSaveData(CompoundTag data) {
        super.addAdditionalSaveData(data);
        data.putBoolean("Engaged",engaged);
        for(int i=0;i<3;i++) data.putFloat("Crown"+i,getEntityData().get(HEALTH.get(i)));
    }
    @Override public void readAdditionalSaveData(CompoundTag data) {
        super.readAdditionalSaveData(data);
        engaged=data.getBoolean("Engaged");
        for(int i=0;i<3;i++) if (data.contains("Crown"+i)) {
            float fraction=data.getFloat("Crown"+i);
            getEntityData().set(HEALTH.get(i),Float.isFinite(fraction)?Mth.clamp(fraction,0,1):1);
        }
        placeParts();
    }
}
