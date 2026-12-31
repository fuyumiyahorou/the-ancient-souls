package dev.theancientsouls.materials;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.materials.AssemblyMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AssemblyConflictTests {
    private static final String BATCH = "assembly_conflict";
    private static final BlockPos TABLE = new BlockPos(2, 1, 2);

    private static FakePlayer open(GameTestHelper test, List<ItemStack> items) {
        var p = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-bench"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(TABLE.south()).getBottomCenter());
        test.setBlock(TABLE, Materials.ASSEMBLY_TABLE.get());
        test.setBlock(TABLE.above(), Blocks.GRINDSTONE);
        p.getInventory().clearContent();
        for (int i = 0; i < items.size(); i++) p.getInventory().setItem(9+i, items.get(i).copy());
        p.containerMenu = new AssemblyMenu(1, p, test.absolutePos(TABLE));
        return p;
    }

    private static Holder<Enchantment> key(GameTestHelper test, ResourceKey<Enchantment> id) {
        return test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(id);
    }

    // The server may not have translations. Inspect the actual embedded role and enchantment components.
    private static boolean mentions(Component line, Component wanted) {
        if (line.getContents().equals(wanted.getContents())) return true;
        if (line.getContents() instanceof TranslatableContents tr) {
            for (var arg : tr.getArgs()) if (arg instanceof Component nested && mentions(nested, wanted)) return true;
        }
        return line.getSiblings().stream().anyMatch(child -> mentions(child, wanted));
    }

    private static void blocked(GameTestHelper test, FakePlayer p, List<ItemStack> original, int first, int second,
                                Holder<Enchantment> left, Holder<Enchantment> right) {
        var menu = (AssemblyMenu) p.containerMenu;
        var lines = menu.runeProblem();
        test.assertTrue(!menu.ready() && !menu.getSlot(PREVIEW).hasItem()
                && menu.getSlot(CONFIRM).getItem().is(Items.BARRIER) && lines.size() == 2,
                "conflicting preview must show why the product is unavailable");
        for (int i = 0; i < menu.columns(); i++) {
            boolean bad = i == first || i == second;
            test.assertTrue(menu.conflicted(i) == bad && !menu.missing(i)
                    && mentions(lines.getFirst(), menu.role(i)) == bad, "incorrect highlighted role " + i);
        }
        test.assertTrue(mentions(lines.get(1), left.value().description())
                && (right == null || mentions(lines.get(1), right.value().description())), "missing rune name");
        test.assertTrue(!menu.clickMenuButton(p, menu.request(CONFIRM)), "invalid result confirmed");
        menu.clicked(CONFIRM, 0, ClickType.PICKUP, p);
        var remaining = new java.util.ArrayList<>(original);
        for (var slot : menu.slots) {
            if (!slot.isActive() || !slot.hasItem()) continue;
            var matching = remaining.stream().filter(s -> ItemStack.matches(s, slot.getItem())).findFirst();
            test.assertTrue(matching.isPresent(), "blocked assembly changed or duplicated slot " + slot.index);
            remaining.remove(matching.orElseThrow());
        }
        test.assertTrue(remaining.isEmpty(), "blocked assembly lost a material");
        test.assertTrue(menu.getCarried().isEmpty() && p.getInventory().items.stream().noneMatch(Equipment::isEquipment),
                "blocked pickup released a product");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void correctPickaxeConflictWithoutPayingTwice(GameTestHelper test) {
        var silk = key(test, Enchantments.SILK_TOUCH);
        var fortune = key(test, Enchantments.FORTUNE);
        var parts = Equipment.parts(Equipment.create("pickaxe", "iron"));
        parts.getFirst().enchant(silk, 1);
        parts.get(1).enchant(fortune, 3);
        var grip = new ItemStack(Items.BONE);
        var items = List.of(parts.getFirst(), parts.get(1), parts.get(2), grip);
        var p = open(test, items);
        var menu = (AssemblyMenu) p.containerMenu;
        AssemblyInputs.shift(p, 9, 10);
        test.assertTrue(menu.template() == EquipmentTemplate.PICKAXE, "incorrect template");
        blocked(test, p, items, 0, 1, silk, fortune); // The missing tie does not hide a known conflict.
        AssemblyInputs.shift(p, 11);
        blocked(test, p, items, 0, 1, silk, fortune);
        test.assertTrue(EquipmentTemplate.PICKAXE.assemble(items.subList(0,3)).isEmpty()
                && !menu.clickMenuButton(p, menu.confirmationRequest()), "assembly bypassed incompatibility");
        int stale = menu.request(CONFIRM);
        AssemblyInputs.transfer(p, INPUT+1, 10);
        AssemblyInputs.shift(p, 12);
        test.assertTrue(menu.ready() && menu.runeProblem().isEmpty() && !menu.conflicted(0) && !menu.conflicted(1),
                "replacing the grip did not remove both warnings");
        test.assertTrue(!menu.clickMenuButton(p, stale), "stale preview triggered assembly");
        int valid = menu.request(CONFIRM);
        test.assertTrue(menu.clickMenuButton(p, valid) && !menu.clickMenuButton(p, valid), "confirmation replay");
        var inv = p.getInventory();
        var result = inv.getItem(0);
        test.assertTrue(result.getEnchantments().getLevel(silk) == 1 && result.getEnchantments().getLevel(fortune) == 0
                && Equipment.parts(result).get(1).is(Items.BONE) && ItemStack.matches(inv.getItem(10), items.get(1))
                && inv.getItem(9).isEmpty() && inv.getItem(11).isEmpty() && inv.getItem(12).isEmpty()
                && menu.stationInputs().isEmpty(), "wrong parts consumed or stale grip installed");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void singleAndDoubleAxeMapSecondaryToColumnTwo(GameTestHelper test) {
        var silk = key(test, Enchantments.SILK_TOUCH);
        var fortune = key(test, Enchantments.FORTUNE);
        var parts = Equipment.parts(Equipment.create("axe", "iron"));
        var rear = Equipment.parts(Equipment.create("axe", "steel")).getFirst();
        var front = parts.getFirst();
        front.enchant(silk, 1);
        rear.enchant(fortune, 2);
        rear.setDamageValue(rear.getMaxDamage());
        parts.get(1).enchant(fortune, 2);
        var items = List.of(front, parts.get(1), parts.get(2), rear, new ItemStack(Items.BONE));
        var p = open(test, items);
        var menu = (AssemblyMenu) p.containerMenu;
        AssemblyInputs.shift(p, 9, 10, 11);
        test.assertTrue(menu.template() == EquipmentTemplate.AXE, "expected single axe");
        blocked(test, p, items, 0, 1, silk, fortune);
        AssemblyInputs.transfer(p, INPUT+1, 10);
        AssemblyInputs.shift(p, 13);
        test.assertTrue(menu.ready(), "single axe with spare grip");
        AssemblyInputs.shift(p, 12);
        test.assertTrue(menu.template() == EquipmentTemplate.DOUBLE_AXE
                && ItemStack.matches(menu.getSlot(INPUT+1).getItem(), rear), "rear blade lost in template change");
        var conflict = Enchanting.conflict(List.of(front, items.get(4), parts.get(2), rear));
        test.assertTrue(conflict != null && conflict.first() == 0 && conflict.second() == 3, "rear blade storage index");
        blocked(test, p, items, 0, 1, silk, fortune);
        AssemblyInputs.transfer(p, INPUT+1, 12);
        test.assertTrue(!menu.ready() && menu.runeProblem().isEmpty()
                && menu.getSlot(CONFIRM).getItem().is(Items.GRAY_DYE), "clearing rear blade retained a false conflict");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void guardAndTieHaveDistinctColumns(GameTestHelper test) {
        var nature = key(test, Enchantments.BANE_OF_ARTHROPODS);
        var smite = key(test, Enchantments.SMITE);
        var parts = Equipment.parts(Equipment.create("sword", "iron"));
        var guard = Equipment.guard("steel");
        guard.enchant(smite, 1);
        parts.get(2).enchant(nature, 3);
        var items = List.of(parts.getFirst(), parts.get(1), guard, parts.get(2));
        var p = open(test, items);
        AssemblyInputs.shift(p, 9, 10, 11, 12);
        var conflict = Enchanting.conflict(List.of(parts.getFirst(), parts.get(1), parts.get(2), guard));
        test.assertTrue(conflict != null && conflict.first() == 2 && conflict.second() == 3,
                "sword tie and guard storage order");
        blocked(test, p, items, 3, 2, nature, smite);
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void incompatibleGripFitsAnotherTemplate(GameTestHelper test) {
        var charge = key(test, Enchantments.QUICK_CHARGE);
        var grip = new ItemStack(Items.STICK);
        grip.enchant(charge, 1);
        var items = List.of(Fittings.core("bow"), grip, new ItemStack(Items.STRING), Fittings.core("crossbow"));
        var p = open(test, items);
        var menu = (AssemblyMenu) p.containerMenu;
        AssemblyInputs.shift(p, 9, 10, 11);
        blocked(test, p, items, 1, -1, charge, null);
        test.assertTrue(menu.clickMenuButton(p, menu.request(TEMPLATE_BUTTON+EquipmentTemplate.CROSSBOW.ordinal()))
                && ItemStack.matches(p.getInventory().getItem(9), items.getFirst()), "bow core not refunded");
        AssemblyInputs.shift(p, 12, 10, 11);
        test.assertTrue(menu.template() == EquipmentTemplate.CROSSBOW && menu.ready() && menu.runeProblem().isEmpty()
                && menu.getSlot(PREVIEW).getItem().getEnchantments().getLevel(charge) == 1,
                "switching bow to crossbow lost a compatible grip or retained the old warning");
        test.succeed();
    }
}
