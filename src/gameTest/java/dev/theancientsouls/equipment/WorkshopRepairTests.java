package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopFixture;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorkshopRepairTests {
    private static final BlockPos AT = new BlockPos(2, 1, 2);

    private static FakePlayer artisan(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "smith"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(AT.south()).getBottomCenter());
        player.getInventory().clearContent();
        return player;
    }

    private static AnvilMenu open(GameTestHelper test, FakePlayer player, ItemStack item) {
        test.setBlock(AT.below(), Blocks.STONE);
        test.setBlock(AT, Blocks.ANVIL);
        var menu = new AnvilMenu(1, player.getInventory(),
            ContainerLevelAccess.create(test.getLevel(), test.absolutePos(AT)));
        player.containerMenu = menu;
        menu.getSlot(0).set(item);
        menu.getSlot(1).set(new ItemStack(Items.IRON_INGOT, 3));
        return menu;
    }

    @GameTest(template = "empty", batch = "repair_reload")
    public static void skilledGuardRepairSpendsItsOwnQuote(GameTestHelper test) {
        var player = artisan(test);
        PlayerState.setSkill(player, "crafting", 11);
        PlayerState.setPerk(player, "crafting", 10);
        var blade = Equipment.head("sword", "iron");
        blade.setDamageValue(109);
        var guard = Equipment.guard("iron");
        guard.setDamageValue(guard.getMaxDamage());
        var rune = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
            .getHolderOrThrow(Enchantments.UNBREAKING);
        guard.enchant(rune, 1);
        guard.set(DataComponents.CUSTOM_NAME, Component.literal("Guard"));
        var sword = EquipmentTemplate.SWORD.assemble(List.of(blade, new ItemStack(Items.STICK),
            guard, new ItemStack(Items.STRING)));
        var menu = open(test, player, sword.copy());
        test.assertTrue(menu.clickMenuButton(player, RepairSelection.BUTTON + 3)
                && menu.getSlot(2).mayPickup(player) && menu.getCost() == 0,
            "specialist cannot take selected repair");
        var quote = RepairSelection.options(menu).stream().filter(q -> q.index() == 3).findFirst().orElseThrow();
        test.assertTrue(quote.units() == 1 && quote.after() == guard.getMaxDamage()
                && ItemStack.matches(quote.result(), menu.getSlot(2).getItem()), "guard preview and output differ");
        menu.clicked(2, 0, ClickType.PICKUP, player);
        guard.setDamageValue(0);
        guard.remove(DataComponents.REPAIR_COST);
        var actual = Equipment.parts(menu.getCarried());
        test.assertTrue(actual.size() == 4, "repaired sword lost its parts");
        test.assertTrue(ItemStack.matches(actual.getFirst(), blade), "blade changed " + actual.getFirst().getComponentsPatch());
        test.assertTrue(ItemStack.matches(actual.get(3), guard), "guard changed " + actual.get(3).getComponentsPatch()
                + " expected " + guard.getComponentsPatch());
        test.assertTrue(menu.getCarried().getEnchantments().getLevel(rune) == 1, "guard rune not active");
        test.assertTrue(menu.getSlot(1).getItem().getCount() == 2 && menu.getSlot(0).getItem().isEmpty()
                && !menu.getSlot(2).hasItem(), "repair consumed incorrect amount " + menu.getSlot(1).getItem());
        test.succeed();
    }

    @GameTest(template = "empty", batch = "repair_reload")
    public static void rejectChangedRulesAndCraftingRate(GameTestHelper test) {
        var player = artisan(test);
        var axe = Equipment.create("axe", "iron");
        axe.setDamageValue(161);
        var menu = open(test, player, axe.copy());
        test.assertTrue(menu.getSlot(2).mayPickup(player) && RepairSelection.options(menu).getFirst().units() == 2,
            "missing ordinary repair");
        var base = Workshop.current();
        var materials = new HashMap<>(base.materials());
        materials.put("iron", new WorkshopRules.Material(21, 4, 5));
        WorkshopFixture.run(new WorkshopRules(materials, base.weights(), base.runes()), () -> {
            test.assertTrue(!menu.getSlot(2).mayPickup(player) && menu.quickMoveStack(player, 2).isEmpty()
                    && !menu.clickMenuButton(player, RepairSelection.BUTTON)
                    && ItemStack.matches(axe, menu.getSlot(0).getItem()) && menu.getSlot(1).getItem().getCount() == 3,
                "old repair survived a workshop change");
            menu.createResult();
            test.assertTrue(menu.getSlot(2).mayPickup(player), "replacement quote not accepted");
            PlayerState.setSkill(player, "crafting", 11);
            test.assertTrue(!menu.getSlot(2).mayPickup(player), "repair used an obsolete skill percentage");
            menu.createResult();
            var quote = RepairSelection.options(menu).getFirst();
            test.assertTrue(quote.units() == 1 && quote.percent() == 70 && menu.getSlot(2).mayPickup(player),
                "fresh quote ignored skill");
            menu.clicked(2, 0, ClickType.PICKUP, player);
            test.assertTrue(ItemStack.matches(menu.getCarried(), quote.result())
                    && menu.getSlot(1).getItem().getCount() == 2, "fresh repair did not pay the new rate");
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = "repair_reload")
    public static void fieldSwapKeepsWearAndRejectsInvalidStacks(GameTestHelper test) {
        var player = artisan(test);
        player.setShiftKeyDown(true);
        var gear = Equipment.create("axe", "iron");
        gear.setDamageValue(75);
        test.assertTrue(EquipmentEvents.installedParts(gear).getStackInSlot(0).getDamageValue() == 75,
            "direct wear missing from attached parts");
        gear.set(DataComponents.DAMAGE, 126);
        var old = gear.copy();
        player.setItemInHand(InteractionHand.MAIN_HAND, gear);
        var spare = Equipment.head("axe", "steel");
        player.setItemInHand(InteractionHand.OFF_HAND, spare.copyWithCount(2));
        EquipmentEvents.swap(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
        test.assertTrue(ItemStack.matches(player.getMainHandItem(), old) && player.getOffhandItem().getCount() == 2,
            "invalid spare stack was consumed");
        player.setItemInHand(InteractionHand.OFF_HAND, spare.copy());
        var canceled = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
        canceled.setCanceled(true);
        EquipmentEvents.swap(canceled);
        test.assertTrue(ItemStack.matches(player.getMainHandItem(), old)
                && ItemStack.matches(player.getOffhandItem(), spare), "canceled swap mutated either hand");
        EquipmentEvents.swap(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
        var returned = player.getOffhandItem();
        test.assertTrue(returned.is(Equipment.head("axe", "iron").getItem()) && returned.getDamageValue() == 126
                && ItemStack.matches(Equipment.parts(player.getMainHandItem()).getFirst(), spare)
                && !player.getMainHandItem().isDamaged(), "swap repaired the old blade or damaged its replacement");
        test.succeed();
    }
}
