package dev.theancientsouls;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.equipment.KitArmor;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorItem.Type;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.armortrim.TrimMaterials;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.SmithingTrimRecipe;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class KitArmorTests {
    private record Kit(String metal, Item ingot, int durability, List<Integer> defense) {}
    private record Piece(Type type, EquipmentTemplate template, EquipmentSlot slot, String pattern) {}

    private static final List<Piece> PIECES = List.of(
        new Piece(Type.HELMET, EquipmentTemplate.HELMET, EquipmentSlot.HEAD, "###" + "# #"),
        new Piece(Type.CHESTPLATE, EquipmentTemplate.CHESTPLATE, EquipmentSlot.CHEST, "# #" + "###" + "###"),
        new Piece(Type.LEGGINGS, EquipmentTemplate.LEGGINGS, EquipmentSlot.LEGS, "###" + "# #" + "# #"),
        new Piece(Type.BOOTS, EquipmentTemplate.BOOTS, EquipmentSlot.FEET, "# #" + "# #"));

    private static List<Kit> kits() {
        return List.of(
            new Kit("copper", Items.COPPER_INGOT, 10, List.of(1, 4, 3, 1)),
            new Kit("bronze", Materials.BRONZE_INGOT.get(), 14, List.of(2, 5, 4, 2)),
            new Kit("steel", Materials.STEEL_INGOT.get(), 20, List.of(2, 7, 5, 2)),
            new Kit("frost_iron", Materials.FROST_IRON_INGOT.get(), 22, List.of(3, 7, 6, 2)),
            new Kit("ember_steel", Materials.EMBER_STEEL_INGOT.get(), 25, List.of(3, 8, 6, 3)));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, path);
    }

    @GameTest(template = "empty")
    public static void armorCoreRecipesAndAssembly(GameTestHelper test) {
        var world = test.getLevel();
        for (var kit : kits()) {
            int grade = Equipment.materials().stream().filter(m -> m.name().equals(kit.metal))
                .findFirst().orElseThrow().level();
            for (int i = 0; i < PIECES.size(); i++) {
                var piece = PIECES.get(i);
                String name = kit.metal + "_" + piece.type.getName();
                var cells = piece.pattern.chars().mapToObj(c -> c == '#' ? new ItemStack(kit.ingot) : ItemStack.EMPTY).toList();
                var input = CraftingInput.of(3, cells.size() / 3, cells);
                var recipe = world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, world).orElseThrow();
                var core = recipe.value().assemble(input, world.registryAccess());
                test.assertTrue(recipe.id().equals(id("fittings/" + name)) && Fittings.isCore(core)
                    && ItemStack.matches(core, Fittings.core(name)), "wrong armor recipe for " + name);
                test.assertTrue(core.getMaxDamage() == piece.type.getDurability(kit.durability), "durability " + name);
                var armor = piece.template.assemble(List.of(core, new ItemStack(Items.STICK), Materials.PLANT_FIBER.toStack()));
                test.assertTrue(Fittings.fitted(armor) && !Equipment.broken(armor)
                    && BuiltInRegistries.ITEM.getKey(armor.getItem()).equals(id("fitted_" + name)), "assembly " + name);
                test.assertTrue(armor.getItem() instanceof ArmorItem item && item.getType() == piece.type
                    && item.getEquipmentSlot() == piece.slot && item.getDefense() == kit.defense.get(i)
                    && item.getMaterial().is(id(kit.metal)), "wrong slot, defense or material for " + name);
                test.assertTrue(armor.getMaxDamage() == core.getMaxDamage() + 1
                    && Equipment.level(armor) == Math.ceilDiv(7 * grade + 3, 10)
                    && Equipment.skills(armor).equals(List.of("defense")), "wear reserve or skill gate " + name);
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void wornLayersAndRepairs(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        for (var kit : kits()) {
            var material = KitArmor.material(kit.metal).value();
            String path = "textures/models/armor/" + kit.metal + "_layer_";
            test.assertTrue(material.layers().size() == 1, "unexpected layer count " + kit.metal);
            var layer = material.layers().getFirst();
            test.assertTrue(layer.texture(false).equals(id(path + "1.png")) && layer.texture(true).equals(id(path + "2.png")),
                "incorrect outer or leg texture " + kit.metal);
            test.assertTrue(material.repairIngredient().get().test(new ItemStack(kit.ingot)), "repair ingredient " + kit.metal);
            var core = Fittings.core(kit.metal + "_leggings");
            var armor = Equipment.assemble(core, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
            for (var worn : List.of(core, armor)) {
                worn.setDamageValue(7);
                var repair = new AnvilUpdateEvent(worn, new ItemStack(kit.ingot), "", 0, player);
                NeoForge.EVENT_BUS.post(repair);
                test.assertTrue(repair.getOutput().is(worn.getItem()) && !repair.getOutput().isDamaged()
                    && repair.getMaterialCost() == 1, "same-metal repair " + worn);
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void legacyArmorAndCoreSwap(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        var label = Component.literal("Traveler");
        for (String metal : List.of("iron", "frost_iron", "ember_steel")) {
            var old = Equipment.assemble(Fittings.core(metal + "_chestplate"), new ItemStack(Items.BONE),
                new ItemStack(Items.LEATHER));
            old.set(DataComponents.CUSTOM_NAME, label);
            old.setDamageValue(11);
            var loaded = ItemStack.parse(access, old.save(access)).orElseThrow();
            var parts = Equipment.parts(loaded);
            test.assertTrue(parts.size() == 3 && parts.getFirst().getDamageValue() == 11
                && BuiltInRegistries.ITEM.getKey(loaded.getItem()).equals(id("fitted_" + metal + "_chestplate")),
                "lost previous armor identity or wear " + metal);
            parts.set(0, Fittings.core("steel_helmet"));
            test.assertTrue(Equipment.withParts(loaded, parts).isEmpty(), "helmet substituted for chestplate");
            parts.set(0, Fittings.core("steel_chestplate"));
            var converted = Equipment.withParts(loaded, parts);
            var updated = Equipment.parts(converted);
            test.assertTrue(converted.getItem() instanceof ArmorItem item && item.getMaterial().is(id("steel"))
                && label.equals(converted.get(DataComponents.CUSTOM_NAME)) && updated.size() == 3
                && ItemStack.matches(parts.get(1), updated.get(1)) && ItemStack.matches(parts.get(2), updated.get(2))
                && loaded.getDamageValue() == 11, "core swap lost fittings, name or original wear " + metal);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void noFinishedGearRecipes(GameTestHelper test) {
        var world = test.getLevel();
        var wings = new ItemStack(Items.ELYTRA);
        test.assertTrue(!GearPolicy.disabled(wings) && GearPolicy.replacement(wings).is(Items.ELYTRA), "elytra disabled");
        int trims = 0;
        for (var recipe : world.getRecipeManager().getRecipes()) {
            String source = recipe.id().getNamespace();
            if (!source.equals("minecraft") && !source.equals(TheAncientSouls.MOD_ID)) continue;
            // getResultItem() displays an iron chestplate for every trim. The
            // actual operation must decorate an existing piece without creating one.
            if (recipe.value() instanceof SmithingTrimRecipe trim) {
                checkTrim(test, trim);
                trims++;
                continue;
            }
            var result = recipe.value().getResultItem(world.registryAccess());
            if (result.isEmpty() || result.is(Items.ELYTRA)) continue;
            test.assertTrue(!GearPolicy.disabled(result) && !Equipment.isEquipment(result),
                "recipe bypasses assembly table " + recipe.id());
        }
        test.assertTrue(trims > 0, "missing vanilla trim recipes");
        test.succeed();
    }

    private static void checkTrim(GameTestHelper test, SmithingTrimRecipe recipe) {
        var world = test.getLevel();
        var access = world.registryAccess();
        var template = access.registryOrThrow(Registries.TRIM_PATTERN).stream()
            .map(pattern -> pattern.templateItem().value().getDefaultInstance())
            .filter(recipe::isTemplateIngredient).findFirst().orElseThrow();
        var gold = new ItemStack(Items.GOLD_INGOT);
        var missing = new SmithingRecipeInput(template, ItemStack.EMPTY, gold);
        test.assertTrue(!recipe.matches(missing, world) && recipe.assemble(missing, access).isEmpty(),
            "trim produced armor without a base " + template);
        for (var kit : kits()) for (var piece : PIECES) {
            String name = kit.metal + "_" + piece.type.getName();
            var core = Fittings.core(name);
            test.assertTrue(!recipe.matches(new SmithingRecipeInput(template, core, gold), world),
                "trim accepted a loose core " + name);
            var armor = piece.template.assemble(List.of(core, new ItemStack(Items.BONE), new ItemStack(Items.LEATHER)));
            armor.setDamageValue(9);
            armor.set(DataComponents.CUSTOM_NAME, Component.literal("Keepsake"));
            var original = armor.copy();
            var input = new SmithingRecipeInput(template, armor, gold);
            test.assertTrue(recipe.matches(input, world), "trim rejected fitted armor " + name + " " + template);
            var output = recipe.assemble(input, access);
            var trim = output.get(DataComponents.TRIM);
            test.assertTrue(trim != null && trim.material().is(TrimMaterials.GOLD)
                && template.is(trim.pattern().value().templateItem()) && ItemStack.matches(original, armor),
                "wrong decoration or input modified " + name);
            test.assertTrue(recipe.assemble(new SmithingRecipeInput(template, output, gold), access).isEmpty(),
                "reapplied identical trim " + name);
            output.remove(DataComponents.TRIM);
            test.assertTrue(ItemStack.matches(original, output), "trim changed base armor data " + name);
        }
    }
}
