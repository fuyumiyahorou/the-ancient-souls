package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.trauma.Care;
import dev.theancientsouls.trauma.CareSession;
import dev.theancientsouls.trauma.Trauma;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.accessories.Accessories.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StorageTemplateTests {
    private static ItemStack assembled(EquipmentTemplate template) {
        var result=template.assemble(IntStream.range(0,template.size()).mapToObj(i->template.options(i).getFirst()).toList());
        if (result.isEmpty()) throw new IllegalStateException("cannot assemble "+template);
        return result;
    }

    private static ServerPlayer join(GameTestHelper t,GameProfile profile) {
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
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static void equip(ServerPlayer p,ItemStack bag,ItemStack belt) {
        replace(p,encode(p,List.of(bag,belt,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
        refresh(p);
    }

    @GameTest(template="empty",batch="storage_templates")
    public static void materialLimitsAndLegacy(GameTestHelper t) {
        var profile=new GameProfile(UUID.randomUUID(),"StorageLegacy");
        var p=join(t,profile);
        var old=FRAME_PACK.toStack();
        var cargo=IntStream.rangeClosed(1,18).mapToObj(i->{
            var stack=new ItemStack(Items.DIAMOND,64);
            stack.set(DataComponents.CUSTOM_NAME,Component.literal("Stack "+i));
            return stack;
        }).toList();
        old.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(cargo));
        old.set(DataComponents.CUSTOM_NAME,Component.literal("Archive"));
        ItemStack bag=old;
        ItemStack belt=ItemStack.EMPTY;
        try {
            equip(p,old,ItemStack.EMPTY);
            t.assertTrue(ItemStack.matches(equipped(p,0),old) && capacity(equipped(p,0))==18,
                    "legacy frame did not round-trip");
            var leather=new ItemStack(Items.LEATHER,32);
            for (int i=19;i<=27;i++) {
                bag=upgrade(bag,leather);
                t.assertTrue(bag.is(TRAVEL_PACK.get()) && capacity(bag)==i && bag.getHoverName().getString().equals("Archive")
                        && contents(bag).equals(contents(old)),"cargo or name lost at "+i);
            }
            t.assertTrue(upgrade(bag,leather).isEmpty() && leather.getCount()==32,"max upgrade charged or mutated input");
            var hide=new ItemStack(Items.RABBIT_HIDE);
            for (boolean waist:List.of(false,true)) {
                var shape=waist?EquipmentTemplate.BELT:EquipmentTemplate.BACKPACK;
                var made=shape.assemble(List.of(hide,new ItemStack(waist?Items.IRON_NUGGET:Items.STICK),
                        new ItemStack(Items.STRING)));
                int low=waist?4:9, high=waist?8:27;
                t.assertTrue(capacity(made)==low && mainMaterial(made).is(Items.RABBIT_HIDE)
                        && upgrade(made,leather).isEmpty(),"shape or material mismatch");
                for (int i=low+1;i<=high;i++) {
                    made=upgrade(made,hide);
                    t.assertTrue(capacity(made)==i,"storage expansion skipped "+i);
                }
                t.assertTrue(upgrade(made,hide).isEmpty(),"expanded beyond hard cap");
                if (waist) belt=made;
            }
            equip(p,bag,belt);
        } finally { leave(p); }
        var again=join(t,profile);
        try {
            t.assertTrue(ItemStack.matches(equipped(again,0),bag) && ItemStack.matches(equipped(again,1),belt),
                    "expanded equipment changed after login");
            open(again);
            var rack=(AccessoriesMenu)again.containerMenu;
            rack.clickMenuButton(again,rack.request(0,0));
            int free=again.getInventory().findSlotMatchingItem(bag);
            t.assertTrue(free>=0 && equipped(again,0).isEmpty(),"expanded pack could not be unequipped");
            rack.clickMenuButton(again,rack.request(AccessoriesMenu.ITEMS+free,0));
            t.assertTrue(ItemStack.matches(equipped(again,0),bag),"wearing again lost expansion");
            again.closeContainer();
            openPack(again);
            var menu=(AccessoriesMenu)again.containerMenu;
            t.assertTrue(menu.quickCapacity()==27 && ItemStack.matches(menu.getSlot(AccessoriesMenu.PACK+17).getItem(),cargo.get(17)),
                    "full legacy cargo hidden in expanded pack");
            again.getInventory().setItem(9,new ItemStack(Items.SNOWBALL,4));
            menu.broadcastChanges();
            menu.clickMenuButton(again,menu.request(AccessoriesMenu.WAIST+9,1));
            t.assertTrue(again.getInventory().getItem(9).getCount()==3 &&
                    menu.getSlot(AccessoriesMenu.BELT).getItem().getCount()==1 &&
                    ItemStack.matches(equipped(again,0),bag),"single belt deposit touched the pack");
        } finally { leave(again); }
        t.succeed();
    }

    @GameTest(template="empty",batch="storage_templates")
    public static void directUseAndReplay(GameTestHelper t) {
        var p=join(t,new GameProfile(UUID.randomUUID(),"StorageUse"));
        try {
            var belt=POUCH_BELT.toStack();
            for (int i=0;i<4;i++) belt=upgrade(belt,new ItemStack(Items.LEATHER));
            var target=new ItemStack(Items.SNOWBALL,3);
            AccessoriesMenu.store(belt,List.of(ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY,
                    ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY,target));
            equip(p,ItemStack.EMPTY,belt);
            p.setItemInHand(InteractionHand.MAIN_HAND,assembled(EquipmentTemplate.PICKAXE));
            p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.TORCH,7));
            var snap=BeltUse.quote(p,91);
            t.assertTrue(snap!=null && snap.window()==91 && capacity(snap.belt())==8 &&
                    BeltUse.quote(p,92)==null,"invalid or unthrottled belt snapshot");
            t.assertTrue(BeltUse.choose(p,snap.ticket(),7) && !BeltUse.choose(p,snap.ticket(),7),
                    "instant use failed or replayed");
            t.assertTrue(ItemStack.matches(p.getMainHandItem(),assembled(EquipmentTemplate.PICKAXE)) && p.getOffhandItem().is(Items.TORCH)
                    && p.getOffhandItem().getCount()==7 && contents(equipped(p,1)).getStackInSlot(7).getCount()==2
                    && p.getInventory().countItem(Items.SNOWBALL)==0,"offhand or belt consumption changed unexpectedly");
        } finally { leave(p); }
        t.succeed();
    }

    @GameTest(template="empty",batch="storage_templates")
    public static void invalidSelectionDoesNotSpend(GameTestHelper t) {
        for (int mode=0;mode<4;mode++) {
            var p=join(t,new GameProfile(UUID.randomUUID(),"StorageReject"+mode));
            try {
                var belt=POUCH_BELT.toStack();
                AccessoriesMenu.store(belt,List.of(new ItemStack(Items.ENDER_PEARL,3)));
                equip(p,ItemStack.EMPTY,belt);
                var snap=BeltUse.quote(p,1);
                if (mode==0) p.getCooldowns().addCooldown(Items.ENDER_PEARL,100);
                if (mode==1) equip(p,TRAVEL_PACK.toStack(),belt);
                var before=saved(p);
                t.assertTrue(snap!=null && !BeltUse.choose(p,snap.ticket(),mode==2?4:mode==3?1:0)
                        && saved(p).equals(before) && p.getOffhandItem().isEmpty(),"accepted invalid mode "+mode);
            } finally { leave(p); }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="storage_templates")
    public static void chargeBandageFromBelt(GameTestHelper t) {
        var p=CareSession.join(t);
        try {
            var belt=POUCH_BELT.toStack();
            AccessoriesMenu.store(belt,List.of(Trauma.BANDAGE.toStack(2)));
            equip(p,ItemStack.EMPTY,belt);
            PlayerState.vitals(p).putFloat("hp_left_arm",0);
            p.setItemInHand(InteractionHand.MAIN_HAND,assembled(EquipmentTemplate.SWORD));
            p.setItemInHand(InteractionHand.OFF_HAND,assembled(EquipmentTemplate.SHIELD));
            var snap=BeltUse.quote(p,1);
            t.assertTrue(snap!=null && BeltUse.choose(p,snap.ticket(),0) && p.isUsingItem()
                    && p.getUseItemRemainingTicks()==32,"belt did not enter native bandage charge");
            for (int i=1;i<32;i++) { p.tickCount=i; p.doTick(); }
            t.assertTrue(p.getOffhandItem().getCount()==2 && Care.remaining(p,2)==0,"early belt treatment");
            p.tickCount=32;
            p.doTick();
            var remaining=contents(equipped(p,1)).getStackInSlot(0);
            t.assertTrue(!p.isUsingItem() && remaining.is(Trauma.BANDAGE.get()) && remaining.getCount()==1
                    && Care.remaining(p,2)==Care.BANDAGE_POINTS && ItemStack.matches(p.getMainHandItem(),assembled(EquipmentTemplate.SWORD))
                    && ItemStack.matches(p.getOffhandItem(),assembled(EquipmentTemplate.SHIELD)),"belt payment, treatment or hands incorrect");
        } finally { CareSession.leave(p); }
        t.succeed();
    }

    @GameTest(template="empty",batch="storage_templates")
    public static void interruptedEating(GameTestHelper t) {
        var p=CareSession.join(t);
        var belt=POUCH_BELT.toStack();
        AccessoriesMenu.store(belt,List.of(new ItemStack(Items.APPLE,2)));
        equip(p,ItemStack.EMPTY,belt);
        p.getFoodData().setFoodLevel(5);
        p.setItemInHand(InteractionHand.OFF_HAND,assembled(EquipmentTemplate.SHIELD));
        var snap=BeltUse.quote(p,1);
        if (snap==null || !BeltUse.choose(p,snap.ticket(),0) || !p.isUsingItem()
                || p.getUsedItemHand()!=InteractionHand.OFF_HAND) {
            leave(p);
            t.fail("did not start native sustained use");
            return;
        }
        try {
            // EmbeddedChannel is not a server network listener, so a world delay alone
            // never executes the player's use-item tick or the PlayerTickEvent.Post.
            for (int i=1;i<32;i++) { p.tickCount=i; p.doTick(); }
            t.assertTrue(p.isUsingItem() && p.getOffhandItem().getCount()==2,"early payment");
            p.releaseUsingItem();
            p.tickCount=32;
            p.doTick();
            t.assertTrue(ItemStack.matches(p.getOffhandItem(),assembled(EquipmentTemplate.SHIELD)),"cancel stranded offhand "+p.getOffhandItem());
            t.assertTrue(ItemStack.matches(equipped(p,1),belt),"cancel changed the quoted belt");
            t.assertTrue(p.getFoodData().getFoodLevel()==5,"cancel applied food "+p.getFoodData().getFoodLevel());
        } finally { leave(p); }
        t.succeed();
    }
}
