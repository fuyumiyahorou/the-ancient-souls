package dev.theancientsouls.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.equipment.Equipment;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class CombatClient {
    private static final KeyMapping HEAVY = dev.theancientsouls.clienthud.ClientKeys.HEAVY;
    private static final KeyMapping DODGE = dev.theancientsouls.clienthud.ClientKeys.DODGE;

    private static final Stroke[] STROKES = Stroke.values();
    private static final Map<Player, Swing> SWINGS = new WeakHashMap<>();
    private static int actionSequence;

    private static final class Swing {
        final Stroke stroke;
        final InteractionHand hand;
        final HumanoidArm arm;
        final int start, slot;
        final List<Item> parts;
        ItemStack weapon;

        Swing(Player actor, Stroke stroke, InteractionHand hand) {
            this.stroke = stroke;
            this.hand = hand;
            arm = hand == InteractionHand.MAIN_HAND ? actor.getMainArm() : actor.getMainArm().getOpposite();
            start = actor.tickCount;
            slot = actor.getInventory().selected;
            weapon = actor.getItemInHand(hand).copy();
            parts = componentItems(weapon);
        }

        private static List<Item> componentItems(ItemStack stack) {
            return Equipment.parts(stack).stream().map(ItemStack::getItem).toList();
        }

        boolean sameAssembly(ItemStack stack) {
            return stack.is(weapon.getItem())
                && Objects.equals(stack.get(DataComponents.CUSTOM_NAME), weapon.get(DataComponents.CUSTOM_NAME))
                && parts.equals(componentItems(stack));
        }

        boolean current(Player actor) {
            int elapsed = actor.tickCount - start;
            if (elapsed < 0 || elapsed >= stroke.ticks || slot != actor.getInventory().selected
                    || (actor.getMainArm() == arm) != (hand == InteractionHand.MAIN_HAND)
                    || !available(actor)) return false;
            ItemStack held = actor.getItemInHand(hand);
            if (Equipment.broken(held)) return false;
            // A hit can replace the stack with a worn copy during this very animation.
            // Decode the assembly only when the packet actually changed its components.
            if (!ItemStack.isSameItemSameComponents(held, weapon)) {
                if (!sameAssembly(held)) return false;
                weapon = held.copy();
            }
            return true;
        }

        float progress(LivingEntity actor, float partial) {
            return (actor.tickCount - start + partial) / stroke.ticks;
        }
    }

    private static boolean available(Player actor) {
        return actor.isAlive() && !actor.isRemoved() && !actor.isSpectator() && !actor.isSleeping()
            && !actor.isPassenger() && !actor.isUsingItem() && !actor.isFallFlying() && !actor.isAutoSpinAttack()
            && !actor.isSwimming() && !actor.isVisuallySwimming() && actor.getSwimAmount(0) == 0
            && !CrossbowItem.isCharged(actor.getMainHandItem()) && !CrossbowItem.isCharged(actor.getOffhandItem());
    }

    /** Entry for the server's tracking-and-self Animation payload. */
    public static void animate(Player actor, int motion) {
        if (motion < 0 || motion / 2 >= STROKES.length) return;
        InteractionHand hand = (motion & 1) == 0 ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        if (actor == Minecraft.getInstance().player) actor.resetAttackStrengthTicker();
        Stroke stroke = STROKES[motion / 2];
        ItemStack held = actor.getItemInHand(hand);
        boolean compatible = switch (stroke) {
            case CUT, RETURN, THRUST -> held.canPerformAction(ItemAbilities.SWORD_SWEEP);
            case CLEAVE, CHOP -> held.canPerformAction(ItemAbilities.AXE_DIG);
            case HEAVY -> held.canPerformAction(ItemAbilities.SWORD_SWEEP) || held.canPerformAction(ItemAbilities.AXE_DIG);
            case JAB, LUNGE, DRIVE -> Equipment.isSpear(held);
            case SLICE, RIPOSTE, PLUNGE -> Equipment.isDagger(held);
        };
        if (!compatible || !Equipment.isEquipment(held) || Equipment.broken(held) || !available(actor)) {
            SWINGS.remove(actor);
            return;
        }
        SWINGS.put(actor, new Swing(actor, stroke, hand));
        actor.swingingArm = hand;
    }

    private static Swing swing(Player player) {
        Swing swing = SWINGS.get(player);
        if (swing != null && !swing.current(player)) {
            SWINGS.remove(player);
            return null;
        }
        return swing;
    }

    private static Swing modelSwing(HumanoidModel<?> model, LivingEntity actor, float ageInTicks) {
        if (SWINGS.isEmpty() || !(model instanceof PlayerModel<?>) || !(actor instanceof Player player)) return null;
        // PlayerRenderer renders bare first-person arms with an artificial age of zero.
        float partial = ageInTicks - player.tickCount;
        if (ageInTicks <= 0 || partial < 0 || partial > 1) return null;
        Swing swing = swing(player);
        if (swing == null || swing.progress(player, partial) >= 1 || model.swimAmount > 0
                || model.rightArmPose.isTwoHanded() || model.leftArmPose.isTwoHanded()) return null;
        return swing;
    }

    public static boolean activePose(HumanoidModel<?> model, LivingEntity actor, float ageInTicks) {
        return modelSwing(model, actor, ageInTicks) != null;
    }

    public record Grip(HumanoidArm arm, float pitch) {}

    public static Grip applyPose(PlayerModel<?> model, LivingEntity actor, float ageInTicks, boolean slim) {
        Swing swing = modelSwing(model, actor, ageInTicks);
        if (swing == null) return null;
        float t = swing.progress(actor, ageInTicks - actor.tickCount);
        MeleePose.apply(model, swing.arm, swing.stroke, t, slim);
        // The handheld model points across the forearm. Turn the blade forward
        // for a thrust, and let the axe head catch up on the downward stroke.
        float pitch = switch (swing.stroke) {
            case THRUST -> 77 * power(t);
            case CUT, RETURN -> 42 * power(t);
            case CLEAVE -> 34 * power(t) - 20 * sweep(t);
            case CHOP, HEAVY -> 36 * power(t) - 27 * sweep(t);
            case JAB -> 81 * power(t);
            case LUNGE -> 67 * power(t);
            case DRIVE -> 61 * power(t);
            case SLICE -> 32 * power(t) + 14 * sweep(t);
            case RIPOSTE -> 63 * power(t);
            case PLUNGE -> 49 * power(t) - 18 * sweep(t);
        };
        return new Grip(swing.arm, pitch);
    }

    static float power(float t) { return Mth.sin(Mth.sqrt(t) * Mth.PI); }
    static float sweep(float t) { return Mth.sin(t * 2 * Mth.PI); }

    private static final class WeaponMotion implements IClientItemExtensions {
        @Override
        public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                ItemStack stack, float partial, float equip, float vanillaSwing) {
            Swing swing = swing(player);
            if (swing == null || swing.arm != arm) return false;
            // The hand renderer can still be lowering the previous item after a slot change.
            if (stack != player.getItemInHand(swing.hand) && !swing.sameAssembly(stack)) return false;
            float t = swing.progress(player, partial);
            if (t < 0 || t >= 1) return false;
            float side = arm == HumanoidArm.RIGHT ? 1 : -1;
            // Blend from the equipped position into contact, follow through, then settle into the vanilla pose.
            float power = power(t);
            float sweep = sweep(t);
            float x = 0, y = 0, z = 0, yaw = 0, pitch = 0, roll = 0;
            switch (swing.stroke) {
                case CUT, RETURN -> {
                    int sign = swing.stroke == Stroke.CUT ? 1 : -1;
                    x = -0.35f * power + sign * 0.26f * sweep;
                    y = 0.10f * power + 0.09f * sweep;
                    z = -0.19f * power;
                    yaw = sign * 54 * sweep;
                    roll = sign * 67 * power;
                    pitch = -47 * power;
                }
                case THRUST -> {
                    x = -0.37f * power;
                    y = 0.17f * power;
                    z = -0.59f * power;
                    pitch = -77 * power;
                    yaw = -14 * power;
                }
                case JAB, LUNGE, DRIVE -> {
                    float force = swing.stroke == Stroke.DRIVE ? 1.3F : swing.stroke == Stroke.LUNGE ? 1.15F : 1;
                    x = -.35F * power;
                    y = .15F * power + (force - 1) * .22F * sweep;
                    z = -.66F * force * power;
                    pitch = -81 * power + (force - 1) * 14 * sweep;
                    yaw = -10 * power;
                    roll = -6 * power;
                }
                case SLICE -> {
                    x = -.25F * power + .22F * sweep;
                    y = .14F * power - .04F * sweep;
                    z = -.22F * power;
                    yaw = 31 * sweep;
                    pitch = -39 * power;
                    roll = 74 * power;
                }
                case RIPOSTE -> {
                    x = -.29F * power - .08F * sweep;
                    y = .08F * power;
                    z = -.44F * power;
                    yaw = -19 * power;
                    pitch = -69 * power;
                    roll = -28 * power;
                }
                case PLUNGE -> {
                    x = -.34F * power;
                    y = .24F * power + .18F * sweep;
                    z = -.36F * power;
                    yaw = -12 * power;
                    pitch = -72 * power + 31 * sweep;
                    roll = -39 * power;
                }
                case CLEAVE, CHOP, HEAVY -> {
                    boolean diagonal = swing.stroke == Stroke.CLEAVE;
                    float force = swing.stroke == Stroke.HEAVY ? 1.22f : 1;
                    x = -0.31f * power + (diagonal ? 0.24f * sweep : 0);
                    y = (0.16f * power + 0.23f * sweep) * force;
                    z = -0.28f * power * force;
                    pitch = (38 * sweep - 61 * power) * force;
                    roll = (diagonal ? 44 : 9) * power;
                    yaw = diagonal ? 33 * sweep : 0;
                }
            }
            pose.translate(side * (0.56f + x), -0.52f - 0.6f * equip * (1 - power) + y, -0.72f + z);
            pose.mulPose(Axis.YP.rotationDegrees(side * yaw));
            pose.mulPose(Axis.ZP.rotationDegrees(side * roll));
            pose.mulPose(Axis.XP.rotationDegrees(pitch));
            return true;
        }
    }

    @EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
    public static final class Keys {
        @SubscribeEvent
        public static void extensions(RegisterClientExtensionsEvent event) {
            event.registerItem(new WeaponMotion(),
                BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID, "modular_sword")),
                BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID, "modular_spear")),
                BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID, "modular_dagger")),
                BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID, "modular_axe")));
        }

    }

    @SubscribeEvent
    public static void extendStrike(PlayerInteractEvent.LeftClickEmpty event) {
        var mc = Minecraft.getInstance();
        var p = event.getEntity();
        if (mc.screen == null && mc.player == p && available(p)
                && Equipment.isEquipment(p.getMainHandItem()) && Equipment.isEquipment(p.getOffhandItem())
                && (Equipment.isSpear(p.getOffhandItem()) || Equipment.isDagger(p.getMainHandItem())))
            PacketDistributor.sendToServer(new Combat.Action(Combat.EXTENDED_ATTACK, ++actionSequence));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!SWINGS.isEmpty()) SWINGS.entrySet().removeIf(entry ->
            entry.getKey().level() != mc.level || !entry.getValue().current(entry.getKey()));
        var p = mc.player;
        if (p == null || mc.screen != null || !p.isAlive() || p.isSpectator()) {
            // Discard queued presses instead of attacking when a menu closes.
            while (dev.theancientsouls.clienthud.ClientKeys.consume(HEAVY)) {}
            while (dev.theancientsouls.clienthud.ClientKeys.consume(DODGE)) {}
            return;
        }
        if (p.isSprinting() && !Combat.sprintAllowed(p)) p.setSprinting(false);
        while (dev.theancientsouls.clienthud.ClientKeys.consume(HEAVY)) PacketDistributor.sendToServer(new Combat.Action(0, ++actionSequence));
        while (dev.theancientsouls.clienthud.ClientKeys.consume(DODGE)) {
            int forward = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
            int right = (mc.options.keyRight.isDown() ? 1 : 0) - (mc.options.keyLeft.isDown() ? 1 : 0);
            int dir = (forward == 0 && right == 0) ? 4 : Math.floorMod((int)Math.round(Math.atan2(right, forward) * 4 / Math.PI), 8);
            PacketDistributor.sendToServer(new Combat.Action(1 + dir, ++actionSequence));
        }
    }
}
