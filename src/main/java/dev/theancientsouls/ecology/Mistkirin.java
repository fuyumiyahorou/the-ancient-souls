package dev.theancientsouls.ecology;

import dev.theancientsouls.core.PlayerState;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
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
import net.minecraft.tags.ItemTags;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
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

/** Solitary highland spirit. Flowers invite a brief tailwind for nearby travellers. */
public final class Mistkirin extends PathfinderMob {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Mistkirin>> TYPE = TYPES.register("mistkirin", id ->
        EntityType.Builder.<Mistkirin>of(Mistkirin::new, MobCategory.CREATURE)
            .sized(1.75F, 2.8F).eyeHeight(2.4F).clientTrackingRange(9).build(id.toString()));
    private static final EntityDimensions FOAL = EntityDimensions.scalable(1.1F, 1.65F).withEyeHeight(1.42F);
    private static final EntityDataAccessor<Boolean> BABY = SynchedEntityData.defineId(Mistkirin.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Byte> POSE = SynchedEntityData.defineId(Mistkirin.class, EntityDataSerializers.BYTE);
    private static final byte READY = 0, BLESSING = 1, RESTING = 2;
    private static final int COOLDOWN = 20 * 180, PANIC = 20 * 10;
    private static final String PLAYER_READY = "mistkirinReady";
    private static final int ADULT_HEALTH = 30, FOAL_HEALTH = 20;
    private final MythAge age = new MythAge();
    private long readyAt;
    private int gestureTicks, panicTicks;
    private Vec3 danger;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMobAttributes()
            .add(Attributes.MAX_HEALTH, ADULT_HEALTH).add(Attributes.MOVEMENT_SPEED, .29)
            .add(Attributes.STEP_HEIGHT, 1).add(Attributes.FOLLOW_RANGE, 12).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.ON_GROUND,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, world, reason, pos, random) -> naturalSite(world, pos),
            RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    private Mistkirin(EntityType<? extends Mistkirin> type, Level level) {
        super(type, level);
    }

    @Override @Nullable public SpawnGroupData finalizeSpawn(ServerLevelAccessor world, DifficultyInstance difficulty,
            MobSpawnType reason, @Nullable SpawnGroupData group) {
        var data = super.finalizeSpawn(world, difficulty, reason, group);
        if ((reason == MobSpawnType.NATURAL || reason == MobSpawnType.CHUNK_GENERATION) && random.nextInt(4) == 0)
            setBaby(true);
        return data;
    }

    @Override public boolean isBaby() { return entityData.get(BABY); }

    @Override public void setBaby(boolean baby) {
        if (!age.change(this, BABY, baby)) return;
        float fraction = getHealth() / getMaxHealth();
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(baby ? FOAL_HEALTH : ADULT_HEALTH);
        setHealth(fraction * getMaxHealth());
        getNavigation().stop();
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (BABY.equals(key)) refreshDimensions();
    }

    @Override protected EntityDimensions getDefaultDimensions(Pose pose) {
        return isBaby() ? FOAL : super.getDefaultDimensions(pose);
    }

    // Keep the antlers and curved tail visible through a turn, even when the body has left the view.
    @Override public AABB getBoundingBoxForCulling() {
        double reach = (isBaby() ? 1.3 : 2.8) * getScale();
        return getBoundingBox().inflate(reach, 0, reach).expandTowards(0, (isBaby() ? .9 : 1.55) * getScale(), 0);
    }

    // Biome selection belongs to the spawn modifier. During worldgen inspect only the central protochunk.
    static boolean naturalSite(ServerLevelAccessor world, BlockPos pos) {
        if (world.getLevel().dimension() != Level.OVERWORLD || pos.getY() < 80 || pos.getY() + 4 > world.getMaxBuildHeight()
                || !world.getWorldBorder().isWithinBounds(pos.offset(-2, 0, -2))
                || !world.getWorldBorder().isWithinBounds(pos.offset(2, 0, 2))) return false;
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        ChunkAccess chunk;
        if (world instanceof WorldGenRegion region) {
            if (x != region.getCenter().x || z != region.getCenter().z || !region.hasChunk(x, z)) return false;
            chunk = region.getChunk(x, z);
        } else if (world instanceof ServerLevel live) {
            chunk = live.getChunkSource().getChunkNow(x, z);
        } else return false;
        if (chunk == null || chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                pos.getX() & 15, pos.getZ() & 15) + 1 != pos.getY()
                || !chunk.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK) || !clearGrove(world, chunk, pos)) return false;
        if (world instanceof WorldGenRegion) {
            String id = EntityType.getKey(TYPE.get()).toString();
            return chunk instanceof ProtoChunk proto && proto.getEntities().stream().noneMatch(nbt -> id.equals(nbt.getString("id")));
        }
        return world.getEntitiesOfClass(Mistkirin.class, new AABB(pos).inflate(32), Mistkirin::isAlive).isEmpty();
    }

    // Age and facing are chosen after placement. Reserve room for an adult turning in either direction.
    private static boolean clearGrove(ServerLevelAccessor world, ChunkAccess center, BlockPos pos) {
        var at = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            int x = pos.getX() + dx, z = pos.getZ() + dz;
            ChunkAccess local = center;
            if ((x >> 4) != center.getPos().x || (z >> 4) != center.getPos().z) {
                if (!(world instanceof ServerLevel live)) return false;
                local = live.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (local == null) return false;
            }
            // The head and tail can overhang a low bank beyond the footprint.
            int base = Math.abs(dx) == 2 || Math.abs(dz) == 2 ? 1 : 0;
            for (int dy = base; dy < 4; dy++) {
                at.set(x, pos.getY() + dy, z);
                var state = local.getBlockState(at);
                if (state.isAir()) continue;
                if (!state.getFluidState().isEmpty() || !(state.canBeReplaced() || state.is(BlockTags.FLOWERS))
                        || !state.getCollisionShape(world, at).isEmpty()) return false;
            }
        }
        return true;
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public boolean canPickUpLoot() { return false; }
    @Override public boolean canBeLeashed() { return false; }
    @Override protected boolean shouldDropLoot() { return false; }
    @Override public boolean shouldDropExperience() { return false; }
    @Override public boolean canAttack(LivingEntity target) { return false; }
    @Override public boolean canTrample(BlockState state, BlockPos pos, float distance) { return false; }
    @Override public int getAmbientSoundInterval() { return 280; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && entityData.get(POSE) == READY)
            playSound(SoundEvents.HORSE_BREATHE, .3F, isBaby() ? 1.25F : .9F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.HORSE_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.HORSE_DEATH; }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new RandomLookAroundGoal(this));
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(BABY, false);
        builder.define(POSE, READY);
    }

    public boolean blessing() { return entityData.get(POSE) == BLESSING; }

    private void updatePose() {
        entityData.set(POSE, gestureTicks > 0 ? BLESSING :
                panicTicks > 0 || level().getGameTime() < readyAt ? RESTING : READY);
    }

    @Override public void tick() {
        super.tick();
        if (!isAlive()) return;
        if (!level().isClientSide) {
            age.tick(this, () -> onGround() && !blessing());
            if (gestureTicks > 0) gestureTicks--;
            if (panicTicks > 0 && --panicTicks == 0) danger = null;
            updatePose();
        } else if (entityData.get(POSE) != RESTING && (blessing() || tickCount % 6 == 0)) {
            // A drifting pair of lights above the horns signals readiness without a particle broadcast.
            double a = tickCount * .12;
            boolean foal = isBaby();
            double scale = getScale();
            double radius = (blessing() ? 1.1 : .38) * (foal ? 1 : 1.65);
            double height = foal ? 1.88 : 3.94;
            double front = foal ? .45 : 1.1;
            double yaw = Math.toRadians(yBodyRot);
            for (int side = -1; side <= 1; side += 2) {
                level().addParticle(ParticleTypes.END_ROD,
                        getX() + (side * radius * Math.cos(a) - front * Math.sin(yaw)) * scale,
                        getY() + (height + .16 * Math.sin(a * 2)) * scale,
                        getZ() + (side * radius * Math.sin(a) + front * Math.cos(yaw)) * scale, 0, .025, 0);
            }
        }
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        if (blessing() || !getNavigation().isDone()) return;
        boolean fleeing = panicTicks > 0;
        if (fleeing ? panicTicks % 10 != 0 : random.nextInt(100) != 0) return;
        if (fleeing && danger != null) {
            // On open ground run straight away. At a cliff or obstruction look for a usable flank.
            var away = position().subtract(danger).multiply(1, 0, 1).normalize();
            var end = BlockPos.containing(position().add(away.scale(6)));
            if (!end.equals(blockPosition()) && level().getWorldBorder().isWithinBounds(end) && loadedTo(end)
                    && level().getBlockState(end.below()).isFaceSturdy(level(), end.below(), Direction.UP)
                    && level().isEmptyBlock(end) && level().isEmptyBlock(end.above())
                    && (isBaby() || level().isEmptyBlock(end.above(2)))
                    && getNavigation().moveTo(end.getX() + .5, end.getY(), end.getZ() + .5, 1.45)) return;
        }
        int x = getBlockX(), z = getBlockZ();
        // LandRandomPos probes the terrain directly before pathfinding.
        if (!level().hasChunksAt(x - 12, z - 12, x + 12, z + 12)) return;
        var next = fleeing && danger != null ? LandRandomPos.getPosAway(this, 9, 4, danger)
                : LandRandomPos.getPos(this, 6, 3);
        if (next != null) getNavigation().moveTo(next.x, next.y, next.z, fleeing ? 1.45 : .75);
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        boolean hit = super.hurt(source, amount);
        if (hit && !level().isClientSide && isAlive()) {
            danger = source.getEntity() == null ? source.getSourcePosition() : source.getEntity().position();
            getNavigation().stop();
            gestureTicks = 0;
            panicTicks = PANIC;
            updatePose();
        }
        return hit;
    }

    private boolean loadedTo(BlockPos end) {
        return level().hasChunksAt(Math.min(getBlockX(), end.getX()), Math.min(getBlockZ(), end.getZ()),
                Math.max(getBlockX(), end.getX()), Math.max(getBlockZ(), end.getZ()));
    }

    private boolean visible(Player player, double range) {
        return player.isAlive() && !player.isSpectator() && level() == player.level() && distanceToSqr(player) <= range * range
                && loadedTo(player.blockPosition()) && hasLineOfSight(player);
    }

    private boolean bless(Player player) {
        var data = PlayerState.permanent(player);
        long now = level().getGameTime();
        if (data.getLong(PLAYER_READY) > now || player.hasEffect(MobEffects.MOVEMENT_SPEED)) return false;
        if (!player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 40 * 20, 0), this)) return false;
        data.putLong(PLAYER_READY, now + COOLDOWN);
        return true;
    }

    @Override public InteractionResult mobInteract(Player player, InteractionHand hand) {
        var flower = player.getItemInHand(hand);
        if (!player.isShiftKeyDown() || !flower.is(ItemTags.SMALL_FLOWERS) || flower.is(Items.WITHER_ROSE))
            return super.mobInteract(player, hand);
        if (!isAlive() || entityData.get(POSE) != READY || !visible(player, 4)) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!bless(player)) return InteractionResult.PASS;
        readyAt = level().getGameTime() + COOLDOWN;
        gestureTicks = 60;
        updatePose();
        flower.consume(1, player);
        getNavigation().stop();
        getLookControl().setLookAt(player, 35, 30);
        for (var other : level().getEntitiesOfClass(Player.class, getBoundingBox().inflate(8),
                p -> p != player && visible(p, 8))) bless(other);
        playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.25F, 1.35F);
        return InteractionResult.CONSUME;
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        age.save(tag);
        tag.putLong("MistkirinReady", readyAt);
        tag.putInt("MistkirinPanic", panicTicks);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        float health = getHealth();
        age.load(this, tag);
        // Older saves stored the original animal's points against the adult cap.
        setHealth(Math.min(health, getMaxHealth()));
        readyAt = Math.clamp(tag.getLong("MistkirinReady"), 0L, level().getGameTime() + COOLDOWN);
        panicTicks = Math.clamp(tag.getInt("MistkirinPanic"), 0, PANIC);
        gestureTicks = 0;
        danger = null;
        updatePose();
    }
}
