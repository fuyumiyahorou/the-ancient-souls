package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.remains.StationInputs;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.accessories.Accessories.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BackpackStationTests {
    private static final BlockPos ORIGIN = new BlockPos(2,1,2);

    private static ItemStack bag(String name, int groups) {
        var bag = groups > 4 ? FRAME_PACK.toStack() : POUCH_BELT.toStack();
        var cargo = NonNullList.withSize(groups,ItemStack.EMPTY);
        for (int i=0; i<groups; i++) cargo.set(i,new ItemStack(Items.COBBLESTONE,64));
        bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(cargo));
        bag.set(DataComponents.CUSTOM_NAME,Component.literal(name));
        return bag;
    }

    private static void load(GameTestHelper test, ServerPlayer p, int raw, int percent) {
        refresh(p);
        var key = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"pack_load");
        var slow = p.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(key);
        int actual = rawLoad(p,decode(p,saved(p)));
        test.assertTrue(actual==raw && (percent==0 ? slow==null : slow!=null && slow.amount()==-percent/100.0),
                p.containerMenu.getClass().getSimpleName()+" load "+actual+", expected "+raw+" and "+percent+"%");
    }

    @GameTest(template="empty",batch="station_cargo")
    public static void craftingAnvilAndCuttingInputsRetainLoad(GameTestHelper test) {
        var p = new FakePlayer(test.getLevel(),new GameProfile(UUID.randomUUID(),"workload"));
        p.setGameMode(GameType.SURVIVAL);
        var inv = p.getInventory();
        inv.clearContent();
        var heavy = bag("Granite",5);
        var at = ORIGIN.east();
        test.setBlock(at.below(),Blocks.STONE);
        test.setBlock(at,Blocks.CRAFTING_TABLE);
        var access = ContainerLevelAccess.create(test.getLevel(),test.absolutePos(at));
        var crafting = new CraftingMenu(1,inv,access);
        p.containerMenu = crafting;
        inv.setItem(9,heavy.copy());
        crafting.clicked(10,0,ClickType.PICKUP,p);
        test.assertTrue(ItemStack.matches(crafting.getCarried(),heavy),"inventory pickup");
        load(test,p,40,4);
        crafting.clicked(9,0,ClickType.PICKUP,p);
        test.assertTrue(crafting.getCarried().isEmpty() && inv.isEmpty(),"last crafting cell");
        load(test,p,40,4);
        p.closeContainer();
        test.assertTrue(inv.countItem(FRAME_PACK.get())==1,"crafting refund");
        test.setBlock(at,Blocks.ANVIL);
        var anvil = new AnvilMenu(2,inv,access);
        p.containerMenu = anvil;
        anvil.setCarried(inv.removeItemNoUpdate(inv.findSlotMatchingItem(heavy)));
        anvil.clicked(AnvilMenu.INPUT_SLOT,0,ClickType.PICKUP,p);
        test.assertTrue(anvil.setItemName("Renamed") && anvil.getSlot(AnvilMenu.RESULT_SLOT).hasItem(),
                "missing anvil result preview");
        load(test,p,40,4);
        anvil.setCarried(bag("Belt",1));
        anvil.clicked(AnvilMenu.ADDITIONAL_SLOT,0,ClickType.PICKUP,p);
        test.assertTrue(anvil.getCarried().isEmpty(),"second anvil input");
        load(test,p,48,12);
        p.closeContainer();
        test.setBlock(at,Blocks.STONECUTTER);
        var cutter = new StonecutterMenu(3,inv,access);
        p.containerMenu = cutter;
        cutter.setCarried(inv.removeItemNoUpdate(inv.findSlotMatchingItem(heavy)));
        cutter.clicked(StonecutterMenu.INPUT_SLOT,0,ClickType.PICKUP,p);
        test.assertTrue(cutter.getCarried().isEmpty(),"stonecutter input");
        load(test,p,48,12);
        p.closeContainer();
        test.assertTrue(inv.countItem(FRAME_PACK.get())==1 && inv.countItem(POUCH_BELT.get())==1,
                "station refunded a preview or lost cargo");
        load(test,p,48,12);
        test.succeed();
    }

    @GameTest(template="empty",batch="station_cargo")
    public static void merchantResultAndExternalChestAreNotOwned(GameTestHelper test) {
        var p = new FakePlayer(test.getLevel(),new GameProfile(UUID.randomUUID(),"buyer"));
        p.setGameMode(GameType.SURVIVAL);
        var inv = p.getInventory();
        inv.clearContent();
        var trade = new MerchantMenu(1,inv);
        p.containerMenu = trade;
        trade.getOffers().add(new MerchantOffer(new ItemCost(Items.EMERALD),bag("For sale",5),1,1,0));
        trade.getSlot(0).set(new ItemStack(Items.EMERALD));
        test.assertTrue(trade.getSlot(2).getItem().is(FRAME_PACK.get()),"merchant offer missing");
        load(test,p,0,0);
        trade.getSlot(1).set(bag("Payment",5));
        load(test,p,40,4);
        p.closeContainer();
        var chest = ChestMenu.threeRows(2,inv);
        p.containerMenu = chest;
        chest.getSlot(0).set(bag("Stored",5));
        test.assertTrue(inv.countItem(FRAME_PACK.get())==1,"merchant returned a result");
        load(test,p,40,4);
        test.succeed();
    }

    @GameTest(template="empty",batch="station_cargo")
    public static void stationCursorGridAndWearablesSurviveDeath(GameTestHelper test) {
        var world = test.getLevel();
        var profile = new GameProfile(UUID.randomUUID(),"haulsmith");
        var cookie = CommonListenerCookie.createInitial(profile,false);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        var p = new ServerPlayer(world.getServer(),world,profile,cookie.clientInformation());
        var players = world.getServer().getPlayerList();
        players.placeNewPlayer(connection,p,cookie);
        try {
            test.setBlock(ORIGIN.below(),Blocks.STONE);
            p.setPos(test.absolutePos(ORIGIN).getBottomCenter());
            p.setGameMode(GameType.SURVIVAL);
            p.getInventory().clearContent();
            var heavy = bag("Worn",5);
            var belt = bag("Station",1);
            var grid = bag("Grid",1);
            var cursor = bag("Cursor",1);
            var loose = bag("Loose",1);
            var amulet = AETHER_AMULET.toStack();
            replace(p,encode(p,List.of(heavy,ItemStack.EMPTY,amulet,ItemStack.EMPTY,ItemStack.EMPTY)));
            var at = ORIGIN.east();
            test.setBlock(at.below(),Blocks.STONE);
            for (var block : List.of(Blocks.ENCHANTING_TABLE,Blocks.GRINDSTONE,Materials.ASSEMBLY_TABLE.get())) {
                test.setBlock(at,block);
                var pos = test.absolutePos(at);
                if (block==Materials.ASSEMBLY_TABLE.get()) test.useBlock(at,p);
                else Enchanting.interact(new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,
                        pos,new BlockHitResult(pos.getCenter(),Direction.UP,pos,false)));
                var station = ((StationInputs)p.containerMenu).stationInputs();
                p.containerMenu.setCarried(belt.copy());
                for (var slot : p.containerMenu.slots) if (slot.container==station)
                    p.containerMenu.clicked(slot.index,0,ClickType.PICKUP,p);
                test.assertTrue(station.isEmpty() && ItemStack.matches(p.containerMenu.getCarried(),belt),
                        "station accepted a pack as an ingredient");
                load(test,p,48,3);
                p.containerMenu.setCarried(ItemStack.EMPTY);
                if (block!=Materials.ASSEMBLY_TABLE.get()) p.closeContainer();
            }
            var menu = p.containerMenu;
            var station = ((StationInputs)menu).stationInputs();
            var blade = Equipment.parts(Equipment.create("sword","iron")).getFirst();
            station.setItem(0,blade.copy());
            // Simulate another server integration writing a pack into a real input despite the UI filter.
            station.setItem(3,belt.copy());
            p.inventoryMenu.getCraftSlots().setItem(2,grid.copy());
            menu.setCarried(cursor.copy());
            p.getInventory().setItem(9,loose.copy());
            menu.broadcastChanges();
            load(test,p,72,22);
            p.kill();
            p.connection.handleClientCommand(new ServerboundClientCommandPacket(
                    ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            p = p.connection.player;
            p.setPos(test.absolutePos(ORIGIN).getBottomCenter());
            test.assertTrue(station.isEmpty() && menu.getCarried().isEmpty() && p.getInventory().isEmpty()
                    && saved(p).isEmpty(),"death left a second copy of a bag");
            load(test,p,0,0);
            for (int i=0; i<2; i++) world.getServer().getCommands().performPrefixedCommand(
                    p.createCommandSourceStack(),"remains gather 1 0");
            var items = p.getInventory().items;
            for (var expected : List.of(heavy,belt,grid,cursor,loose,amulet,blade))
                test.assertTrue(items.stream().filter(s -> ItemStack.matches(s,expected)).count()==1,
                        "lost or duplicated "+expected.getHoverName().getString());
            test.assertTrue(items.stream().filter(s -> !s.isEmpty()).count()==7,"preview survived recovery");
            test.assertEntityNotPresent(EntityType.ITEM);
            load(test,p,72,30); // A gathered amulet is in inventory, no longer worn.
        } finally {
            p.disconnect();
            players.remove(p);
        }
        test.succeed();
    }
}
