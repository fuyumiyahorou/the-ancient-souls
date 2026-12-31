package dev.theancientsouls.curse.host;

import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.BossRewards;
import java.util.Locale;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class CursedHost extends Monster {
    private static final DeferredRegister<EntityType<?>> MOBS=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> BLOOD_FANG=ITEMS.registerSimpleItem("blood_fang");
    public static final DeferredItem<Item> HOLLOW_PLATE=ITEMS.registerSimpleItem("hollow_plate");
    public static final DeferredItem<Item> LUNAR_HEART=ITEMS.registerSimpleItem("lunar_heart");
    private static final EntityDataAccessor<Integer> CAST=SynchedEntityData.defineId(CursedHost.class,EntityDataSerializers.INT);

    public enum Kind {
        VAMPIRE_LORD(108,7,5,.31,0,true), HOLLOW_KNIGHT(125,9,13,.22,1,true), MOON_WOLF(112,7,6,.34,2,true),
        BLOOD_THRALL(32,4,2,.29,0,false), BOUND_ARMOR(42,6,9,.21,1,false), FERAL_WOLF(30,4,2,.32,2,false);
        public final String id=name().toLowerCase(Locale.ROOT);
        public final boolean boss;
        public final int faction;
        private final double health,attack,armor,speed;
        private final Supplier<EntityType<CursedHost>> type;
        Kind(int health,int attack,int armor,double speed,int faction,boolean boss) {
            this.health=health;
            this.attack=attack;
            this.armor=armor;
            this.speed=speed;
            this.boss=boss;
            this.faction=faction;
            type=MOBS.register(id,key->EntityType.Builder.<CursedHost>of(
                    (entity,level)->new CursedHost(entity,level,this),MobCategory.MONSTER)
                    .sized(boss?.87f:.75f,2f).eyeHeight(1.74f).clientTrackingRange(8).build(key.toString()));
        }
        public EntityType<CursedHost> type() { return type.get(); }
        public Item prize() {
            if (!boss) throw new IllegalStateException("Guard has no regalia");
            return switch(faction) { case 0 -> BLOOD_FANG.get(); case 1 -> HOLLOW_PLATE.get(); default -> LUNAR_HEART.get(); };
        }
    }

    public static void register(IEventBus bus) {
        var all=Kind.values();
        MOBS.register(bus);
        ITEMS.register(bus);
        HostRelics.register(bus);
        for (Kind kind:all) if (kind.boss) {
            BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,kind.id),
                    new BossIdentities.Identity(kind.id,3,Level.OVERWORLD,false));
            BossRewards.register(kind.id,(mob,stage)->{
                if (mob instanceof CursedHost host && host.kind==kind && host.isDeadOrDying())
                    HostRelics.award(host);
            });
        }
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) for (var k:all) if (k.boss) event.accept(k.prize());
        });
        bus.addListener((EntityAttributeCreationEvent event)->{
            for (var k:all) event.put(k.type(),Monster.createMonsterAttributes()
                    .add(Attributes.MAX_HEALTH,k.health).add(Attributes.ARMOR,k.armor)
                    .add(Attributes.ATTACK_DAMAGE,k.attack).add(Attributes.MOVEMENT_SPEED,k.speed)
                    .add(Attributes.FOLLOW_RANGE,22).add(Attributes.KNOCKBACK_RESISTANCE,k.faction==1?.8:.25).build());
        });
    }

    public static CursedHost create(ServerLevelAccessor level,BlockPos pos,String id) {
        for (var kind:Kind.values()) if (kind.id.equals(id)) {
            var host=kind.type().create(level.getLevel());
            if (host==null) return null;
            host.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            setHome(host,pos);
            EventHooks.finalizeMobSpawn(host,level,level.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,null);
            return host.isSpawnCancelled()?null:host;
        }
        return null;
    }

    public static BlockPos home(Mob mob) { return mob instanceof CursedHost host?host.home:null; }
    public static void setHome(Mob mob,BlockPos pos) {
        if (mob instanceof CursedHost host) {
            host.home=pos.immutable();
            host.restrictTo(host.home,12);
        }
    }

    public final Kind kind;
    private BlockPos home;
    private final ServerBossEvent bar;
    final HostArts arts=new HostArts();

    private CursedHost(EntityType<? extends CursedHost> type,Level level,Kind kind) {
        super(type,level);
        this.kind=kind;
        xpReward=kind.boss?48:8;
        setPersistenceRequired();
        setCanPickUpLoot(false);
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        bar=!kind.boss || level.isClientSide?null:new ServerBossEvent(getDisplayName(),switch(kind.faction) {
            case 0 -> BossEvent.BossBarColor.RED;
            case 1 -> BossEvent.BossBarColor.PURPLE;
            default -> BossEvent.BossBarColor.BLUE;
        },BossEvent.BossBarOverlay.PROGRESS);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(CAST,0);
    }
    public int windup() { return entityData.get(CAST); }
    void pose(int ticks) { entityData.set(CAST,ticks); }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0,new FloatGoal(this));
        goalSelector.addGoal(1,new MeleeAttackGoal(this,1,true));
        goalSelector.addGoal(5,new LookAtPlayerGoal(this,Player.class,10));
        targetSelector.addGoal(1,new NearestAttackableTargetGoal<>(this,Player.class,true));
    }

    @Override public void stopSeenByPlayer(ServerPlayer player) {
        super.stopSeenByPlayer(player);
        if (bar!=null) bar.removePlayer(player);
    }

    boolean inside(Vec3 pos) {
        if (home==null) return true;
        Vec3 delta=pos.subtract(home.getBottomCenter());
        return delta.horizontalDistanceSqr()<=144 && Math.abs(delta.y)<8;
    }

    @Override public boolean canAttack(LivingEntity target) {
        return target instanceof Player player && player.isAlive() && level()==player.level() && level().getDifficulty()!=Difficulty.PEACEFUL
                && !player.isSpectator() && !player.isCreative() && !player.isRemoved()
                && inside(player.position()) && inside(position()) && super.canAttack(player);
    }

    @Override protected boolean shouldDespawnInPeaceful() { return false; }
    @Override public boolean canUsePortal(boolean allowPassengers) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float fallDistance) { return false; }
    @Override public boolean doHurtTarget(Entity target) {
        if (windup()>0 || !(target instanceof LivingEntity victim) || !canAttack(victim)) return false;
        float before=victim.getHealth();
        boolean landed=super.doHurtTarget(target);
        if (landed && victim.getHealth()<before) arts.contact(this,victim,before-victim.getHealth());
        return landed;
    }

    private void returnHome(ServerLevel level) {
        if (home==null || !level.hasChunkAt(home)) return;
        for (int d=0;d<=3;d++) for (int x=-d;x<=d;x++) for (int z=-d;z<=d;z++) {
            if (Math.max(Math.abs(x),Math.abs(z))!=d) continue;
            var at=home.offset(x,0,z);
            if (!level.hasChunkAt(at) || !level.getBlockState(at.below()).isSolid()) continue;
            var box=getBoundingBox().move(at.getBottomCenter().subtract(position()));
            if (!level.noCollision(this,box) || !level.getEntities(this,box,Entity::isAlive).isEmpty()) continue;
            moveTo(at.getX()+.5,at.getY(),at.getZ()+.5,getYRot(),0);
            setDeltaMovement(Vec3.ZERO);
            resetFallDistance();
            return;
        }
    }

    @Override protected void customServerAiStep() {
        var level=(ServerLevel)level();
        if (home==null) setHome(this,blockPosition());
        if (bar!=null && tickCount%10==0) {
            bar.setProgress(getHealth()/getMaxHealth());
            bar.setName(getDisplayName());
            for (var player:level.players()) {
                if (canAttack(player) && hasLineOfSight(player)) bar.addPlayer(player);
                else bar.removePlayer(player);
            }
        }
        if (!inside(position()) || level.getDifficulty()==Difficulty.PEACEFUL) {
            setTarget(null);
            getNavigation().stop();
            arts.cancel(this);
            if (!inside(position()) && tickCount%20==0) returnHome(level);
            return;
        }
        super.customServerAiStep();
        arts.step(this,getTarget());
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (home!=null) tag.putLong("HostHome",home.asLong());
        tag.putInt("HostRest",Math.max(arts.cooldown,windup()));
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("HostHome",net.minecraft.nbt.Tag.TAG_LONG)) setHome(this,BlockPos.of(tag.getLong("HostHome")));
        arts.cooldown=Math.clamp(tag.getInt("HostRest"),0,160);
        pose(0);
    }
}
