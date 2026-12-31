package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.ITEMS;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AccessoriesSessionTests {
    private static GameProfile profile() {
        var id = UUID.randomUUID();
        return new GameProfile(id,"wear-" + id.toString().substring(0,8));
    }

    private static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        var server = test.getLevel().getServer();
        var cookie = CommonListenerCookie.createInitial(profile,false);
        var p = new ServerPlayer(server,test.getLevel(),profile,cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection,p,cookie);
        p.setGameMode(GameType.SURVIVAL);
        return p;
    }

    private static void leave(ServerPlayer p) {
        p.closeContainer();
        if (!p.hasDisconnected()) p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static ServerboundContainerButtonClickPacket packet(AccessoriesMenu menu,int index) {
        return new ServerboundContainerButtonClickPacket(menu.containerId,menu.request(ITEMS+index,0));
    }

    @GameTest(template="empty",batch="wear_sessions")
    public static void previousWindowCannotEquip(GameTestHelper test) {
        var p = join(test,profile());
        try {
            p.getInventory().setItem(9,WIND_AMULET.toStack());
            open(p);
            var old = packet((AccessoriesMenu)p.containerMenu,9);
            for (int i=0; i<99; i++) {
                p.closeContainer();
                openPack(p);
            }
            p.closeContainer();
            open(p);
            var fresh = (AccessoriesMenu)p.containerMenu;
            test.assertTrue(fresh.containerId == old.containerId(),"container id did not wrap");
            p.connection.handleContainerButtonClick(old);
            test.assertTrue(saved(p).isEmpty() && p.getInventory().getItem(9).is(WIND_AMULET.get()),
                    "old request changed the rack");
            fresh.clicked(ITEMS+9,0,ClickType.PICKUP,p);
            test.assertTrue(fresh.getCarried().is(WIND_AMULET.get()) && saved(p).isEmpty()
                    && !fresh.clickMenuButton(p,packet(fresh,9).buttonId()),"cursor did not exclude legacy buttons");
            fresh.clicked(ITEMS+9,0,ClickType.PICKUP,p);
            var request = packet(fresh,9);
            p.connection.handleContainerButtonClick(request);
            test.assertTrue(equipped(p,2).is(WIND_AMULET.get()) && p.getInventory().getItem(9).isEmpty(),
                    "current button did not equip");
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template="empty",batch="wear_sessions")
    public static void changedSourceAndLostComponents(GameTestHelper test) {
        var p = new FakePlayer(test.getLevel(),profile());
        var inv = p.getInventory();
        inv.setItem(9,WIND_AMULET.toStack());
        var menu = new AccessoriesMenu(7,inv);
        p.containerMenu = menu;
        int request = menu.request(ITEMS+9,0);
        inv.setItem(9,AETHER_AMULET.toStack());
        test.assertTrue(!menu.clickMenuButton(p,request) && saved(p).isEmpty(),"swapped unseen item");
        request = menu.request(ITEMS+9,0);
        inv.getItem(9).set(DataComponents.CUSTOM_NAME,Component.literal("Kept"));
        menu.broadcastChanges();
        test.assertTrue(!menu.clickMenuButton(p,request) && saved(p).isEmpty(),"old name accepted after sync");
        // This component has a network codec but cannot be stored in player NBT.
        inv.getItem(9).set(DataComponents.CREATIVE_SLOT_LOCK,Unit.INSTANCE);
        menu.broadcastChanges();
        menu.clickMenuButton(p,menu.request(ITEMS+9,0));
        test.assertTrue(saved(p).isEmpty() && inv.getItem(9).has(DataComponents.CREATIVE_SLOT_LOCK),
                "serialized a wearable with a missing component");
        inv.getItem(9).remove(DataComponents.CREATIVE_SLOT_LOCK);
        menu.broadcastChanges();
        var expected = inv.getItem(9).copy();
        menu.clickMenuButton(p,menu.request(ITEMS+9,0));
        test.assertTrue(ItemStack.matches(equipped(p,2),expected) && inv.getItem(9).isEmpty(),
                "persistent custom name lost");
        test.succeed();
    }

    @GameTest(template="empty",batch="wear_sessions")
    public static void relogAndDuplicateNeckSwap(GameTestHelper test) {
        var profile = profile();
        var p = join(test,profile);
        ServerboundContainerButtonClickPacket old;
        try {
            var inv = p.getInventory();
            inv.setItem(9,WIND_AMULET.toStack());
            inv.setItem(10,MINER_RING.toStack());
            inv.setItem(11,GUARD_RING.toStack());
            inv.setItem(12,AETHER_AMULET.toStack());
            open(p);
            var menu = (AccessoriesMenu)p.containerMenu;
            for (int i=9; i<=11; i++) p.connection.handleContainerButtonClick(packet(menu,i));
            old = packet(menu,12);
            p.disconnect();
            test.assertTrue(!menu.clickMenuButton(p,old.buttonId()),"disconnected player changed wearables");
        } finally { leave(p); }
        var again = join(test,profile);
        try {
            var wind = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"wind_amulet");
            var mine = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"miner_ring");
            var guard = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"guard_ring");
            var speed = again.getAttribute(Attributes.MOVEMENT_SPEED);
            test.assertTrue(speed.getModifier(wind) != null && speed.getModifier(wind).amount() == .04
                    && again.getAttribute(Attributes.BLOCK_BREAK_SPEED).getModifier(mine) != null
                    && again.getAttribute(Attributes.KNOCKBACK_RESISTANCE).getModifier(guard) != null,
                    "passives missing immediately after login");
            open(again);
            var menu = (AccessoriesMenu)again.containerMenu;
            again.connection.handleContainerButtonClick(old);
            test.assertTrue(equipped(again,2).is(WIND_AMULET.get()),"previous session swapped amulet");
            var swap = packet(menu,12);
            again.connection.handleContainerButtonClick(swap);
            again.connection.handleContainerButtonClick(swap);
            test.assertTrue(equipped(again,2).is(AETHER_AMULET.get()) && menu.lightened()
                    && speed.getModifier(wind) == null && again.getInventory().getItem(12).is(WIND_AMULET.get())
                    && again.getInventory().countItem(WIND_AMULET.get()) == 1,"duplicate swap undid a valid swap");
        } finally { leave(again); }
        test.succeed();
    }
}
