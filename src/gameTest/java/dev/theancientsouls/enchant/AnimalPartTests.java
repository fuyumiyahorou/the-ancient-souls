package dev.theancientsouls.enchant;

import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.traits.MaterialTraits;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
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
public final class AnimalPartTests {
    private static FakePlayer survivor(GameTestHelper test) {
        var player = AssemblyInputs.artisan(test,"tas-thornhorn");
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        return player;
    }

    private static ItemStack gear(EquipmentTemplate template, ItemStack grip, ItemStack tie) {
        var inputs = new ArrayList<ItemStack>();
        for (int i = 0; i < template.size(); i++) {
            inputs.add(switch (template.storageIndex(i)) {
                case 1 -> grip;
                case 2 -> tie;
                default -> template.options(i).getFirst();
            });
        }
        return template.assemble(inputs);
    }

    @GameTest(template = "empty", batch = "animal_parts")
    public static void templatesAndSlots(GameTestHelper test) {
        var horn = Materials.HARD_HORN.toStack();
        var sinew = Materials.SINEW.toStack();
        for (var template : EquipmentTemplate.values()) {
            if (template.storage()) {
                test.assertTrue(!template.accepts(1,horn) && template.accepts(2,sinew)
                        && !gear(template,template.options(1).getFirst(),sinew).isEmpty(),"storage tie "+template);
                continue;
            }
            boolean shaped=template==EquipmentTemplate.SPEAR || template==EquipmentTemplate.DAGGER;
            for (int i = 0; i < template.size(); i++) {
                int slot = template.storageIndex(i);
                var preview = template.options(i);
                test.assertTrue(template.accepts(i, horn) == (slot == 1 && !shaped) && template.accepts(i, sinew) == (slot == 2)
                    && preview.stream().anyMatch(s -> s.is(horn.getItem())) == (slot == 1 && !shaped)
                    && preview.stream().anyMatch(s -> s.is(sinew.getItem())) == (slot == 2),
                    template + " animal option misplaced at " + i);
            }
            if (shaped) test.assertTrue(gear(template,horn,sinew).isEmpty(),template+" accepted unshaped horn");
            var grip=shaped ? template.options(1).getFirst() : horn;
            var assembled = gear(template, grip, sinew);
            var parts = Equipment.parts(assembled);
            test.assertTrue(parts.size() == template.size() && parts.get(1).is(grip.getItem())
                    && parts.get(2).is(sinew.getItem()) && !assembled.isEnchanted(),
                template + " animal socket, size or enchantment wrong");
            test.assertTrue(parts.get(1).getMaxDamage() == (shaped ? 240 : 560) && parts.get(2).getMaxDamage() == 400
                && parts.get(1).getMaxStackSize() == 1 && parts.get(2).getMaxStackSize() == 1,
                template + " wrong durability or stack size");
            test.assertTrue(ItemStack.matches(assembled, template.assemble(template.displayParts(parts)))
                && gear(template, sinew, horn).isEmpty(), template + " failed reassembly or wrong slot accepted");
        }
        var iron = Equipment.parts(Equipment.create("pickaxe", "iron")).getFirst();
        // ceil(8*.7 + 6*.2 + 5*.1) = 8. Bone and sinew yield 7, horn and string also yield 7.
        for (var core : List.of(iron, Fittings.core("iron_chestplate"))) {
            test.assertTrue(Equipment.level(Equipment.assemble(core, horn, sinew)) == 8
                && Equipment.level(Equipment.assemble(core, new ItemStack(Items.BONE), sinew)) == 7
                && Equipment.level(Equipment.assemble(core, horn, new ItemStack(Items.STRING))) == 7,
                "animal material weights or rounding");
        }
        test.assertTrue(horn.isComponentsPatchEmpty() && sinew.isComponentsPatchEmpty(), "raw input acquired damage data");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "animal_parts")
    public static void activeAndBrokenProtection(GameTestHelper test) {
        var player = survivor(test);
        var horn = Materials.HARD_HORN.toStack();
        var sinew = Materials.SINEW.toStack();
        var bone = new ItemStack(Items.BONE);
        var leather = new ItemStack(Items.LEATHER);
        test.assertTrue(MaterialTraits.coreProtection(bone, leather) == 20
            && MaterialTraits.coreProtection(horn, leather) == 30
            && MaterialTraits.coreProtection(bone, sinew) == 30
            && MaterialTraits.coreProtection(horn, sinew) == 40, "incorrect protection stacking");
        for (var template : List.of(EquipmentTemplate.DOUBLE_AXE, EquipmentTemplate.CHESTPLATE)) {
            var assembled = gear(template, horn, sinew);
            var parts = Equipment.parts(assembled);
            var handle = parts.get(1);
            var binding = parts.get(2);
            handle.setDamageValue(559);
            binding.setDamageValue(399);
            assembled = Equipment.withParts(assembled, parts);
            assembled.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
            parts = Equipment.parts(assembled);
            handle = parts.get(1);
            binding = parts.get(2);
            test.assertTrue(!Equipment.broken(assembled) && Equipment.inactive(handle) && Equipment.inactive(binding)
                && MaterialTraits.coreProtection(handle, binding) == 0 && MaterialTraits.coreProtection(horn, binding) == 10
                && MaterialTraits.coreProtection(handle, sinew) == 30, "broken part still active or fitting avoided its own wear");
            int before = assembled.getDamageValue();
            assembled.hurtAndBreak(2, player, EquipmentSlot.MAINHAND);
            test.assertTrue(assembled.getDamageValue() == before + 2 && Equipment.parts(assembled).size() == template.size(),
                "broken secondary parts erased the primary or kept protecting it");
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "animal_parts")
    public static void enchantedSwapAndReload(GameTestHelper test) {
        var player = survivor(test);
        var registry = test.getLevel().registryAccess();
        var sharp = registry.registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        var horn = Materials.HARD_HORN.toStack();
        var sinew = Materials.SINEW.toStack();
        test.assertTrue(EnchantmentGrid.width(horn) == 3 && EnchantmentGrid.height(horn) == 4
            && EnchantmentGrid.width(sinew) == 3 && EnchantmentGrid.height(sinew) == 3, "wrong material grid");
        test.assertTrue(Enchanting.put(horn, sharp, 1) == 1 && Enchanting.put(sinew, sharp, 1) == 1, "single rune");
        var sword = gear(EquipmentTemplate.SWORD, horn, sinew);
        test.assertTrue(sword.getEnchantments().getLevel(sharp) == 2
            && gear(EquipmentTemplate.PICKAXE, horn, sinew).isEmpty(), "merged levels or final item compatibility");
        var parts = Equipment.parts(sword);
        parts.get(1).setDamageValue(41);
        parts.get(2).setDamageValue(400);
        sword = Equipment.withParts(sword, parts);
        test.assertTrue(sword.getEnchantments().getLevel(sharp) == 1 && Equipment.parts(sword).get(2).isEnchanted(),
            "inactive rune erased or combined into the result");
        player.setItemInHand(InteractionHand.MAIN_HAND, sword.copy());
        player.setShiftKeyDown(true);
        for (int index = 1; index <= 2; index++) {
            var spare = Equipment.parts(Equipment.create("sword", "stone")).get(index);
            player.setItemInHand(InteractionHand.OFF_HAND, spare.copy());
            for (int n = 0; n < 3; n++) {
                NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
                test.assertTrue(ItemStack.matches(player.getOffhandItem(), parts.get(index))
                    && ItemStack.matches(Equipment.parts(player.getMainHandItem()).get(index), spare), "wrong swapped part");
                NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
                test.assertTrue(ItemStack.matches(player.getOffhandItem(), spare)
                    && ItemStack.matches(player.getMainHandItem(), sword), "swap changed rune, damage, count or component order");
            }
        }
        var restored = ItemStack.parse(registry, player.getMainHandItem().save(registry)).orElseThrow();
        test.assertTrue(ItemStack.matches(restored, sword) && player.getInventory().countItem(horn.getItem()) == 0
            && player.getInventory().countItem(sinew.getItem()) == 0, "save/load or duplicated spare");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "animal_parts")
    public static void individualRunesAndRepairs(GameTestHelper test) {
        var p = survivor(test);
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var boots = registry.getHolderOrThrow(Enchantments.FEATHER_FALLING);
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        test.assertTrue(Enchanting.put(book, boots, 1) == 1, "test book");
        var parts = Equipment.parts(gear(EquipmentTemplate.BOOTS, Materials.HARD_HORN.toStack(), Materials.SINEW.toStack()));
        for (int slot = 1; slot <= 2; slot++) {
            var part = parts.get(slot);
            var raw = part.getItem().getDefaultInstance();
            var bulk = raw.copyWithCount(2);
            var invalid = new AnvilUpdateEvent(bulk, book, "", 0, p);
            NeoForge.EVENT_BUS.post(invalid);
            test.assertTrue(invalid.isCanceled() && invalid.getOutput().isEmpty()
                && Enchanting.put(bulk, boots, 1) == 0 && !bulk.isEnchanted(), "bulk rune duplicated");
            var anvil = new AnvilUpdateEvent(part, book, "", 0, p);
            NeoForge.EVENT_BUS.post(anvil);
            var rune = anvil.getOutput();
            test.assertTrue(!rune.isEmpty() && !part.isEnchanted() && rune.getEnchantments().getLevel(boots) == 1,
                "book transfer failed");
            parts.set(slot, rune);
            test.assertTrue(gear(EquipmentTemplate.BOOTS, parts.get(1), parts.get(2)).isEnchanted()
                && gear(EquipmentTemplate.HELMET, parts.get(1), parts.get(2)).isEmpty(), "socket rune compatibility");
            rune.setDamageValue(rune.getMaxDamage());
            var named = raw.copy();
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Keepsake"));
            for (var supply : List.of(part, rune.copy(), named, new ItemStack(Items.LEATHER))) {
                var blocked = new AnvilUpdateEvent(rune, supply, "", 0, p);
                NeoForge.EVENT_BUS.post(blocked);
                test.assertTrue(blocked.isCanceled() && blocked.getOutput().isEmpty(), "repair consumed another component");
            }
            var repaired = new AnvilUpdateEvent(rune, bulk, "", 0, p);
            NeoForge.EVENT_BUS.post(repaired);
            test.assertTrue(!repaired.getOutput().isDamaged() && repaired.getOutput().getEnchantments().getLevel(boots) == 1
                && repaired.getMaterialCost() == 2 && repaired.getCost() == 0 && !repaired.isCanceled()
                && rune.getDamageValue() == rune.getMaxDamage() && bulk.getCount() == 2,
                "free repair changed inputs, charged XP or lost a rune");
            parts.set(slot, repaired.getOutput());
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "animal_parts")
    public static void practiceAndUpgrade(GameTestHelper test) {
        var p = survivor(test);
        var pos = new BlockPos(3, 1, 2);
        test.setBlock(pos, Materials.ASSEMBLY_TABLE.get());
        var station = test.absolutePos(pos);
        var hit = new BlockHitResult(station.getCenter(), Direction.UP, station, false);
        var bow = gear(EquipmentTemplate.BOW, Materials.HARD_HORN.toStack(), Materials.SINEW.toStack());
        for (int i = 0; i < 20; i++) bow.hurtAndBreak(1, p, EquipmentSlot.MAINHAND);
        var parts = Equipment.parts(bow);
        for (int slot = 1; slot <= 2; slot++) {
            var part = parts.get(slot);
            test.assertTrue(part.getDamageValue() == 20, "protection avoided fitting wear");
            p.setItemInHand(InteractionHand.MAIN_HAND, part.copy());
            p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            p.setShiftKeyDown(false);
            AssemblyInputs.honePower(test,station,p);
            p.setShiftKeyDown(true);
            var honed = p.getMainHandItem().copy();
            test.assertTrue(honed.getMaxDamage() > part.getMaxDamage()
                    && Math.abs(honed.getDamageValue()-part.getDamageValue())<=1, "honing or wear lost");
            p.setItemInHand(InteractionHand.OFF_HAND, part.copy());
            NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, station, hit));
            test.assertTrue(ItemStack.matches(p.getOffhandItem(), part) && ItemStack.matches(p.getMainHandItem(), honed),
                "reinforcement ate a spare");
            p.setItemInHand(InteractionHand.OFF_HAND, part.getItem().getDefaultInstance());
            NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, station, hit));
            test.assertTrue(p.getOffhandItem().isEmpty() && p.getMainHandItem().getMaxDamage() > honed.getMaxDamage(),
                "raw material reinforcement failed");
            parts.set(slot, p.getMainHandItem().copy());
        }
        var rebuilt = Equipment.parts(Equipment.withParts(bow, parts));
        test.assertTrue(ItemStack.matches(parts.get(1), rebuilt.get(1)) && ItemStack.matches(parts.get(2), rebuilt.get(2)),
            "reassembly reset growth");
        test.succeed();
    }
}
