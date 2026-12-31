package dev.theancientsouls.equipment;

import java.math.BigDecimal;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The armor calculation is shared with combat; these lines only explain its current result. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class LocalArmorTooltip {
    private LocalArmorTooltip() {}

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("tooltip." + MOD_ID + ".local_armor_" + key, args);
    }

    /** The mark between pairs separates the two thresholds. Only one tier is active at a time. */
    static Component progress(Component material, int count) {
        var marks = Component.empty();
        for (int i = 1; i <= 4; i++) {
            if (i == 3) marks.append(" ");
            marks.append(Component.literal(i <= count ? "■" : "□").withStyle(i > count ? ChatFormatting.GRAY
                    : count >= (i <= 2 ? 2 : 4) ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
        }
        var goal = count == 4 ? text("full") : text("next", count < 2 ? 2 : 4);
        return text("track",material,marks,count,goal).withStyle(ChatFormatting.GOLD);
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        if (!Fittings.fitted(stack) || !(stack.getItem() instanceof ArmorItem armor)
                || EquipmentEvents.installedParts(stack).getSlots() != 3) return;

        var wearer = event.getEntity();
        var result = LocalArmor.describe(wearer, stack, armor.getEquipmentSlot());
        var lines = event.getToolTip();
        var piece = ArmorSets.piece(stack);
        if (!piece.material().isEmpty()) {
            var details = new java.util.ArrayList<Component>();
            describeSet(details,piece,wearer);
            var connector = EquipmentEvents.installedParts(stack).getStackInSlot(1);
            if (piece.active()) details.add(1, piece.frameActive()
                    ? text("connector", dev.theancientsouls.traits.MaterialTraits.connectorProtection(connector))
                        .withStyle(ChatFormatting.GRAY)
                    : text("connector_broken").withStyle(ChatFormatting.RED));
            lines.addAll(Math.min(1,lines.size()),details);
        }
        lines.add(text("parts", result.plate(), result.lining()).withStyle(ChatFormatting.GRAY));
        String percent = BigDecimal.valueOf(Math.round(result.reduction() * 10000F), 2)
            .stripTrailingZeros().toPlainString();
        if (wearer == null) lines.add(text("base", percent).withStyle(ChatFormatting.AQUA));
        else lines.add(text("current", percent, result.efficiency()).withStyle(ChatFormatting.AQUA));
        if (!result.coreBroken()) {
            lines.add(text("impact", Math.round(result.toughness() * 100) / 100f,
                Math.round(result.reduction(10, false) * 1000) / 10f).withStyle(ChatFormatting.GRAY));
            if (result.knockback() > 0)
                lines.add(text("knockback", Math.round(result.knockback() * 10000) / 100f).withStyle(ChatFormatting.GRAY));
            double blast = KitArmor.blastResistance(stack);
            if (blast > 0) lines.add(text("blast", Math.round(blast * 1000) / 10f).withStyle(ChatFormatting.GRAY));
            if (result.shell()) lines.add(text("shell").withStyle(ChatFormatting.GOLD));
        }

        if (result.coreBroken())
            lines.add(text("core_disabled").withStyle(ChatFormatting.RED));
        else if (result.liningBroken())
            lines.add(text("lining_disabled").withStyle(ChatFormatting.DARK_RED));
    }

    private static void describeSet(java.util.List<Component> lines, ArmorSets.Piece piece, Player wearer) {
        var weight = text(piece.heavy() ? "heavy" : "light");
        if (!piece.active()) weight.append(text("inactive"));
        else {
            int delta = piece.dodgeDelta();
            weight.append(text("dodge",delta > 0 ? "+"+delta : delta));
            if (piece.toughnessBonus()>0) weight.append(text("tough",piece.toughnessBonus()));
        }
        lines.add(weight.withStyle(piece.active() ? ChatFormatting.AQUA : ChatFormatting.RED));
        describeMaterial(lines,piece.material(),wearer);
    }

    public static void describeMaterial(java.util.List<Component> lines, String id, Player wearer) {
        var kind=ArmorSets.goldKind(id);
        if (kind==ArmorSets.GoldKind.PURE) lines.add(text("gold").withStyle(ChatFormatting.YELLOW));
        if (kind==ArmorSets.GoldKind.ALLOY) lines.add(text("alloy").withStyle(ChatFormatting.GRAY));
        boolean royal=kind==ArmorSets.GoldKind.ROYAL;
        if (!royal && ArmorSets.bonus(id,2)==0) {
            lines.add(text("single").withStyle(ChatFormatting.GRAY));
            return;
        }
        var worn = wearer==null ? null : ArmorSets.inspect(wearer);
        int count = worn==null ? 0 : worn.count(id);
        int active = worn==null ? 0 : worn.tier(id);
        var material = Component.translatable("workshop." + MOD_ID + ".material." + id);
        lines.add(text("set",material,count).withStyle(ChatFormatting.GOLD));
        for (int tier : new int[]{2,4}) {
            var bonus = ArmorSets.benefit(id,tier);
            var row = royal ? text("royal",tier,dev.theancientsouls.golden.gear.RoyalGear.percent(tier))
                    : text("bonus",tier,bonus.life());
            if (bonus.dodgeDelta()!=0) row.append(text("dodge",bonus.dodgeDelta()));
            if (bonus.toughness()>0) row.append(text("tough",bonus.toughness()));
            if (active==tier) row.append(text("active"));
            lines.add(row.withStyle(tier==active ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        }
    }
}
