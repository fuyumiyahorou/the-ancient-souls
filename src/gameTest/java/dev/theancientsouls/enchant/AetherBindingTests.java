package dev.theancientsouls.enchant;

import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.traits.MaterialTraits;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AetherBindingTests {
    private static ItemStack assemble(EquipmentTemplate template, ItemStack binding) {
        var inputs = new ArrayList<ItemStack>();
        for (int i = 0; i < template.size(); i++)
            inputs.add(template.storageIndex(i) == 2 ? binding : template.options(i).getFirst());
        return template.assemble(inputs);
    }

    private static FakePlayer survivor(GameTestHelper test) {
        var p = AssemblyInputs.artisan(test,"tas-aether");
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(new BlockPos(2, 1, 1)).getBottomCenter());
        p.setOnGround(true);
        return p;
    }

    @GameTest(template = "empty", batch = "aether_binding")
    public static void crystalTemplates(GameTestHelper test) {
        var crystal = Materials.AETHER_CRYSTAL.toStack();
        for (var template : EquipmentTemplate.values()) {
            if (template.storage()) {
                test.assertTrue(!template.accepts(2,crystal) && assemble(template,crystal).isEmpty(),
                        "non-enchantable storage should reject rune binding "+template);
                continue;
            }
            int slot = template.size() - 1;
            test.assertTrue(template.options(slot).stream().anyMatch(i -> i.is(crystal.getItem())),
                template + " has no crystal in the preview");
            var gear = assemble(template, crystal);
            var parts = Equipment.parts(gear);
            test.assertTrue(parts.size() == template.size() && !gear.isEnchanted(), template + " lost parts or added a rune");
            var part = parts.get(2);
            test.assertTrue(part.is(crystal.getItem()) && part.getMaxDamage() == 480 && part.getMaxStackSize() == 1 &&
                EnchantmentGrid.width(part) == 4 && EnchantmentGrid.height(part) == 4, template + " invalid binding");
            var rebuilt = template.assemble(template.displayParts(parts));
            test.assertTrue(!rebuilt.isEmpty() && Equipment.level(rebuilt) == Equipment.level(gear) &&
                MaterialTraits.dodgeSavings(rebuilt) == (gear.getItem() instanceof ArmorItem ? 0 : 2),
                template + " reassembly changed the trait or level");
        }
        // With a stick frame these round up at different boundaries for levels 12, 13 and 14.
        var iron = Equipment.assemble(Fittings.core("iron_chestplate"), Items.STICK.getDefaultInstance(), crystal);
        var gold = Equipment.assemble(Fittings.core("golden_chestplate"), Items.STICK.getDefaultInstance(), crystal);
        test.assertTrue(Equipment.level(iron) == 8 && Equipment.level(gold) == 5 && crystal.isComponentsPatchEmpty(),
            "expected level 13 and unmodified raw crystal");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "aether_binding")
    public static void liningWearAndRepair(GameTestHelper test) {
        var wearer = EntityType.HUSK.create(test.getLevel());
        var crystal = Materials.AETHER_CRYSTAL.toStack();
        var chest = assemble(EquipmentTemplate.CHESTPLATE, crystal);
        wearer.setItemSlot(EquipmentSlot.CHEST, chest);
        test.assertTrue(MaterialTraits.outfit(wearer).sprint() == .75f, "missing crystal lining");
        var parts = Equipment.parts(chest);
        var part = parts.get(2);
        part.setDamageValue(part.getMaxDamage());
        wearer.setItemSlot(EquipmentSlot.CHEST, Equipment.withParts(chest, parts));
        test.assertTrue(MaterialTraits.outfit(wearer).sprint() == 0, "broken lining still active");
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        var invalid = new AnvilUpdateEvent(part, part.copy(), "", 0, p);
        NeoForge.EVENT_BUS.post(invalid);
        test.assertTrue(invalid.isCanceled(), "repair consumed another part");
        var repair = new AnvilUpdateEvent(part, crystal.copyWithCount(2), "", 0, p);
        NeoForge.EVENT_BUS.post(repair);
        test.assertTrue(!repair.getOutput().isEmpty() && !repair.getOutput().isDamaged() &&
            repair.getMaterialCost() == 2, "crystal repair failed");
        wearer.setItemSlot(EquipmentSlot.CHEST, assemble(EquipmentTemplate.CHESTPLATE, repair.getOutput()));
        wearer.setItemSlot(EquipmentSlot.HEAD, assemble(EquipmentTemplate.HELMET, Bosses.WIND.toStack()));
        test.assertTrue(MaterialTraits.outfit(wearer).sprint() == 1.75f, "repaired lining and wind did not stack");
        wearer.setItemSlot(EquipmentSlot.LEGS, assemble(EquipmentTemplate.LEGGINGS, crystal));
        wearer.setItemSlot(EquipmentSlot.FEET, assemble(EquipmentTemplate.BOOTS, crystal));
        test.assertTrue(MaterialTraits.outfit(wearer).sprint() == 3, "shared sprint cap");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "aether_binding")
    public static void crystalDodge(GameTestHelper test) {
        var p = survivor(test);
        var crystal = Materials.AETHER_CRYSTAL.toStack();
        var pick = assemble(EquipmentTemplate.PICKAXE, crystal);
        p.setItemInHand(InteractionHand.MAIN_HAND, pick);
        p.setItemInHand(InteractionHand.OFF_HAND, crystal);
        p.tickCount += 30;
        Combat.action(p, 3);
        Combat.action(p, 3);
        test.assertTrue(Combat.stamina(p) == 77 && MaterialTraits.outfit(p).sprint() == 0, "one hand or cooldown");
        p.setItemInHand(InteractionHand.OFF_HAND, assemble(EquipmentTemplate.SHIELD, crystal));
        p.tickCount += 30;
        Combat.action(p, 3);
        test.assertTrue(Combat.stamina(p) == 56, "two bindings");
        var parts = Equipment.parts(pick);
        parts.get(2).setDamageValue(parts.get(2).getMaxDamage());
        p.setItemInHand(InteractionHand.MAIN_HAND, Equipment.withParts(pick, parts));
        p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        p.tickCount += 30;
        Combat.action(p, 3);
        test.assertTrue(Combat.stamina(p) == 31, "discarded or broken binding still applied");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "aether_binding")
    public static void crystalRunes(GameTestHelper test) {
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var sharp = registry.getHolderOrThrow(Enchantments.SHARPNESS);
        var crystal = Materials.AETHER_CRYSTAL.toStack();
        var stack = crystal.copyWithCount(2);
        test.assertTrue(Enchanting.put(stack, sharp, 1) == 0 && !stack.isEnchanted(), "enchanted a stack");
        var book = Items.ENCHANTED_BOOK.getDefaultInstance();
        test.assertTrue(Enchanting.put(book, sharp, 1) == 1, "missing book enchantment");
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        var bulk = new AnvilUpdateEvent(stack, book, "", 0, p);
        NeoForge.EVENT_BUS.post(bulk);
        test.assertTrue(bulk.isCanceled() && bulk.getOutput().isEmpty(), "anvil duplicated a rune");
        var single = new AnvilUpdateEvent(crystal, book, "", 0, p);
        NeoForge.EVENT_BUS.post(single);
        test.assertTrue(single.getOutput().getCount() == 1 && single.getOutput().getEnchantments().getLevel(sharp) == 1 &&
            !crystal.isEnchanted(), "anvil did not produce a single enchanted binding");
        test.assertTrue(Enchanting.put(crystal, sharp, 1) == 1, "weapon rune rejected");
        var sword = assemble(EquipmentTemplate.SWORD, crystal);
        test.assertTrue(sword.getEnchantments().getLevel(sharp) == 1 && MaterialTraits.dodgeSavings(sword) == 2,
            "lost rune or innate trait");
        test.assertTrue(assemble(EquipmentTemplate.PICKAXE, crystal).isEmpty() &&
            assemble(EquipmentTemplate.CHESTPLATE, crystal).isEmpty(), "invalid rune accepted by final product");
        var parts = Equipment.parts(sword);
        parts.get(2).setDamageValue(parts.get(2).getMaxDamage());
        var worn = Equipment.withParts(sword, parts);
        test.assertTrue(!worn.isEmpty() && !worn.isEnchanted() && MaterialTraits.dodgeSavings(worn) == 0 &&
            Equipment.parts(worn).get(2).isEnchanted(), "broken crystal lost its rune or retained active effects");
        var boots = Materials.AETHER_CRYSTAL.toStack();
        test.assertTrue(Enchanting.put(boots, registry.getHolderOrThrow(Enchantments.FEATHER_FALLING), 1) == 1 &&
            assemble(EquipmentTemplate.BOOTS, boots).isEnchanted() && assemble(EquipmentTemplate.HELMET, boots).isEmpty(),
            "slot-specific lining rune");
        var string = Materials.AETHER_CRYSTAL.toStack();
        test.assertTrue(Enchanting.put(string, registry.getHolderOrThrow(Enchantments.QUICK_CHARGE), 1) == 1 &&
            assemble(EquipmentTemplate.CROSSBOW, string).isEnchanted() && assemble(EquipmentTemplate.BOW, string).isEmpty(),
            "crossbow binding rune");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "aether_binding")
    public static void crystalHoning(GameTestHelper test) {
        var p = survivor(test);
        var pos = new BlockPos(3, 1, 2);
        test.setBlock(pos, Materials.ASSEMBLY_TABLE.get());
        var station = test.absolutePos(pos);
        var hit = new BlockHitResult(station.getCenter(), Direction.UP, station, false);
        var crystal = Materials.AETHER_CRYSTAL.toStack();
        var axe = assemble(EquipmentTemplate.AXE, crystal);
        for (int i = 0; i < 20; i++) axe.hurtAndBreak(1, p, EquipmentSlot.MAINHAND);
        p.setItemInHand(InteractionHand.MAIN_HAND, Equipment.parts(axe).get(2));
        p.setShiftKeyDown(false);
        AssemblyInputs.honePower(test,station,p);
        p.setShiftKeyDown(true);
        var honed = p.getMainHandItem().getMaxDamage();
        test.assertTrue(honed > 480 && p.getMainHandItem().isDamaged(), "practice lost while detaching");
        p.setItemInHand(InteractionHand.OFF_HAND, crystal);
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, station, hit));
        test.assertTrue(p.getOffhandItem().isEmpty() && p.getMainHandItem().getMaxDamage() > honed, "reinforcement failed");
        test.succeed();
    }
}
