package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NewWeaponTests {
    @GameTest(template = "empty")
    public static void weaponSocketsAndRecipes(GameTestHelper test) {
        var level = test.getLevel();
        var manager = level.getRecipeManager();
        for (var template : List.of(EquipmentTemplate.SPEAR, EquipmentTemplate.DAGGER)) {
            boolean spear = template == EquipmentTemplate.SPEAR;
            var grips = template.options(1);
            test.assertTrue(grips.size() == (spear ? 6 : 5) && template.options(0).size() == 22
                    && template.options(0).stream().map(PartGrades::key).distinct().count() == Equipment.materials().size(), "missing weapon options");
            for (var part : template.options(0)) {
                for (var grip : grips) {
                    var weapon = template.assemble(List.of(part, grip, new ItemStack(Items.STRING)));
                    test.assertTrue((spear ? Equipment.isSpear(weapon) : Equipment.isDagger(weapon))
                            && !Equipment.broken(weapon) && Equipment.level(weapon) > 0
                            && !weapon.canPerformAction(ItemAbilities.SWORD_SWEEP), "invalid " + weapon);
                    var reach = weapon.getAttributeModifiers().modifiers().stream()
                            .filter(mod -> mod.attribute().equals(Attributes.ENTITY_INTERACTION_RANGE))
                            .mapToDouble(mod -> mod.modifier().amount()).sum();
                    var handle = (WeaponGrip) grip.getItem();
                    double expected = handle.rime ? 2 : switch (handle.material) {
                        case "bone" -> 1.375;
                        case "steel" -> 1.75;
                        case "frost_iron" -> 1.875;
                        case "ember_steel" -> 1.625;
                        default -> 1.5;
                    };
                    test.assertTrue(reach == (spear ? expected : -0.5), "incorrect reach");
                }
            }
            for (var slot : List.of(0, 1)) for (var part : template.options(slot)) {
                var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(part.getItem());
                var recipe = manager.byKey(ResourceLocation.fromNamespaceAndPath(Equipment.MOD, "equipment/" + key.getPath()));
                test.assertTrue(recipe.isPresent() && recipe.get().value().getResultItem(level.registryAccess()).is(part.getItem()),
                        "missing recipe " + key);
            }
        }
        test.assertTrue(Equipment.assemble(Fittings.core("bow"), WeaponGrip.create("short_grip"),
                new ItemStack(Items.STRING)).isEmpty(), "short grip in bow");
        var legacy = Equipment.create("sword", "iron");
        test.assertTrue(Equipment.parts(legacy).size() == 3 && !Equipment.broken(legacy), "legacy sword changed");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void swappedAndWornShaft(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var access = test.getLevel().registryAccess();
        var sharp = access.registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        var weapon = Equipment.create("spear", "iron");
        var parts = Equipment.parts(weapon);
        parts.set(1, WeaponGrip.create("steel_long_shaft"));
        var steel = Equipment.withParts(weapon, parts);
        test.assertTrue(Equipment.gripWeight(weapon) == 0 && Equipment.gripWeight(steel) == 3,
                "shaft weight not applied");
        for (var attribute : List.of(Attributes.ATTACK_SPEED, Attributes.ATTACK_DAMAGE)) {
            double woodValue = weapon.getAttributeModifiers().modifiers().stream()
                    .filter(entry -> entry.attribute().equals(attribute)).mapToDouble(entry -> entry.modifier().amount()).sum();
            double steelValue = steel.getAttributeModifiers().modifiers().stream()
                    .filter(entry -> entry.attribute().equals(attribute)).mapToDouble(entry -> entry.modifier().amount()).sum();
            test.assertTrue(Math.abs(steelValue - woodValue - (attribute.equals(Attributes.ATTACK_SPEED) ? -.15 : 1)) < .0001,
                    "steel handling mismatch");
        }
        parts.set(1, WeaponGrip.create("short_grip"));
        test.assertTrue(Equipment.withParts(weapon, parts).isEmpty(), "dagger grip in spear");
        var shaft = WeaponGrip.create("frost_iron_long_shaft");
        shaft.setDamageValue(shaft.getMaxDamage() - 1);
        shaft.enchant(sharp, 2);
        parts.set(1, shaft);
        var updated = Equipment.withParts(weapon, parts);
        test.assertTrue(updated.getEnchantments().getLevel(sharp) == 2, "shaft enchantment not applied");
        updated.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
        var saved = ItemStack.parse(access, updated.save(access)).orElseThrow();
        test.assertTrue(Equipment.broken(saved) && !saved.isEnchanted() && Equipment.parts(saved).get(1).isEnchanted(),
                "broken shaft lost stored rune or kept active effect");
        var quote = AnvilRepairs.options(saved, FittingWear.supply(shaft).getDefaultInstance()).getFirst();
        test.assertTrue(quote.index() == 1 && !Equipment.broken(quote.result())
            && quote.result().getEnchantments().getLevel(sharp) == 2, "repaired shaft not restored");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void battleAxeRequirements(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var axe = EquipmentTemplate.DOUBLE_AXE.assemble(List.of(Equipment.head("axe", "diamond"),
            Equipment.head("axe", "diamond"), WeaponGrip.create("steel_grip"), new ItemStack(Items.STRING)));
        int grade = Equipment.level(axe);
        test.assertTrue(grade > 0 && Equipment.requirement(axe, "attack") == grade
                && Equipment.requirement(axe, "gathering") == Math.ceilDiv(3 * grade, 4)
                && Equipment.requirement(axe, "agility") == Math.ceilDiv(grade, 2), "battle axe weights");
        PlayerState.setSkill(player, "attack", grade);
        PlayerState.setSkill(player, "gathering", grade);
        PlayerState.setSkill(player, "agility", 1);
        test.assertTrue(Equipment.skillGap(player, axe) == Math.ceilDiv(grade, 2) - 1
                && Equipment.skillGap(player, axe, "agility", grade) == 0
                && Equipment.requirement(Equipment.create("axe", "diamond"), "agility") == 0, "wrong deficit");
        test.succeed();
    }
}
