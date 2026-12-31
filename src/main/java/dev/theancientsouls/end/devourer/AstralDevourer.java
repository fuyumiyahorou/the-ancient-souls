package dev.theancientsouls.end.devourer;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.ThreatLedger;
import java.util.IdentityHashMap;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A real, individually hittable monster. The End's encounter record owns persistence for every section. */
@EventBusSubscriber(modid=MOD_ID)
public final class AstralDevourer extends Monster {
    static final String ID="astral_devourer";
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    public static final Supplier<EntityType<AstralDevourer>> TYPE=TYPES.register(ID,id ->
            EntityType.Builder.<AstralDevourer>of(AstralDevourer::new,MobCategory.MONSTER)
                    .sized(1.14f,1.14f).eyeHeight(.59f).clientTrackingRange(10).updateInterval(1)
                    .noSave().noSummon().fireImmune().build(id.toString()));
    public static final DeferredItem<Item> BAIT=ITEMS.registerItem("astral_bait",p->new Bait(p.rarity(Rarity.RARE)));
    public static final DeferredItem<Item> CHITIN=ITEMS.registerSimpleItem("astral_chitin");
    public static final DeferredItem<Item> KEEL=ITEMS.registerItem("astral_keel",
            p->Accessories.neckCharm(p.rarity(Rarity.EPIC),"astral_keel"));
    private static final EntityDataAccessor<Byte> FORM=SynchedEntityData.defineId(AstralDevourer.class,EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Byte> CAST=SynchedEntityData.defineId(AstralDevourer.class,EntityDataSerializers.BYTE);
    static final float VITALITY=26;
    private final IdentityHashMap<Object,Boolean> strikes=new IdentityHashMap<>();
    private long hitTick=Long.MIN_VALUE;
    private boolean loot=true;
    UUID encounter;
    int section=-1;

    private AstralDevourer(EntityType<? extends AstralDevourer> type,Level level) {
        super(type,level);
        xpReward=0;
        noPhysics=true;
        setNoAi(true);
        setNoGravity(true);
        setPersistenceRequired();
        getPersistentData().putBoolean(MOD_ID+":boss",true);
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        // The one shared soul grant travels with the seal to its safe landing.
        getPersistentData().putBoolean(MOD_ID+":souls_dropped",true);
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        ITEMS.register(bus);
        BossIdentities.registerBoss(ResourceLocation.fromNamespaceAndPath(MOD_ID,ID),
                new BossIdentities.Identity(ID,5,Level.END,true));
        bus.addListener((EntityAttributeCreationEvent event)->event.put(TYPE.get(),createMonsterAttributes()
                .add(Attributes.MAX_HEALTH,VITALITY).add(Attributes.ARMOR,10)
                .add(Attributes.ATTACK_DAMAGE,8).add(Attributes.KNOCKBACK_RESISTANCE,1).build()));
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) {
                event.accept(BAIT.get());
                event.accept(CHITIN.get());
            }
            if (event.getTabKey()==CreativeModeTabs.COMBAT) event.accept(KEEL.get());
        });
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(FORM,(byte)0);
        builder.define(CAST,(byte)0);
    }

    public boolean head() { return entityData.get(FORM)==1; }
    public boolean tail() { return entityData.get(FORM)==2; }
    public int cast() { return entityData.get(CAST); }

    /** Change only an unspawned client specimen's appearance. Return the encounter's section count. */
    public int previewSection(int index) {
        if (!level().isClientSide() || isAddedToLevel() || isRemoved() || encounter!=null)
            throw new IllegalStateException("Not a private devourer preview");
        if (index<0 || index>=AstralBattle.SIZE) throw new IndexOutOfBoundsException(index);
        entityData.set(FORM,(byte)(index==0?1:index==AstralBattle.SIZE-1?2:0));
        return AstralBattle.SIZE;
    }

    void poseAt(AstralBattle.Part part,boolean head,boolean tail,int cast) {
        byte form=(byte)(head?1:tail?2:0);
        if (form!=entityData.get(FORM)) {
            entityData.set(FORM,form);
            getAttribute(Attributes.ARMOR).setBaseValue(head?3:tail?7:10);
        }
        entityData.set(CAST,(byte)cast);
        Vec3 d=part.direction;
        setYRot((float)Math.toDegrees(Mth.atan2(-d.x,d.z)));
        setXRot((float)Math.toDegrees(Mth.atan2(-d.y,d.horizontalDistance())));
        setYHeadRot(getYRot());
        setYBodyRot(getYRot());
        setDeltaMovement(Vec3.ZERO);
        setPos(part.pos);
    }

    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override protected boolean canRide(Entity vehicle) { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean isInWall() { return false; }
    @Override public void travel(Vec3 movement) { setDeltaMovement(Vec3.ZERO); }
    @Override public void checkDespawn() {}
    @Override protected boolean shouldDropLoot() { return false; }
    @Override protected void createWitherRose(net.minecraft.world.entity.LivingEntity attacker) {}

    @Override public void tick() {
        if (level() instanceof ServerLevel level && (encounter==null || level.dimension()!=Level.END
                || DevourerData.get(level).owner(this)==null)) {
            discard();
            return;
        }
        super.tick();
    }

    // A sweep can use one source for the whole chain. Each section remembers only its own contacts.
    @Override public boolean hurt(DamageSource source,float amount) {
        if (!(level() instanceof ServerLevel level) || isRemoved() || isDeadOrDying()
                || encounter==null || source.getEntity() instanceof AstralDevourer
                || DevourerData.get(level).owner(this)==null || !Float.isFinite(amount) || amount<=0) return false;
        if (hitTick!=level.getGameTime()) {
            hitTick=level.getGameTime();
            strikes.clear();
        }
        Object hit=source.getDirectEntity() instanceof Projectile projectile?projectile:source;
        if (strikes.put(hit,Boolean.TRUE)!=null) return false;
        // Different players and distinct weapon contacts do not share the vanilla hurt cooldown.
        if (source.getEntity() instanceof Player || hit instanceof Projectile) invulnerableTime=0;
        return super.hurt(source,amount);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void hit(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof AstralDevourer mob) || !(mob.level() instanceof ServerLevel level)
                || !mob.isAddedToLevel() || mob.isRemoved()) return;
        float loss=event.getNewDamage();
        if (!(loss>0) || !Float.isFinite(loss) || mob.getHealth()+loss==mob.getHealth()) return;
        var data=DevourerData.get(level);
        var battle=data.owner(mob);
        if (battle==null) return;
        // Post precedes totem/death resolution. Never remove a section just because the hit looked fatal.
        if (mob.getHealth()>0) battle.parts[mob.section].observe(mob);
        if (event.getSource().getEntity() instanceof ServerPlayer p && ThreatLedger.validParticipant(p,level,mob))
            battle.contact(p.getUUID(),AstralBattle.now(level));
        data.setDirty();
    }

    @Override public void die(DamageSource source) {
        if (!(level() instanceof ServerLevel level) || !isDeadOrDying() || isRemoved() || dead) return;
        var data=DevourerData.get(level);
        var battle=data.owner(this);
        if (battle==null) { discard(); return; }
        // Only the final real death goes through vanilla death hooks. Severed armour and lone
        // sections cannot grant XP, kill stats, drops or any per-mob rewards of their own.
        if (battle.lastBlow(section)) {
            super.die(source);
            if (!dead) {
                if (getHealth()<=0) setHealth(1);
                battle.parts[section].observe(this);
                return;
            }
        }
        data.sever(level,battle,this,loot);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public static void loot(LivingDropsEvent event) {
        if (event.getEntity() instanceof AstralDevourer mob) mob.loot=!event.isCanceled();
    }

    @SubscribeEvent
    public static void tickEnd(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.END)
            DevourerData.get(level).tick(level);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void ward(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator() || p.isCreative()
                || event.getNewDamage()<p.getHealth()+p.getAbsorptionAmount()
                || !event.getSource().is(DamageTypeTags.IS_PROJECTILE)
                || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || !(event.getSource().getEntity() instanceof net.minecraft.world.entity.monster.Enemy)
                || event.getSource().getEntity().isAlliedTo(p) || !Accessories.wearsNeck(p,KEEL.getId())) return;
        var state=PlayerState.permanent(p);
        long now=AstralBattle.now(p.serverLevel());
        if (state.getLong("astral_keel_ready")>now) return;
        state.putLong("astral_keel_ready",now+1800);
        event.setNewDamage(0);
        for (var shot:p.serverLevel().getEntitiesOfClass(Projectile.class,p.getBoundingBox().inflate(5))) {
            if (shot==event.getSource().getDirectEntity() || !(shot.getOwner() instanceof net.minecraft.world.entity.monster.Enemy)
                    || shot.getOwner().isAlliedTo(p) || p.getEyePosition().subtract(shot.position()).dot(shot.getDeltaMovement())<=0) continue;
            shot.deflect(ProjectileDeflection.REVERSE,p,p,true);
        }
        p.serverLevel().sendParticles(ParticleTypes.REVERSE_PORTAL,p.getX(),p.getY(.5),p.getZ(),34,1,1,1,.08);
    }

    private static final class Bait extends Item {
        Bait(Properties properties) { super(properties); }

        @Override public InteractionResultHolder<ItemStack> use(Level level,Player player,InteractionHand hand) {
            var stack=player.getItemInHand(hand);
            if (!(player instanceof ServerPlayer p)) return InteractionResultHolder.success(stack);
            String reason=DevourerData.summon(p,stack);
            if (reason==null) return InteractionResultHolder.consume(stack);
            p.displayClientMessage(Component.translatable("message."+MOD_ID+".astral."+reason),true);
            return InteractionResultHolder.fail(stack);
        }
    }
}
