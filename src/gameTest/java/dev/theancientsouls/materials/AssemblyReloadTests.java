package dev.theancientsouls.materials;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopFixture;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.materials.AssemblyMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AssemblyReloadTests {
    private static final BlockPos AT = new BlockPos(2, 1, 2);

    private static FakePlayer artisan(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "smith"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(AT.south()).getBottomCenter());
        test.setBlock(AT, Materials.ASSEMBLY_TABLE.get());
        test.setBlock(AT.above(), Blocks.GRINDSTONE);
        player.getInventory().clearContent();
        player.containerMenu = new AssemblyMenu(1, player, test.absolutePos(AT));
        return player;
    }

    private static WorkshopRules regrade() {
        var base = Workshop.current();
        var materials = new HashMap<>(base.materials());
        materials.put("iron", new WorkshopRules.Material(20, 5, 5));
        return new WorkshopRules(materials, base.weights(), base.runes());
    }

    @GameTest(template = "empty", batch = "assembly_reload")
    public static void oldManualAndBatchRequestsCannotSpendMaterials(GameTestHelper test) {
        var player = artisan(test);
        var inv = player.getInventory();
        var menu = (AssemblyMenu) player.containerMenu;
        inv.setItem(9, Equipment.parts(Equipment.create("sword", "iron")).getFirst());
        inv.setItem(10, new ItemStack(Items.STICK, 2));
        inv.setItem(11, Equipment.guard("iron"));
        inv.setItem(12, new ItemStack(Items.STRING, 2));
        AssemblyInputs.shift(player, 9, 10, 11, 12);
        int manual = menu.request(CONFIRM);
        test.assertTrue(menu.ready(), "manual preview");
        WorkshopFixture.run(regrade(), () -> {
            test.assertTrue(!menu.clickMenuButton(player, manual) && !menu.clickMenuButton(player, manual)
                    && !menu.ready() && menu.stationInputs().isEmpty() && Equipment.isHead(inv.getItem(9))
                    && inv.getItem(10).getCount() == 2 && Equipment.isGuard(inv.getItem(11)) && inv.getItem(12).getCount() == 2,
                "manual request crossed a rules change");
            AssemblyInputs.shift(player, 9, 10, 11, 12);
            test.assertTrue(menu.clickMenuButton(player, menu.request(SAVE_PLAN)) && menu.batchCount() == 1,
                "new quote could not be saved");
            int make = menu.request(MAKE_ALL);
            var sword = EquipmentTemplate.SWORD;
            var plan = AssemblyPlan.prepare(player, sword, AssemblyPlan.load(player, sword));
            test.assertTrue(plan.count() == 1 && plan.current(player), "direct plan not prepared");
            WorkshopFixture.run(WorkshopRules.DEFAULTS, () -> {
                test.assertTrue(!plan.current(player) && !plan.commit(player, 1)
                        && !menu.clickMenuButton(player, make) && !menu.clickMenuButton(player, make)
                        && inv.getItem(10).getCount() == 2 && inv.getItem(12).getCount() == 2,
                    "batch consumed a stale transaction");
                test.assertTrue(!menu.planning() && menu.clickMenuButton(player, menu.request(OPEN_PLAN)),
                    "reload failed to reopen the stored recipe");
                int fresh = menu.request(MAKE_ONE);
                test.assertTrue(menu.clickMenuButton(player, fresh) && !menu.clickMenuButton(player, fresh)
                        && Equipment.parts(inv.getItem(9)).size() == 4 && inv.getItem(11).isEmpty()
                        && inv.getItem(10).getCount() == 1 && inv.getItem(12).getCount() == 1,
                    "fresh request did not consume exactly one set");
            });
        });
        test.succeed();
    }

    @GameTest(template = "empty", batch = "assembly_reload")
    public static void legacyBladeReturnsWithLiveWearAfterReload(GameTestHelper test) {
        var player = artisan(test);
        var inv = player.getInventory();
        var menu = (AssemblyMenu) player.containerMenu;
        var sword = Equipment.create("sword", "iron");
        var stored = Equipment.parts(sword);
        var name = Component.literal("Handed down");
        stored.getFirst().set(DataComponents.CUSTOM_NAME, name);
        sword = Equipment.withParts(sword, stored);
        sword.set(DataComponents.DAMAGE, 142);
        var original = sword.copy();
        inv.setItem(9, sword);
        AssemblyInputs.shift(player, 9);
        test.assertTrue(menu.ready() && menu.legacy() && menu.columns() == 3, "legacy recovery unavailable");
        WorkshopFixture.run(regrade(), () -> {
            menu.clicked(CONFIRM, 0, ClickType.PICKUP, player);
            test.assertTrue(ItemStack.matches(inv.getItem(9), original)
                    && inv.getItem(0).isEmpty(), "raw stale click detached the sword");
            AssemblyInputs.shift(player, 9);
            test.assertTrue(menu.clickMenuButton(player, menu.request(CONFIRM))
                    && Equipment.isHead(inv.getItem(0)) && inv.getItem(0).getDamageValue() == 142
                    && name.equals(inv.getItem(0).get(DataComponents.CUSTOM_NAME))
                    && ItemStack.matches(inv.getItem(1), stored.get(1))
                    && ItemStack.matches(inv.getItem(2), stored.get(2)) && inv.getItem(3).isEmpty() && inv.getItem(9).isEmpty(),
                "blade wear or name lost, or a fourth part fabricated");
        });
        test.succeed();
    }
}
