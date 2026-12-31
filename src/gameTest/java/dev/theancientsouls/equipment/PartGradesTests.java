package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.souls.Souls;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopFixture;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PartGradesTests {
    private static final String BATCH = "part_grades";

    private static ItemStack gear(EquipmentTemplate template) {
        var columns = new ArrayList<ItemStack>();
        for (int i = 0; i < template.size(); i++) columns.add(template.options(i).getFirst());
        return template.assemble(columns);
    }

    private static int expected(List<ItemStack> stored) {
        int points = 0;
        for (int i = 0; i < stored.size(); i++)
            points += PartGrades.grade(stored.get(i)) * PartGrades.weight(stored, i);
        return Math.ceilDiv(points, 100);
    }

    private static WorkshopRules overrideNetheriteAndSword() {
        var base = WorkshopRules.DEFAULTS;
        var materials = new HashMap<>(base.materials());
        var netherite = materials.get("netherite");
        materials.put("netherite", new WorkshopRules.Material(32, netherite.width(), netherite.height()));
        var weights = new HashMap<>(base.weights());
        var sword = new HashMap<>(weights.get("sword"));
        sword.put("blade", 80);
        sword.put("grip", 5);
        sword.put("guard", 5);
        sword.put("tie", 10);
        weights.put("sword", Map.copyOf(sword));
        return new WorkshopRules(Map.copyOf(materials), Map.copyOf(weights), base.runes());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void defaultsCoverEveryTemplateAndOldSword(GameTestHelper test) {
        test.assertTrue(EquipmentTemplate.values().length == 29, "a supported equipment template was omitted");
        Set<String> coveredMaterials = new HashSet<>();
        for (var template : EquipmentTemplate.values()) {
            var assembled = gear(template);
            var parts = Equipment.parts(assembled);
            if (template.storage()) {
                test.assertTrue(!assembled.isEmpty() && parts.isEmpty()
                        && dev.theancientsouls.accessories.Accessories.capacity(assembled)
                        == (template == EquipmentTemplate.BACKPACK ? 9 : 4), "invalid storage template " + template);
                for (int column = 0; column < template.size(); column++)
                    test.assertTrue(PartGrades.weight(template, column) == 0, "storage role has weight");
                continue;
            }
            test.assertTrue(!assembled.isEmpty() && parts.size() == template.size(),
                "template failed to assemble: " + template);
            int total = 0;
            for (int column = 0; column < template.size(); column++) {
                int storage = template.storageIndex(column);
                test.assertTrue(PartGrades.weight(template, column) == PartGrades.weight(parts, storage),
                    "display role did not map to the saved slot: " + template + " / " + column);
                for (var option : template.options(column)) {
                    String key = PartGrades.key(option);
                    var material = PartGrades.material(option);
                    test.assertTrue(!key.isEmpty() && material != null
                        && material.equals(WorkshopRules.DEFAULTS.materials().get(key)),
                        "unmapped option material: " + template + " / " + column + " / " + option);
                    coveredMaterials.add(key);
                }
            }
            for (int i = 0; i < parts.size(); i++) {
                int weight = PartGrades.weight(parts, i);
                test.assertTrue(weight > 0 && PartGrades.grade(parts.get(i)) >= 1,
                    "missing part grade or weight: " + template + " / " + i);
                total += weight;
            }
            test.assertTrue(total == 100 && PartGrades.level(parts) == expected(parts)
                && Equipment.level(assembled) == expected(parts),
                "template grade differs from its weighted parts: " + template);
        }
        test.assertTrue(coveredMaterials.size() == WorkshopRules.DEFAULTS.materials().size()
            && coveredMaterials.equals(WorkshopRules.DEFAULTS.materials().keySet()),
            "template options did not cover the complete default material set: " + coveredMaterials);
        var legacy = Equipment.create("sword", "iron");
        var oldParts = Equipment.parts(legacy);
        test.assertTrue(oldParts.size() == 3 && PartGrades.weight(oldParts, 0) == 70
            && PartGrades.weight(oldParts, 1) == 20 && PartGrades.weight(oldParts, 2) == 10
            && PartGrades.level(oldParts) == Equipment.level(legacy),
            "legacy three-part sword lost its original weight profile");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void swordAndDoubleAxeUseDisplayRoleOrder(GameTestHelper test) {
        var sword = EquipmentTemplate.SWORD.assemble(List.of(
            Equipment.head("sword", "wooden"), new ItemStack(Items.STICK),
            Equipment.guard("netherite"), new ItemStack(Items.STRING)));
        var swordParts = Equipment.parts(sword);
        test.assertTrue(swordParts.size() == 4 && Equipment.isGuard(swordParts.get(3))
            && PartGrades.weight(swordParts, 0) == 60 && PartGrades.weight(swordParts, 1) == 15
            && PartGrades.weight(swordParts, 2) == 10 && PartGrades.weight(swordParts, 3) == 15
            && Equipment.level(sword) == Math.ceilDiv(60 + 15 + 10 + 15 * 24, 100),
            "sword guard and binding weights followed storage rather than visible roles");
        var axe = EquipmentTemplate.DOUBLE_AXE.assemble(List.of(
            Equipment.head("axe", "wooden"), Equipment.head("axe", "netherite"),
            new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        var axeParts = Equipment.parts(axe);
        test.assertTrue(axeParts.size() == 4 && axeParts.get(3).is(Equipment.head("axe", "netherite").getItem())
            && PartGrades.weight(axeParts, 0) == 40 && PartGrades.weight(axeParts, 1) == 15
            && PartGrades.weight(axeParts, 2) == 10 && PartGrades.weight(axeParts, 3) == 35
            && Equipment.level(axe) == Math.ceilDiv(40 + 15 + 10 + 35 * 24, 100),
            "secondary axe blade did not receive the 35-point role");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void armorAndRangedCoreGradesKeepMaterialIdentity(GameTestHelper test) {
        var leather = Fittings.core("leather_chestplate");
        var golden = Fittings.core("golden_helmet");
        var plainBow = Fittings.core("bow");
        var plainCrossbow = Fittings.core("crossbow");
        var steelBow = Fittings.core("steel_bow");
        var steelCrossbow = Fittings.core("steel_crossbow");
        test.assertTrue(PartGrades.grade(leather) == 1 && PartGrades.grade(golden) == 5
            && "leather".equals(PartGrades.key(leather))
            && "gold".equals(PartGrades.key(golden))
            && "leather_binding".equals(PartGrades.key(new ItemStack(Items.LEATHER))),
            "armor or leather binding chose the wrong material key");
        test.assertTrue(PartGrades.grade(plainBow) == 3 && PartGrades.grade(plainCrossbow) == 6
            && PartGrades.grade(steelBow) == 12 && PartGrades.grade(steelCrossbow) == 12
            && !PartGrades.key(plainBow).equals(PartGrades.key(plainCrossbow))
            && "steel".equals(PartGrades.key(steelBow))
            && "steel".equals(PartGrades.key(steelCrossbow)),
            "bow and crossbow cores collapsed into one grade or metal bows lost their metal");
        for (var template : List.of(EquipmentTemplate.CHESTPLATE, EquipmentTemplate.BOW, EquipmentTemplate.CROSSBOW)) {
            var assembled = gear(template);
            test.assertTrue(Equipment.level(assembled) == PartGrades.level(Equipment.parts(assembled)),
                "armor or ranged assembly skipped part grades: " + template);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void ruleOverrideRegradesExistingPartsAndRestoresNestedState(GameTestHelper test) {
        var oldSword = EquipmentTemplate.SWORD.assemble(List.of(
            Equipment.head("sword", "netherite"), new ItemStack(Items.STICK),
            Equipment.guard("wooden"), new ItemStack(Items.STRING)));
        var oldParts = Equipment.parts(oldSword);
        int original = Equipment.level(oldSword);
        int attack = Souls.IDS.indexOf("attack");
        int gathering = Souls.IDS.indexOf("gathering");
        int crafting = Souls.IDS.indexOf("crafting");
        int originalCap = Souls.limit(false, attack);
        int originalGathering = Souls.limit(false, gathering);
        int originalCrafting = Souls.limit(false, crafting);
        int originalPerk = Souls.limit(true, attack);
        var changed = overrideNetheriteAndSword();
        int explicit = PartGrades.level(changed, oldParts);
        test.assertTrue(explicit == 26 && explicit > original && Equipment.level(oldSword) == original,
            "explicit rule evaluation changed the live config or ignored a material override");
        WorkshopFixture.run(changed, () -> {
            int active = Equipment.level(oldSword);
            test.assertTrue(Workshop.current().materials().get("netherite").level() == 32
                && PartGrades.grade(oldParts.getFirst()) == 32 && active == explicit
                && PartGrades.level(oldParts) == active
                && Souls.limit(false, attack) == Math.ceilDiv(32 * 85 + 13 * 5 + 14 * 10, 100)
                && Souls.limit(false, attack) == 30
                && Souls.limit(false, gathering) == Math.ceilDiv(32 * 70 + 13 * 20 + 14 * 10, 100)
                && Souls.limit(false, gathering) == 27
                && Souls.limit(true, attack) == originalPerk
                && Souls.limit(false, crafting) == originalCrafting,
                "live override did not update old gear and skill cap");
            WorkshopFixture.run(WorkshopRules.DEFAULTS, () ->
                test.assertTrue(Equipment.level(oldSword) == original
                    && Souls.limit(false, attack) == originalCap
                    && Souls.limit(false, gathering) == originalGathering,
                    "nested default rules did not temporarily restore the old grade"));
            test.assertTrue(Equipment.level(oldSword) == active,
                "nested fixture failed to restore its outer override");
        });
        test.assertTrue(Equipment.level(oldSword) == original
            && Souls.limit(false, attack) == originalCap
            && Souls.limit(false, gathering) == originalGathering
            && Souls.limit(true, attack) == originalPerk
            && Souls.limit(false, crafting) == originalCrafting,
            "leaving the fixture changed persistent equipment or the skill cap");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void twoSkillAxeAndBrokenCoreKeepTheirGradeGate(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-part-grade"));
        player.setGameMode(GameType.SURVIVAL);
        var axe = EquipmentTemplate.AXE.assemble(List.of(
            Equipment.head("axe", "steel"), new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        int grade = Equipment.level(axe);
        test.assertTrue(Equipment.skills(axe).equals(List.of("attack", "gathering")) && grade > 1,
            "axe lost one of its required skills");
        PlayerState.setSkill(player, "attack", grade);
        PlayerState.setSkill(player, "gathering", 1);
        test.assertTrue(Equipment.skillGap(player, axe) == grade - 1,
            "attack training incorrectly covered the gathering gap");
        PlayerState.setSkill(player, "attack", 1);
        PlayerState.setSkill(player, "gathering", grade);
        test.assertTrue(Equipment.skillGap(player, axe) == grade - 1,
            "gathering training incorrectly covered the attack gap");
        var parts = Equipment.parts(axe);
        parts.getFirst().setDamageValue(parts.getFirst().getMaxDamage());
        var broken = Equipment.withParts(axe, parts);
        test.assertTrue(!broken.isEmpty() && Equipment.broken(broken)
            && Equipment.level(broken) == grade && Equipment.skillGap(player, broken) == grade - 1,
            "broken core erased its grade gate instead of only stopping equipment use");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void legacySwordOverrideIsIndependentAndInvalidInputsAreSafe(GameTestHelper test) {
        var blade = Equipment.head("sword", "netherite");
        var grip = new ItemStack(Items.STICK);
        var tie = new ItemStack(Items.STRING);
        var old = Equipment.assemble(blade, grip, tie);
        var guarded = EquipmentTemplate.SWORD.assemble(List.of(
            blade.copy(), grip.copy(), Equipment.guard("wooden"), tie.copy()));
        int oldDefault = Equipment.level(old);
        int guardedDefault = Equipment.level(guarded);
        int attack = Souls.IDS.indexOf("attack");
        int capDefault = Souls.limit(false, attack);
        var defaults = WorkshopRules.DEFAULTS;
        var weights = new HashMap<>(defaults.weights());
        weights.put("legacy_sword", Map.of("blade", 98, "grip", 1, "tie", 1));
        var legacyRules = new WorkshopRules(defaults.materials(), weights, defaults.runes());
        test.assertTrue(oldDefault == 18 && guardedDefault == 15 && capDefault == Math.ceilDiv(25*75+13*15+14*10,100)
            && PartGrades.level(legacyRules, Equipment.parts(old)) == 24,
            "baseline or explicit legacy-only rule calculation changed");
        WorkshopFixture.run(legacyRules, () -> {
            var oldParts = Equipment.parts(old);
            var guardedParts = Equipment.parts(guarded);
            test.assertTrue(PartGrades.weight(oldParts, 0) == 98
                && PartGrades.weight(oldParts, 1) == 1 && PartGrades.weight(oldParts, 2) == 1
                && Equipment.level(old) == 24 && Equipment.level(guarded) == guardedDefault
                && PartGrades.weight(guardedParts, 0) == 60
                && PartGrades.weight(guardedParts, 3) == 15
                && Souls.limit(false, attack) == Math.ceilDiv(25*98+13+14,100),
                "legacy sword rule leaked into guarded sword or failed to raise attack cap");
        });
        test.assertTrue(Equipment.level(old) == oldDefault && Equipment.level(guarded) == guardedDefault
            && Souls.limit(false, attack) == capDefault,
            "legacy-only fixture did not restore existing gear grades and attack cap");

        var dirt = new ItemStack(Items.DIRT);
        var swapped = List.of(blade.copy(), tie.copy(), grip.copy());
        test.assertTrue(PartGrades.key(ItemStack.EMPTY).isEmpty() && PartGrades.key(dirt).isEmpty()
            && PartGrades.material(dirt) == null && PartGrades.grade(dirt) == 0
            && PartGrades.level(List.of()) == 0 && PartGrades.level(swapped) == 0
            && PartGrades.weight(swapped, 0) == 0
            && PartGrades.weight(Equipment.parts(old), -1) == 0
            && PartGrades.weight(Equipment.parts(old), 3) == 0
            && PartGrades.weight(EquipmentTemplate.SWORD, -1) == 0
            && PartGrades.weight(EquipmentTemplate.SWORD, EquipmentTemplate.SWORD.size()) == 0,
            "non-part, misplaced or out-of-bounds grade input was accepted");
        test.succeed();
    }
}
