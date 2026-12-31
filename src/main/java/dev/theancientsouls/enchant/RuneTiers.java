package dev.theancientsouls.enchant;

import dev.theancientsouls.workshop.Workshop;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.enchantment.Enchantment;

/** Grade and family are workshop properties. Item identity stays the registry ID plus its exact level. */
public final class RuneTiers {
    public static final String STANDARD = "standard", ADVANCED = "advanced", PINNACLE = "pinnacle";
    public static final int ADVANCED_POWER = 8;

    private RuneTiers() {}

    public static String tier(Holder<Enchantment> key) {
        var rule = Workshop.current().runes().get(key.getRegisteredName());
        return rule == null ? STANDARD : rule.tier();
    }

    public static String family(Holder<Enchantment> key) {
        String id = key.getRegisteredName();
        var rule = Workshop.current().runes().get(id);
        return rule == null || rule.family().isEmpty() ? id : rule.family();
    }

    /** Check two distinct entries. Pairing identical IDs is handled by the station's level rules. */
    public static boolean compatible(Holder<Enchantment> a, Holder<Enchantment> b) {
        if (Slayers.isSlayer(a.getRegisteredName()) && Slayers.isSlayer(b.getRegisteredName())) return false;
        return Enchantment.areCompatible(a,b) && !family(a).equals(family(b));
    }

    public static Component label(Holder<Enchantment> key) {
        return label(tier(key));
    }

    public static Component label(String tier) {
        return Enchanting.text("tier." + tier).copy().withStyle(switch (tier) {
            case ADVANCED -> ChatFormatting.AQUA;
            case PINNACLE -> ChatFormatting.GOLD;
            default -> ChatFormatting.WHITE;
        });
    }

    static int limit(Holder<Enchantment> key, boolean book) {
        // Preserve the old high-level book trade. Higher grades cannot use book-to-book
        // upgrades to evade their workshop limit. Stored levels are never rewritten.
        return book && STANDARD.equals(tier(key)) ? 255 : Enchanting.cap(key);
    }
}
