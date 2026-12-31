package dev.theancientsouls.bosses;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Optional encounters in vanilla structures. No loot is required to reach the next dimension. */
@EventBusSubscriber(modid = MOD_ID)
public final class Bosses {
    private static final String BOSS = GuardianIdentity.MARK;
    private static final String CLAIMED = MOD_ID + ":guardian_reward";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> FROST = ITEMS.registerSimpleItem("frost_plate");
    public static final DeferredItem<Item> EMBER = ITEMS.registerSimpleItem("ember_scale", new Item.Properties().fireResistant());
    public static final DeferredItem<Item> WIND = ITEMS.registerSimpleItem("wind_membrane");
    private static final Map<UUID, ServerBossEvent> BARS = new HashMap<>();

    private Bosses() {}
    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener(GuardianIdentity::register);
    }

    public static boolean isLining(ItemStack stack) {
        return stack.is(FROST.get()) || stack.is(EMBER.get()) || stack.is(WIND.get());
    }

    private enum Encounter {
        SNOW(BuiltinStructures.IGLOO, EntityType.STRAY, "boss.the_ancient_souls.snow", 60, BossEvent.BossBarColor.BLUE, FROST),
        FIRE(BuiltinStructures.FORTRESS, EntityType.BLAZE, "boss.the_ancient_souls.fire", 80, BossEvent.BossBarColor.RED, EMBER),
        SKY(BuiltinStructures.END_CITY, EntityType.PHANTOM, "boss.the_ancient_souls.sky", 72, BossEvent.BossBarColor.PURPLE, WIND);

        final ResourceKey<Structure> site;
        final EntityType<? extends Mob> type;
        final String name;
        final int health;
        final BossEvent.BossBarColor color;
        final DeferredItem<Item> drop;

        Encounter(ResourceKey<Structure> site, EntityType<? extends Mob> type, String name,
                  int health, BossEvent.BossBarColor color, DeferredItem<Item> drop) {
            this.site = site;
            this.type = type;
            this.name = name;
            this.health = health;
            this.color = color;
            this.drop = drop;
        }
    }

    private static Encounter kind(Mob mob) {
        if (!mob.getTags().contains(BOSS)) return null;
        if (mob.getType() == EntityType.STRAY) return Encounter.SNOW;
        if (mob.getType() == EntityType.BLAZE) return Encounter.FIRE;
        if (mob.getType() == EntityType.PHANTOM) return Encounter.SKY;
        return null;
    }

    @SubscribeEvent
    public static void summon(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || event.getFace() != Direction.UP
                || !event.getEntity().isShiftKeyDown() || event.getEntity().isSpectator()
                || !event.getItemStack().is(Items.AMETHYST_SHARD)) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var world = player.serverLevel();
        Encounter encounter = local(world);
        if (encounter == null || world.getDifficulty() == Difficulty.PEACEFUL) return;
        var site = world.registryAccess().registryOrThrow(Registries.STRUCTURE).get(encounter.site.location());
        BlockPos pos = event.getPos();
        if (!player.canInteractWithBlock(pos, 0) || !world.hasChunkAt(pos)) return;
        var shrine = dev.theancientsouls.landmarks.Landmarks.challengeOrigin(world, pos);
        if (shrine == null && (site == null || !world.structureManager().getStructureAt(pos, site).isValid())) return;
        if (shrine != null) pos = shrine;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (createGuardian(world, pos, player) != null && !player.isCreative())
            event.getItemStack().shrink(1);
    }

    private static Encounter local(ServerLevel level) {
        return level.dimension() == Level.OVERWORLD ? Encounter.SNOW
                : level.dimension() == Level.NETHER ? Encounter.FIRE
                : level.dimension() == Level.END ? Encounter.SKY : null;
    }

    /** Match summon sites without loading the origin chunks of distant structure references. */
    public static boolean loadedChallengeSite(ServerLevel world, BlockPos pos) {
        var encounter = local(world);
        if (encounter == null || world.getDifficulty() == Difficulty.PEACEFUL) return false;
        var chunks = world.getChunkSource();
        var target = chunks.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (target == null) return false;
        if (dev.theancientsouls.landmarks.Landmarks.challengeOrigin(world, pos) != null) return true;
        var site = world.registryAccess().registryOrThrow(Registries.STRUCTURE).get(encounter.site.location());
        if (site == null) return false;
        for (long ref : target.getReferencesForStructure(site)) {
            var origin = new net.minecraft.world.level.ChunkPos(ref);
            var chunk = chunks.getChunkNow(origin.x, origin.z);
            var start = chunk == null ? null : chunk.getStartForStructure(site);
            if (start != null && start.isValid() && start.getBoundingBox().isInside(pos)) return true;
        }
        return false;
    }

    /** Spawn only after the caller has verified the shrine and the offering. */
    public static Mob createGuardian(ServerLevel world, BlockPos ground, ServerPlayer player) {
        Encounter encounter = local(world);
        return encounter == null ? null : createGuardian(world, ground, player, encounter.type);
    }

    static Mob createGuardian(ServerLevel world, BlockPos pos, ServerPlayer player, EntityType<?> type) {
        Encounter encounter = type == EntityType.STRAY ? Encounter.SNOW : type == EntityType.BLAZE
                ? Encounter.FIRE : type == EntityType.PHANTOM ? Encounter.SKY : null;
        if (encounter == null || player.level() != world || player.isSpectator() || !player.isAlive()
                || world.getDifficulty() == Difficulty.PEACEFUL || !world.hasChunkAt(pos)) return null;
        boolean occupied = false;
        for (var active : world.getEntitiesOfClass(Mob.class, new AABB(pos).inflate(64),
                mob -> GuardianIdentity.isGuardian(mob) && mob.isAlive())) {
            if (GuardianCombat.expired(world, active)) active.discard();
            else occupied = true;
        }
        var roster = GuardianRoster.get(world);
        if (occupied || roster.occupied(world, pos)) {
            player.displayClientMessage(Component.translatable("boss.the_ancient_souls.awake"), true);
            return null;
        }
        Mob mob = encounter.type.create(world);
        if (mob == null) return null;
        if (mob instanceof Phantom phantom) phantom.setPhantomSize(4);
        mob.moveTo(pos.above(encounter == Encounter.SKY ? 5 : 1), player.getYRot() + 180, 0);
        AABB box = mob.getBoundingBox();
        // noCollision allows pushable creatures. Never materialize a guardian inside a bystander.
        if (!world.getWorldBorder().isWithinBounds(box)
                || !world.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ),
                        BlockPos.containing(box.maxX, box.maxY, box.maxZ))
                || !world.noCollision(mob) || box.intersects(player.getBoundingBox()) || world.containsAnyLiquid(box)
                || !world.getEntitiesOfClass(LivingEntity.class, box, e -> e.isAlive() && !e.isSpectator()).isEmpty()) {
            player.displayClientMessage(Component.translatable("boss.the_ancient_souls.blocked"), true);
            return null;
        }
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        mob.setCustomName(Component.translatable(encounter.name));
        GuardianCombat.bind(mob, pos);
        mob.addTag(BOSS);
        mob.getPersistentData().putBoolean(BOSS, true);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(encounter.health);
        mob.setHealth(encounter.health);
        if (encounter == Encounter.SNOW) {
            // GearPolicy replaces these templates once, using the boss material pool. Salvage is independent of unique rewards.
            mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        }
        if (!player.isCreative()) mob.setTarget(player);
        if (!world.addFreshEntity(mob)) return null;
        roster.remember(world, mob);
        return mob;
    }

    @SubscribeEvent
    public static void strike(LivingDamageEvent.Post event) {
        if (!(event.getSource().getEntity() instanceof Mob mob) || !(event.getEntity() instanceof ServerPlayer player)
                || event.getNewDamage() <= 0 || !player.isAlive()) return;
        Encounter encounter = kind(mob);
        if (encounter == Encounter.SNOW) {
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 50, 0));
        } else if (encounter == Encounter.FIRE) {
            player.igniteForSeconds(6);
        } else if (encounter == Encounter.SKY) {
            var motion = player.position().subtract(mob.position()).multiply(1, 0, 1).normalize();
            player.push(motion.x * 0.45, 0.15, motion.z * 0.45);
            player.hurtMarked = true;
        }
    }

    @SubscribeEvent
    public static void tick(EntityTickEvent.Post event) {
        if (event.getEntity().tickCount % 10 != 0 || !(event.getEntity() instanceof Mob mob)
                || !(mob.level() instanceof ServerLevel world) || !mob.isAlive()) return;
        Encounter encounter = kind(mob);
        if (encounter == null) return;
        if (!GuardianCombat.advance(world, mob)) return;
        GuardianRoster.get(world).remember(world, mob);
        ServerBossEvent bar = BARS.computeIfAbsent(mob.getUUID(), id -> new ServerBossEvent(
                mob.getDisplayName(), encounter.color, BossEvent.BossBarOverlay.PROGRESS));
        bar.setProgress(mob.getHealth() / mob.getMaxHealth());
        for (var existing : List.copyOf(bar.getPlayers()))
            if (existing.isRemoved() || existing.level() != world || existing.distanceToSqr(mob) > 64 * 64)
                bar.removePlayer(existing);
        for (var player : world.players())
            if (player.distanceToSqr(mob) <= 64 * 64) bar.addPlayer(player);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof Mob mob) || kind(mob) == null) return;
        if (event.getLevel() instanceof ServerLevel world) {
            var roster = GuardianRoster.get(world);
            // onTrackingEnd also runs when a section becomes hidden, before the later
            // unload sets a removal reason. It may be the only leave event we receive.
            var reason = mob.getRemovalReason();
            if ((reason == null || reason == Entity.RemovalReason.UNLOADED_TO_CHUNK) && mob.getHealth() > 0)
                roster.remember(world, mob);
            else roster.forget(mob);
        }
        var bar = BARS.remove(mob.getUUID());
        if (bar != null) bar.removeAllPlayers();
    }

    @SubscribeEvent
    public static void reset(ServerStoppedEvent event) { BARS.clear(); }

    @SubscribeEvent
    public static void reward(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel world)) return;
        Encounter encounter = kind(mob);
        if (encounter == null || mob.getPersistentData().getBoolean(CLAIMED) || GuardianCombat.expired(world, mob)
                || !world.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBLOOT)) return;
        // A custom trophy is a binding ingredient. All combat benefits require equipping it.
        var place = GuardianCombat.rewardPoint(world, mob);
        var reward = new ItemEntity(world, place.x, place.y, place.z, encounter.drop.toStack());
        reward.setDeltaMovement(0, .1, 0);
        reward.setDefaultPickUpDelay();
        event.getDrops().add(reward);
        mob.getPersistentData().putBoolean(CLAIMED, true);
    }
}
