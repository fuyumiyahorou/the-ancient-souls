package dev.theancientsouls.end.islands;

import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A surface glider with no targeting goals. Only a damaging hit can start one short counter-pass. */
public final class StarSkate extends PathfinderMob {
    private static final DeferredRegister<EntityType<?>> TYPES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    public static final Supplier<EntityType<StarSkate>> TYPE=TYPES.register("star_skate",id->
            EntityType.Builder.<StarSkate>of(StarSkate::new,MobCategory.AMBIENT)
                    .sized(1.2F,.55F).eyeHeight(.33F).clientTrackingRange(8).build(id.toString()));
    private BlockPos home;
    private int angry,rest;

    private StarSkate(EntityType<? extends StarSkate> type,Level level) {
        super(type,level);
        xpReward=3;
        setNoGravity(true);
    }

    static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent e)->e.put(TYPE.get(),createMobAttributes()
                .add(Attributes.MAX_HEALTH,14).add(Attributes.ATTACK_DAMAGE,3)
                .add(Attributes.MOVEMENT_SPEED,.24).add(Attributes.FOLLOW_RANGE,12).build()));
        bus.addListener((RegisterSpawnPlacementsEvent e)->e.register(TYPE.get(),SpawnPlacementTypes.NO_RESTRICTIONS,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,(type,world,reason,pos,rng)->natural(world,pos),
                RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    public static boolean natural(ServerLevelAccessor world,BlockPos pos) {
        var level=world.getLevel();
        if (level.dimension()!=Level.END || pos.getY()<24 || pos.getY()>92
                || (long)pos.getX()*pos.getX()+(long)pos.getZ()*pos.getZ()<1040L*1040L) return false;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk==null || !chunk.getBlockState(pos).isAir() || !chunk.getBlockState(pos.above()).isAir()) return false;
        int floor=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX(),pos.getZ());
        if (pos.getY()<=floor || pos.getY()>floor+4 || !chunk.getBlockState(pos.atY(floor)).is(Blocks.END_STONE))
            return false;
        var biome=chunk.getNoiseBiome(pos.getX()>>2,pos.getY()>>2,pos.getZ()>>2);
        if (!biome.is(IslandBands.STEPPE) && !biome.is(IslandBands.FOREST)) return false;
        return world.getEntitiesOfClass(StarSkate.class,new AABB(pos).inflate(18),StarSkate::isAlive).isEmpty();
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }
    @Override public boolean canTrample(BlockState state,BlockPos pos,float distance) { return false; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.AMETHYST_CLUSTER_HIT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.AMETHYST_CLUSTER_BREAK; }

    private boolean canRetaliate(LivingEntity foe) {
        return foe!=null && foe.isAlive() && foe.level()==level() && foe!=this && !foe.isSpectator()
                && !(foe instanceof Player p && p.isCreative()) && !isAlliedTo(foe)
                && level().getDifficulty()!=Difficulty.PEACEFUL && distanceToSqr(foe)<=144
                && (home==null || home.closerToCenterThan(foe.position(),14)) && hasLineOfSight(foe);
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        boolean hit=super.hurt(source,amount);
        if (hit && isAlive() && level() instanceof ServerLevel && rest==0
                && source.getEntity() instanceof LivingEntity foe && canRetaliate(foe)) {
            setTarget(foe);
            angry=60;
            rest=120;
            playSound(SoundEvents.AMETHYST_BLOCK_CHIME,.5f,1.5f);
        }
        return hit;
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (home==null || !home.closerToCenterThan(position(),24)) home=blockPosition();
        if (rest>0) rest--;
        var foe=getTarget();
        if (foe!=null && (angry<=0 || !canRetaliate(foe))) {
            setTarget(null);
            foe=null;
        }
        if (angry>0) angry--;
        double phase=(tickCount+getId()*13)*.036;
        Vec3 aim=Vec3.atCenterOf(home).add(Math.cos(phase)*3,1.4+Math.sin(phase*.67)*.52,Math.sin(phase)*3);
        if (foe!=null && angry<52) {
            aim=foe.position().add(0,foe.getBbHeight()*.45,0);
            if (getBoundingBox().inflate(.24).intersects(foe.getBoundingBox())) {
                doHurtTarget(foe);
                angry=0;
                setTarget(null);
            }
        }
        var target=BlockPos.containing(aim);
        if (level() instanceof ServerLevel level && level.getChunkSource()
                .getChunkNow(target.getX()>>4,target.getZ()>>4)==null) aim=Vec3.atCenterOf(home);
        var motion=aim.subtract(position()).normalize().scale(foe!=null?.44:.17);
        if (horizontalCollision) motion=motion.add(0,.18,0);
        setDeltaMovement(getDeltaMovement().scale(.6).add(motion.scale(.4)));
        double dx=getDeltaMovement().x,dz=getDeltaMovement().z;
        setYRot((float)(Mth.atan2(-dx,dz)*Mth.RAD_TO_DEG));
        yBodyRot=getYRot();
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (home!=null) tag.putLong("Roost",home.asLong());
        tag.putInt("Rest",rest);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        home=tag.contains("Roost") ? BlockPos.of(tag.getLong("Roost")) : null;
        rest=Mth.clamp(tag.getInt("Rest"),0,120);
        angry=0;
        setTarget(null);
    }
}
