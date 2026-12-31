package dev.theancientsouls.abyss.fragment;

import dev.theancientsouls.abyss.gate.AbyssGates;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** One stationary relic per live attempt. No overworld hunt, seal or settlement hooks. */
public final class SoulFragment extends Monster {
    private static final DeferredRegister<EntityType<?>> MOBS=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<EntityType<SoulFragment>> TYPE=MOBS.register("soul_fragment",key->
            EntityType.Builder.<SoulFragment>of(SoulFragment::new,MobCategory.MONSTER).sized(5.5f,8).eyeHeight(5.25f)
                    .noSave().noSummon().fireImmune().clientTrackingRange(9).updateInterval(2).build(key.toString()));
    private static final EntityDataAccessor<Integer> STATE=SynchedEntityData.defineId(
            SoulFragment.class,EntityDataSerializers.INT);
    public static final int SWEEP=1, PULSE=2, VOLLEY=3;
    private final ServerBossEvent bar;
    private final Set<ServerPlayer> tracking=new HashSet<>();
    final Resonance fight=new Resonance();
    boolean paid;

    public static void register(IEventBus bus) {
        MOBS.register(bus);
        bus.addListener((EntityAttributeCreationEvent event)->event.put(TYPE.get(),Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH,540).add(Attributes.ATTACK_DAMAGE,12).add(Attributes.ARMOR,12)
                .add(Attributes.KNOCKBACK_RESISTANCE,1).add(Attributes.MOVEMENT_SPEED,0)
                .add(Attributes.FOLLOW_RANGE,40).build()));
        FragmentPrizes.register(bus);
        AbyssGates.bindFragment(SoulFragment::create);
        AbyssGates.bindFragmentRewards(FragmentPrizes::award);
    }

    private SoulFragment(EntityType<? extends SoulFragment> type,Level level) {
        super(type,level);
        setNoGravity(true);
        setPersistenceRequired();
        xpReward=0;
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        bar=level.isClientSide?null:new ServerBossEvent(getDisplayName(),BossEvent.BossBarColor.BLUE,
                BossEvent.BossBarOverlay.PROGRESS);
    }

    public static SoulFragment create(ServerLevel level,BlockPos feet) {
        var boss=new SoulFragment(TYPE.get(),level);
        boss.setPos(feet.getBottomCenter());
        return boss;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(STATE,0);
    }
    public int age() { return entityData.get(STATE)&255; }
    public int action() { return entityData.get(STATE)>>8&3; }
    public int phase() { return 1+(entityData.get(STATE)>>10&3); }
    void pose(int phase,int action,int age) {
        entityData.set(STATE,((phase-1)<<10)|(action<<8)|age);
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        return isAlive() && source.getEntity() instanceof ServerPlayer player && AbyssGates.engaged(this,player)
                && super.hurt(source,amount);
    }
    @Override public boolean isPushable() { return false; }
    @Override public boolean isPushedByFluid(FluidType type) { return false; }
    @Override public void travel(Vec3 input) { setDeltaMovement(Vec3.ZERO); }
    @Override protected boolean canAddPassenger(Entity passenger) { return false; }
    @Override public boolean canRide(Entity vehicle) { return false; }
    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override public boolean canChangeDimensions(Level from,Level to) { return false; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.WARDEN_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.WARDEN_DEATH; }

    @Override public void tick() {
        super.tick();
        if (!isAlive()) {
            fight.clear();
            if (bar!=null) bar.removeAllPlayers();
            return;
        }
        if (!(level() instanceof ServerLevel level)) {
            if (action()==PULSE) Resonance.visibleWave(this);
            return;
        }
        if (isNoAi()) return;
        if (level.dimension()!=AbyssGates.ABYSS) {
            discard();
            return;
        }

        var party=level.players().stream().filter(p->AbyssGates.engaged(this,p)).toList();
        fight.step(this,level,party);
        bar.setProgress(Math.clamp(getHealth()/getMaxHealth(),0f,1f));
        if (tickCount%5==0) {
            bar.setName(getDisplayName());
            bar.setColor(switch(phase()) {
                case 1 -> BossEvent.BossBarColor.BLUE;
                case 2 -> BossEvent.BossBarColor.PURPLE;
                default -> BossEvent.BossBarColor.RED;
            });
            for (var p:tracking) {
                if (party.contains(p)) bar.addPlayer(p);
                else bar.removePlayer(p);
            }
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
        fight.clear();
        if (bar!=null) bar.removeAllPlayers();
        tracking.clear();
        super.onRemovedFromLevel();
    }
}
