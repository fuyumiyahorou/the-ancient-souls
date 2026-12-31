package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.enchant.EnchantmentGrid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class AnvilMenuTests {
    private static final String BATCH = "anvil_select";
    private static final BlockPos AT = new BlockPos(2, 1, 2);

    private record Bench(FakePlayer player, AnvilMenu menu) {
        boolean select(int index) {
            return menu.clickMenuButton(player, RepairSelection.BUTTON + index);
        }

        ItemStack slot(int index) {
            return menu.getSlot(index).getItem();
        }

        void take(ClickType click) {
            menu.clicked(AnvilMenu.RESULT_SLOT, 0, click, player);
        }
    }

    private static Bench open(GameTestHelper test) {
        test.setBlock(AT.below(), Blocks.STONE);
        test.setBlock(AT, Blocks.ANVIL);
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "artisan"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(AT.south()).getBottomCenter());
        player.getInventory().clearContent();
        var menu = new AnvilMenu(1, player.getInventory(), ContainerLevelAccess.create(level, test.absolutePos(AT)));
        player.containerMenu = menu;
        test.assertTrue(menu.stillValid(player) && player.experienceLevel == 0 && !player.hasInfiniteMaterials(),
                "survival player must be in range of an actual anvil");
        return new Bench(player, menu);
    }

    /** Physical order differs from the template. Blade and guard both take iron, but need different amounts. */
    private static ItemStack sword(GameTestHelper test) {
        var blade = Equipment.head("sword", "iron");
        blade.setDamageValue(12);
        var guard = Equipment.guard("iron");
        guard.setDamageValue(guard.getMaxDamage());
        guard.set(DataComponents.CUSTOM_NAME, Component.literal("West gate"));
        var rune = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.UNBREAKING);
        guard.enchant(rune, 2);
        test.assertTrue(EnchantmentGrid.save(guard, Map.of(rune, 7)), "guard rune placement");
        var sword = EquipmentTemplate.SWORD.assemble(List.of(blade, new ItemStack(Items.STICK),
                guard, new ItemStack(Items.STRING)));
        test.assertTrue(!sword.isEmpty() && !sword.isEnchanted(), "broken guard must retain its dormant rune");
        return sword;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void chooseGuardAndTakeOnce(GameTestHelper test) {
        var bench = open(test);
        var menu = bench.menu();
        var player = bench.player();
        var original = sword(test);
        menu.getSlot(0).set(original.copy());
        test.assertTrue(bench.slot(2).isEmpty() && bench.select(3)
                && RepairSelection.selected(menu) == 3, "inspect guard before supplying material");
        bench.take(ClickType.PICKUP);
        test.assertTrue(menu.getCarried().isEmpty() && ItemStack.matches(original, bench.slot(0)),
                "inspection produced a free copy");
        menu.getSlot(1).set(new ItemStack(Items.IRON_INGOT, 5));
        test.assertTrue(RepairSelection.selected(menu) == 3 && menu.getCost() == 0
                && menu.getSlot(2).mayPickup(player), "matching material must keep the selected guard");
        var preview = bench.slot(2).copy();
        var expected = Equipment.parts(original);
        expected.get(3).setDamageValue(0);
        expected.get(3).remove(DataComponents.REPAIR_COST);
        var actual = Equipment.parts(preview);
        test.assertTrue(actual.size() == 4 && preview.isEnchanted(), "guard rune did not reactivate");
        for (int i = 0; i < 4; ++i)
            test.assertTrue(ItemStack.matches(expected.get(i), actual.get(i)), "changed part or lost data in slot " + i);
        test.assertTrue(ItemStack.matches(original, bench.slot(0)) && bench.slot(1).getCount() == 5,
                "preview mutated an input");
        bench.take(ClickType.PICKUP);
        test.assertTrue(ItemStack.matches(preview, menu.getCarried()) && bench.slot(0).isEmpty()
                && bench.slot(2).isEmpty() && bench.slot(1).getCount() == 3 && player.experienceLevel == 0,
                "guard repair did not consume exactly two ingots");
        menu.clicked(3, 0, ClickType.PICKUP, player);
        bench.take(ClickType.QUICK_MOVE);
        test.assertTrue(menu.getCarried().isEmpty() && player.getInventory().countItem(original.getItem()) == 1
                && bench.slot(1).getCount() == 3 && RepairSelection.selected(menu) == -1,
                "result could be reclaimed");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void switchTargetAndQuickMove(GameTestHelper test) {
        var bench = open(test);
        var menu = bench.menu();
        var original = sword(test);
        menu.getSlot(0).set(original.copy());
        menu.getSlot(1).set(new ItemStack(Items.IRON_INGOT, 4));
        test.assertTrue(RepairSelection.selected(menu) == 0 && bench.select(3)
                && bench.slot(2).getDamageValue() == 12 && bench.select(0),
                "default blade, guard and back to blade");
        var preview = bench.slot(2).copy();
        test.assertTrue(!preview.isEmpty() && preview.getDamageValue() == 0 && !preview.isEnchanted()
                && ItemStack.matches(Equipment.parts(preview).get(3), Equipment.parts(original).get(3)),
                "blade quote must leave the disabled guard alone");
        var inv = bench.player().getInventory();
        for (int i = 0; i < inv.items.size(); ++i) inv.setItem(i, new ItemStack(Items.DIRT, 64));
        bench.take(ClickType.QUICK_MOVE);
        test.assertTrue(ItemStack.matches(original, bench.slot(0)) && ItemStack.matches(preview, bench.slot(2))
                && bench.slot(1).getCount() == 4 && inv.countItem(original.getItem()) == 0,
                "full inventory lost inputs or received an item");
        inv.setItem(8, ItemStack.EMPTY);
        bench.take(ClickType.QUICK_MOVE);
        test.assertTrue(ItemStack.matches(preview, inv.getItem(8)) && bench.slot(1).getCount() == 3
                && bench.slot(0).isEmpty() && bench.slot(2).isEmpty() && menu.getCarried().isEmpty(),
                "shift-click did not use the new one-ingot quote");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectStaleRepairButtons(GameTestHelper test) {
        var bench = open(test);
        var menu = bench.menu();
        menu.getSlot(0).set(sword(test));
        menu.getSlot(1).set(new ItemStack(Items.IRON_INGOT, 3));
        test.assertTrue(bench.select(3), "valid guard button");
        var preview = bench.slot(2).copy();
        test.assertTrue(!bench.select(1) && !bench.select(4) && !menu.clickMenuButton(bench.player(), -1)
                && RepairSelection.selected(menu) == 3 && ItemStack.matches(preview, bench.slot(2)),
                "bad button changed a valid selection");
        var pick = Equipment.create("pickaxe", "iron");
        var parts = Equipment.parts(pick);
        parts.getFirst().setDamageValue(30);
        menu.getSlot(0).set(Equipment.withParts(pick, parts));
        test.assertTrue(RepairSelection.selected(menu) == 0 && !bench.select(3)
                && bench.slot(2).is(pick.getItem()) && !bench.slot(2).isDamaged(),
                "guard selection leaked into a three-part tool");
        menu.getSlot(1).set(new ItemStack(Items.APPLE));
        bench.take(ClickType.PICKUP);
        test.assertTrue(bench.slot(2).isEmpty() && menu.getCarried().isEmpty() && !bench.select(0)
                && bench.slot(1).is(Items.APPLE) && bench.slot(0).getDamageValue() == 30,
                "invalid material left a claimable result");
        menu.getSlot(0).set(sword(test));
        menu.getSlot(1).set(new ItemStack(Items.IRON_INGOT, 2));
        bench.player().containerMenu = bench.player().inventoryMenu;
        test.assertTrue(!bench.select(3) && !menu.getSlot(2).mayPickup(bench.player())
                && menu.quickMoveStack(bench.player(), 2).isEmpty(), "closed anvil still accepts commands");
        bench.player().containerMenu = menu;
        test.setBlock(AT, Blocks.AIR);
        test.assertTrue(!menu.stillValid(bench.player()) && !bench.select(3), "missing anvil still accepts commands");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void changedStacksInvalidateQuote(GameTestHelper test) {
        var bench = open(test);
        var menu = bench.menu();
        var original = sword(test);
        menu.getSlot(0).set(original.copy());
        menu.getSlot(1).set(new ItemStack(Items.IRON_INGOT, 2));
        test.assertTrue(bench.select(3) && !Equipment.parts(bench.slot(2)).get(3).isDamaged(),
                "expected full guard repair");
        // Simulate a mod changing the stack in place before notifying the container.
        bench.slot(1).shrink(1);
        bench.take(ClickType.PICKUP);
        test.assertTrue(menu.getCarried().isEmpty() && menu.quickMoveStack(bench.player(), 2).isEmpty()
                && !bench.select(0) && bench.slot(1).getCount() == 1 && ItemStack.matches(bench.slot(0), original),
                "stale two-ingot quote paid out with a single ingot");
        menu.getSlot(1).setChanged();
        int remainingDamage = Equipment.parts(original).get(3).getMaxDamage() / 2;
        test.assertTrue(RepairSelection.selected(menu) == 3 && menu.getSlot(2).mayPickup(bench.player())
                && Equipment.parts(bench.slot(2)).get(3).getDamageValue() == remainingDamage,
                "recomputed one-ingot quote did not restore half the guard");
        bench.slot(2).set(DataComponents.CUSTOM_NAME, Component.literal("Tampered"));
        bench.take(ClickType.QUICK_MOVE);
        test.assertTrue(menu.quickMoveStack(bench.player(), 2).isEmpty() && bench.player().getInventory().isEmpty()
                && ItemStack.matches(bench.slot(0), original) && bench.slot(1).getCount() == 1,
                "tampered repair result could be taken");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void renameWithRepairChargesOnce(GameTestHelper test) {
        var bench = open(test);
        var menu = bench.menu();
        var blade = Equipment.head("sword", "iron");
        blade.setDamageValue(13);
        blade.set(DataComponents.REPAIR_COST, 63);
        menu.getSlot(0).set(blade.copy());
        menu.getSlot(1).set(new ItemStack(Items.IRON_INGOT, 2));
        test.assertTrue(menu.getCost() == 0 && menu.getSlot(2).mayPickup(bench.player()), "pure repair cost");
        menu.setItemName("North star");
        test.assertTrue(menu.getCost() == 1 && !menu.getSlot(2).mayPickup(bench.player()), "rename fee");
        bench.take(ClickType.PICKUP);
        bench.take(ClickType.QUICK_MOVE);
        test.assertTrue(menu.getCarried().isEmpty() && ItemStack.matches(blade, bench.slot(0))
                && bench.slot(1).getCount() == 2 && bench.player().getInventory().isEmpty(),
                "rename obtained without experience");
        bench.player().giveExperienceLevels(1);
        bench.take(ClickType.PICKUP);
        var result = menu.getCarried();
        test.assertTrue(result.is(blade.getItem()) && !result.isDamaged() && result.getHoverName().getString().equals("North star")
                && result.getOrDefault(DataComponents.REPAIR_COST, 0) == 0 && bench.player().experienceLevel == 0
                && bench.slot(1).getCount() == 1 && bench.slot(0).isEmpty(), "incorrect rename, repair or payment");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bookCannotReuseFreeRepair(GameTestHelper test) {
        var bench = open(test);
        var menu = bench.menu();
        var blade = Equipment.head("sword", "iron");
        blade.setDamageValue(7);
        menu.getSlot(0).set(blade.copy());
        menu.getSlot(1).set(new ItemStack(Items.IRON_INGOT));
        test.assertTrue(menu.getCost() == 0 && menu.getSlot(2).mayPickup(bench.player()), "missing free repair");
        var sharp = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SHARPNESS);
        var runes = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        runes.set(sharp, 2);
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        EnchantmentHelper.setEnchantments(book, runes.toImmutable());
        menu.getSlot(1).set(book.copy());
        int fee = 4 * sharp.value().getAnvilCost();
        test.assertTrue(menu.getCost() == fee && !menu.getSlot(2).mayPickup(bench.player())
                && !bench.select(0) && bench.slot(2).getEnchantments().getLevel(sharp) == 2,
                "part repair overrode enchantment billing");
        bench.take(ClickType.QUICK_MOVE);
        test.assertTrue(ItemStack.matches(bench.slot(1), book) && ItemStack.matches(bench.slot(0), blade),
                "unpaid book consumed");
        bench.player().giveExperienceLevels(fee);
        bench.take(ClickType.PICKUP);
        test.assertTrue(menu.getCarried().getDamageValue() == 7 && menu.getCarried().getEnchantments().getLevel(sharp) == 2
                && bench.player().experienceLevel == 0 && bench.slot(0).isEmpty() && bench.slot(1).isEmpty(),
                "enchanting gave a free repair or charged the wrong fee");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void vanillaNameTagStillCostsALevel(GameTestHelper test) {
        var bench = open(test);
        var menu = bench.menu();
        menu.getSlot(0).set(new ItemStack(Items.NAME_TAG));
        menu.setItemName("Juniper");
        test.assertTrue(RepairSelection.selected(menu) == -1 && !bench.select(0) && menu.getCost() == 1
                && !menu.getSlot(2).mayPickup(bench.player()), "ordinary name tag entered repair mode");
        bench.player().giveExperienceLevels(1);
        bench.take(ClickType.PICKUP);
        test.assertTrue(menu.getCarried().is(Items.NAME_TAG) && menu.getCarried().getHoverName().getString().equals("Juniper")
                && bench.player().experienceLevel == 0 && bench.slot(0).isEmpty(), "vanilla rename changed");
        test.succeed();
    }
}
