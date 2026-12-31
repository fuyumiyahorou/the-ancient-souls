package dev.theancientsouls.clienthud;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Explain the cost before summoning and the first use of otherwise unlabelled trophies. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class ExpeditionItemHints {
    private static final String KEY = "tooltip." + MOD_ID + ".expedition.";

    private ExpeditionItemHints() {}

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        if (stack.isEmpty() || stack.has(DataComponents.HIDE_TOOLTIP)
                || stack.has(DataComponents.HIDE_ADDITIONAL_TOOLTIP)) return;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!MOD_ID.equals(id.getNamespace())) return;
        switch (id.getPath()) {
            case "astral_bait" -> {
                event.getToolTip().add(Component.translatable(KEY + "summon", name("entity", "astral_devourer"))
                        .withStyle(ChatFormatting.GOLD));
                event.getToolTip().add(Component.translatable(KEY + "range").withStyle(ChatFormatting.GRAY));
            }
            case "void_scale" -> trophy(event, "void_dragon", "item", "astral_bait");
            case "astral_chitin" -> trophy(event, "astral_devourer", "item", "astral_keel");
            case "abyssal_scute" -> trophy(event, "leviathan", "item", "leviathan_pendant");
            case "ash_crest", "blackrock_crest", "bloodfang_crest", "furnace_crest", "redgold_crest" -> {
                String tribe = id.getPath().substring(0, id.getPath().length() - "_crest".length());
                trophy(event, tribe + "_chief", "enchantment", tribe + "_oath");
            }
        }
    }

    private static Component name(String type, String path) {
        return Component.translatable(type + "." + MOD_ID + "." + path);
    }

    private static void trophy(ItemTooltipEvent event, String source, String type, String result) {
        event.getToolTip().add(Component.translatable(KEY + "source", name("entity", source))
                .withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.translatable(KEY + type, name(type, result))
                .withStyle(ChatFormatting.AQUA));
    }
}
