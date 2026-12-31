package dev.theancientsouls.ecology;

import dev.theancientsouls.materials.Materials;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A small, peaceful wetland moth. Its defensive dust only affects a nearby disturber. */
public final class Mosslight extends Animal {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Mosslight>> TYPE = TYPES.register("mosslight", id ->
        EntityType.Builder.<Mosslight>of(Mosslight::new, MobCategory.CREATURE)
            .sized(.65F, .65F).eyeHeight(.36F).clientTrackingRange(6).build(id.toString()));
    private static final EntityDataAccessor<Integer> DUST = SynchedEntityData.defineId(Mosslight.class, EntityDataSerializers.INT);
    private static final int DUST_COOLDOWN = 160;
    private int dustCooldown;
    private long harvestedDay = -1;
    private BlockPos home;
    private Vec3 destination;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMobAttributes()
            .add(Attributes.MAX_HEALTH, 8).add(Attributes.MOVEMENT_SPEED, .18)
            .add(Attributes.FLYING_SPEED, .22).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.NO_RESTRICTIONS,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, world, reason, pos, random) ->
                naturalSite(world, pos) && roomForAnother(world, pos), RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    private Mosslight(EntityType<? extends Mosslight> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DUST, 0);
    }

    public int dustTicks() { return entityData.get(DUST); }
    @Override public int getMaxSpawnClusterSize() { return 2; }

    private static ChunkAccess availableChunk(ServerLevelAccessor level, BlockPos pos) {
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        if (level instanceof WorldGenRegion region) {
            // During SPAWN only the center's terrain and pending entities belong
            // to this task. Never reach through to the live server chunk cache.
            var center = region.getCenter();
            if (x != center.x || z != center.z || !region.hasChunk(x, z)) return null;
            return region.getChunk(x, z);
        }
        return level instanceof ServerLevel live ? live.getChunkSource().getChunkNow(x, z) : null;
    }

    static boolean naturalSite(ServerLevelAccessor level, BlockPos pos) {
        if (level.getLevel().dimension() != Level.OVERWORLD || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var chunk = availableChunk(level, pos);
        if (chunk == null || !chunk.getBlockState(pos).isAir() || !chunk.getFluidState(pos).isEmpty()
                || !chunk.getBlockState(pos.above()).isAir()) return false;
        var floor = chunk.getBlockState(pos.below());
        if (!(floor.is(BlockTags.DIRT) || floor.is(Blocks.MUD) || floor.is(Blocks.MOSS_BLOCK))) return false;
        // A wet patch or vegetation edge suffices; all probes stay in already loaded chunks.
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int step = 1; step <= 3; step++) {
                var near = pos.relative(side, step);
                var neighbor = availableChunk(level, near);
                if (neighbor == null) break;
                var state = neighbor.getBlockState(near);
                var below = neighbor.getBlockState(near.below());
                if (state.is(Blocks.WATER) || state.is(Blocks.VINE) || state.is(BlockTags.FLOWERS)
                        || state.is(BlockTags.LEAVES) || below.is(Blocks.WATER) || below.is(Blocks.MUD)
                        || below.is(Blocks.MOSS_BLOCK)) return true;
            }
        }
        return false;
    }

    static boolean roomForAnother(ServerLevelAccessor level, BlockPos pos) {
        if (level instanceof WorldGenRegion) {
            // WorldGenRegion entity queries return an empty list. Spawned animals
            // are still serialized in the generating ProtoChunk at this point.
            if (!(availableChunk(level, pos) instanceof ProtoChunk proto)) return false;
            String id = EntityType.getKey(TYPE.get()).toString();
            return proto.getEntities().stream().filter(tag -> id.equals(tag.getString("id"))).limit(3).count() < 3;
        }
        return level.getEntitiesOfClass(Mosslight.class, new AABB(pos).inflate(16), Mosslight::isAlive).size() < 3;
    }

    @Override protected void registerGoals() { }
    @Override public boolean isFood(net.minecraft.world.item.ItemStack stack) { return false; }
    @Override public boolean canBeLeashed() { return false; }
    @Override public Mosslight getBreedOffspring(ServerLevel level, net.minecraft.world.entity.AgeableMob mate) { return null; }
    @Override public int getAmbientSoundInterval() { return 240; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && dustTicks() == 0)
            playSound(SoundEvents.AZALEA_LEAVES_STEP, .17F, 1.5F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.BEE_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.BEE_DEATH; }

    private static boolean daylight(Level level) {
        long time = Math.floorMod(level.getDayTime(), 24000L);
        return time < 12000L;
    }

    boolean harvest(Player player) {
        if (level().isClientSide() || !daylight(level())) return false;
        long day = Math.floorDiv(level().getDayTime(), 24000L);
        if (harvestedDay == day) return false;
        harvestedDay = day;
        spawnAtLocation(Materials.PLANT_FIBER.toStack());
        return true;
    }

    @Override public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!player.getItemInHand(hand).isEmpty()) return super.mobInteract(player, hand);
        if (level().isClientSide()) return daylight(level()) ? InteractionResult.SUCCESS : InteractionResult.PASS;
        return harvest(player) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    boolean disturb(Player player) {
        if (level().isClientSide() || dustCooldown > 0 || !player.isAlive() || player.isSpectator()
                || distanceToSqr(player) > 16) return false;
        dustCooldown = DUST_COOLDOWN;
        entityData.set(DUST, 28);
        playSound(SoundEvents.AZALEA_LEAVES_BREAK, .25F, 1.45F);
        player.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 28, 0), this);
        destination = position().add(position().subtract(player.position()).normalize().scale(3));
        return true;
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean hit = super.hurt(source, amount);
        if (hit && source.getEntity() instanceof Player player) disturb(player);
        return hit;
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (home == null) home = blockPosition();
        if (dustCooldown > 0) dustCooldown--;
        if (dustTicks() > 0) entityData.set(DUST, dustTicks() - 1);
        if (tickCount % 10 == 0 && dustCooldown == 0) {
            for (var player : level().getEntitiesOfClass(Player.class, getBoundingBox().inflate(2.2),
                    p -> p.isSprinting() && !p.isSpectator())) {
                if (disturb(player)) break;
            }
        }
        if (destination == null || position().distanceToSqr(destination) < .25 || tickCount % 70 == 0) {
            for (int attempt = 0; attempt < 6; attempt++) {
                var next = Vec3.atBottomCenterOf(home).add(random.nextInt(9) - 4, .8 + random.nextFloat() * 1.4,
                    random.nextInt(9) - 4);
                if (level().hasChunkAt(BlockPos.containing(next)) && level().noCollision(getBoundingBox().move(next.subtract(position())))) {
                    destination = next;
                    break;
                }
            }
        }
        if (destination != null) {
            Vec3 desired = destination.subtract(position());
            Vec3 motion = desired.scale(.055).add(getDeltaMovement().scale(.68));
            double length = motion.length();
            if (length > .17) motion = motion.scale(.17 / length);
            if (level().hasChunkAt(BlockPos.containing(position().add(motion)))
                    && level().noCollision(getBoundingBox().move(motion))) {
                setDeltaMovement(motion);
                if (motion.horizontalDistanceSqr() > .0001) setYRot((float)(Mth.atan2(motion.z, motion.x) * Mth.RAD_TO_DEG) - 90);
            } else {
                destination = null;
                setDeltaMovement(Vec3.ZERO);
            }
        }
    }

    @Override public void travel(Vec3 input) {
        if (isControlledByLocalInstance()) {
            move(MoverType.SELF, getDeltaMovement());
            setDeltaMovement(getDeltaMovement().scale(.82));
        }
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("DustCooldown", dustCooldown);
        tag.putLong("HarvestedDay", harvestedDay);
        if (home != null) tag.putLong("MossHome", home.asLong());
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        dustCooldown = Math.clamp(tag.getInt("DustCooldown"), 0, DUST_COOLDOWN);
        harvestedDay = tag.contains("HarvestedDay") ? tag.getLong("HarvestedDay") : -1;
        home = tag.contains("MossHome") ? BlockPos.of(tag.getLong("MossHome")) : null;
        setNoGravity(true);
    }
}
