package dev.theancientsouls.equipment;

import dev.theancientsouls.materials.Materials;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ArmorItem.Type;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Worn material and local defense. Fittings owns the persistent core and product IDs. */
public final class KitArmor {
    private static final DeferredRegister<ArmorMaterial> MATERIALS =
        DeferredRegister.create(Registries.ARMOR_MATERIAL, Equipment.MOD);
    private static final Map<String, Holder<ArmorMaterial>> BY_ID = new HashMap<>();

    private KitArmor() {}

    public static void register(IEventBus bus) {
        // Helmet, chestplate, leggings, boots, toughness and enchantability.
        define("copper", () -> Items.COPPER_INGOT, SoundEvents.ARMOR_EQUIP_CHAIN, 1, 4, 3, 1, 0, 12);
        define("bronze", Materials.BRONZE_INGOT, SoundEvents.ARMOR_EQUIP_IRON, 2, 5, 4, 2, 0, 10);
        define("rock_shell", KitArmor::shell, SoundEvents.ARMOR_EQUIP_IRON, 2, 5, 4, 2, 1.5F, 8);
        define("steel", Materials.STEEL_INGOT, SoundEvents.ARMOR_EQUIP_IRON, 2, 7, 5, 2, 1, 9);
        define("frost_iron", Materials.FROST_IRON_INGOT, SoundEvents.ARMOR_EQUIP_DIAMOND, 3, 7, 6, 2, 1, 14);
        define("ember_steel", Materials.EMBER_STEEL_INGOT, SoundEvents.ARMOR_EQUIP_NETHERITE, 3, 8, 6, 3, 1.5F, 12);
        define("violet_steel", Materials.VIOLET_STEEL_INGOT, SoundEvents.ARMOR_EQUIP_NETHERITE, 3, 8, 6, 3, 1.5F, 12);
        define("dark_steel", Materials.DARK_STEEL_INGOT, SoundEvents.ARMOR_EQUIP_NETHERITE, 3, 9, 6, 3, 1.75F, 12);
        define("white_gold", Materials.WHITE_GOLD_INGOT, SoundEvents.ARMOR_EQUIP_NETHERITE, 4, 10, 8, 4, 3F, 16);
        define("red_gold", Materials.RED_GOLD_INGOT, SoundEvents.ARMOR_EQUIP_NETHERITE, 4, 10, 8, 4, 3F, 16);
        define("violet_gold", Materials.VIOLET_GOLD_INGOT, SoundEvents.ARMOR_EQUIP_NETHERITE, 4, 10, 8, 4, 3F, 16);
        define("dark_gold", Materials.DARK_GOLD_INGOT, SoundEvents.ARMOR_EQUIP_NETHERITE, 4, 11, 8, 4, 3.5F, 16);
        define("royal", dev.theancientsouls.golden.gear.RoyalGear.INGOT, SoundEvents.ARMOR_EQUIP_NETHERITE, 5, 13, 10, 5, 4.5F, 18);
        define("regal", dev.theancientsouls.illager.rewards.IllagerRewards.INGOT, SoundEvents.ARMOR_EQUIP_NETHERITE, 5, 12, 9, 5, 4F, 20);
        MATERIALS.register(bus);
    }

    private static void define(String id, Supplier<Item> ingot, Holder<SoundEvent> sound,
                               int helmet, int chest, int legs, int boots, float toughness, int enchantability) {
        var defense = Map.of(Type.HELMET, helmet, Type.CHESTPLATE, chest, Type.LEGGINGS, legs,
            Type.BOOTS, boots, Type.BODY, 0);
        // ArmorItem supplies one vanilla knockback modifier per slot. Do not multiply it again on hit.
        float resistance = id.equals("rock_shell") ? 0.1f : toughness * 0.03f;
        BY_ID.put(id, MATERIALS.register(id, key -> new ArmorMaterial(defense, enchantability, sound,
            () -> Ingredient.of(ingot.get()), List.of(new ArmorMaterial.Layer(key)), toughness, resistance)));
    }

    static Item shell() {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Equipment.MOD, "rock_shell"));
    }

    /** Per plate, before vanilla Blast Protection and the entity attribute's own cap. */
    static double blastResistance(ItemStack stack) {
        if (!(stack.getItem() instanceof ArmorItem armor) || !Fittings.fitted(stack)
                || Equipment.broken(stack)) return 0;
        return blastResistance(armor, ArmorSets.piece(stack));
    }

    static double blastResistance(ArmorItem armor, ArmorSets.Piece piece) {
        if (!piece.active()) return 0;
        double base = piece.material().equals("rock_shell") ? .125
                : armor.getToughness() >= 2.5F ? .075 : armor.getToughness() >= 1.5F ? .05 : 0;
        return base + piece.knockbackBonus();
    }

    public static Holder<ArmorMaterial> material(String id) {
        return Objects.requireNonNull(BY_ID.get(id), "Unknown armor material " + id);
    }
}
