package dev.theancientsouls.remains;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.remains.RemainsCheckpointTests.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StationRemainsTests {
    private static final BlockPos ORIGIN = new BlockPos(2, 1, 2);

    private static ServerPlayer player(GameTestHelper test) {
        var id = UUID.randomUUID();
        var p = join(test, new GameProfile(id, "bench-" + id.toString().substring(0, 8)));
        test.setBlock(ORIGIN.below(), Blocks.STONE);
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(ORIGIN).getBottomCenter());
        p.getInventory().clearContent();
        return p;
    }

    private static Container open(GameTestHelper test, ServerPlayer p, Block block, List<ItemStack> items) {
        var at = ORIGIN.east();
        test.setBlock(at.below(), Blocks.STONE);
        test.setBlock(at, block);
        var pos = test.absolutePos(at);
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        if (block == Materials.ASSEMBLY_TABLE.get())
            p.level().getBlockState(pos).useWithoutItem(p.level(), p, hit);
        else Enchanting.interact(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, pos, hit));
        var menu = p.containerMenu;
        test.assertTrue(menu instanceof StationInputs, "missing station inputs for " + block);
        var inputs = ((StationInputs) menu).stationInputs();
        for (int i = 0; i < items.size(); i++) {
            int index = i;
            var slot = menu.slots.stream().filter(s -> s.container == inputs && s.getContainerSlot() == index)
                    .findFirst().orElseThrow();
            menu.setCarried(items.get(i).copy());
            menu.clicked(slot.index, 0, ClickType.PICKUP, p);
            test.assertTrue(menu.getCarried().isEmpty() && ItemStack.matches(items.get(i), inputs.getItem(i)),
                    "manual input " + i + " failed for " + block);
        }
        menu.broadcastChanges();
        return inputs;
    }

    @GameTest(template = "empty")
    public static void disconnectDrainsOnlyRealInputsAndCursor(GameTestHelper test) {
        var p = player(test);
        try {
            var inputs = open(test, p, Blocks.ENCHANTING_TABLE, List.of(new ItemStack(Items.BOOK),
                    Enchanting.LEDGER.toStack(), new ItemStack(Items.LAPIS_LAZULI, 13)));
            var menu = p.containerMenu;
            menu.setCarried(new ItemStack(Items.LAPIS_LAZULI, 5));
            var logout = new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(p);
            Remains.returnStationOnLogout(logout);
            Remains.returnStationOnLogout(logout);
            var inv = p.getInventory();
            test.assertTrue(inputs.isEmpty() && menu.getCarried().isEmpty() && inv.countItem(Items.BOOK)==1
                    && inv.countItem(Enchanting.LEDGER.get())==1 && inv.countItem(Items.LAPIS_LAZULI)==18
                    && inv.items.stream().filter(s -> !s.isEmpty()).count()==3, "station logout lost or copied inputs");
            var saved = inv.save(new ListTag());
            p.closeContainer();
            test.assertTrue(saved.equals(inv.save(new ListTag())), "late menu close changed returned items");
            test.succeed();
        } finally { leave(p); }
    }

    @GameTest(template = "empty")
    public static void enchantingInputsAloneSurviveInterruptedGather(GameTestHelper test) {
        runeInputs(test, Blocks.ENCHANTING_TABLE, List.of(new ItemStack(Items.BOOK),
                Enchanting.LEDGER.toStack(), new ItemStack(Items.LAPIS_LAZULI, 13)));
    }

    @GameTest(template = "empty")
    public static void grindstoneInputsAloneSurviveInterruptedGather(GameTestHelper test) {
        var blade = Equipment.parts(Equipment.create("sword", "iron")).getFirst();
        blade.set(DataComponents.CUSTOM_NAME, Component.literal("Intact blade"));
        runeInputs(test, Blocks.GRINDSTONE, List.of(blade, Enchanting.LEDGER.toStack()));
    }

    private static void runeInputs(GameTestHelper test, Block block, List<ItemStack> items) {
        var p = player(test);
        try {
            var inputs = open(test, p, block, items);
            var menu = p.containerMenu;
            test.assertTrue(p.getInventory().isEmpty() && PlayerState.souls(p) == 0, "not a station-only death");
            p = respawn(test, p);
            test.assertTrue(inputs.isEmpty() && menu.getCarried().isEmpty() && graves(p).size() == 1,
                    "station-only death dropped or lost the inputs");
            test.assertEntityNotPresent(EntityType.ITEM);
            var grave = graves(p).getCompound(0);
            var expected = new Inventory(p);
            for (int i = 0; i < items.size(); i++) expected.setItem(i, items.get(i).copy());
            test.assertTrue(MemorialPage.read(p, 0).entries().getFirst().items()
                    == items.stream().mapToInt(ItemStack::getCount).sum(), "preview counted as an item");
            // A bad station field must not cause the other slots to be collected and the record erased.
            var intact = grave.copy();
            grave.putInt("StationInput1", 0);
            command(p, "gather", 0);
            test.assertTrue(p.getInventory().isEmpty() && graves(p).size() == 1 && grave.getInt("Revision") == 0,
                    "partial recovery from invalid input data");
            grave.put("StationInput1", intact.getCompound("StationInput1"));
            test.assertTrue(ExchangeLog.prepare(p, grave, -2), "could not stage gather");
            for (int login = 0; login < 2; login++) {
                p = relog(test, p);
                test.assertTrue(graves(p).isEmpty() && expected.save(new ListTag()).equals(p.getInventory().save(new ListTag()))
                        && PlayerState.souls(p) == 0, "lost or duplicated workstation contents on login " + login);
            }
            test.assertEntityNotPresent(EntityType.ITEM);
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void disconnectReturnsPersonalGridAndCursor(GameTestHelper test) {
        var p = player(test);
        try {
            var grid = p.inventoryMenu.getCraftSlots();
            for (int i = 0; i < 4; i++) grid.setItem(i, new ItemStack(Items.OAK_PLANKS, i + 1));
            test.assertTrue(p.inventoryMenu.getSlot(0).getItem().is(Items.CRAFTING_TABLE), "missing preview");
            p.inventoryMenu.setCarried(new ItemStack(Items.DIAMOND, 3));
            for (int i = 0; i < 2; i++) {
                p = relog(test, p);
                test.assertTrue(p.getInventory().countItem(Items.OAK_PLANKS) == 10
                        && p.getInventory().countItem(Items.DIAMOND) == 3
                        && p.getInventory().countItem(Items.CRAFTING_TABLE) == 0
                        && graves(p).isEmpty(), "disconnect lost or copied personal crafting contents");
                test.assertEntityNotPresent(EntityType.ITEM);
            }
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void assemblyGridCursorAndPackRemainIndependent(GameTestHelper test) {
        var p = player(test);
        try {
            var parts = List.of(Equipment.parts(Equipment.create("sword", "iron")).getFirst(),
                    new ItemStack(Items.STICK), Equipment.guard("iron"), new ItemStack(Items.STRING));
            var station = open(test, p, Materials.ASSEMBLY_TABLE.get(), parts);
            var menu = p.containerMenu;
            var grid = p.inventoryMenu.getCraftSlots();
            // Stress the two independent stores even when all four personal crafting cells are occupied.
            for (int i = 0; i < 4; i++) grid.setItem(i, new ItemStack(Items.OAK_PLANKS, i + 1));
            var cursor = new ItemStack(Items.AMETHYST_SHARD, 7);
            menu.setCarried(cursor.copy());
            p.getInventory().setItem(40, new ItemStack(Items.TORCH, 5));
            var pack = Accessories.TRAVEL_PACK.toStack();
            pack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
                    List.of(ItemStack.EMPTY, new ItemStack(Items.DIAMOND, 11))));
            var worn = new CompoundTag();
            worn.put("back", pack.save(p.registryAccess()));
            Accessories.replace(p, worn);
            PlayerState.setSouls(p, 29);
            p = respawn(test, p);
            test.assertTrue(station.isEmpty() && grid.isEmpty() && menu.getCarried().isEmpty()
                    && p.getInventory().isEmpty() && Accessories.saved(p).isEmpty() && PlayerState.souls(p) == 0,
                    "death left stacks in the menu or on the player");
            test.assertEntityNotPresent(EntityType.ITEM);
            p = relog(test, p);
            var summary = MemorialPage.read(p, 0).entries().getFirst();
            test.assertTrue(summary.items() == 26 && summary.accessories() == 1 && summary.souls() == 29,
                    "death counted a preview or merged different input stores");
            command(p, "swap", 0);
            var grave = graves(p).getCompound(0);
            test.assertTrue(grave.getInt("Revision") == 1 && grave.getInt("Souls") == 0 && PlayerState.souls(p) == 29
                    && worn.equals(Accessories.saved(p)) && p.getOffhandItem().getCount() == 5,
                    "swap lost a pack, balance or offhand");
            p.getPersistentData().remove(TheAncientSouls.MOD_ID + ":swapped");
            var marker = test.getLevel().getEntity(grave.getUUID("Marker"));
            Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(p, InteractionHand.MAIN_HAND, marker, Vec3.ZERO));
            var preview = p.containerMenu;
            test.assertTrue(preview != p.inventoryMenu && preview.slots.size() == Remains.PREVIEW_SIZE + 36
                    && ItemStack.matches(cursor, preview.getSlot(41).getItem()), "cursor or menu size changed");
            for (int i = 0; i < 4; i++) {
                test.assertTrue(ItemStack.matches(parts.get(i), preview.getSlot(Remains.FIRST_STATION+i).getItem())
                        && ItemStack.matches(new ItemStack(Items.OAK_PLANKS, i+1), preview.getSlot(Remains.FIRST_CRAFT+i).getItem()),
                        "input slot collision at " + i);
            }
            int last = Remains.FIRST_STATION + 3;
            test.assertTrue(!preview.clickMenuButton(p, Remains.END_INPUTS)
                    && !preview.clickMenuButton(p, Remains.PREVIEW_SIZE)
                    && preview.clickMenuButton(p, last) && !preview.clickMenuButton(p, last)
                    && p.getInventory().countItem(Items.STRING) == 1, "fourth station input duplicated or out of range");
            p = relog(test, p);
            command(p, "gather", 2);
            var expected = new Inventory(p);
            expected.setItem(0, parts.get(3));
            expected.setItem(1, cursor);
            for (int i = 0; i < 4; i++) expected.setItem(2+i, new ItemStack(Items.OAK_PLANKS, i+1));
            for (int i = 0; i < 3; i++) expected.setItem(6+i, parts.get(i));
            expected.setItem(40, new ItemStack(Items.TORCH, 5));
            test.assertTrue(graves(p).isEmpty() && expected.save(new ListTag()).equals(p.getInventory().save(new ListTag()))
                    && worn.equals(Accessories.saved(p)) && PlayerState.souls(p) == 29, "mixed recovery changed contents");
            test.assertEntityNotPresent(EntityType.ITEM);
        } finally { leave(p); }
        test.succeed();
    }
}
