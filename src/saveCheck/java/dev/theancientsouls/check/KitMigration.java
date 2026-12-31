package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.item.armortrim.*;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Three launches. The first links against the unmodified 0.5.2 release. */
final class KitMigration {
    private static ItemStack build(String name, int wear) {
        var item = Equipment.assemble(Fittings.core(name), new ItemStack(Items.BONE), new ItemStack(Items.LEATHER));
        expect(!item.isEmpty(), "missing " + name);
        item.setDamageValue(wear);
        item.set(DataComponents.CUSTOM_NAME, Component.literal("TAS-" + name));
        return item;
    }

    private static void swap(ServerPlayer p) {
        p.setShiftKeyDown(true);
        try {
            var action = NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND));
            expect(action.isCanceled(), "not handled by the equipment swap");
        } finally {
            p.setShiftKeyDown(false);
        }
    }

    private static void check(ItemStack gear, String core, String original, int wear) {
        var parts = Equipment.parts(gear);
        expect(parts.size() == 3 && parts.getFirst().is(Fittings.core(core).getItem())
            && parts.get(1).is(Items.BONE) && parts.get(2).is(Items.LEATHER) && parts.getFirst().getDamageValue() == wear
            && gear.getDamageValue() == wear && gear.getHoverName().getString().equals("TAS-" + original),
            "lost parts, wear or name " + core);
    }

    static void run(ServerPlayer p, String mode) {
        var access = p.registryAccess();
        var protection = access.registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.PROTECTION);
        var inv = p.getInventory();
        if (mode.equals("kitSeed")) {
            var chest = build("frost_iron_chestplate", 17);
            var parts = Equipment.parts(chest);
            parts.getFirst().enchant(protection, 2);
            p.setItemSlot(EquipmentSlot.CHEST, Equipment.withParts(chest, parts));
            p.setItemSlot(EquipmentSlot.FEET, build("ember_steel_boots", 23));
            var bow = build("crossbow", 9);
            bow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.SPECTRAL_ARROW)));
            p.setItemInHand(InteractionHand.MAIN_HAND, bow);
            inv.setItem(4, build("bow", 12));
            inv.setItem(5, new ItemStack(Items.ELYTRA));
            System.out.println("TAS_CHECK_KIT_SEED named armor, protection II, charged spectral arrow, bow, elytra");
            return;
        }
        var crossbow = p.getMainHandItem();
        check(crossbow, "crossbow", "crossbow", 9);
        var ammo = crossbow.get(DataComponents.CHARGED_PROJECTILES);
        expect(ammo != null && ammo.getItems().size() == 1 && ammo.contains(Items.SPECTRAL_ARROW), "loaded arrow");
        check(p.getItemBySlot(EquipmentSlot.FEET), "ember_steel_boots", "ember_steel_boots", 23);
        check(inv.getItem(4), "bow", "bow", 12);
        expect(inv.getItem(5).is(Items.ELYTRA), "elytra");
        var chest = p.getItemBySlot(EquipmentSlot.CHEST);
        if (mode.equals("kitAdopt")) {
            check(chest, "frost_iron_chestplate", "frost_iron_chestplate", 17);
            expect(chest.getEnchantments().getLevel(protection) == 2, "lost protection");
            var replacement = Fittings.core("steel_crossbow");
            p.setItemInHand(InteractionHand.OFF_HAND, replacement);
            swap(p);
            expect(p.getMainHandItem() == crossbow && p.getOffhandItem() == replacement &&
                CrossbowItem.isCharged(crossbow), "loaded crossbow changed on rejected swap");
            inv.setItem(6, replacement);
            p.setItemInHand(InteractionHand.OFF_HAND, Fittings.core("steel_chestplate"));
            chest.set(DataComponents.TRIM, new ArmorTrim(
                access.registryOrThrow(Registries.TRIM_MATERIAL).getHolderOrThrow(TrimMaterials.GOLD),
                access.registryOrThrow(Registries.TRIM_PATTERN).getHolderOrThrow(TrimPatterns.SENTRY), true));
            p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.MAIN_HAND, chest);
            swap(p);
            p.setItemSlot(EquipmentSlot.CHEST, p.getMainHandItem());
            p.setItemInHand(InteractionHand.MAIN_HAND, crossbow);
            chest = p.getItemBySlot(EquipmentSlot.CHEST);
        }
        check(chest, "steel_chestplate", "frost_iron_chestplate", 0);
        var plate = p.getOffhandItem();
        expect(!chest.has(DataComponents.TRIM) && chest.getEnchantments().isEmpty() &&
            plate.is(Fittings.core("frost_iron_chestplate").getItem()) && plate.getDamageValue() == 17
            && plate.getEnchantments().getLevel(protection) == 2 && plate.has(DataComponents.TRIM)
            && inv.getItem(6).is(Fittings.core("steel_crossbow").getItem()), "lost or duplicated trim, part or enchant");
        var restored = Equipment.assemble(plate, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        var trim = restored.get(DataComponents.TRIM);
        expect(trim != null && trim.material().is(TrimMaterials.GOLD) && trim.pattern().is(TrimPatterns.SENTRY)
            && restored.getEnchantments().getLevel(protection) == 2 && restored.getDamageValue() == 17,
            "trim, wear, enchant lost on assembly");
        System.out.println("TAS_CHECK_KIT_PERSIST " + mode + " steel plate, previous trim and protection, crossbow, arrow, bow and elytra");
    }
}
