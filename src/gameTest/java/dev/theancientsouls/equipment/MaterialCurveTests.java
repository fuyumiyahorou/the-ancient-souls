package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.souls.SkillEffects;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MaterialCurveTests {
    private static double stat(ItemStack gear, Holder<Attribute> attribute) {
        return gear.getAttributeModifiers().modifiers().stream()
                .filter(m -> m.attribute().equals(attribute)).mapToDouble(m -> m.modifier().amount()).sum();
    }

    @GameTest(template = "empty", batch = "material_curve")
    public static void materialProgression(GameTestHelper test) {
        ItemStack oldPick = ItemStack.EMPTY, oldBlade = ItemStack.EMPTY, oldChest = ItemStack.EMPTY;
        var stone = Blocks.STONE.defaultBlockState();
        for (var id : List.of("copper", "bronze", "iron", "steel", "diamond", "dark_gold", "royal")) {
            var pick = Equipment.create("pickaxe", id);
            var blade = Equipment.create("sword", id);
            var chest = Equipment.assemble(Fittings.core(id + "_chestplate"),
                    new ItemStack(Items.STICK), new ItemStack(Items.STRING));
            test.assertTrue(!pick.isEmpty() && !blade.isEmpty() && !chest.isEmpty(), "assembly " + id);
            test.assertTrue(pick.isCorrectToolForDrops(Blocks.OBSIDIAN.defaultBlockState()) ==
                    List.of("diamond", "dark_gold", "royal").contains(id), "harvest tier " + id);
            if (List.of("copper", "bronze", "iron").contains(id)) {
                int index = List.of("copper", "bronze", "iron").indexOf(id);
                test.assertTrue(Math.abs(pick.getDestroySpeed(stone) - new float[]{4.5f, 5.6f, 6.8f}[index]) < .001
                        && Math.abs(stat(blade, Attributes.ATTACK_DAMAGE) - new double[]{4.25, 5, 5.75}[index]) < .001
                        && pick.getMaxDamage() == 1 + new int[]{150, 225, 360}[index]
                        && chest.getMaxDamage() == 1 + 16 * new int[]{10, 14, 19}[index]
                        && Equipment.level(pick) == new int[]{4, 5, 6}[index], "early material curve " + id);
            }
            if (!oldPick.isEmpty()) {
                test.assertTrue(pick.getDestroySpeed(stone) > oldPick.getDestroySpeed(stone)
                        && pick.getMaxDamage() > oldPick.getMaxDamage()
                        && Equipment.level(pick) > Equipment.level(oldPick), "pick progression " + id);
                test.assertTrue(stat(blade, Attributes.ATTACK_DAMAGE) > stat(oldBlade, Attributes.ATTACK_DAMAGE)
                        && stat(blade, Attributes.ATTACK_SPEED) > stat(oldBlade, Attributes.ATTACK_SPEED)
                        && blade.getMaxDamage() > oldBlade.getMaxDamage(), "sword progression " + id);
                var before = LocalArmor.describe(null, oldChest, EquipmentSlot.CHEST);
                var after = LocalArmor.describe(null, chest, EquipmentSlot.CHEST);
                test.assertTrue(after.plate() > before.plate() && after.toughness() >= before.toughness()
                        && chest.getMaxDamage() > oldChest.getMaxDamage(), "chest progression " + id);
                if (id.equals("royal")) test.assertTrue(after.knockback() > before.knockback(), "royal stability");
            }
            oldPick = pick;
            oldBlade = blade;
            oldChest = chest;
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "material_curve")
    public static void legacyWearMigration(GameTestHelper test) {
        var access = test.getLevel().registryAccess();
        for (var fresh : List.of(Equipment.head("pickaxe", "iron"), Equipment.head("pickaxe", "steel"), Fittings.core("steel_bow"),
                Fittings.core("dark_gold_chestplate"), Fittings.core("diamond_shovel"))) {
            // Construct the old zero-patch default, including the case where only DAMAGE was saved.
            var legacy = new ItemStack(fresh.getItem());
            int oldLimit = legacy.getMaxDamage(), limit = fresh.getMaxDamage();
            test.assertTrue(limit > oldLimit, "fixture needs separate decode and current limits " + fresh);
            for (int wear : new int[]{0, 1, oldLimit / 2, oldLimit - 1, oldLimit}) {
                legacy.setDamageValue(wear);
                var decoded = ItemStack.parse(access, legacy.save(access)).orElseThrow();
                test.assertTrue(decoded.getMaxDamage() == oldLimit && decoded.getDamageValue() == wear,
                        "legacy default lost " + fresh);
                var result = Equipment.assemble(decoded, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
                int expected = Math.ceilDiv(wear * limit, oldLimit);
                test.assertTrue(decoded.getMaxDamage() == oldLimit && decoded.getDamageValue() == wear,
                        "assembly mutated raw part");
                for (int i = 0; i < 3; i++) {
                    test.assertTrue(result.getMaxDamage() == limit + 1 && result.getDamageValue() == expected
                            && Equipment.broken(result) == (wear == oldLimit), "wear drift " + fresh + "/" + wear);
                    var saved = ItemStack.parse(access, result.save(access)).orElseThrow();
                    result = Equipment.withParts(saved, Equipment.parts(saved));
                }
            }
        }
        var custom = Equipment.head("pickaxe", "steel");
        custom.set(net.minecraft.core.component.DataComponents.MAX_DAMAGE, 917);
        custom.setDamageValue(81);
        var tool = Equipment.assemble(custom, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        test.assertTrue(tool.getMaxDamage() == 918 && tool.getDamageValue() == 81, "custom limit overwritten");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "material_curve")
    public static void partRecipeLimitsAndGrips(GameTestHelper test) {
        var level = test.getLevel();
        var manager = level.getRecipeManager();
        int checked = 0;
        for (var entry : manager.getAllRecipesFor(RecipeType.CRAFTING)) {
            var product = entry.value().getResultItem(level.registryAccess());
            if (!(product.getItem() instanceof Equipment.SizedPart part) || part.current == part.original) continue;
            test.assertTrue(product.getMaxDamage() == part.current, "outdated part recipe " + entry.id());
            checked++;
        }
        test.assertTrue(checked >= 172, "missing revised part recipes: " + checked);
        for (var grip : List.of(new ItemStack(Items.STICK), Materials.HARDWOOD.toStack(), Materials.EBONY.toStack())) {
            for (boolean shaft : new boolean[]{true, false}) {
                var fiber = Materials.PLANT_FIBER.toStack();
                var id = shaft ? "long_shaft" : "short_grip";
                var recipe = manager.byKey(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        Equipment.MOD, "equipment/" + id)).orElseThrow();
                var shape = (net.minecraft.world.item.crafting.ShapedRecipe)recipe.value();
                for (boolean used : new boolean[]{false, true}) {
                    var raw = grip.copy();
                    if (used) FittingWear.initialize(raw);
                    var grid = CraftingInput.of(2, 2, shaft ? List.of(raw, fiber, raw.copy(), raw.copy())
                            : List.of(fiber, raw, ItemStack.EMPTY, fiber.copy()));
                    test.assertTrue(shape.matches(grid, level) != used, "grip condition " + id + "/" + raw);
                    if (!used) {
                        var matches = manager.getRecipesFor(RecipeType.CRAFTING, grid, level);
                        test.assertTrue(matches.size() == 1 && matches.getFirst().id().equals(recipe.id()),
                                "grip recipe collision " + matches);
                    }
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "material_curve")
    public static void earlyRecipeSeparation(GameTestHelper test) {
        var stick = new ItemStack(Items.STICK);
        var fiber = Materials.PLANT_FIBER.toStack();
        var woods = List.of(stick, Materials.HARDWOOD.toStack(), Materials.EBONY.toStack());
        for (var a : woods) {
            for (var b : woods) for (var c : woods) {
                unique(test, "equipment/long_shaft", a, fiber, b, c);
                unique(test, "equipment/long_shaft", fiber, a, c, b);
            }
            unique(test, "equipment/short_grip", fiber, a, ItemStack.EMPTY, fiber);
            unique(test, "equipment/short_grip", a, fiber, fiber, ItemStack.EMPTY);
        }
        // Preserve every 2x2 placement of the two shapeless early survival recipes.
        for (int mask = 0; mask < 16; mask++) {
            if (Integer.bitCount(mask) != 2) continue;
            var cells = new ItemStack[4];
            for (int i = 0; i < 4; i++) cells[i] = (mask & (1 << i)) == 0 ? stick : fiber;
            unique(test, "splint", cells);
            for (int i = 0; i < 4; i++) if (cells[i] == fiber) {
                cells[i] = ItemStack.EMPTY;
                unique(test, "fire_drill", cells);
                cells[i] = fiber;
            }
        }
        test.succeed();
    }

    private static void unique(GameTestHelper test, String id, ItemStack... cells) {
        var level = test.getLevel();
        var input = CraftingInput.of(2, 2, java.util.Arrays.stream(cells).map(ItemStack::copy).toList());
        var matches = level.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, input, level);
        test.assertTrue(matches.size() == 1 && matches.getFirst().id().equals(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Equipment.MOD, id)),
                "expected only " + id + " for " + List.of(cells) + ", got " + matches);
    }

    @GameTest(template = "empty", batch = "material_curve")
    public static void gripsAndPenaltyBounds(GameTestHelper test) {
        int previous = 0;
        for (var grip : List.of(new ItemStack(Items.STICK), Materials.HARDWOOD.toStack(), Materials.EBONY.toStack())) {
            for (var type : EquipmentTemplate.values()) {
                if (type.storage()) {
                    test.assertTrue(PartGrades.weight(type, 0) == 0, "storage has part weight");
                    continue;
                }
                for (int i = 0; i < type.size(); i++) {
                    if (!type.accepts(i, new ItemStack(Items.STICK))) continue;
                    test.assertTrue(type.accepts(i, grip) && type.options(i).stream().anyMatch(p -> p.is(grip.getItem())),
                            "missing grip " + type);
                }
            }
            var pick = Equipment.assemble(Equipment.head("pickaxe", "iron"), grip, new ItemStack(Items.STRING));
            var part = Equipment.parts(pick).get(1);
            test.assertTrue(part.is(grip.getItem()) && part.getMaxDamage() > previous
                    && FittingWear.canRepair(part, grip) && !FittingWear.canRepair(part, part)
                    && PartGrades.grade(part) > 0, "grip identity, repair or grade " + grip);
            previous = part.getMaxDamage();
        }
        var rules = Rules.server();
        for (int gap : new int[]{-1, 0, 1, 5, 8, 9, 10, 99}) {
            int n = Math.clamp(gap, 0, 10);
            test.assertTrue(SkillEffects.damage(gap) == Math.max(25, 100 - n * 10)
                    && SkillEffects.attackSpeed(gap) == 100 - n * 6
                    && SkillEffects.mining(gap) == Math.max(25, 100 - n * 12)
                    && SkillEffects.armor(gap) == 100 - n * 8
                    && SkillEffects.heavyCost(rules, gap) == Math.min(100, Math.ceilDiv(rules.heavyCost() * (10 + n), 10))
                    && SkillEffects.blockCost(gap) == 100 + n * 10, "penalty gap " + gap);
        }
        test.succeed();
    }
}
