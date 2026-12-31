package dev.theancientsouls.clienthud;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.guide.Milestone;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The first plate is an annotated route. Other plates use actual recipes or assembly templates. */
final class GuidePhase {
    private final Milestone node;
    private final List<ItemStack> symbols;

    GuidePhase(Milestone node) {
        this.node = node;
        symbols = ids(node).stream().map(GuidePhase::stack).toList();
    }

    private static List<String> ids(Milestone node) {
        return switch (node) {
            case STAGES -> List.of("minecraft:clock", "minecraft:nether_star", "minecraft:compass");
            case CREDIT -> List.of("minecraft:player_head", "minecraft:iron_sword", "minecraft:dragon_head");
            case AFFINITIES -> List.of("minecraft:book", "minecraft:zombie_head", "minecraft:spider_eye");
            case SLAYERS -> List.of("minecraft:enchanted_book", "minecraft:anvil", "minecraft:diamond_sword");
            case SEVEN_ORES -> List.of("prospecting_rod", "minecraft:diamond_pickaxe", "ancient_fragment");
            case WINGSITES -> List.of("spire_seal", "minecraft:lodestone", "tide_pearl");
            case BLOOD_MOON -> List.of("minecraft:red_bed", "base_waystone", "minecraft:shield");
            case LOCAL_EVENTS -> List.of("minecraft:campfire", "minecraft:magma_cream", "minecraft:chorus_fruit");
            case SIEGE -> List.of("illager_general_mark", "minecraft:bell", "minecraft:crossbow");
            case WAR_KING -> List.of("regal_ingot", "minecraft:totem_of_undying", "earth_soul_seal");
            case TRIBES -> List.of("redgold_crest", "minecraft:golden_boots", "minecraft:gold_ingot");
            case GOLD_COURT -> List.of("royal_ingot", "royal_axe_head", "infernal_soul_seal");
            case MARSHAL -> List.of("marshal_sigil", "minecraft:bone", "infernal_charm");
            case TOMBS -> List.of("immortal_compass", "wither_marrow", "sepulchral_ingot");
            case OUTER -> List.of("void_scale", "minecraft:carved_pumpkin", "parallax_shard");
            case DRAGON -> List.of("astral_bait", "minecraft:end_crystal", "astral_chitin");
            case HUNTERS -> List.of("minecraft:cod", "minecraft:rabbit_hide", "minecraft:potion");
            case INFERNAL -> List.of("minecraft:bone", "minecraft:magma_block", "minecraft:blaze_powder");
            case EAST -> List.of("phoenix_plume", "minecraft:sunflower", "tiger_whisker");
            case WEST -> List.of("hydra_fang", "cockatrice_iris", "abyssal_scute");
            case ELDER_DRAKES -> List.of("cataclysm_heart", "permafrost_heart", "tempest_heart");
            case KING_HEADS -> List.of("triune_scale", "minecraft:map", "triune_pendant");
            case TAMING -> List.of("minecraft:rabbit", "minecraft:feather", "minecraft:saddle");
            case FLIGHT -> List.of("minecraft:saddle", "minecraft:feather", "minecraft:stick");
            case BLUEPRINTS -> List.of("assembly_table", "iron_spear_head", "iron_dagger_blade");
            case FITTINGS -> List.of("core_iron_helmet", "core_bow", "core_crossbow");
            case REGALIA -> List.of("core_royal_chestplate", "core_regal_chestplate", "mesh_lining");
            case GREATER_RUNES -> List.of("enchantment_ledger", "minecraft:bookshelf", "minecraft:grindstone");
            case RELICS -> List.of("warden_fork", "marrow_casket", "void_mirror");
            case CROPS -> List.of("radish_seeds", "minecraft:farmland", "cabbage");
            case DISHES -> List.of("heart_pie", "minecraft:campfire", "cabbage_wrap");
            case VITALITY -> List.of("life_essence", "potential_crystal", "ancient_life_core");
            case SEALS -> List.of("earth_soul_seal", "infernal_soul_seal", "void_soul_seal");
            case ARCHIVE -> List.of("minecraft:echo_shard", "minecraft:anvil", "minecraft:chiseled_deepslate");
            case GATE -> List.of("minecraft:reinforced_deepslate", "earth_soul_seal", "minecraft:ender_pearl");
            case DARK_MAP -> List.of("minecraft:map", "minecraft:recovery_compass", "minecraft:compass");
            case VANGUARD -> List.of("ironwall_badge", "pale_chime", "broken_diadem");
            case REARGUARD -> List.of("oath_shard", "astral_arrow", "nameless_mask");
            case FRAGMENT -> List.of("soul_prism", "minecraft:arrow", "minecraft:feather");
            case FINALE -> List.of("fragment_pendant", "soul_prism", "minecraft:enchanted_book");
            default -> throw new IllegalArgumentException(node.name());
        };
    }

    static ItemStack icon(Milestone node) { return stack(ids(node).getFirst()); }

    private static ItemStack stack(String id) {
        var key = id.contains(":") ? ResourceLocation.parse(id) : ResourceLocation.fromNamespaceAndPath(MOD_ID, id);
        return BuiltInRegistries.ITEM.get(key).getDefaultInstance();
    }

    static void fit(GuiGraphics g, Font font, String text, int center, int y, int available, int color) {
        int width = font.width(text);
        if (width <= available) {
            Panels.centered(g, font, text, center, y, available, color);
            return;
        }
        float scale = (float)available / width;
        g.pose().pushPose();
        g.pose().translate(center, y + (1 - scale) * 4, 0);
        g.pose().scale(scale, scale, 1);
        g.drawCenteredString(font, text, 0, 0, color);
        g.pose().popPose();
    }

    void render(GuiGraphics g, Font font, int x, int y, int width, int count) {
        if (node == Milestone.AFFINITIES || node == Milestone.SLAYERS) {
            int ox = x + (width - 104) / 2;
            HudIcons.draw(g, "bestiary", ox, y, 12);
            for (var affinity : Affinity.values())
                HudIcons.draw(g, "aff_" + affinity.name().toLowerCase(Locale.ROOT),
                        ox + 13 * (1 + affinity.ordinal()), y, 12);
        } else {
            String title = Component.translatable("guide." + MOD_ID + ".route").getString();
            if (count > 1) title += "  1/" + count;
            fit(g, font, title, x + width / 2, y + 2, width - 2, Panels.AQUA);
        }
        for (int i = 0; i < symbols.size(); i++) {
            int row = y + 14 + 23 * i;
            if (i > 0) {
                g.vLine(x + 10, row - 7, row - 1, 0xffc0b389);
                g.hLine(x + 8, x + 12, row - 4, 0xffc0b389);
                g.hLine(x + 9, x + 11, row - 3, 0xffc0b389);
            }
            g.renderItem(symbols.get(i), x + 2, row);
            String label = Component.translatable("guide." + MOD_ID + "." + node.key() + ".flow." + i).getString();
            fit(g, font, label, x + (width + 20) / 2, row + 4, width - 22, i == 2 ? Panels.GOLD : 0xffffff);
        }
    }
}
