package dev.theancientsouls.equipment;

import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** The part, not its current host, determines the effect of the third honing path. */
public enum Specialization {
    SPEED, MINING, ARMOR, SHIELD, SHOT, REPAIR;

    public static Specialization of(ItemStack part) {
        if (part.getItem() instanceof Equipment.Part head && !Equipment.isGuard(part))
            return head.kind.equals("pickaxe") ? MINING : SPEED;
        var template=Fittings.template(part);
        if (template==null) return REPAIR;
        return switch(template) {
            case SHOVEL, HOE, SHEARS -> MINING;
            case BOW, CROSSBOW -> SHOT;
            case HELMET, CHESTPLATE, LEGGINGS, BOOTS -> ARMOR;
            case SHIELD -> SHIELD;
            default -> REPAIR;
        };
    }

    public int points(ItemStack part) {
        return of(part)==this && !Equipment.inactive(part) ? Honing.specialty(part) : 0;
    }

    private int active(ItemStack gear) {
        if (!Equipment.isEquipment(gear) || Equipment.broken(gear)) return 0;
        var parts=Equipment.parts(gear);
        return parts.isEmpty() ? 0 : points(parts.getFirst());
    }

    public static float mining(ItemStack gear) { return 1 + .08f * MINING.active(gear); }
    public static float guard(ItemStack gear) { return 1 - .08f * SHIELD.active(gear); }
    public static float velocity(ItemStack gear) { return 1 + .04f * SHOT.active(gear); }

    public Component description(int ranks) {
        String gain=switch(this) {
            case SPEED -> String.format(Locale.ROOT,"+%.2f",.08*ranks);
            case ARMOR -> "+"+(.5*ranks);
            case SHIELD -> "−"+(8*ranks)+"%";
            case SHOT -> "+"+(4*ranks)+"%";
            case MINING, REPAIR -> "+"+(8*ranks)+"%";
        };
        return Component.translatable("honing.the_ancient_souls.special_"+name().toLowerCase(Locale.ROOT),gain);
    }
}
