package dev.theancientsouls.materials;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.equipment.EquipmentTemplate.AXE;
import static dev.theancientsouls.materials.AssemblyMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CraftingSkillTests {
    private static final String BATCH = "crafting_skill";
    private static final BlockPos TABLE = new BlockPos(2, 1, 2);

    // A full pack with twenty ordinary heads, two protected heads and a split handle stack.
    private static FakePlayer stock(GameTestHelper test, int skill) {
        test.setBlock(TABLE, Materials.ASSEMBLY_TABLE.get());
        test.setBlock(TABLE.above(), Blocks.GRINDSTONE);
        var p = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "batchmaker"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(TABLE.south()).getBottomCenter());
        PlayerState.setSkill(p, "crafting", skill);
        var inv = p.getInventory();
        var head = AXE.options(0).getFirst();
        for (int i = 0; i < inv.items.size(); i++) inv.setItem(i, new ItemStack(Items.COAL));
        inv.setItem(0, head.copy());
        inv.getItem(0).set(DataComponents.CUSTOM_NAME, Component.literal("Reserved"));
        inv.setItem(1, head.copy());
        inv.getItem(1).setDamageValue(1);
        for (int i = 9; i < 29; i++) inv.setItem(i, head.copy());
        inv.setItem(29, new ItemStack(Items.STICK, 7));
        inv.setItem(30, new ItemStack(Items.STICK, 13));
        inv.setItem(31, new ItemStack(Items.LEATHER, 20));
        return p;
    }

    private static AssemblyMenu open(GameTestHelper test, FakePlayer p) {
        var menu = new AssemblyMenu(1, p, test.absolutePos(TABLE));
        p.containerMenu = menu;
        AssemblyInputs.shift(p, 9, 29, 31);
        test.assertTrue(menu.template() == AXE && menu.canSavePlan() && menu.ready()
            && menu.clickMenuButton(p, menu.request(SAVE_PLAN))
            && menu.planning() && menu.stationInputs().isEmpty() && menu.ready() == !p.isCreative(),
            "workshop did not save the selected axe or restore its inputs");
        return menu;
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void noviceAndExpertSettlement(GameTestHelper test) {
        for (int skill : new int[]{1, 11}) {
            var p = stock(test, skill);
            PlayerState.setPerk(p, "crafting", skill == 1 ? 10 : 0);
            var inv = p.getInventory();
            var named = inv.getItem(0).copy();
            var worn = inv.getItem(1).copy();
            var product = AXE.assemble(List.of(inv.getItem(9).copy(), new ItemStack(Items.STICK),
                new ItemStack(Items.LEATHER)));
            var menu = open(test, p);
            int amount = skill == 1 ? 8 : 18;
            test.assertTrue(menu.batchLimit() == amount && menu.batchCount() == amount
                && inv.countItem(Items.STICK) == 20, "wrong skill preview or preview consumed materials");
            int request = menu.request(MAKE_ALL);
            test.assertTrue(menu.clickMenuButton(p, request) && !menu.clickMenuButton(p, request),
                "batch failed or accepted twice");
            for (int i = 9; i < 29; i++)
                test.assertTrue(ItemStack.matches(inv.getItem(i), i < 9 + amount ? product : AXE.options(0).getFirst()),
                    "wrong head or product in slot " + i);
            test.assertTrue(inv.countItem(Items.STICK) == 20 - amount && inv.countItem(Items.LEATHER) == 20 - amount
                && inv.countItem(Items.COAL) == 11 && ItemStack.matches(inv.getItem(0), named)
                && ItemStack.matches(inv.getItem(1), worn), "material losses or protected head consumed");
            test.assertTrue(menu.batchCount() == Math.min(amount, 20 - amount), "next preview exceeds stock");
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void refreshAndRejectStaleSkill(GameTestHelper test) {
        var p = stock(test, 1);
        var menu = open(test, p);
        for (int skill = 2; skill <= 11; skill++) {
            PlayerState.setSkill(p, "crafting", skill);
            menu.broadcastChanges();
            test.assertTrue(menu.batchLimit() == 7 + skill && menu.batchCount() == menu.batchLimit(),
                "wrong refreshed batch at skill " + skill);
        }
        int old = menu.request(MAKE_ALL);
        PlayerState.setSkill(p, "crafting", 1);
        test.assertTrue(!menu.clickMenuButton(p, old) && menu.batchCount() == 8
            && p.getInventory().countItem(Items.LEATHER) == 20, "stale skill overrode the current cap");
        PlayerState.setSkill(p, "crafting", Integer.MAX_VALUE);
        menu.broadcastChanges();
        test.assertTrue(menu.batchCount() == 18, "invalid skill escaped the maximum");
        p.getInventory().getItem(31).setCount(3);
        menu.broadcastChanges();
        test.assertTrue(menu.batchCount() == 3 && menu.clickMenuButton(p, menu.request(MAKE_ALL))
            && menu.batchCount() == 0 && menu.missing(2) && p.getInventory().countItem(Items.STICK) == 17,
            "short binding stack failed to limit settlement");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void noSpaceForCreativeCopies(GameTestHelper test) {
        var p = stock(test, 11);
        p.setGameMode(GameType.CREATIVE);
        var menu = open(test, p);
        test.assertTrue(menu.batchCount() == 0 && !menu.clickMenuButton(p, menu.request(MAKE_ALL)),
            "full creative inventory received outputs");
        var inv = p.getInventory();
        inv.setItem(35, ItemStack.EMPTY);
        menu.broadcastChanges();
        test.assertTrue(menu.batchCount() == 1 && menu.clickMenuButton(p, menu.request(MAKE_ALL))
            && !inv.getItem(35).isEmpty() && inv.countItem(Items.STICK) == 20 && inv.countItem(Items.LEATHER) == 20,
            "creative output ignored available space or spent parts");
        test.succeed();
    }
}
