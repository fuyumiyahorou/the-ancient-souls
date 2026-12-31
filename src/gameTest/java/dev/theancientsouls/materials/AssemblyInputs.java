package dev.theancientsouls.materials;

import com.mojang.authlib.GameProfile;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayer;

import static dev.theancientsouls.materials.AssemblyMenu.*;

/** Exercise the table's real provider and server container clicks without a client connection. */
public final class AssemblyInputs {
    private AssemblyInputs() {}

    public static FakePlayer artisan(GameTestHelper test, String name) {
        return new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), name)) {
            // FakePlayer otherwise discards every menu request.
            @Override public OptionalInt openMenu(MenuProvider provider) {
                if (containerMenu != inventoryMenu) closeContainer();
                var opened = provider.createMenu(1, getInventory(), this);
                if (opened == null) return OptionalInt.empty();
                containerMenu = opened;
                return OptionalInt.of(opened.containerId);
            }
        };
    }

    public static AssemblyMenu open(GameTestHelper test, BlockPos table, ServerPlayer p) {
        var main = p.getMainHandItem().copy();
        var off = p.getOffhandItem().copy();
        test.useBlock(table, p);
        test.assertTrue(p.containerMenu instanceof AssemblyMenu && ItemStack.matches(main, p.getMainHandItem())
                && ItemStack.matches(off, p.getOffhandItem()), "using the table must only open it");
        return (AssemblyMenu)p.containerMenu;
    }

    public static int slot(int index) {
        if (index < 0 || index >= 36) throw new IllegalArgumentException("missing inventory slot " + index);
        return index < 9 ? 36 + index : index;
    }

    public static void honePower(GameTestHelper test, BlockPos at, ServerPlayer p) {
        var before=p.getMainHandItem().copy();
        var hit=new net.minecraft.world.phys.BlockHitResult(at.getCenter(),net.minecraft.core.Direction.UP,at,false);
        p.gameMode.useItemOn(p,p.level(),p.getMainHandItem(),net.minecraft.world.InteractionHand.MAIN_HAND,hit);
        test.assertTrue(p.containerMenu instanceof AssemblyMenu && ItemStack.matches(before,p.getMainHandItem()),
                "ordinary table use changed held part");
        var menu=(AssemblyMenu)p.containerMenu;
        test.assertTrue(menu.honing() && menu.operation()==AssemblyService.Action.KEEN && menu.stationInputs().isEmpty(),
                "ready part did not open the empty honing page");
        shift(p,p.getInventory().selected);
        int request=menu.confirmationRequest();
        test.assertTrue(ItemStack.matches(before,menu.getSlot(INPUT).getItem()) && menu.ready()
                && menu.clickMenuButton(p,request) && !menu.clickMenuButton(p,request),"power preview or confirmation failed");
        p.closeContainer();
    }

    public static void shift(ServerPlayer p, int... inventorySlots) {
        for (int index : inventorySlots) p.containerMenu.clicked(slot(index), 0, ClickType.QUICK_MOVE, p);
    }

    public static void transfer(ServerPlayer p, int from, int to) {
        var menu = p.containerMenu;
        menu.clicked(from, 0, ClickType.PICKUP, p);
        menu.clicked(to, 0, ClickType.PICKUP, p);
        if (!menu.getCarried().isEmpty()) menu.clicked(from, 0, ClickType.PICKUP, p);
    }

    public static void tool(GameTestHelper test, BlockPos table, ServerPlayer p) {
        var menu = open(test, table, p);
        var inv = p.getInventory();
        int selected = inv.selected;
        shift(p, selected, inv.findSlotMatchingItem(new ItemStack(Items.STICK)),
                inv.findSlotMatchingItem(Materials.PLANT_FIBER.toStack()));
        var preview = menu.getSlot(PREVIEW).getItem().copy();
        test.assertTrue(!preview.isEmpty() && menu.clickMenuButton(p, menu.confirmationRequest()),
                "tool confirmation failed");
        int output = inv.findSlotMatchingItem(preview);
        test.assertTrue(output >= 0, "missing assembled tool");
        if (output != selected) menu.clicked(slot(output), selected, ClickType.SWAP, p);
        p.closeContainer();
        test.assertTrue(ItemStack.matches(p.getMainHandItem(), preview), "tool not in selected hotbar slot");
    }
}
