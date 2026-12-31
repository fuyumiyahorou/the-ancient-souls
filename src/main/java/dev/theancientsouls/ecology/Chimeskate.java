package dev.theancientsouls.ecology;

import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.world.AetherCavern;
import java.util.Comparator;
import java.util.function.Supplier;
import javax.annotation.Nullable;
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
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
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
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A small End glider. Only a nearby crystal harvest or a direct hit provokes it. */
public final class Chimeskate extends Monster {
    private static final DeferredRegister<EntityType<?>> TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final Supplier<EntityType<Chimeskate>> TYPE = TYPES.register("chimeskate", id ->
        EntityType.Builder.<Chimeskate>of(Chimeskate::new, MobCategory.MONSTER)
            .sized(1.1F, .42F).eyeHeight(.24F).clientTrackingRange(8).build(id.toString()));
    private static final int SWIPE_TIME = 12;
    private static final int REST = 100;
    private BlockPos roost;
    private int swipeTicks, cooldown, angerTicks, orbitDirection = 1;
    private boolean struck;

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        bus.addListener((EntityAttributeCreationEvent event) -> event.put(TYPE.get(), createMonsterAttributes()
            .add(Attributes.MAX_HEALTH, 16).add(Attributes.MOVEMENT_SPEED, .28)
            .add(Attributes.FOLLOW_RANGE, 12).add(Attributes.ATTACK_DAMAGE, 3).build()));
        bus.addListener((RegisterSpawnPlacementsEvent event) -> event.register(TYPE.get(), SpawnPlacementTypes.NO_RESTRICTIONS,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (type, world, reason, pos, random) ->
                naturalSite(world.getLevel(), pos) && alone(world, pos), RegisterSpawnPlacementsEvent.Operation.REPLACE));
    }

    static boolean naturalSite(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.END || level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getWorldBorder().isWithinBounds(pos)
                || (long) pos.getX() * pos.getX() + (long) pos.getZ() * pos.getZ() < 1024L * 1024L) return false;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getBlockState(pos.below()).is(Blocks.END_STONE)
            && chunk.getBlockState(pos).isAir() && chunk.getBlockState(pos.above()).isAir();
    }

    static boolean alone(ServerLevelAccessor world, BlockPos pos) {
        return world.getEntitiesOfClass(Chimeskate.class, new AABB(pos).inflate(20), Chimeskate::isAlive).isEmpty();
    }

    private Chimeskate(EntityType<? extends Chimeskate> type, Level level) {
        super(type, level);
        xpReward = 5;
        setNoGravity(true);
        getPersistentData().putBoolean(Elites.ELITE, true);
    }

    @Override public int getMaxSpawnClusterSize() { return 1; }
    @Override public boolean canTrample(BlockState state, BlockPos pos, float distance) { return false; }
    @Override public void setTarget(@Nullable LivingEntity target) {
        super.setTarget(target);
        if (target == null) { swipeTicks = 0; struck = false; }
    }

    static void disturbNearby(ServerLevel level, BlockPos at, Player player) {
        for (var skate : level.getEntitiesOfClass(Chimeskate.class, new AABB(at).inflate(10), Chimeskate::isAlive)) {
            if (skate.distanceToSqr(player) <= 100 && skate.hasLineOfSight(player)) skate.disturb(player, at);
        }
    }

    static boolean crystal(BlockState state) {
        return state.is(Materials.AETHER_ORE.get()) || state.is(Blocks.AMETHYST_CLUSTER)
            || state.is(Blocks.LARGE_AMETHYST_BUD)
            || state.is(Blocks.MEDIUM_AMETHYST_BUD) || state.is(Blocks.SMALL_AMETHYST_BUD)
            || state.is(Blocks.BUDDING_AMETHYST) || state.is(Blocks.AMETHYST_BLOCK);
    }

    private void disturb(Player player, BlockPos crystal) {
        roost = crystal.immutable();
        setTarget(player);
        angerTicks = 100;
    }

    @Override public boolean hurt(DamageSource source, float damage) {
        boolean hit = super.hurt(source, damage);
        if (hit && isAlive() && !level().isClientSide() && source.getEntity() instanceof Player player
                && !(player instanceof FakePlayer)) {
            setTarget(player);
            angerTicks = 100;
        }
        return hit;
    }

    private void findRoost(ServerLevel level) {
        if (roost == null) roost = blockPosition();
        var crystals = level.getEntitiesOfClass(EndCrystal.class, getBoundingBox().inflate(10));
        if (!crystals.isEmpty()) {
            roost = crystals.stream().min(Comparator.comparingDouble(this::distanceToSqr)).orElseThrow().blockPosition();
            return;
        }
        // A bounded, loaded-only local probe. No chunk traversal or forced loads.
        BlockPos origin = blockPosition();
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++)
            for (int dy = -2; dy <= 3; dy++) {
                var at = origin.offset(dx, dy, dz);
                var chunk = level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
                if (chunk != null && crystal(chunk.getBlockState(at)) && !Ecology.isPlaced(chunk, at)
                        && (!chunk.getBlockState(at).is(Materials.AETHER_ORE.get())
                            || level.dimension() == Level.END && AetherCavern.oreSite(chunk, at))) {
                    roost = at;
                    return;
                }
            }
    }

    @Override protected void customServerAiStep() {
        super.customServerAiStep();
        var level = (ServerLevel) level();
        if (roost == null || tickCount % 200 == 1) findRoost(level);
        if (cooldown > 0) cooldown--;
        LivingEntity target = getTarget();
        if (target != null && (--angerTicks <= 0 || !target.isAlive() || distanceToSqr(target) > 18 * 18
                || !hasLineOfSight(target))) { setTarget(null); target = null; }
        if (target != null && swipeTicks == 0 && cooldown == 0) beginSwipe(target);
        if (swipeTicks > 0 && target != null) {
            swipeTicks--;
            if (!struck && getBoundingBox().inflate(.20).intersects(target.getBoundingBox())) {
                struck = doHurtTarget(target);
            }
        }
        Vec3 aim;
        if (target != null && swipeTicks > 0) {
            Vec3 gap = target.position().subtract(position());
            Vec3 across = new Vec3(-gap.z, 0, gap.x).normalize().scale(orbitDirection * 2.8);
            aim = target.position().add(across).add(0, .7, 0);
        } else {
            BlockPos home = roost == null ? blockPosition() : roost;
            float phase = (tickCount + getId() * 19) * .055F * orbitDirection;
            aim = Vec3.atCenterOf(home).add(Mth.cos(phase) * 3.5, 2.0 + Mth.sin(phase * .55F) * .45,
                Mth.sin(phase) * 3.5);
        }
        Vec3 direction = aim.subtract(position());
        if (direction.lengthSqr() > .04) {
            Vec3 desired = direction.normalize().scale(swipeTicks > 0 ? .44 : .16);
            setDeltaMovement(getDeltaMovement().scale(.72).add(desired.scale(.28)));
            setYRot((float) (Mth.atan2(-getDeltaMovement().x, getDeltaMovement().z) * Mth.RAD_TO_DEG));
            yBodyRot = getYRot();
        } else setDeltaMovement(getDeltaMovement().scale(.6));
    }

    boolean beginSwipe(LivingEntity target) {
        if (cooldown > 0 || swipeTicks > 0 || distanceToSqr(target) > 10 * 10 || !hasLineOfSight(target)) return false;
        orbitDirection = random.nextBoolean() ? 1 : -1;
        swipeTicks = SWIPE_TIME;
        cooldown = REST;
        playSound(SoundEvents.AMETHYST_CLUSTER_HIT, .36F, 1.4F);
        struck = false;
        return true;
    }

    int swipeCooldown() { return cooldown; }
    @Override public int getAmbientSoundInterval() { return 300; }
    @Override public void playAmbientSound() {
        if (!level().isClientSide() && getTarget() == null && swipeTicks == 0 && angerTicks == 0)
            playSound(SoundEvents.AMETHYST_BLOCK_STEP, .21F, 1.3F);
    }

    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.AMETHYST_BLOCK_CHIME; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.AMETHYST_BLOCK_BREAK; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (roost != null) tag.putLong("CrystalRoost", roost.asLong());
        tag.putInt("SwipeCooldown", cooldown);
        tag.putInt("SwipeTicks", swipeTicks);
        tag.putInt("AngerTicks", angerTicks);
        tag.putInt("OrbitDirection", orbitDirection);
        tag.putBoolean("SwipeHit", struck);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        roost = tag.contains("CrystalRoost") ? BlockPos.of(tag.getLong("CrystalRoost")) : null;
        cooldown = Math.clamp(tag.getInt("SwipeCooldown"), 0, REST);
        swipeTicks = Math.clamp(tag.getInt("SwipeTicks"), 0, SWIPE_TIME);
        angerTicks = Math.clamp(tag.getInt("AngerTicks"), 0, 100);
        orbitDirection = tag.getInt("OrbitDirection") < 0 ? -1 : 1;
        struck = tag.getBoolean("SwipeHit");
        setNoGravity(true);
        getPersistentData().putBoolean(Elites.ELITE, true);
    }
}
