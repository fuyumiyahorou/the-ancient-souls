package dev.theancientsouls.trauma;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.LocalArmor;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.survival.Survival;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Trauma {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> BANDAGE = ITEMS.register("bandage", () -> new Bandage());
    private static final String[] KEYS = {"hp_head", "hp_chest", "hp_left_arm", "hp_right_arm",
        "hp_left_leg", "hp_right_leg"};
    private static final float[] MAX = {8, 12, 6, 6, 8, 8};
    private static final String TEMPORARY = "hp_temporary", DEBT = "hp_debt";
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST,
        EquipmentSlot.CHEST, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.LEGS};
    private static final float SEVERE = 0.4f;
    private static final Map<ServerPlayer, Rest> RESTING = new WeakHashMap<>();
    private record Rest(Vec3 position, int since) {}
    // Only in-flight hits. Entries carry no reference to their player.
    private record Impact(float[] weights, float bootShare) {}
    private static final Map<ServerPlayer, Impact> HITS = new WeakHashMap<>();

    private Trauma() {}
    public static void register(IEventBus bus) { ITEMS.register(bus); }
    public static float max(int index) { return MAX[index]; }
    public static boolean severe(int part, float health) { return health < SEVERE * MAX[part]; }
    public static float max(Player player, int index) {
        return MAX[index] + Potential.permanent(player, index) + PlayerState.temporary(player)[index];
    }
    public static boolean severe(Player player, int part, float health) {
        return health < SEVERE * max(player, part);
    }
    public static float hp(Player player, int index) {
        var tag = PlayerState.vitals(player);
        return tag.contains(KEYS[index]) ? tag.getFloat(KEYS[index]) : max(player, index);
    }
    public static int count() { return KEYS.length; }
    public static boolean legDisabled(Player p) { return hp(p, 4) <= 0 || hp(p, 5) <= 0; }

    public static int reliefTicks(Player p) {
        long left = PlayerState.vitals(p).getLong("pain_relief") - p.level().getGameTime();
        return left > 0 && left <= FieldMedicine.RELIEF ? (int)left : 0;
    }

    /** Other actions such as dodging still check the actual state of the legs. */
    public static boolean sprintDisabled(Player p) { return legDisabled(p) && reliefTicks(p)==0; }

    /** Show overall health on the normal HUD. The server still checks the two vital parts for death. */
    public static float displayedHealth(Player player) {
        int[] temporary = PlayerState.temporary(player);
        var state = PlayerState.vitals(player);
        double total = 0, current = 0;
        for (int i = 0; i < count(); i++) {
            float ceiling = MAX[i] + Potential.permanent(player, i) + temporary[i];
            total += ceiling;
            current += state.contains(KEYS[i]) ? Math.clamp(state.getFloat(KEYS[i]), 0, ceiling) : ceiling;
        }
        return (float)(player.getMaxHealth() * current / total);
    }

    /** The server owns both the applied equipment bonus and unpaid loss at the one-point floor. */
    public static void reconcile(ServerPlayer player) {
        settle(player, null);
    }

    /** Called after a potential transaction. Only a previously full part follows its new maximum. */
    public static void grow(ServerPlayer player, int[] previous) {
        if (previous.length != count()) throw new IllegalArgumentException("Expected six permanent bonuses");
        settle(player, previous);
    }

    private static float[] settle(ServerPlayer player, int[] previous) {
        var state = PlayerState.vitals(player);
        migrate(state);
        var temporary = PlayerState.temporary(player);
        var old = state.getIntArray(TEMPORARY);
        var debt = state.getCompound(DEBT);
        float[] limits = new float[count()];
        for (int i = 0; i < count(); i++) {
            int permanent = Potential.permanent(player, i);
            int was = previous == null ? permanent : previous[i];
            int prior = old.length == count() ? Math.max(0, old[i]) : 0;
            float before = MAX[i] + was + prior;
            float limit = limits[i] = MAX[i] + permanent + temporary[i];
            String key = KEYS[i];
            boolean present = state.contains(key);
            float current = present ? state.getFloat(key) : before;
            if (before == limit && prior == temporary[i] && present && current >= 0 && current <= limit) continue;
            if (!Float.isFinite(current)) current = i < 2 ? 1 : 0;
            float next;
            if (current >= before) {
                next = limit;
                debt.remove(key);
                debt.remove(key + "_floor");
            } else if (current <= 0) {
                // Changing clothes is neither a splint nor a totem.
                next = 0;
                debt.remove(key);
                debt.remove(key + "_floor");
            } else {
                next = adjust(debt, key, current, prior, temporary[i]);
            }
            next = Math.min(next, limit);
            state.putFloat(key, next);
            if (before != limit || present && next != current) Care.invalidate(state, i);
            if (next >= limit) Care.clear(state, i);
        }
        if (!java.util.Arrays.equals(temporary, old)) state.putIntArray(TEMPORARY, temporary);
        if (debt.isEmpty()) state.remove(DEBT);
        else state.put(DEBT, debt);
        return limits;
    }

    private static float adjust(CompoundTag debt, String key, float current, int prior, int bonus) {
        if (prior == bonus) return current;
        // Preserve a pre-existing fractional point through the entire clothing cycle.
        String floorKey = key + "_floor";
        float floor = Math.min(1, current);
        float saved = debt.getFloat(floorKey);
        if (saved > 0 && saved < floor) floor = saved;
        if (bonus > 0 && floor < 1) debt.putFloat(floorKey, floor);
        else debt.remove(floorKey);
        // Carry only the amount we could not subtract. Adding the same bonus back
        // first repays that amount, so neither repeated swaps nor relogs heal wounds.
        double owed = debt.getDouble(key);
        if (!Double.isFinite(owed) || owed < 0) owed = 0;
        double raw = (double) current - owed + (bonus - prior);
        if (raw >= floor) {
            debt.remove(key);
            return (float) raw;
        }
        debt.putDouble(key, floor - raw);
        return floor;
    }

    @SubscribeEvent
    public static void equipment(LivingEquipmentChangeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.isAlive() && event.getSlot().isArmor())
            reconcile(player);
    }

    @SubscribeEvent
    public static void ready(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) reconcile(player);
    }

    /** Preserve damage and paid treatment when loading a pre-six-part character. */
    public static void migrate(CompoundTag state) {
        if (!state.contains("hp_left_foot") && !state.contains("hp_right_foot")
                && !state.contains("care_6") && !state.contains("care_7") && state.getInt(Care.TARGET) < 6) return;
        if (state.getInt(Care.TARGET) > 7) state.putInt(Care.TARGET, -1);
        for (int i = 4; i <= 5; i++) {
            String oldKey = i == 4 ? "hp_left_foot" : "hp_right_foot";
            float lost = state.contains(oldKey) ? 4 - Math.clamp(state.getFloat(oldKey), 0, 4) : 0;
            float leg = state.contains(KEYS[i]) ? state.getFloat(KEYS[i]) : MAX[i];
            // Check each old wound before merging. A healed foot's leftover care cannot
            // become free treatment for a hurt leg (or vice versa).
            String care = "care_" + i;
            int remaining = leg < MAX[i] ? Care.paid(state, i) : 0;
            if (lost > 0) remaining += Care.paid(state, i + 2);
            Care.clear(state, i);
            if (remaining > 0) state.putInt(care, Math.clamp(remaining, 0, (int) MAX[i]));
            if (state.contains(oldKey)) state.putFloat(KEYS[i], Math.clamp(leg - lost, 0, MAX[i]));
            int selected = state.getInt(Care.TARGET);
            if (selected == i + 2) state.putInt(Care.TARGET, lost > 0 ? i : -1);
            if (selected == i && leg >= MAX[i]) state.putInt(Care.TARGET, -1);
            state.remove(oldKey);
            Care.clear(state, i + 2);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var state = PlayerState.vitals(player);
        float[] limits = settle(player, null);
        // Keep paid care and the migrated selection. A confirmation from the
        // previous connection must not spend supplies from this one.
        state.putInt(Care.LIFE, state.getInt(Care.LIFE) + 1);
        for (int i = 0; i < count(); i++) {
            int paid = hp(player, i) < limits[i] ? Care.paid(state, i) : 0;
            if (paid == 0) Care.clear(state, i);
            else state.putInt("care_" + i, paid);
        }
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        var state = PlayerState.vitals(p);
        state.putInt(Care.LIFE, state.getInt(Care.LIFE) + 1);
        RESTING.remove(p);
        HITS.remove(p);
        reconcile(p);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void respawn(PlayerEvent.Clone event) {
        // Run after StateSync copies wounds for an End return. Death and End
        // returns both reuse a connection that may still carry an old click.
        var state = PlayerState.vitals(event.getEntity());
        int previous = PlayerState.vitals(event.getOriginal()).getInt(Care.LIFE);
        state.putInt(Care.LIFE, Math.max(previous, state.getInt(Care.LIFE)) + 1);
    }

    public static boolean armsDisabled(Player p) { return hp(p, 2) <= 0 && hp(p, 3) <= 0; }

    private static Impact anatomical(Player p, Vec3 at) {
        double y = (at.y - p.getY()) / p.getBbHeight();
        Vec3 side = Vec3.directionFromRotation(0, p.getYRot() - 90);
        double lateral = at.subtract(p.position()).dot(side);
        int hand = lateral > 0 ? 0 : 1;
        if (y > 0.79) return single(0, 0);
        if (y > 0.44) return single(Math.abs(lateral) > p.getBbWidth() * 0.30 ? 2 + hand : 1, 0);
        // Ankle-height hits still test the equipped boots, but injure the corresponding leg.
        return single(4 + hand, y <= 0.15 ? 1 : 0);
    }

    private static Impact single(int part, float bootShare) {
        float[] weights = new float[count()];
        weights[part] = 1;
        return new Impact(weights,bootShare);
    }

    // Vanilla has already scaled the total hit for distance and cover. Only
    // redistribute that budget among the body regions open to the blast.
    private static Impact blast(Player p, DamageSource source) {
        float[] weights = {.15f, .25f, .1f, .1f, .2f, .2f};
        Vec3 origin = source.getSourcePosition();
        if (origin == null || !(p.distanceToSqr(origin) <= 32 * 32)) return new Impact(weights, .25f);
        AABB bounds = p.getBoundingBox().minmax(new AABB(origin, origin)).inflate(1);
        if (!p.level().hasChunksAt(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) return new Impact(weights, .25f);

        Vec3 left = Vec3.directionFromRotation(0, p.getYRot() - 90).scale(p.getBbWidth());
        float total = 0;
        int exposed = 0;
        for (int i = 0; i < weights.length; i++) {
            double height = i == 0 ? .895 : i < 4 ? .615 : .22;
            double offset = i < 2 ? 0 : i < 4 ? .40 : .20;
            Vec3 point = p.position().add(0, height * p.getBbHeight(), 0)
                .add(left.scale(i % 2 == 0 ? offset : -offset));
            if (p.level().clip(new ClipContext(point, origin, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS) {
                exposed |= 1 << i;
                total += weights[i];
            }
        }
        // Source-less or fully occluded explosions can still deal residual damage.
        if (total > 0) for (int i = 0; i < weights.length; i++)
            weights[i] = (exposed & (1 << i)) == 0 ? 0 : weights[i] / total;
        return new Impact(weights, .25f);
    }

    private static Impact region(Player p, DamageSource source) {
        if (source.is(DamageTypeTags.IS_FALL))
            return new Impact(new float[]{0,0,0,0,0.5f,0.5f}, 0.6f);
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return blast(p, source);
        var direct = source.getDirectEntity();
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return single(1,0);
        if (source.is(DamageTypeTags.DAMAGES_HELMET)) return single(0,0);
        if (source.is(DamageTypeTags.IS_PROJECTILE) && direct != null) {
            Vec3 from = direct.position(), to = from.add(direct.getDeltaMovement());
            var box = p.getBoundingBox();
            var contact = box.clip(from, to);
            // AbstractArrow uses ProjectileUtil's 0.3-block hit margin. A grazing
            // hit can miss the exact box, and the arrow is still at the tick start.
            if (contact.isEmpty() && direct instanceof AbstractArrow)
                contact = box.inflate(.3f).clip(from, to);
            return anatomical(p, contact.orElse(from));
        }
        if (direct instanceof LivingEntity attacker && direct != p) {
            Vec3 eye = attacker.getEyePosition();
            Vec3 end = eye.add(attacker.getLookAngle().scale(6));
            Vec3 center = p.position().add(0, p.getBbHeight() * 0.6, 0);
            Vec3 hit = p.getBoundingBox().clip(eye, end).orElse(center.lerp(eye, 0.14));
            return anatomical(p, hit);
        }
        // Contact heat reaches both legs. Only boots cover the ground contact,
        // while immersion exposes the arms and upper legs as well. Keep a torso
        // share even after both legs give out so standing in fire stays lethal.
        // Subsequent ON_FIRE ticks remain isolated, random injuries.
        if (direct == null) {
            if (source.is(DamageTypes.HOT_FLOOR) || source.is(DamageTypes.CAMPFIRE))
                return new Impact(new float[]{0, .25f, 0, 0, .375f, .375f}, 1);
            if (source.is(DamageTypes.IN_FIRE) || source.is(DamageTypes.LAVA))
                return new Impact(new float[]{0, .25f, .125f, .125f, .25f, .25f}, .5f);
        }
        return single(p.getRandom().nextInt(count()), 0.25f);
    }

    private static LocalArmor.Contribution protection(ServerPlayer p, EquipmentSlot slot) {
        return LocalArmor.describe(p, p.getItemBySlot(slot), slot);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void incoming(LivingIncomingDamageEvent event) {
        if (event.getSource().getDirectEntity() instanceof Player attacker && armsDisabled(attacker))
            event.setAmount(event.getAmount() * 0.1f);
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()) return;
        reconcile(p);
        var source = event.getSource();
        Impact impact = region(p, source);
        float[] hit = impact.weights;
        HITS.put(p, impact);
        // Snapshot protection before durability loss. A piece still protects on its last hit.
        if (source.is(DamageTypeTags.BYPASSES_ARMOR)) return;
        var pieces = new LocalArmor.Contribution[hit.length];
        // A blast hits six regions, but the adjacent torso/arms and both legs share equipment.
        // Reuse only within this hit. The next event may follow wear, a repair or a swap.
        LocalArmor.Contribution torso = null;
        LocalArmor.Contribution legs = null;
        for (int i = 0; i < hit.length; i++) {
            if (hit[i] == 0) continue;
            if (SLOTS[i] == EquipmentSlot.CHEST) {
                if (torso == null) torso = protection(p, EquipmentSlot.CHEST);
                pieces[i] = torso;
            } else if (SLOTS[i] == EquipmentSlot.LEGS) {
                if (legs == null) legs = protection(p, EquipmentSlot.LEGS);
                pieces[i] = legs;
            } else pieces[i] = protection(p, SLOTS[i]);
        }
        var boots = legs != null && impact.bootShare > 0 ? protection(p, EquipmentSlot.FEET) : null;
        boolean collision = source.is(DamageTypeTags.IS_EXPLOSION) || source.is(DamageTypeTags.DAMAGES_HELMET)
            || source.is(DamageTypes.FLY_INTO_WALL);
        // Use the post-block damage budget, but the equipment snapshot from before durability loss.
        event.addReductionModifier(DamageContainer.Reduction.ARMOR, (container, vanilla) -> {
            float amount = container.getNewDamage();
            float[] protectedHit = hit.clone();
            float remaining = 0;
            for (int i = 0; i < hit.length; i++) {
                if (hit[i] == 0) continue;
                float local = amount * hit[i];
                float armor = pieces[i].reduction(local, collision);
                if (SLOTS[i] == EquipmentSlot.LEGS && boots != null)
                    armor = armor * (1 - impact.bootShare) + boots.reduction(local, collision) * impact.bootShare;
                protectedHit[i] *= 1 - armor;
                remaining += protectedHit[i];
            }
            for (int i = 0; i < hit.length; i++) protectedHit[i] /= remaining;
            HITS.put(p, new Impact(protectedHit, impact.bootShare));
            float reduction = Math.max(0f, 1f - remaining);
            // The vanilla whole-body reduction is discarded. Apply breach to the local total only once.
            var weapon = source.getWeaponItem();
            if (weapon != null && reduction > 0)
                reduction = net.minecraft.util.Mth.clamp(net.minecraft.world.item.enchantment.EnchantmentHelper
                    .modifyArmorEffectiveness(p.serverLevel(), weapon, p, source, reduction), 0, 1);
            return amount * reduction;
        });
    }

    @SubscribeEvent
    public static void wear(ArmorHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Impact impact = HITS.get(p);
        if (impact == null) return;
        float[] hit = impact.weights;
        for (var slot : event.getArmorMap().keySet()) {
            float share = 0;
            for (int i = 0; i < hit.length; i++) if (SLOTS[i] == slot) share += hit[i];
            if (slot == EquipmentSlot.LEGS) share *= 1 - impact.bootShare;
            if (slot == EquipmentSlot.FEET) share = (hit[4] + hit[5]) * impact.bootShare;
            // NeoForge truncates fractional wear to an integer.
            event.setNewDamage(slot, (float)Math.ceil(event.getNewDamage(slot) * share));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void afterHit(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Impact impact = HITS.remove(p);
        float amount = event.getNewDamage();
        if (impact == null) return;
        if (!(amount > 0)) {
            reconcile(p);
            return;
        }
        float[] hit = impact.weights;
        RESTING.remove(p);
        CompoundTag state = PlayerState.vitals(p);
        float overflow = 0;
        boolean alert = false;
        for (int i = 0; i < hit.length; i++) {
            if (hit[i] <= 0) continue;
            float current = hp(p, i);
            float after = current - hit[i] * amount;
            // A single sword or arrow hit may disable a limb but never kills via spillover.
            // A long fall can still crush the chest after both legs give way.
            if (i >= 2 && after < 0 && event.getSource().is(DamageTypeTags.IS_FALL)) overflow -= after;
            alert |= current > 0 && (after <= 0 || !severe(p,i,current) && severe(p,i,after));
            changeWound(state, i, current, Math.max(0, after));
        }
        if (overflow > 0) {
            float chest = hp(p, 1);
            alert |= !severe(p,1,chest) && severe(p,1,chest-overflow);
            changeWound(state, 1, chest, Math.max(0, chest - overflow));
        }
        // Apply the hit to the pre-wear health first. Losing a set bonus on this very hit
        // must not turn a survivable blow into a second, fatal subtraction.
        reconcile(p);
        if (alert) p.playNotifySound(net.minecraft.sounds.SoundEvents.WARDEN_HEARTBEAT,
                net.minecraft.sounds.SoundSource.PLAYERS, .7f, 1.2f);
        // Post runs after health subtraction but before vanilla checks totem/death.
        // Never call hurt() or die() again, so each hit has exactly one death path.
        p.setHealth(hp(p, 0) <= 0 || hp(p, 1) <= 0 ? 0 : p.getMaxHealth());
        if (p.isUsingItem() && armsDisabled(p) && requiresArms(p.getUseItem())) p.stopUsingItem();
    }

    // Changes outside a paid course can invalidate an in-flight confirmation
    // even if another hit later returns the part to the same health.
    private static void changeWound(CompoundTag state, int part, float current, float next) {
        if (current == next) return;
        state.putFloat(KEYS[part], next);
        Care.invalidate(state, part);
        if (next <= 0) clearDebt(state, part);
    }

    private static void clearDebt(CompoundTag state, int part) {
        if (!state.contains(DEBT)) return;
        var debt = state.getCompound(DEBT);
        debt.remove(KEYS[part]);
        debt.remove(KEYS[part] + "_floor");
        if (debt.isEmpty()) state.remove(DEBT);
    }

    private static void complete(CompoundTag state, int part) {
        Care.clear(state, part);
        clearDebt(state, part);
    }

    static void setLimb(ServerPlayer p, int part) {
        if (part >= 2 && part < count() && hp(p, part) <= 0)
            changeWound(PlayerState.vitals(p), part, hp(p, part), 1);
    }

    private static void stabilize(ServerPlayer p) {
        for (int i = 0; i < 2; i++) if (hp(p, i) <= 0) {
            var state = PlayerState.vitals(p);
            state.putFloat(KEYS[i], 1);
            clearDebt(state, i);
            Care.invalidate(state, i);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void totem(LivingUseTotemEvent event) {
        // A second hit can land before the next player tick. Vanilla consumes the totem.
        if (event.getEntity() instanceof ServerPlayer p) stabilize(p);
    }

    // Critical head/chest first, then other severe wounds, then minor wounds.
    static int priority(ServerPlayer p, boolean skipBandaged) {
        return priority(p, skipBandaged, settle(p, null));
    }

    private static int priority(Player p, boolean skipBandaged, float[] limits) {
        int best = -1;
        float score = Float.POSITIVE_INFINITY;
        for (int i = 0; i < KEYS.length; i++) {
            float health = hp(p, i);
            float fraction = health / limits[i];
            if (fraction >= 1 || skipBandaged && Care.remaining(p, i, limits[i]) > 0) continue;
            float rank = i < 2 && health < SEVERE * limits[i] ? fraction - 1 : fraction;
            if (rank < score) { score = rank; best = i; }
        }
        return best;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void heal(LivingHealEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()) return;
        float left = event.getAmount();
        var limits = settle(p, null);
        var state = PlayerState.vitals(p);
        // A potion has one budget shared by all wounds, including disabled limbs.
        for (int n = 0; n < KEYS.length && left > 0; n++) {
            int i = priority(p, false, limits);
            if (i < 0) break;
            float current = hp(p, i);
            float spent = Math.min(limits[i] - current, left);
            changeWound(state, i, current, current + spent);
            if (current + spent >= limits[i]) complete(state, i);
            left -= spent;
        }
    }

    @SubscribeEvent
    public static void regeneration(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()) return;
        // Keep food regeneration off the hidden vanilla bar, including after a totem.
        if (p.getHealth() < p.getMaxHealth()) p.setHealth(p.getMaxHealth());
        var regen = p.getEffect(MobEffects.REGENERATION);
        if (regen == null || regen.getDuration() == 0) return;
        // Vanilla Regeneration skips heal() at full vanilla health. Use its own schedule.
        int ticks = regen.isInfiniteDuration() ? p.tickCount : regen.getDuration();
        if (regen.getEffect().value().shouldApplyEffectTickThisTick(ticks, regen.getAmplifier())) p.heal(1);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void mining(PlayerEvent.BreakSpeed e) {
        if (armsDisabled(e.getEntity())) e.setNewSpeed(e.getNewSpeed() * (reliefTicks(e.getEntity())>0 ? .5f : .1f));
    }

    private static boolean requiresArms(ItemStack stack) {
        return switch (stack.getUseAnimation()) {
            case BLOCK, BOW, CROSSBOW, SPEAR -> true;
            default -> false;
        };
    }

    @SubscribeEvent
    public static void restrict(LivingEntityUseItemEvent.Start e) {
        if (e.getEntity() instanceof Player p && armsDisabled(p) && requiresArms(e.getItem()))
            e.setCanceled(true);
    }

    @SubscribeEvent
    public static void loadedCrossbow(PlayerInteractEvent.RightClickItem e) {
        // A charged crossbow fires without a Start event.
        if (e.getItemStack().getItem() instanceof CrossbowItem && CrossbowItem.isCharged(e.getItemStack())
                && armsDisabled(e.getEntity())) e.setCanceled(true);
    }

    private static boolean rested(ServerPlayer p) {
        if (p.getFoodData().getFoodLevel() < 14 || Survival.water(p) < 12 || p.hurtTime != 0
                || !p.isSleeping() && (!p.onGround() || p.isSprinting() || p.swinging || p.isUsingItem())) {
            RESTING.remove(p);
            return false;
        }
        Rest rest = RESTING.get(p);
        if (rest == null || rest.position().distanceToSqr(p.position()) > 0.04) {
            RESTING.put(p, new Rest(p.position(), p.tickCount));
            return false;
        }
        if (p.tickCount - rest.since() < 100) return false;
        RESTING.remove(p);
        return true;
    }

    @SubscribeEvent
    public static void recover(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()
                || p.hasDisconnected() || p.isChangingDimension()) return;
        CompoundTag state = PlayerState.vitals(p);
        stabilize(p); // Compatibility with other mods cancelling death.
        if (p.isUsingItem() && armsDisabled(p) && requiresArms(p.getUseItem())) p.stopUsingItem();
        if (sprintDisabled(p)) p.setSprinting(false);
        boolean rest = rested(p);
        boolean careTick = p.tickCount % 20 == 0;
        if (!rest && !careTick) return;
        var limits = settle(p, null);
        for (int i = 0; i < KEYS.length; i++) {
            float current = hp(p, i);
            int care = Care.paid(state, i);
            if (care > 0) {
                if (!careTick) continue;
                int dose = Care.step(state, i);
                float next = Math.min(limits[i], current + dose);
                state.putFloat(KEYS[i], next);
                if (care <= dose || next >= limits[i]) {
                    Care.clear(state, i);
                    if (next >= limits[i]) clearDebt(state, i);
                    Care.invalidate(state, i);
                } else state.putInt("care_" + i, care - dose);
            } else if (rest && current < limits[i] && current >= SEVERE * limits[i]) {
                float rate = 0.5f + 0.1f * Math.min(PlayerState.perk(p, "recovery"), 5);
                float next = Math.min(limits[i], current + rate);
                changeWound(state, i, current, next);
                if (next >= limits[i]) complete(state, i);
            }
        }
    }

    static Component message(String key, Object... args) {
        return Component.translatable("trauma.the_ancient_souls." + key, args);
    }

    static final class Bandage extends FieldMedicine.MedicalItem {
        Bandage() { super(new Properties().stacksTo(16), false); }
        Bandage(int uses, boolean legacyStack) { super(new Properties().durability(uses), legacyStack); }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            MedicalSupplies.tooltip(stack, lines);
        }

        @Override public int getUseDuration(ItemStack stack, LivingEntity user) { return BandageCharge.TICKS; }

        @Override public net.minecraft.world.item.UseAnim getUseAnimation(ItemStack stack) {
            return net.minecraft.world.item.UseAnim.BRUSH;
        }

        @Override public void onUseTick(Level world, LivingEntity user, ItemStack stack, int remaining) {
            if (user instanceof ServerPlayer player) BandageCharge.progress(player, stack);
        }

        @Override public void onStopUsing(ItemStack stack, LivingEntity user, int remaining) {
            if (user instanceof ServerPlayer player) BandageCharge.release(player);
        }

        @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
            if (user instanceof ServerPlayer player) BandageCharge.finish(player, stack);
            return stack;
        }

        @Override public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
            ItemStack stack = p.getItemInHand(hand);
            if (p instanceof ServerPlayer serverPlayer) Care.use(serverPlayer, hand);
            else if (level.isClientSide && !p.isShiftKeyDown() && !p.isUsingItem()) {
                for (int part = 0; part < count(); part++) if (Care.canTreat(p, part)) {
                    p.startUsingItem(hand);
                    break;
                }
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
    }
}
