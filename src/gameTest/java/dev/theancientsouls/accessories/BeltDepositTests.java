package dev.theancientsouls.accessories;

import dev.theancientsouls.trauma.CareSession;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.BeltUse.STORE;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class BeltDepositTests {
    private static void equip(ServerPlayer p,ItemStack belt,ItemStack... cargo) {
        if (cargo.length>0) AccessoriesMenu.store(belt,List.of(cargo));
        replace(p,encode(p,List.of(TRAVEL_PACK.toStack(),belt,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
        refresh(p);
    }

    private static ItemStack at(ServerPlayer p,int slot) {
        var entries=contents(equipped(p,1));
        return slot>=entries.getSlots() ? ItemStack.EMPTY : entries.getStackInSlot(slot);
    }

    private static ItemStack named(int count) {
        var snow=new ItemStack(Items.SNOWBALL,count);
        snow.set(DataComponents.CUSTOM_NAME,Component.literal("Frost"));
        return snow;
    }

    @GameTest(template="empty",batch="belt_deposit")
    public static void lastEmptySlotInFullInventoryAndSeparateOwnerSwap(GameTestHelper t) {
        var p=CareSession.join(t);
        var other=CareSession.join(t);
        try {
            var belt=POUCH_BELT.toStack();
            for (int i=0;i<4;i++) belt=upgrade(belt,new ItemStack(Items.LEATHER));
            equip(p,belt,new ItemStack(Items.DIAMOND,3));
            for (int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Items.STONE,64));
            p.setItemInHand(InteractionHand.MAIN_HAND,named(9));
            p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.APPLE,7));
            equip(other,POUCH_BELT.toStack(),new ItemStack(Items.COAL,8));
            other.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK,5));
            var mine=BeltUse.quote(p,1);
            var theirs=BeltUse.quote(other,1);
            t.assertTrue(mine!=null && theirs!=null && !BeltUse.transfer(other,mine.ticket(),STORE+2)
                    && BeltUse.transfer(p,mine.ticket(),STORE+7) && !BeltUse.transfer(p,mine.ticket(),STORE+6)
                    && BeltUse.transfer(other,theirs.ticket(),0),"ticket ownership, deposit, replay or old swap");
            t.assertTrue(p.getMainHandItem().isEmpty() && ItemStack.matches(at(p,7),named(9))
                    && ItemStack.matches(at(p,0),new ItemStack(Items.DIAMOND,3)) && at(p,6).isEmpty()
                    && ItemStack.matches(p.getOffhandItem(),new ItemStack(Items.APPLE,7))
                    && p.getInventory().countItem(Items.STONE)==35*64
                    && ItemStack.matches(other.getMainHandItem(),new ItemStack(Items.COAL,8))
                    && ItemStack.matches(at(other,0),new ItemStack(Items.STICK,5)) && at(other,2).isEmpty(),
                    "wrong owner or cargo lost");
        } finally { CareSession.leave(other); CareSession.leave(p); }
        t.succeed();
    }

    @GameTest(template="empty",batch="belt_deposit")
    public static void matchingComponentMergeLeavesExactRemainder(GameTestHelper t) {
        var p=CareSession.join(t);
        try {
            equip(p,POUCH_BELT.toStack(),named(14));
            p.setItemInHand(InteractionHand.MAIN_HAND,named(7));
            var snap=BeltUse.quote(p,2);
            t.assertTrue(snap!=null && BeltUse.transfer(p,snap.ticket(),STORE)
                    && ItemStack.matches(p.getMainHandItem(),named(5)) && ItemStack.matches(at(p,0),named(16))
                    && at(p,1).isEmpty(),"merge must respect 16 item limit");
        } finally { CareSession.leave(p); }
        t.succeed();
    }

    private static void deny(GameTestHelper t,ItemStack held,ItemStack target,int command,Consumer<ServerPlayer> edit) {
        var p=CareSession.join(t);
        try {
            equip(p,POUCH_BELT.toStack(),target);
            p.setItemInHand(InteractionHand.MAIN_HAND,held);
            var snap=BeltUse.quote(p,3);
            edit.accept(p);
            var hand=p.getMainHandItem().copy();
            var before=saved(p);
            t.assertTrue(snap!=null && snap.ticket()!=0 && !BeltUse.transfer(p,snap.ticket(),command)
                    && ItemStack.matches(hand,p.getMainHandItem()) && unchanged(p,before),"unwanted transfer "+command);
            p.inventoryMenu.setCarried(ItemStack.EMPTY);
        } finally { CareSession.leave(p); }
    }

    @GameTest(template="empty",batch="belt_deposit")
    public static void fullForeignNestedAndMissingRejected(GameTestHelper t) {
        deny(t,named(4),named(16),STORE,p->{});
        deny(t,named(4),new ItemStack(Items.SNOWBALL),STORE,p->{});
        deny(t,named(4),new ItemStack(Items.APPLE),STORE,p->{});
        deny(t,TRAVEL_PACK.toStack(),ItemStack.EMPTY,STORE,p->{});
        deny(t,ItemStack.EMPTY,named(3),STORE,p->{});
        deny(t,named(2),ItemStack.EMPTY,STORE+4,p->{});
        deny(t,named(2),ItemStack.EMPTY,0,p->{});
        var p=CareSession.join(t);
        try {
            equip(p,ItemStack.EMPTY);
            p.setItemInHand(InteractionHand.MAIN_HAND,named(3));
            var snap=BeltUse.quote(p,4);
            t.assertTrue(snap!=null && snap.ticket()==0 && !BeltUse.transfer(p,0,STORE)
                    && ItemStack.matches(p.getMainHandItem(),named(3)),"unequipped belt");
        } finally { CareSession.leave(p); }
        t.succeed();
    }

    @GameTest(template="empty",batch="belt_deposit")
    public static void changedHandRackOrCursorInvalidateSelection(GameTestHelper t) {
        deny(t,named(4),named(3),STORE,p->p.getMainHandItem().shrink(1));
        deny(t,named(4),named(3),STORE,p->p.inventoryMenu.setCarried(new ItemStack(Items.APPLE)));
        deny(t,named(4),named(3),STORE,p->equip(p,POUCH_BELT.toStack(),named(3)));
        deny(t,named(4),named(3),STORE,p->equip(p,ItemStack.EMPTY));
        t.succeed();
    }

    @GameTest(template="empty",batch="belt_deposit")
    public static void borrowedSlotSkipsParkedArrowsAndRestoresAfterSpending(GameTestHelper t) {
        var p=CareSession.join(t);
        try {
            equip(p,POUCH_BELT.toStack(),new ItemStack(Items.APPLE),new ItemStack(Items.SPECTRAL_ARROW,3));
            p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.ARROW,9));
            p.getFoodData().setFoodLevel(5);
            var snap=BeltUse.quote(p,5);
            t.assertTrue(snap!=null && BeltUse.choose(p,snap.ticket(),0) && p.isUsingItem()
                    && BeltUse.quote(p,6)==null,"loan must block another wheel");
            var old=StoredProjectiles.find(p,s->true);
            var next=StoredProjectiles.find(p,s->true);
            t.assertTrue(StoredProjectiles.preview(p).is(Items.SPECTRAL_ARROW) && next.is(Items.SPECTRAL_ARROW)
                    && !StoredProjectiles.consume(p,old,1) && StoredProjectiles.consume(p,next,1)
                    && !StoredProjectiles.consume(p,next,1),"stale, parked or replayed projectile");
            p.stopUsingItem();
            BeltUse.tick(new PlayerTickEvent.Post(p));
            t.assertTrue(ItemStack.matches(p.getOffhandItem(),new ItemStack(Items.ARROW,9))
                    && at(p,0).is(Items.APPLE) && ItemStack.matches(at(p,1),new ItemStack(Items.SPECTRAL_ARROW,2)),
                    "return overwrote arrow spend or parked hand");
        } finally { CareSession.leave(p); }
        t.succeed();
    }
}
