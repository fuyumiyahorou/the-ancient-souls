package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.remains.Remains;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.ITEMS;
import static dev.theancientsouls.accessories.AccessoriesMenu.PACK;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BackpackTransferTests {
    private static GameProfile profile() {
        var id = UUID.randomUUID();
        return new GameProfile(id,"pack-" + id.toString().substring(0,8));
    }

    private static ItemStack marked(int count) {
        var stack = new ItemStack(Items.COBBLESTONE,count);
        stack.set(DataComponents.CUSTOM_NAME,Component.literal("North quarry"));
        return stack;
    }

    private static ItemStack pack(ItemStack bag, int slots, int lastCount) {
        var cargo = NonNullList.withSize(slots,ItemStack.EMPTY);
        for (int i=0; i<slots; i++) cargo.set(i,marked(i==slots-1 ? lastCount : 64));
        bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(cargo));
        return bag;
    }

    private static void wear(ServerPlayer player, ItemStack back, ItemStack belt, ItemStack amulet) {
        var rack = NonNullList.withSize(SIZE,ItemStack.EMPTY);
        rack.set(0,back);
        rack.set(1,belt);
        rack.set(2,amulet);
        replace(player,encode(player,rack));
        refresh(player);
    }

    private static AccessoriesMenu storage(ServerPlayer player) {
        var menu = new AccessoriesMenu(1,player.getInventory(),true);
        player.containerMenu = menu;
        return menu;
    }

    private static double slowdown(ServerPlayer player) {
        var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"pack_load");
        var modifier = player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(id);
        return modifier == null ? 0 : modifier.amount();
    }

    @GameTest(template="empty",batch="backpack_transfers")
    public static void fullInventoryMergesAcrossMatchingStacks(GameTestHelper test) {
        var p = new FakePlayer(test.getLevel(),profile());
        p.setGameMode(GameType.SURVIVAL);
        var inv = p.getInventory();
        for (int i=0; i<36; i++) inv.setItem(i,new ItemStack(Items.STICK,64));
        inv.setItem(0,new ItemStack(Items.COBBLESTONE,1));
        inv.setItem(2,marked(63));
        inv.setItem(12,marked(56));
        p.setItemInHand(InteractionHand.OFF_HAND,marked(16));
        wear(p,pack(FRAME_PACK.toStack(),6,20),ItemStack.EMPTY,ItemStack.EMPTY);
        var menu = storage(p);
        int take = menu.request(PACK+5,0);
        test.assertTrue(menu.clickMenuButton(p,take) && !menu.clickMenuButton(p,take),"duplicate withdrawal");
        test.assertTrue(ItemStack.matches(inv.getItem(2),marked(64)) && ItemStack.matches(inv.getItem(12),marked(64))
                && ItemStack.matches(inv.getItem(0),new ItemStack(Items.COBBLESTONE,1))
                && ItemStack.matches(p.getOffhandItem(),marked(16)),"merged unrelated names or offhand");
        test.assertTrue(ItemStack.matches(menu.getSlot(PACK+5).getItem(),marked(11))
                && menu.mass()==42 && slowdown(p)==-.06,"partial load or remainder incorrect");
        var before = saved(p);
        menu.clickMenuButton(p,menu.request(PACK+5,0));
        test.assertTrue(before.equals(saved(p)) && menu.hint().equals("no_room"),"overflow consumed cargo");
        int stale = menu.request(PACK+5,0);
        inv.getItem(2).shrink(2);
        inv.removeItemNoUpdate(6);
        test.assertTrue(!menu.clickMenuButton(p,stale) && before.equals(saved(p)) && inv.getItem(6).isEmpty()
                && ItemStack.matches(inv.getItem(2),marked(62)),"stale request used new capacity");
        menu.clickMenuButton(p,menu.request(PACK+5,1));
        test.assertTrue(ItemStack.matches(inv.getItem(2),marked(63)) && inv.getItem(6).isEmpty()
                && ItemStack.matches(menu.getSlot(PACK+5).getItem(),marked(10)),"single click moved a stack");
        menu.clickMenuButton(p,menu.request(PACK+5,0));
        test.assertTrue(ItemStack.matches(inv.getItem(2),marked(64)) && ItemStack.matches(inv.getItem(6),marked(9))
                && contents(equipped(p,0)).getSlots()==5 && menu.mass()==40 && slowdown(p)==-.04,
                "did not place the remainder in the free slot");
        test.succeed();
    }

    @GameTest(template="empty",batch="backpack_transfers")
    public static void repeatedHaulsKeepWeightAndComponents(GameTestHelper test) {
        var p = new FakePlayer(test.getLevel(),profile());
        p.setGameMode(GameType.SURVIVAL);
        var inv = p.getInventory();
        for (int i=0; i<36; i++) inv.setItem(i,new ItemStack(Items.STICK,64));
        inv.setItem(3,marked(63));
        inv.setItem(35,marked(63));
        wear(p,pack(FRAME_PACK.toStack(),5,57),ItemStack.EMPTY,ItemStack.EMPTY);
        var before = saved(p);
        var menu = storage(p);
        for (int round=0; round<32; round++) {
            int take = menu.request(PACK+4,0);
            menu.clickMenuButton(p,take);
            test.assertTrue(ItemStack.matches(inv.getItem(3),marked(64)) && ItemStack.matches(inv.getItem(35),marked(64))
                    && menu.mass()==39 && slowdown(p)==-.03,"failed split on round "+round);
            menu.clickMenuButton(p,menu.request(ITEMS+3,1));
            menu.clickMenuButton(p,menu.request(ITEMS+35,1));
            test.assertTrue(!menu.clickMenuButton(p,take) && before.equals(saved(p))
                    && ItemStack.matches(inv.getItem(3),marked(63)) && ItemStack.matches(inv.getItem(35),marked(63))
                    && menu.mass()==40 && slowdown(p)==-.04,"round trip drifted on round "+round);
        }
        test.assertTrue(inv.countItem(Items.STICK)==34*64,"unrelated stack displaced");
        test.succeed();
    }

    @GameTest(template="empty",batch="backpack_transfers")
    public static void bagPickupAndTransientCargo(GameTestHelper test) {
        var p = new FakePlayer(test.getLevel(),profile());
        p.setGameMode(GameType.SURVIVAL);
        wear(p,TRAVEL_PACK.toStack(),ItemStack.EMPTY,ItemStack.EMPTY);
        var inv = p.getInventory();
        var source = marked(17);
        source.set(DataComponents.CREATIVE_SLOT_LOCK,Unit.INSTANCE);
        inv.setItem(9,source.copy());
        var menu = storage(p);
        var before = saved(p);
        int old = menu.request(ITEMS+9,0);
        inv.setItem(10,pack(FRAME_PACK.toStack(),5,64));
        menu.broadcastChanges();
        test.assertTrue(menu.mass()==40 && slowdown(p)==-.04 && !menu.clickMenuButton(p,old),
                "pickup showed an old load or kept the old quote");
        menu.clickMenuButton(p,menu.request(ITEMS+9,0));
        test.assertTrue(before.equals(saved(p)) && ItemStack.matches(inv.getItem(9),source)
                && menu.hint().equals("invalid"),"lost network-only component during deposit");
        inv.removeItemNoUpdate(10);
        menu.broadcastChanges();
        test.assertTrue(menu.mass()==0 && slowdown(p)==0,"removed bag still counted");
        test.succeed();
    }

    private static void interact(ServerPlayer player, Entity marker) {
        Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(player,InteractionHand.MAIN_HAND,marker,Vec3.ZERO));
    }

    @GameTest(template="empty",batch="backpack_transfers")
    public static void fullGraveExchangeCountsOnlyRecoveredBags(GameTestHelper test) {
        var world = test.getLevel();
        var at = new BlockPos(2,1,2);
        test.setBlock(at.below(),Blocks.STONE);
        var profile = profile();
        var cookie = CommonListenerCookie.createInitial(profile,false);
        var source = new ServerPlayer(world.getServer(),world,profile,cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        var players = world.getServer().getPlayerList();
        players.placeNewPlayer(connection,source,cookie);
        source.setGameMode(GameType.SURVIVAL);
        source.setPos(test.absolutePos(at).getBottomCenter());
        var original = pack(FRAME_PACK.toStack(),5,64);
        wear(source,original,ItemStack.EMPTY,AETHER_AMULET.toStack());
        for (int i=0; i<36; i++) source.getInventory().setItem(i,new ItemStack(Items.STICK,32));
        source.kill();
        source.connection.handleClientCommand(new ServerboundClientCommandPacket(
                ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        var p = source.connection.player;
        p.setPos(test.absolutePos(at).getBottomCenter());
        var back = pack(TRAVEL_PACK.toStack(),2,64);
        var belt = pack(POUCH_BELT.toStack(),1,64);
        wear(p,back,belt,ItemStack.EMPTY);
        var graves = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getList(TheAncientSouls.MOD_ID+":remains",Tag.TAG_COMPOUND);
        var marker = world.getEntity(graves.getCompound(0).getUUID("Marker"));
        interact(p,marker);
        test.runAfterDelay(14, () -> {
            try {
                var inv = p.getInventory();
                interact(p,marker);
                var relics = p.containerMenu;
                int backSlot = inv.getContainerSize()+1; // inventory, cursor, then the worn slots
                int beltSlot = backSlot+1;
                test.assertTrue(relics!=p.inventoryMenu && inv.getFreeSlot()<0 && ItemStack.matches(equipped(p,0),original)
                        && ItemStack.matches(relics.getSlot(backSlot).getItem(),back)
                        && ItemStack.matches(relics.getSlot(beltSlot).getItem(),belt),"exchange displaced a pack");
                test.assertTrue(!relics.clickMenuButton(p,backSlot) && slowdown(p)==0
                        && inv.countItem(TRAVEL_PACK.get())==0,"counted a preview or claimed into a full inventory");
                inv.getItem(0).grow(inv.removeItemNoUpdate(1).getCount());
                test.assertTrue(relics.clickMenuButton(p,backSlot) && !relics.clickMenuButton(p,backSlot)
                        && !relics.clickMenuButton(p,beltSlot) && ItemStack.matches(inv.getItem(1),back)
                        && slowdown(p)==-.09,"first recovery should weigh ceil(56 * 0.8) = 45");
                inv.getItem(2).grow(inv.removeItemNoUpdate(3).getCount());
                test.assertTrue(relics.clickMenuButton(p,beltSlot) && !relics.clickMenuButton(p,beltSlot)
                        && ItemStack.matches(inv.getItem(3),belt) && graves.isEmpty() && slowdown(p)==-.16,
                        "second recovery should weigh ceil(64 * 0.8) = 52");
                p.closeContainer();
                openPack(p);
                test.assertTrue(p.containerMenu instanceof AccessoriesMenu pack && pack.rawMass()==64 && pack.mass()==52
                        && inv.countItem(Items.STICK)==36*32 && inv.countItem(TRAVEL_PACK.get())==1
                        && inv.countItem(POUCH_BELT.get())==1,"bag loss, duplication or delayed load correction");
            } finally {
                p.closeContainer();
                p.disconnect();
                players.remove(p);
            }
            test.succeed();
        });
    }
}
