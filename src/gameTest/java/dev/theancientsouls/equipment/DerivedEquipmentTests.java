package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DerivedEquipmentTests {
    private static final List<String> NEW = List.of("violet_steel", "dark_steel", "white_gold", "red_gold",
            "violet_gold", "dark_gold", "hardwood", "ebony", "royal", "regal");
    private static final List<String> STEELS = List.of("frost_iron", "ember_steel", "violet_steel", "dark_steel");
    private static final List<String> GOLDS = List.of("white_gold", "red_gold", "violet_gold", "dark_gold");

    private static Equipment.Material stats(String name) {
        return Equipment.materials().stream().filter(m -> m.name().equals(name)).findFirst().orElseThrow();
    }

    private static ItemStack assembled(ItemStack head) {
        return Equipment.assemble(head, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    private static void repair(GameTestHelper test, ItemStack part, Item supply, int grade) {
        test.assertTrue(!part.isEmpty() && Honing.supply(part) == supply && PartGrades.grade(part) == grade,
                "missing supply or grade for " + part);
        var damaged = part.copy();
        damaged.setDamageValue(damaged.getMaxDamage());
        var options = AnvilRepairs.options(damaged, new ItemStack(supply, 2));
        var restored = part.copy();
        restored.remove(DataComponents.REPAIR_COST);
        test.assertTrue(options.size() == 1 && options.getFirst().units() == 2
                && ItemStack.matches(restored, options.getFirst().result()) && Equipment.inactive(damaged),
                "repair did not restore the exact part " + part);
    }

    @GameTest(template = "empty", batch = "derived_gear")
    public static void materialHeadsAndGuards(GameTestHelper test) {
        test.assertTrue(Equipment.materials().stream().skip(12).map(Equipment.Material::name).toList().equals(NEW),
                "material finish order changed");
        List<Item> supplies = List.of(Materials.VIOLET_STEEL_INGOT.get(), Materials.DARK_STEEL_INGOT.get(),
                Materials.WHITE_GOLD_INGOT.get(), Materials.RED_GOLD_INGOT.get(), Materials.VIOLET_GOLD_INGOT.get(),
                Materials.DARK_GOLD_INGOT.get(), Materials.HARDWOOD.get(), Materials.EBONY.get(),
                dev.theancientsouls.golden.gear.RoyalGear.INGOT.get(),
                dev.theancientsouls.illager.rewards.IllagerRewards.INGOT.get());
        for (int i = 0; i < NEW.size(); i++) {
            var name = NEW.get(i);
            int grade = switch (name) {
                case "hardwood" -> 3;
                case "ebony" -> 6;
                case "royal", "regal" -> 25;
                default -> STEELS.contains(name) ? 13 : 22;
            };
            test.assertTrue(stats(name).level() == grade, "incorrect default grade " + name);
            for (String kind : List.of("sword", "axe", "pickaxe")) {
                var part = Equipment.head(kind, name);
                repair(test, part, supplies.get(i), grade);
                var result = assembled(part);
                test.assertTrue(Equipment.level(result) == Math.ceilDiv(grade * 70 + 30, 100)
                        && result.getMaxDamage() == stats(name).uses() + 1
                        && Equipment.parts(result).size() == 3 && !GearPolicy.disabled(result), "assembly " + kind + " " + name);
            }
            var guard = Equipment.guard(name);
            repair(test, guard, supplies.get(i), grade);
            var sword = EquipmentTemplate.SWORD.assemble(List.of(Equipment.head("sword", name),
                    new ItemStack(Items.STICK), guard, new ItemStack(Items.STRING)));
            test.assertTrue(Equipment.level(sword) == Math.ceilDiv(grade * 75 + 25, 100)
                    && ItemStack.matches(Equipment.parts(sword).get(3), guard), "guard lost " + name);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "derived_gear")
    public static void alloyKits(GameTestHelper test) {
        for (var tier : List.of(STEELS, GOLDS)) {
            int grade = tier.equals(STEELS) ? 13 : 22;
            var dark = stats(tier.getLast());
            for (String name : tier) {
                var m = stats(name);
                test.assertTrue(m.level() == grade, "grade " + name);
                if (!m.equals(dark))
                    test.assertTrue(dark.speed() > m.speed() && dark.bonus() > m.bonus() && dark.uses() > m.uses(),
                            "missing dark material advantage over " + name);
                var supply = Honing.supply(Equipment.head("sword", name));
                for (String slot : List.of("helmet", "chestplate", "leggings", "boots", "bow", "crossbow")) {
                    var core = Fittings.core(name + "_" + slot);
                    repair(test, core, supply, grade);
                    var result = assembled(core);
                    test.assertTrue(result.is(Equipment.product(core)) && result.getMaxDamage() == core.getMaxDamage() + 1
                            && Equipment.level(result) == Math.ceilDiv(grade * 70 + 30, 100), "invalid kit " + core);
                    if (result.getItem() instanceof ArmorItem plate) {
                        test.assertTrue(plate.getMaterial().equals(KitArmor.material(name))
                                && LocalArmor.describe(null, result, plate.getEquipmentSlot()).plate() == plate.getDefense()
                                && plate.getMaterial().value().repairIngredient().get().test(new ItemStack(supply)),
                                "armor defense or repair " + core);
                    } else {
                        test.assertTrue(core.getMaxDamage() == m.uses() + (slot.equals("crossbow") ? 80 : 0)
                                && Equipment.skills(result).equals(List.of("agility")), "ranged durability " + core);
                    }
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "derived_gear")
    public static void toolAndCrossbowSwaps(GameTestHelper test) {
        var runes = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var efficiency = runes.getHolderOrThrow(Enchantments.EFFICIENCY);
        for (String name : List.of("hardwood", "ebony")) {
            test.assertTrue(Fittings.core(name + "_bow").isEmpty() && Fittings.core(name + "_crossbow").isEmpty(),
                    "unexpected wood ranged kit " + name);
            for (String kind : List.of("hoe", "shovel")) {
                var core = Fittings.core(name + "_" + kind);
                repair(test, core, name.equals("hardwood") ? Materials.HARDWOOD.get() : Materials.EBONY.get(),
                        stats(name).level());
                core.enchant(efficiency, 1);
                var result = assembled(core);
                var block = kind.equals("hoe") ? Blocks.HAY_BLOCK : Blocks.DIRT;
                test.assertTrue(result.getEnchantments().getLevel(efficiency) == 1
                        && result.getDestroySpeed(block.defaultBlockState()) == stats(name).speed()
                        && result.getMaxDamage() == stats(name).uses() + 1, "wooden tool tier or rune " + core);
            }
        }
        for (int i = 0; i < STEELS.size(); i++) {
            var old = assembled(Fittings.core(STEELS.get(i) + "_crossbow"));
            old.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
            old.set(DataComponents.CUSTOM_NAME, Component.literal("Keep"));
            var replacement = Fittings.core(GOLDS.get(i) + "_crossbow");
            var charge = runes.getHolderOrThrow(Enchantments.QUICK_CHARGE);
            replacement.enchant(charge, 2);
            replacement.setDamageValue(33);
            var parts = Equipment.parts(old);
            parts.set(0, replacement);
            var rebuilt = Equipment.withParts(old, parts);
            test.assertTrue(rebuilt.is(Equipment.product(replacement)) && rebuilt.getDamageValue() == 33
                    && rebuilt.getEnchantments().getLevel(charge) == 2 && rebuilt.getHoverName().getString().equals("Keep")
                    && rebuilt.get(DataComponents.CHARGED_PROJECTILES).contains(Items.ARROW)
                    && ItemStack.matches(Equipment.parts(rebuilt).getFirst(), replacement)
                    && Equipment.level(rebuilt) > Equipment.level(old), "crossbow data loss " + replacement);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "derived_gear")
    public static void preserveSpawnAndLegacyPools(GameTestHelper test) {
        var world = test.getLevel();
        for (String flag : List.of("", "elite", "boss")) {
            var mob = EntityType.ZOMBIE.create(world);
            mob.getRandom().setSeed(205);
            if (!flag.isEmpty()) mob.getPersistentData().putBoolean(TheAncientSouls.MOD_ID + ":" + flag, true);
            for (Item item : List.of(Items.IRON_SWORD, Items.IRON_AXE, Items.BOW, Items.CROSSBOW, Items.WOODEN_SHOVEL,
                    Items.WOODEN_HOE, Items.IRON_HELMET)) {
                var legacy = new ItemStack(item);
                var slot = item instanceof ArmorItem armor ? armor.getEquipmentSlot() : EquipmentSlot.MAINHAND;
                test.assertTrue(GearPolicy.disabled(legacy) && !NEW.contains(PartGrades.key(GearPolicy.replacement(legacy))),
                        "legacy conversion yielded a new material " + item);
                for (int i = 0; i < 12; i++) {
                    mob.setItemSlot(slot, legacy.copy());
                    GearPolicy.outfit(new EntityJoinLevelEvent(mob, world, false));
                    var gear = mob.getItemBySlot(slot);
                    test.assertTrue(GearPolicy.generated(gear) && !NEW.contains(PartGrades.key(Equipment.parts(gear).getFirst())),
                            "new material leaked into " + flag + " pool for " + item);
                }
            }
        }
        test.succeed();
    }
}
