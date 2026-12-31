package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PackActionTests {
    private static ServerPlayer join(GameTestHelper t, GameProfile profile) {
        var server=t.getLevel().getServer();
        var cookie=CommonListenerCookie.createInitial(profile,false);
        var p=new ServerPlayer(server,t.getLevel(),profile,cookie.clientInformation());
        var connection=new Connection(PacketFlow.SERVERBOUND);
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

    private static void press(ServerPlayer p,int slot) {
        var menu=(AccessoriesMenu)p.containerMenu;
        p.connection.handleContainerButtonClick(new ServerboundContainerButtonClickPacket(
                menu.containerId,menu.request(slot,0)));
    }

    @GameTest(template="empty",batch="pack_actions")
    public static void ringRolesAndCooldown(GameTestHelper t) {
        var profile=new GameProfile(UUID.randomUUID(),"FourRings");
        var p=join(t,profile);
        try {
            var inv=p.getInventory();
            inv.setItem(9,HEARTH_RING.toStack());
            inv.setItem(10,BREEZE_RING.toStack());
            inv.setItem(11,HEARTH_RING.toStack());
            inv.setItem(12,STRIDE_RING.toStack());
            inv.setItem(13,ANTIDOTE_RING.toStack());
            open(p);
            press(p,ITEMS+9);
            press(p,ITEMS+10);
            press(p,ITEMS+11);
            t.assertTrue(warmth(p) && cooling(p) && !stride(p) && inv.getItem(11).is(HEARTH_RING.get()),
                    "duplicate or climate rings");
            press(p,3);
            press(p,ITEMS+12);
            press(p,ITEMS+13);
            t.assertTrue(stride(p) && !warmth(p) && !cooling(p) && inv.getItem(13).is(BREEZE_RING.get()),
                    "ring replacement did not refresh effects");
            p.addEffect(new MobEffectInstance(MobEffects.POISON,500));
            detox(p);
            t.assertTrue(!p.hasEffect(MobEffects.POISON),"failed to cleanse");
            press(p,4);
            var index=inv.findSlotMatchingItem(ANTIDOTE_RING.toStack());
            t.assertTrue(index>=0,"missing ring after removing");
            press(p,ITEMS+index);
            p.addEffect(new MobEffectInstance(MobEffects.POISON,500));
            detox(p);
            t.assertTrue(p.hasEffect(MobEffects.POISON) && equipped(p,4).is(ANTIDOTE_RING.get()),
                    "equipment swap bypassed cooldown");
        } finally { leave(p); }
        var again=join(t,profile);
        try {
            detox(again);
            t.assertTrue(again.hasEffect(MobEffects.POISON) && stride(again),"login reset cooldown or rack");
            PlayerState.permanent(again).putLong("antidote_ring_ready",again.serverLevel().getGameTime());
            detox(again);
            t.assertTrue(!again.hasEffect(MobEffects.POISON),"expired cooldown still blocked");
        } finally { leave(again); }
        t.succeed();
    }

    @GameTest(template="empty",batch="pack_actions")
    public static void damagedRackDisablesEveryRing(GameTestHelper t) {
        var p=join(t,new GameProfile(UUID.randomUUID(),"BrokenRack"));
        try {
            for (var ring : List.of(HEARTH_RING,BREEZE_RING,ANTIDOTE_RING,STRIDE_RING)) {
                var bag=FRAME_PACK.toStack();
                bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(new ItemStack(Items.STONE,37))));
                replace(p,encode(p,List.of(bag,ItemStack.EMPTY,ItemStack.EMPTY,ring.toStack(),GUARD_RING.toStack())));
                refresh(p);
                t.assertTrue(warmth(p)==(ring==HEARTH_RING) && cooling(p)==(ring==BREEZE_RING)
                        && stride(p)==(ring==STRIDE_RING),"valid rack refused "+ring.getId());
                var rack=PlayerState.permanent(p).getCompound("accessories");
                var pack=rack.getCompound("back");
                var original=pack.copy();
                pack.putString("id","minecraft:stone");
                var damaged=rack.copy();
                p.addEffect(new MobEffectInstance(MobEffects.POISON,400));
                detox(p);
                t.assertTrue(!warmth(p) && !cooling(p) && !stride(p) && p.hasEffect(MobEffects.POISON)
                        && equipped(p,4).isEmpty() && saved(p).equals(damaged),"broken rack active or overwritten");
                rack.put("back",original);
                detox(p);
                t.assertTrue(warmth(p)==(ring==HEARTH_RING) && cooling(p)==(ring==BREEZE_RING)
                        && stride(p)==(ring==STRIDE_RING) && p.hasEffect(MobEffects.POISON)==(ring!=ANTIDOTE_RING)
                        && ItemStack.matches(equipped(p,0),bag),"restored effects or cargo incorrect");
                p.removeEffect(MobEffects.POISON);
            }
        } finally { leave(p); }
        t.succeed();
    }

    @GameTest(template="empty",batch="pack_actions")
    public static void manualSortAndStash(GameTestHelper t) {
        var profile=new GameProfile(UUID.randomUUID(),"ManualCargo");
        var p=join(t,profile);
        try {
            var inv=p.getInventory();
            var bag=TRAVEL_PACK.toStack();
            var belt=POUCH_BELT.toStack();
            belt.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(new ItemStack(Items.COAL))));
            var named=new ItemStack(Items.APPLE,5);
            named.set(DataComponents.CUSTOM_NAME,Component.literal("First"));
            var stone=new ItemStack(Items.STONE,63);
            bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(stone,ItemStack.EMPTY,named,
                    stone,stone,stone,stone,stone,stone)));
            inv.setItem(9,bag);
            inv.setItem(10,belt);
            inv.setItem(0,new ItemStack(Items.STONE,4));
            inv.setItem(11,new ItemStack(Items.STONE,64));
            inv.setItem(12,new ItemStack(Items.APPLE,4));
            inv.setItem(13,named.copyWithCount(8));
            inv.setItem(14,new ItemStack(Items.COAL,8));
            inv.setItem(15,new ItemStack(Items.SHULKER_BOX));
            open(p);
            press(p,ITEMS+9);
            press(p,ITEMS+10);
            var gear=(AccessoriesMenu)p.containerMenu;
            t.assertTrue(!gear.clickMenuButton(p,gear.request(SORT,0)),"bulk allowed on equipment page");
            p.closeContainer();
            openPack(p);
            var menu=(AccessoriesMenu)p.containerMenu;
            int stale=menu.request(DEPOSIT,0);
            int before=menu.rawMass();
            press(p,SORT);
            t.assertTrue(menu.rawMass()==before && ItemStack.matches(menu.getSlot(PACK).getItem(),named)
                    && !menu.clickMenuButton(p,stale),"sort changed components, mass or accepted stale request");
            int stalePickup=menu.request(DEPOSIT,0);
            inv.setItem(16,new ItemStack(Items.STONE,20));
            t.assertTrue(!menu.clickMenuButton(p,stalePickup) && inv.getItem(11).getCount()==64,"stale pickup");
            int replay=menu.request(DEPOSIT,0);
            press(p,DEPOSIT);
            t.assertTrue(!menu.clickMenuButton(p,replay) && menu.rawMass()>before && menu.mass()>menu.allowance(),
                    "replayed stash or ignored load");
            t.assertTrue(inv.getItem(0).getCount()==4 && inv.getItem(11).isEmpty() && inv.getItem(16).getCount()==13
                    && inv.getItem(12).getCount()==4 && inv.getItem(13).isEmpty() && inv.getItem(14).getCount()==8
                    && inv.getItem(15).is(Items.SHULKER_BOX) && ItemStack.matches(equipped(p,1),belt),
                    "wrong destination, overflow or matching");
            var items=contents(equipped(p,0));
            t.assertTrue(ItemStack.matches(items.getStackInSlot(0),named.copyWithCount(13)) &&
                    items.nonEmptyStream().filter(s->s.is(Items.STONE)).mapToInt(ItemStack::getCount).sum()==512,
                    "cargo not conserved");
            int request=menu.request(SORT,0);
            p.disconnect();
            t.assertTrue(!menu.clickMenuButton(p,request),"disconnected sort");
        } finally { leave(p); }
        var retained=join(t,profile);
        try {
            t.assertTrue(contents(equipped(retained,0)).nonEmptyStream().mapToInt(ItemStack::getCount).sum()==525
                    && retained.getInventory().countItem(Items.STONE)==17,"relog cargo mismatch");
        } finally { leave(retained); }
        t.succeed();
    }
}
