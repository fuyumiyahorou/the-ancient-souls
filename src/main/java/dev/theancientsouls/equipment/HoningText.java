package dev.theancientsouls.equipment;

import dev.theancientsouls.accessories.Accessories;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static dev.theancientsouls.equipment.Honing.Improvement;

/** Display only. Keep the stored counters, the selected service and the settlement independent. */
public final class HoningText {
    private HoningText() {}

    private static MutableComponent text(String id, Object... args) {
        return Component.translatable("honing."+Equipment.MOD+"."+id,args);
    }

    // The same axe blade has no mining contribution in the second slot.
    private static String property(ItemStack part, boolean secondary) {
        if (Equipment.isGuard(part)) return "guard";
        if (Specialization.of(part)==Specialization.SHOT) return "arrow";
        if (!(part.getItem() instanceof Equipment.Part head)) return "life";
        if (secondary) return "second";
        return switch (head.kind) {
            case "axe", "pickaxe" -> "tool";
            default -> "attack";
        };
    }

    public static Component name(ItemStack part, Improvement choice, boolean secondary) {
        if (Accessories.capacity(part)>0)
            return choice==Improvement.REINFORCE ? text("name_expand") : Component.empty();
        String id=switch (choice) {
            case REINFORCE -> "forge";
            case KEEN -> part.isEmpty() ? "first" : property(part,secondary);
            case RESILIENT -> "save";
            case SPECIALIZE -> part.isEmpty() ? "third" : Specialization.of(part).name().toLowerCase(Locale.ROOT);
        };
        return text("name_"+id);
    }

    public static Component gain(ItemStack part, Improvement choice, boolean secondary) {
        String id=property(part,secondary);
        return switch (choice) {
            case REINFORCE -> text("forge_"+id);
            case KEEN -> text("gain_"+id);
            case RESILIENT -> text("wear_gain");
            case SPECIALIZE -> Specialization.of(part).description(1);
        };
    }

    static Component benefits(ItemStack part, int bonus, int save) {
        var value=text("bonus_"+property(part,false),bonus);
        return text("benefits",value,save);
    }

    public static Component success(ItemStack part, Improvement choice, boolean secondary) {
        if (choice==Improvement.REINFORCE) return text("forged",part.getHoverName(),Honing.rank(part)+1);
        return text("trained",name(part,choice,secondary),Honing.choices(part)+1);
    }

    /** Show the fee and next effect even while locked. The quote remains authoritative. */
    public static List<Component> explain(Player player, ItemStack part, Improvement choice, boolean secondary) {
        var rows=new ArrayList<Component>();
        rows.add(text("path",part.getHoverName(),name(part,choice,secondary)).withStyle(ChatFormatting.GOLD));
        rows.add(gain(part,choice,secondary).copy().withStyle(ChatFormatting.AQUA));
        var growth=Honing.read(part);
        if (choice==Improvement.REINFORCE) {
            if (growth.cost()==0) rows.add(text("max").withStyle(ChatFormatting.YELLOW));
            else if (Honing.supply(part)==Items.AIR) rows.add(text("unavailable").withStyle(ChatFormatting.RED));
            else rows.add(text("payment",Honing.supply(part).getDescription(),growth.cost(),growth.reinforcement()+1));
            rows.add(text("independent").withStyle(ChatFormatting.GRAY));
        } else {
            int chosen=Honing.choices(part);
            if (chosen>=3) rows.add(text("full").withStyle(ChatFormatting.YELLOW));
            else rows.add(text("spend",chosen+1,growth.practice(),growth.target())
                    .withStyle(growth.ready()?ChatFormatting.GREEN:ChatFormatting.YELLOW));
            rows.add(text("permanent").withStyle(ChatFormatting.GOLD));
        }
        if (choice==Improvement.SPECIALIZE && Specialization.of(part)==Specialization.REPAIR) {
            int before=AnvilRepairs.rate(player,part);
            int after=Honing.choices(part)>=3 ? before : Math.min(100,before+8);
            rows.add(text("repair_rate",before,after));
        }
        if (choice==Improvement.KEEN || choice==Improvement.REINFORCE) {
            String id=property(part,secondary);
            if (!id.equals("life")) rows.add(text("scope_"+id));
            if (!id.equals("arrow")) rows.add(text("scaling").withStyle(ChatFormatting.GRAY));
        }
        if (choice==Improvement.RESILIENT) rows.add(text("only_part"));
        if (choice==Improvement.SPECIALIZE && Specialization.of(part)==Specialization.ARMOR)
            rows.add(text("armor_scale"));
        if (Equipment.inactive(part)) rows.add(text("broken").withStyle(ChatFormatting.RED));
        return rows;
    }
}
