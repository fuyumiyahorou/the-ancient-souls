package dev.theancientsouls.equipment;

import dev.theancientsouls.clienthud.KeyCaps;
import dev.theancientsouls.materials.GearReadout;
import com.mojang.datafixers.util.Either;
import java.util.ArrayList;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.minecraft.client.Minecraft;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Fold only our own translated explanations, after tooltip queries and before NeoForge wraps lines. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class GearTooltip {
    private static final String TIP = "tooltip." + MOD_ID + ".";
    private static final String RUNE = "runes." + MOD_ID + ".tier.";
    private static final String HONING = "honing." + MOD_ID + ".";
    private static final String FITTING = "fitting." + MOD_ID + ".";
    private static final String TRAIT = "trait." + MOD_ID + ".";
    private static final String EXTRA = "assembly." + MOD_ID + ".extra";

    private GearTooltip() {}

    public static boolean applies(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(Items.ENCHANTED_BOOK) || stack.isEnchanted()
                || BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals(MOD_ID)
                || Equipment.isEquipment(stack) || Equipment.isBinding(stack)
                || Equipment.isHandle(stack) || Equipment.isHead(stack));
    }

    private static Component note(String key,Object... args) {
        return Component.translatable(TIP+"compact_"+key,args).withStyle(ChatFormatting.GRAY);
    }

    private static boolean extra(String key) {
        return key.startsWith(TIP) || key.startsWith(HONING) || key.startsWith(TRAIT)
                || key.equals(RUNE+"detail") || key.equals(EXTRA) || key.startsWith(FITTING)
                || key.startsWith("patch."+MOD_ID+".");
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void gather(RenderTooltipEvent.GatherComponents event) {
        var stack = event.getItemStack();
        var lines = event.getTooltipElements();
        if (lines.isEmpty() || !applies(stack)) return;
        boolean hidden = stack.has(DataComponents.HIDE_TOOLTIP) || stack.has(DataComponents.HIDE_ADDITIONAL_TOOLTIP);
        boolean full = !hidden && Screen.hasShiftDown();
        boolean equipped = Equipment.isEquipment(stack);
        boolean product = equipped && !Equipment.parts(stack).isEmpty();
        boolean baseLabel = false;
        var urgent = new ArrayList<Either<FormattedText,TooltipComponent>>();
        boolean foldedWear = false;
        int set = -1, traits = 0, fittings = 0, weakest = 100, folded = 0;
        int[] tiers = new int[3];
        var visible = new ArrayList<Either<FormattedText,TooltipComponent>>(lines.size());
        for (var line : lines) {
            if (!hidden && product && !baseLabel && !Equipment.broken(stack)
                    && line.left().orElse(null) instanceof Component header
                    && header.getContents() instanceof TranslatableContents contents
                    && contents.getKey().startsWith("item.modifiers.")) {
                visible.add(Either.left(Component.translatable("gear.the_ancient_souls.base")
                        .withStyle(ChatFormatting.YELLOW)));
                baseLabel = true;
            }
            if (!(line.left().orElse(null) instanceof Component c)
                    || !(c.getContents() instanceof TranslatableContents tr) || !extra(tr.getKey())) {
                visible.add(line);
                continue;
            }
            if (hidden) continue;
            String key = tr.getKey();
            Object[] args = tr.getArgs();
            if (product) {
                // Replace only our own obsolete summaries. Vanilla modifiers, third-party
                // text and image components remain in their original relative order.
                if (switch (key) {
                    case TIP+"gear_level", TIP+"parts", TIP+"gear_broken", TIP+"grip_broken",
                         TIP+"haft_broken", TIP+"shield_profile", EXTRA -> true;
                    default -> false;
                }) continue;
                if (key.equals(TIP+"guard_block") && Minecraft.getInstance().player != null
                        && !Minecraft.getInstance().player.getOffhandItem().isEmpty()) continue;
                if (key.equals(TIP+"gear_swap")) {
                    visible.add(Either.left(c.copy().withStyle(ChatFormatting.GRAY)));
                    continue;
                }
                if (key.equals(TIP+"fitting_broken") || key.endsWith("_disabled")
                        || key.equals(TIP+"local_armor_connector_broken")
                        || key.equals(TIP+"local_armor_current") || key.equals(TIP+"local_armor_base")
                        || key.equals(HONING+"detach") || key.equals(HONING+"table_hint")) {
                    urgent.add(line);
                    continue;
                }
                if (!full && (key.equals(TIP+"grip_weight") || key.equals(TIP+"local_armor_connector")
                        || key.equals(HONING+"progress") || key.equals(HONING+"mastered")
                        || key.equals(HONING+"quick") || key.equals(HONING+"choose")
                        || key.equals(HONING+"specialized") || key.startsWith(TRAIT))) {
                    folded++;
                    continue;
                }
            }
            if (key.equals(TIP+"local_armor_set") && args.length == 2 && args[0] instanceof Component material
                    && args[1] instanceof Integer count && count >= 0 && count <= 4) {
                set = count;
                if (!full) {
                    visible.add(Either.left(LocalArmorTooltip.progress(material,count)));
                    continue;
                }
            }
            if (full) {
                visible.add(line);
                continue;
            }
            boolean fold = switch (key) {
                case TIP+"local_armor_bonus", TIP+"local_armor_royal" -> set >= 0 && args.length == 2
                        && args[0] instanceof Integer tier && tier != (set == 4 ? 4 : set >= 2 ? 2 : 0);
                case TIP+"local_armor_parts", TIP+"local_armor_impact", TIP+"local_armor_knockback",
                     TIP+"local_armor_blast", HONING+"benefits", FITTING+"benefits",
                     HONING+"bonuses", FITTING+"bonuses", HONING+"reinforce", HONING+"reinforce_fitting" -> true;
                case TIP+"fitting_wear" -> {
                    if (!equipped || args.length != 3 || !(args[1] instanceof Integer remaining)
                            || !(args[2] instanceof Integer max) || max <= 0 || remaining <= 0) yield false;
                    int percent = (int)(100L*remaining/max);
                    weakest = Math.min(weakest,percent);
                    fittings++;
                    if (5L*remaining <= max) {
                        urgent.add(line);
                        yield true;
                    }
                    foldedWear = true;
                    yield true;
                }
                case RUNE+"detail" -> {
                    if (args.length != 4 || !(args[0] instanceof Component tier)
                            || !(tier.getContents() instanceof TranslatableContents label)) yield false;
                    int index = switch (label.getKey()) {
                        case RUNE+"standard" -> 0;
                        case RUNE+"advanced" -> 1;
                        case RUNE+"pinnacle" -> 2;
                        default -> -1;
                    };
                    if (index >= 0) tiers[index]++;
                    yield index >= 0;
                }
                default -> key.startsWith(TRAIT) && ++traits > 1;
            };
            if (fold) folded++;
            else visible.add(line);
        }
        if (!hidden && folded == 0 && !product) return;
        if (!hidden) {
            int insert = Math.min(1,visible.size());
            if (product) {
                var facts = GearReadout.describe(stack,Minecraft.getInstance().player,full);
                for (var fact : facts) visible.add(insert++,Either.left(fact));
            }
            visible.addAll(insert,urgent);
            insert += urgent.size();
            if (tiers[0]+tiers[1]+tiers[2] > 0) visible.add(insert++,Either.left(tierSummary(tiers)));
            if (foldedWear) visible.add(insert++,Either.left(note("wear",fittings,weakest)));
            if (!full && (folded > 0 || product))
                visible.add(insert,Either.left(note("expand",KeyCaps.fixed("shift"))));
        }
        lines.clear();
        lines.addAll(visible);
    }

    private static Component tierSummary(int[] tiers) {
        var result = Component.empty();
        for (int i=0;i<tiers.length;i++) {
            if (tiers[i] == 0) continue;
            if (!result.getSiblings().isEmpty()) result.append(" · ");
            String name = i == 0 ? "standard" : i == 1 ? "advanced" : "pinnacle";
            result.append(Component.translatable(RUNE+name).append(" ×"+tiers[i])
                    .withStyle(i == 0 ? ChatFormatting.WHITE : i == 1 ? ChatFormatting.AQUA : ChatFormatting.GOLD));
        }
        return result;
    }
}
