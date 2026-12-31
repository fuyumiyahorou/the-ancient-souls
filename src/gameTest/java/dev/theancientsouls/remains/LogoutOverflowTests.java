package dev.theancientsouls.remains;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.remains.RemainsCheckpointTests.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LogoutOverflowTests {
    private static final BlockPos ORIGIN = new BlockPos(2, 1, 2);

    private static ServerPlayer player(GameTestHelper test) {
        test.setBlock(ORIGIN.below(), Blocks.STONE);
        var id = UUID.randomUUID();
        var p = join(test, new GameProfile(id, "load-" + id.toString().substring(0, 8)));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(ORIGIN).getBottomCenter());
        p.getInventory().clearContent();
        PlayerState.setSouls(p, 23);
        return p;
    }

    private static CraftingMenu table(GameTestHelper test, ServerPlayer p) {
        test.setBlock(ORIGIN.east(), Blocks.CRAFTING_TABLE);
        var menu = new CraftingMenu(1, p.getInventory(),
                ContainerLevelAccess.create(test.getLevel(), test.absolutePos(ORIGIN.east())));
        p.containerMenu = menu;
        return menu;
    }

    @GameTest(template = "empty")
    public static void fullDisconnectKeepsPartialMergeAndLoadedPackOnce(GameTestHelper test) {
        var p = player(test);
        try {
            for (int i = 0; i < 36; i++) p.getInventory().setItem(i, new ItemStack(Items.STONE, 64));
            p.getInventory().setItem(13, new ItemStack(Items.DIAMOND, 61));
            var worn = Accessories.encode(p, List.of(Accessories.FRAME_PACK.toStack(), ItemStack.EMPTY,
                    ItemStack.EMPTY, Accessories.MINER_RING.toStack(), ItemStack.EMPTY));
            Accessories.replace(p, worn);
            var bag = Accessories.TRAVEL_PACK.toStack();
            bag.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
                    List.of(ItemStack.EMPTY, new ItemStack(Items.EMERALD, 7))));
            var menu = table(test, p);
            menu.getSlot(9).set(bag.copy());
            menu.setCarried(new ItemStack(Items.DIAMOND, 8));
            p = relog(test, p);
            test.assertTrue(graves(p).size() == 1 && p.getInventory().countItem(Items.DIAMOND) == 64
                    && !menu.getSlot(9).hasItem() && menu.getCarried().isEmpty()
                    && MemorialPage.read(p, 0).entries().getFirst().items() == 6,
                    "logout lost the partial stack or last crafting input");
            var before = p.getInventory().save(new ListTag());
            command(p, "swap", 0);
            command(p, "gather", 0);
            test.assertTrue(before.equals(p.getInventory().save(new ListTag())) && graves(p).size() == 1
                    && graves(p).getCompound(0).getInt("Revision") == 0 && worn.equals(Accessories.saved(p)),
                    "full inventory interacted with the overflow as a death swap");
            p.getInventory().removeItemNoUpdate(3);
            command(p, "gather", 0);
            test.assertTrue(p.getInventory().countItem(Items.DIAMOND) == 69 && graves(p).size() == 1
                    && graves(p).getCompound(0).getInt("Revision") == 1, "partial gather was not committed");
            p.getInventory().removeItemNoUpdate(7);
            test.assertTrue(ExchangeLog.prepare(p, graves(p).getCompound(0), -2), "stage overflow claim");
            for (int i = 0; i < 2; i++) {
                p = relog(test, p);
                test.assertTrue(graves(p).isEmpty() && ItemStack.matches(bag, p.getInventory().getItem(7))
                        && p.getInventory().countItem(Accessories.TRAVEL_PACK.get()) == 1
                        && p.getInventory().countItem(Items.DIAMOND) == 69 && PlayerState.souls(p) == 23
                        && worn.equals(Accessories.saved(p)), "replayed overflow changed components, gear or balance");
                test.assertEntityNotPresent(EntityType.ITEM);
            }
            test.succeed();
        } finally { leave(p); }
    }

    @GameTest(template = "empty")
    public static void ninthCraftingInputSurvivesDeathWithoutResult(GameTestHelper test) {
        var p = player(test);
        try {
            var menu = table(test, p);
            for (int i = 1; i <= 9; i++) menu.getSlot(i).set(new ItemStack(Items.DIAMOND));
            test.assertTrue(menu.getSlot(0).getItem().is(Items.DIAMOND_BLOCK), "no output preview");
            p = respawn(test, p);
            test.assertTrue(graves(p).getCompound(0).contains("StationInput8")
                    && MemorialPage.read(p, 0).entries().getFirst().items() == 9, "incomplete crafting snapshot");
            command(p, "gather", 0);
            test.assertTrue(graves(p).isEmpty() && p.getInventory().countItem(Items.DIAMOND) == 9
                    && p.getInventory().countItem(Items.DIAMOND_BLOCK) == 0 && PlayerState.souls(p) == 23,
                    "crafted preview duplicated or lost inputs");
            test.assertEntityNotPresent(EntityType.ITEM);
            test.succeed();
        } finally { leave(p); }
    }

    @GameTest(template = "empty")
    public static void malformedAccessoryRootCannotBeReplacedBySwap(GameTestHelper test) {
        var p = player(test);
        try {
            PlayerState.permanent(p).putString("accessories", "future-rack");
            p.getInventory().setItem(2, new ItemStack(Items.EMERALD, 4));
            p = respawn(test, p);
            Accessories.open(p);
            command(p, "swap", 0);
            test.assertTrue(p.containerMenu == p.inventoryMenu && p.getInventory().isEmpty()
                    && PlayerState.souls(p) == 0 && graves(p).size() == 1, "invalid rack accepted a swap");
            command(p, "gather", 0);
            test.assertTrue(graves(p).isEmpty() && p.getInventory().countItem(Items.EMERALD) == 4
                    && PlayerState.souls(p) == 23 && "future-rack".equals(PlayerState.permanent(p).getString("accessories")),
                    "gather or death overwrote an unknown rack");
            test.succeed();
        } finally { leave(p); }
    }
}
