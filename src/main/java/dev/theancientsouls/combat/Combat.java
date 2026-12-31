package dev.theancientsouls.combat;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Specialization;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.traits.MaterialTraits;
import dev.theancientsouls.trauma.Trauma;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.Holder;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Combat {
    private static final ResourceLocation SPEED = ResourceLocation.fromNamespaceAndPath(MOD_ID, "handling");
    private static final ResourceLocation REACH = ResourceLocation.fromNamespaceAndPath(MOD_ID, "weapon_reach");
    static final int EXTENDED_ATTACK = 9;
    // Entity equality uses the numeric id, which Minecraft immediately reuses on respawn.
    private static final Map<ServerPlayer, Rhythm> RHYTHMS = new com.google.common.collect.MapMaker().weakKeys().makeMap();
    // Respawning replaces the player but retains the connection and its input sequence.
    private static final Map<ServerGamePacketListenerImpl, Integer> LAST_ACTION = new WeakHashMap<>();
    private static final class Rhythm {
        int lastSpend = -1;
        int dodgeAt, heavyAt, lastHit, hits;
        int preciseAt, counterUntil, tiredAt, brokenAt, dodgeDuration;
        boolean freshGuard;
        int recoveryAt;
        boolean heavy, secondary, dual, chilled, trained, offhandStroke;
        int primaryId;
        Stroke stroke;
        ItemStack main, off;
        boolean handChanged = true;
        List<String> speedSkills = List.of();
        WorkshopRules speedRules;
        int[] requirements;
        int speedGap;
    }

    private Combat() {}
    public static void register(IEventBus bus) { bus.addListener(Combat::network); }
    private static Rhythm rhythm(ServerPlayer p) { return RHYTHMS.computeIfAbsent(p, key -> new Rhythm()); }

    // Only release per-body state. LAST_ACTION belongs to the live connection across respawns.
    static void forget(ServerPlayer p) { RHYTHMS.remove(p); }

    static int cooldown(ServerPlayer p, BattleSync.Timer timer) {
        var r=RHYTHMS.get(p);
        if (r==null) return 0;
        int end=switch(timer) {
            case HEAVY -> r.heavyAt;
            case DODGE -> r.dodgeAt;
            case PARRY -> r.preciseAt;
            case TIRED -> r.tiredAt;
            case BROKEN -> r.brokenAt;
            default -> 0;
        };
        int left=end-p.tickCount;
        int limit=timer==BattleSync.Timer.DODGE ? r.dodgeDuration : timer.duration;
        return left>0 && left<=limit && limit<=timer.duration ? left : 0;
    }

    static int dodgeDuration(ServerPlayer p) {
        var r=RHYTHMS.get(p);
        return r==null ? 0 : r.dodgeDuration;
    }

    public static void broken(ServerPlayer p) {
        var r=rhythm(p);
        if (r.brokenAt<=p.tickCount) r.brokenAt=p.tickCount+BattleSync.Timer.BROKEN.duration;
    }

    private static void tired(ServerPlayer p) {
        var r=rhythm(p);
        if (r.tiredAt<=p.tickCount) r.tiredAt=p.tickCount+BattleSync.Timer.TIRED.duration;
    }

    // No client-supplied entity, velocity, damage, stamina value or cooldown.
    record Action(int code, int sequence) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "combat"));
        @Override public Type<Action> type() { return TYPE; }
    }

    record Animation(int actor, java.util.UUID uuid, ResourceLocation dimension, int motion) implements CustomPacketPayload {
        static final Type<Animation> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "stroke"));
        @Override public Type<Animation> type() { return TYPE; }
    }

    private static void network(RegisterPayloadHandlersEvent event) {
        event.registrar("2").playToClient(Animation.TYPE, StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Animation::actor, net.minecraft.core.UUIDUtil.STREAM_CODEC, Animation::uuid,
            ResourceLocation.STREAM_CODEC, Animation::dimension, ByteBufCodecs.VAR_INT, Animation::motion, Animation::new),
            (msg, ctx) -> {
                if (dev.theancientsouls.core.StateSync.current(ctx)
                        && ctx.player().level().dimension().location().equals(msg.dimension())
                        && ctx.player().level().getEntity(msg.actor()) instanceof Player actor && actor.getUUID().equals(msg.uuid()))
                    CombatClient.animate(actor, msg.motion());
            });
        event.registrar("2").playToServer(Action.TYPE, StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Action::code, ByteBufCodecs.VAR_INT, Action::sequence, Action::new),
            (msg, ctx) -> {
                if (ctx.player() instanceof ServerPlayer p && dev.theancientsouls.core.StateSync.owner(ctx,p)) receive(p, msg);
            });
    }

    static void receive(ServerPlayer p, Action msg) {
        if (p.connection == null || msg.code() < 0 || msg.code() > EXTENDED_ATTACK) return;
        Integer last = LAST_ACTION.get(p.connection);
        // Signed subtraction also admits MAX_VALUE -> MIN_VALUE at wraparound.
        if (last != null && msg.sequence() - last <= 0) return;
        // Consume even blocked inputs. A late duplicate must not become valid after cooldown.
        LAST_ACTION.put(p.connection, msg.sequence());
        action(p, msg.code());
    }

    public static void action(ServerPlayer p, int code) {
        if (!p.isAlive() || p.isSpectator() || p.isPassenger() || p.isSleeping() || p.isUsingItem()
                || p.isFallFlying() || p.containerMenu != p.inventoryMenu) return;
        if (code == 0) heavy(p);
        else if (code >= 1 && code <= 8) dodge(p, code - 1);
        else if (code == EXTENDED_ATTACK) extendedAttack(p);
    }

    public static float stamina(Player p) {
        var state = PlayerState.vitals(p);
        return state.contains("stamina") ? Mth.clamp(state.getFloat("stamina"), 0f, 100f) : 100f;
    }

    public static float heavyCost(int deficit) { return SkillEffects.heavyCost(deficit); }

    static int dodgeCost(int base, int savings) { return Math.max(1, base - savings); }

    // Work in twentieths so exactly one second of stamina can pay for all twenty sprint ticks.
    static float perTick(float current, int perSecond) {
        return (current * 20f + perSecond) / 20f;
    }

    static float afterSprintTick(Player p) {
        return perTick(stamina(p), -Rules.forPlayer(p).sprintPerSecond());
    }

    static boolean sprintAllowed(Player p) {
        return !Trauma.sprintDisabled(p) && (p.isCreative() || afterSprintTick(p) >= 0);
    }

    public static boolean spend(ServerPlayer p, float cost) {
        if (!Float.isFinite(cost) || cost < 0) return false;
        return applySpend(p, stamina(p) - cost);
    }

    private static boolean applySpend(ServerPlayer p, float remaining) {
        if (p.isCreative()) return true;
        if (remaining < 0) {
            tired(p);
            return false;
        }
        PlayerState.vitals(p).putFloat("stamina", remaining);
        rhythm(p).lastSpend = p.tickCount;
        return true;
    }

    @SubscribeEvent
    public static void equipmentChanged(LivingEquipmentChangeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        var slot = event.getSlot();
        if (slot != EquipmentSlot.MAINHAND && slot != EquipmentSlot.OFFHAND) return;
        Rhythm r = rhythm(p);
        if (slot == EquipmentSlot.MAINHAND) r.handChanged = true;
        // Switching away and back between attacks must not bank an offhand
        // turn. In-place wear keeps the same stack and all cooldowns continue.
        if ((slot == EquipmentSlot.MAINHAND ? r.main : r.off) != p.getItemBySlot(slot)) r.hits = 0;
    }

    private static void setHandling(ServerPlayer p, int deficit) {
        var speed = p.getAttribute(Attributes.ATTACK_SPEED);
        if (speed == null) return;
        var old = speed.getModifier(SPEED);
        double amount = (SkillEffects.attackSpeed(deficit) - 100) / 100.0;
        if (deficit == 0) {
            if (old != null) speed.removeModifier(SPEED);
        } else if (old == null || old.amount() != amount) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(SPEED, amount,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static void updateHandling(ServerPlayer p, Rhythm r) {
        if (!r.handChanged && r.speedSkills.isEmpty()) return;
        if (r.speedRules != Workshop.current()) r.handChanged = true;
        if (r.handChanged) {
            r.speedRules = Workshop.current();
            ItemStack stack = p.getMainHandItem();
            boolean weapon = Equipment.isEquipment(stack) && !Equipment.broken(stack)
                && stack.getAttributeModifiers().modifiers().stream().anyMatch(entry ->
                    entry.attribute().equals(Attributes.ATTACK_SPEED) && entry.slot().test(EquipmentSlot.MAINHAND));
            r.speedSkills = weapon ? Equipment.skills(stack) : List.of();
            r.requirements = new int[r.speedSkills.size()];
            for (int i = 0; i < r.requirements.length; i++)
                r.requirements[i] = Equipment.requirement(stack, r.speedSkills.get(i));
        }
        // Different skills may now require different ranks on the same axe.
        int gap = 0;
        for (int i = 0; i < r.speedSkills.size(); i++)
            gap = Math.max(gap, r.requirements[i] - PlayerState.skill(p, r.speedSkills.get(i)));
        if (!r.handChanged && gap == r.speedGap) return;
        r.handChanged = false;
        r.speedGap = gap;
        setHandling(p, gap);
    }

    private static void clearHandling(ServerPlayer p) {
        Rhythm r = rhythm(p);
        r.hits = 0;
        if (!r.speedSkills.isEmpty()) setHandling(p, 0);
        r.speedSkills = List.of();
        r.handChanged = true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (!event.isCanceled() && event.getEntity() instanceof ServerPlayer p) clearHandling(p);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !p.isAlive()) return;
        if (p.isSpectator()) {
            ShieldGuard.movement(p);
            clearHandling(p);
            return;
        }
        Rhythm r = rhythm(p);
        updateHandling(p, r);
        // A lost arm breaks the alternating sequence even if the player heals
        // before attempting another swing. Never shorten the current recovery.
        if (r.dual && r.hits != 0 && (p.tickCount - r.lastHit > 40 || !bothArmsUsable(p))) r.hits = 0;
        boolean creative = p.isCreative();
        if (p.isSprinting() && (Trauma.sprintDisabled(p) || !creative && !applySpend(p, afterSprintTick(p))))
            p.setSprinting(false);
        float available = creative ? 100 : stamina(p);
        if (p.isBlocking() && (available <= 0 || Equipment.broken(p.getUseItem()))) {
            if (available<=0) tired(p);
            else broken(p);
            p.stopUsingItem();
        }
        ShieldGuard.movement(p);
        if (available >= 100) return;
        var rules = Rules.server();
        // Re-evaluate the delay on reload, keeping the actual time of the last successful spend.
        if (r.lastSpend == -1 || p.tickCount - r.lastSpend >= rules.regenDelayTicks())
            PlayerState.vitals(p).putFloat("stamina", Math.min(100f, perTick(available, rules.regenPerSecond()
                    + (Accessories.stride(p) ? 2 : 0))));
    }

    @SubscribeEvent
    public static void shieldStart(LivingEntityUseItemEvent.Start event) {
        if (!(event.getEntity() instanceof Player p) || p.isCreative()
                || !(event.getItem().getItem() instanceof ShieldItem || event.getItem().canPerformAction(ItemAbilities.SHIELD_BLOCK))) return;
        if (stamina(p)<=0) {
            if (p instanceof ServerPlayer server) tired(server);
            event.setCanceled(true);
        }
        else if (p instanceof ServerPlayer server) rhythm(server).freshGuard=true;
    }

    @SubscribeEvent
    public static void shieldInfo(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent event) {
        var stack=event.getItemStack();
        var guard=ShieldGuard.of(stack);
        if (guard!=null) event.getToolTip().add(net.minecraft.network.chat.Component.translatable(
                "tooltip.the_ancient_souls.shield_profile",guard.arc,
                Math.round(100*guard.cost*ShieldGuard.materialCost(stack)),
                Math.round(100*(1+guard.mobility)),guard.precisionEnd)
                .withStyle(net.minecraft.ChatFormatting.AQUA));
    }

    // Refine the angle before other listeners, so their vetoes are final.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void coverage(LivingShieldBlockEvent event) {
        if (event.getEntity() instanceof Player player) ShieldGuard.coverage(event,player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void block(LivingShieldBlockEvent event) {
        if (!event.getBlocked() || !(event.getEntity() instanceof ServerPlayer p)) return;
        // A broken modular shield stays in its slot. A second hit can arrive
        // before the next player tick has stopped the original use action.
        if (Equipment.broken(p.getUseItem()) || Trauma.armsDisabled(p)) { event.setBlocked(false); return; }
        if (p.isCreative()) return;
        float available = stamina(p);
        if (available <= 0) { tired(p); event.setBlocked(false); return; }
        float blocked = event.getBlockedDamage();
        if (!(blocked > 0)) return;
        float factor = SkillEffects.blockCost(Equipment.deficit(p, p.getUseItem())) / 100f;
        float skill = 1 - 0.04f * Math.min(10, PlayerState.perk(p, "defense"));
        // The last successful block may empty the bar. It still blocks the whole hit.
        Rhythm r=rhythm(p);
        int elapsed=p.getTicksUsingItem();
        var guard=ShieldGuard.of(p.getUseItem());
        if (guard!=null) {
            float material=ShieldGuard.materialCost(p.getUseItem());
            factor*=guard.cost*material;
            event.setShieldDamage(event.shieldDamage()*guard.wear*material);
        }
        boolean precise=r.freshGuard && event.getOriginalBlock() && p.isBlocking()
                && elapsed>=5 && elapsed<=(guard==null?10:guard.precisionEnd) && p.tickCount>=r.preciseAt;
        r.freshGuard=false;
        float cost=blocked * 2 * factor * skill * Specialization.guard(p.getUseItem()) * (precise ? .5f : 1);
        if (!spend(p,Math.min(available,cost))) return;
        if (precise) {
            r.preciseAt=p.tickCount+20;
            r.counterUntil=p.tickCount+40;
            PlayerState.vitals(p).putFloat("stamina", Math.min(100, stamina(p) + 5));
        }
        CombatFeedback.block(p,precise);
    }

    // Only a hit that gets through the shield can consume the reward. Consume it before any sweep.
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void counter(LivingDamageEvent.Pre event) {
        if (!(event.getNewDamage() > 0) || !event.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(event.getSource().getDirectEntity() instanceof ServerPlayer p) || event.getEntity() == p) return;
        Rhythm r = RHYTHMS.get(p);
        if (r == null || p.tickCount >= r.counterUntil) return;
        r.counterUntil = 0;
        event.setNewDamage(event.getNewDamage() * 1.25f);
    }

    private static void dodge(ServerPlayer p, int direction) {
        if (!p.onGround() || p.isInWaterOrBubble() || p.isInLava() || p.getAbilities().flying
                || p.tickCount < rhythm(p).dodgeAt) return;
        if (Trauma.legDisabled(p)) return;
        int savings = MaterialTraits.dodgeSavings(p.getMainHandItem()) + MaterialTraits.dodgeSavings(p.getOffhandItem());
        int adjusted = Rules.server().dodgeCost() + ArmorSets.inspect(p).dodgeDelta();
        if (!spend(p, Math.min(100, dodgeCost(adjusted, savings)))) return;
        var r=rhythm(p);
        r.dodgeDuration=SkillEffects.dodgeCooldown(PlayerState.skill(p, "agility"));
        r.dodgeAt=p.tickCount+r.dodgeDuration;
        Vec3 impulse = Vec3.directionFromRotation(0, p.getYRot() + direction * 45f).scale(0.85);
        p.setDeltaMovement(impulse.x, 0.1, impulse.z);
        p.hurtMarked = true;
        CombatFeedback.dodge(p);
    }

    private static boolean melee(ItemStack stack) {
        return Equipment.isEquipment(stack) && !Equipment.broken(stack)
            && (Equipment.isSpear(stack) || Equipment.isDagger(stack)
                || stack.canPerformAction(ItemAbilities.SWORD_SWEEP) || stack.canPerformAction(ItemAbilities.AXE_DIG));
    }

    private static boolean bothArmsUsable(Player p) {
        return Trauma.hp(p, 2) > 0 && Trauma.hp(p, 3) > 0;
    }

    private record Turn(boolean dual, int hits) {
        boolean secondary() { return dual && (hits & 1) == 1; }
    }

    private static Turn turn(ServerPlayer p, Rhythm r) {
        boolean dual = melee(p.getOffhandItem()) && bothArmsUsable(p);
        boolean reset = p.tickCount - r.lastHit > 40 || r.main != p.getMainHandItem()
            || r.off != p.getOffhandItem() || r.dual != dual;
        return new Turn(dual, reset ? 0 : r.hits);
    }

    // Vanilla picks entities using the main hand only. An empty click may still
    // reach a target on the longer hand's turn. Never accept a client target.
    private static void extendedAttack(ServerPlayer p) {
        Rhythm r = rhythm(p);
        if (r.heavy || r.secondary || p.tickCount < r.recoveryAt || p.getAttackStrengthScale(.5f) < .9f
                || !melee(p.getMainHandItem()) || !turn(p, r).secondary()) return;
        double reach = range(p, true);
        if (reach <= p.entityInteractionRange()) return;
        var target = Stroke.HEAVY.aim(p, reach);
        if (target != null && target.getBoundingBox().distanceToSqr(p.getEyePosition())
                > p.entityInteractionRange() * p.entityInteractionRange()) p.attack(target);
    }

    private static void heavy(ServerPlayer p) {
        if (Equipment.broken(p.getMainHandItem())) broken(p);
        Rhythm r = rhythm(p);
        if (r.heavy || r.secondary || p.tickCount < r.heavyAt || p.tickCount < r.recoveryAt
                || p.getAttackStrengthScale(0.5f) < 0.99f || !melee(p.getMainHandItem()) || Trauma.armsDisabled(p)) return;
        boolean secondary = turn(p, r).secondary();
        if (Equipment.deficit(p, secondary ? p.getOffhandItem() : p.getMainHandItem()) > 0) return;
        LivingEntity target = Stroke.HEAVY.aim(p, range(p, secondary));
        if (target == null) return;
        // Let equipment/protection handlers veto the attack before charging stamina in chain().
        r.heavy = true;
        try { p.attack(target); }
        finally { r.heavy = false; }
    }

    @SubscribeEvent
    public static void critical(CriticalHitEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        Rhythm r = rhythm(p);
        float extra = Math.min(PlayerState.perk(p, "attack"), 10) * 0.03f;
        if (r.lastHit == p.tickCount && r.primaryId == event.getTarget().getId() && r.stroke != null && r.stroke.finisher()) {
            event.setCriticalHit(true);
            event.setDamageMultiplier(r.stroke.multiplier + extra);
            event.setDisableSweep(true);
        } else if (event.isCriticalHit()) event.setDamageMultiplier(event.getDamageMultiplier() + extra);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void preventVanillaSweep(SweepAttackEvent event) {
        if (melee(event.getEntity().getMainHandItem())) event.setSweeping(false);
    }

    public static ItemStack weapon(LivingEntity attacker) {
        return attacker instanceof ServerPlayer p && rhythm(p).secondary ? p.getOffhandItem() : attacker.getMainHandItem();
    }

    /** Special effects must check the striking hand. Damage, wear and enemy weaknesses still use weapon(). */
    public static ItemStack effectWeapon(LivingEntity attacker) {
        ItemStack item;
        if (attacker instanceof ServerPlayer player) {
            Rhythm r = rhythm(player);
            item = r.secondary ? player.getOffhandItem() : player.getMainHandItem();
            // All callbacks on the same stroke share its skill check. Never reuse it across a swap or tick.
            if (r.stroke != null && r.lastHit == player.tickCount && r.secondary == r.offhandStroke
                    && item == (r.secondary ? r.off : r.main))
                return r.trained ? item : ItemStack.EMPTY;
        } else item = attacker.getMainHandItem();
        return attacker instanceof Player p && Equipment.isEquipment(item) && Equipment.deficit(p, item) > 0
                ? ItemStack.EMPTY : item;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void chain(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !(event.getTarget() instanceof LivingEntity target)
                || !melee(p.getMainHandItem())) return;
        Rhythm r = rhythm(p);
        if (p.isSpectator() || !p.isAlive() || p.isUsingItem() || p.isSleeping() || r.secondary
                || p.containerMenu != p.inventoryMenu || !reachApplied(p)
                || p.tickCount < r.recoveryAt || p.getAttackStrengthScale(0.5f) < 0.9f) {
            event.setCanceled(true);
            return;
        }
        ItemStack main = p.getMainHandItem(), off = p.getOffhandItem();
        Turn turn = turn(p, r);
        boolean dual = turn.dual();
        int hits = turn.hits();
        boolean secondary = turn.secondary();
        ItemStack weapon = secondary ? off : main;
        boolean sword = weapon.canPerformAction(ItemAbilities.SWORD_SWEEP);
        boolean trained = Equipment.deficit(p, weapon) == 0;
        Stroke stroke = Stroke.next(weapon, !trained ? 0 : dual ? hits / 2 : hits, r.heavy);
        // Player.attack normally checks the target's veto after this event.
        // Offhand strikes bypass that path and must check before taking a turn.
        if (!stroke.reaches(p, target, range(p, secondary)) || (secondary || target instanceof ArmorStand) && target.skipAttackInteraction(p)
                || r.heavy && (!trained || !spend(p, SkillEffects.heavyCost(Rules.server(), 0, weapon)))) {
            event.setCanceled(true);
            return;
        }
        r.main = main;
        r.off = off;
        r.dual = dual;
        r.lastHit = p.tickCount;
        r.primaryId = target.getId();
        r.offhandStroke = secondary;
        r.trained = trained;
        r.stroke = stroke;
        // Capture before the head applies its own slowing trait on LivingDamageEvent.Post.
        r.chilled = stroke == Stroke.DRIVE && target.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN);
        r.hits = r.heavy ? 0 : (hits + 1) % (dual ? 12 : sword ? 3 : 2);
        if (r.heavy) r.heavyAt = p.tickCount + 20;
        r.recoveryAt = p.tickCount + (secondary
            ? Math.max(1, Mth.ceil(18 / offhandAttribute(p, Attributes.ATTACK_SPEED)))
            : Math.max(1, Mth.ceil(0.9f * p.getCurrentItemAttackStrengthDelay() - 0.5f)));
        if (secondary || r.heavy) p.swing(secondary ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND, true);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(p, new Animation(p.getId(), p.getUUID(), p.level().dimension().location(), stroke.ordinal() * 2 + (secondary ? 1 : 0)));
        if (!secondary) return;
        // Never swap slots: return damage can kill the wielder and snapshot the entire inventory.
        event.setCanceled(true);
        r.secondary = true;
        try {
            float base = offhandAttribute(p, Attributes.ATTACK_DAMAGE);
            if (stroke.finisher()) base *= stroke.multiplier + Math.min(PlayerState.perk(p, "attack"), 10) * 0.03f;
            if (strike(p, target, off, base, 0)) {
                p.setLastHurtMob(target);
                if (off.hurtEnemy(target, p)) off.postHurtEnemy(target, p);
                p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_ATTACK_STRONG, p.getSoundSource(), 1, 1);
            }
        } finally { r.secondary = false; p.resetAttackStrengthTicker(); }
    }

    // A hotbar packet can precede the equipment attribute refresh by one tick.
    // Reject that swing instead of using the old weapon's reach and damage.
    private static boolean reachApplied(ServerPlayer p) {
        var active = p.getAttribute(Attributes.ENTITY_INTERACTION_RANGE).getModifier(REACH);
        ItemStack main = p.getMainHandItem();
        if (!Equipment.isSpear(main) && !Equipment.isDagger(main)) return active == null;
        for (var entry : main.getAttributeModifiers().modifiers())
            if (entry.modifier().id().equals(REACH)) return entry.modifier().equals(active);
        return active == null;
    }

    // Re-evaluate only the hand-specific modifiers, preserving effects such as Strength and Haste.
    private static double range(ServerPlayer p, boolean secondary) {
        return secondary ? offhandAttribute(p, Attributes.ENTITY_INTERACTION_RANGE) : p.entityInteractionRange();
    }

    private static float offhandAttribute(ServerPlayer p, Holder<Attribute> attribute) {
        AttributeInstance effective = new AttributeInstance(attribute, ignored -> {});
        effective.replaceFrom(p.getAttribute(attribute));
        p.getMainHandItem().forEachModifier(EquipmentSlot.MAINHAND, (key, mod) -> {
            if (key.equals(attribute)) effective.removeModifier(mod.id());
        });
        p.getOffhandItem().forEachModifier(EquipmentSlot.MAINHAND, (key, mod) -> {
            if (key.equals(attribute)) effective.addOrUpdateTransientModifier(mod);
        });
        if (attribute.equals(Attributes.ATTACK_SPEED)) {
            effective.removeModifier(SPEED);
            return (float)effective.getValue() * (SkillEffects.attackSpeed(Equipment.deficit(p, p.getOffhandItem())) / 100f);
        }
        return (float)effective.getValue();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void sweep(LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0 || !event.getSource().is(DamageTypes.PLAYER_ATTACK)
                || !(event.getSource().getDirectEntity() instanceof ServerPlayer p)) return;
        Rhythm r = rhythm(p);
        Stroke stroke = r.stroke;
        if (stroke == null || r.lastHit != p.tickCount || r.primaryId != event.getEntity().getId()) return;
        boolean unlocked = !effectWeapon(p).isEmpty();
        r.stroke = null; // Clear before secondary hurt callbacks to prevent recursion.
        CombatFeedback.hit(p,event.getEntity(),stroke,r.heavy);
        if (!unlocked) return;
        dev.theancientsouls.illager.rewards.IllagerRewards.strike(p,event.getEntity(),weapon(p),r.heavy);
        dev.theancientsouls.curse.king.KingRelics.strike(p,event.getEntity(),weapon(p));
        dev.theancientsouls.myth.west.beasts.WesternRelics.strike(p,event.getEntity(),weapon(p));
        if (stroke == Stroke.DRIVE && r.chilled)
            dev.theancientsouls.expedition.RimeShaft.drive(p, event.getEntity(), weapon(p));
        if (!stroke.sweeps() || !p.isAlive() || !melee(weapon(p))) return;
        float base = r.secondary ? offhandAttribute(p, Attributes.ATTACK_DAMAGE) : (float)p.getAttributeValue(Attributes.ATTACK_DAMAGE);
        float ratio = r.secondary ? offhandAttribute(p, Attributes.SWEEPING_DAMAGE_RATIO) : (float)p.getAttributeValue(Attributes.SWEEPING_DAMAGE_RATIO);
        for (LivingEntity other : stroke.neighbors(p, event.getEntity(), range(p, r.secondary))) {
            if (!p.isAlive() || !melee(weapon(p))) break;
            if (!other.skipAttackInteraction(p))
                strike(p, other, weapon(p), base * Math.min(1, 0.45f + ratio), 0.3f);
        }
    }

    private static boolean strike(ServerPlayer p, LivingEntity target, ItemStack item, float base, float push) {
        var attack = p.damageSources().playerAttack(p);
        // Vanilla CombatRules asks the source for the armor-piercing weapon.
        // Without this override it reads the other hand during offhand attacks.
        var source = item == p.getMainHandItem() ? attack : new DamageSource(attack.typeHolder(), p) {
            @Override public ItemStack getWeaponItem() { return item; }
        };
        float damage = EnchantmentHelper.modifyDamage(p.serverLevel(), item, target, source, base);
        if (!target.hurt(source, damage)) return false;
        float force = push + EnchantmentHelper.modifyKnockback(p.serverLevel(), item, target, source, 0) * 0.5f;
        if (force > 0) target.knockback(force, p.getX() - target.getX(), p.getZ() - target.getZ());
        EnchantmentHelper.doPostAttackEffectsWithItemSource(p.serverLevel(), target, source, item);
        return true;
    }
}
