package dev.theancientsouls.equipment;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;

/** Slot-scoped transient modifiers automatically follow equip, repair and removal. */
@EventBusSubscriber(modid = MOD_ID)
public final class BlastArmor {
    private BlastArmor() {}

    @SubscribeEvent
    public static void attributes(ItemAttributeModifierEvent event) {
        var stack = event.getItemStack();
        if (!(stack.getItem() instanceof ArmorItem armor)) return;
        var plate = ArmorSets.piece(stack);
        double resistance = KitArmor.blastResistance(armor, plate);
        if (resistance == 0) return;
        var slot = armor.getEquipmentSlot();
        if (plate.knockbackBonus() > 0) {
            var weight = ResourceLocation.fromNamespaceAndPath(MOD_ID, "heavy_plate/" + slot.getName());
            event.addModifier(Attributes.KNOCKBACK_RESISTANCE,
                    new AttributeModifier(weight, plate.knockbackBonus(), AttributeModifier.Operation.ADD_VALUE),
                    EquipmentSlotGroup.bySlot(slot));
        }
        var id = ResourceLocation.fromNamespaceAndPath(MOD_ID, "blast_plate/" + slot.getName());
        event.addModifier(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE,
                new AttributeModifier(id, resistance, AttributeModifier.Operation.ADD_VALUE),
                EquipmentSlotGroup.bySlot(slot));
    }
}
