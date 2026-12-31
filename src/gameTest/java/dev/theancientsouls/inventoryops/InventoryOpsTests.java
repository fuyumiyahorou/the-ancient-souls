package dev.theancientsouls.inventoryops;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.inventoryops.InventoryGrid.Action;
import static dev.theancientsouls.inventoryops.InventoryGrid.Action.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class InventoryOpsTests {
    private static FakePlayer open(GameTestHelper test,SimpleContainer chest) {
        var p=new FakePlayer(test.getLevel(),new GameProfile(UUID.randomUUID(),"TestInventory"));
        p.containerMenu=ChestMenu.threeRows(7,p.getInventory(),chest);
        return p;
    }

    private static InventoryOps.Request request(FakePlayer p,int slot,Action action) {
        return request(p,List.of(slot),action);
    }

    private static InventoryOps.Request request(FakePlayer p,List<Integer> slots,Action action) {
        var m=p.containerMenu;
        return new InventoryOps.Request(m.containerId,m.getStateId(),InventoryOps.revision(m),slots,action.ordinal(),1);
    }

    private static int run(FakePlayer p,int slot,Action action) {
        return InventoryOps.perform(p,request(p,slot,action)).result();
    }

    private static InventoryOps.Receipt batch(FakePlayer p,Action action,List<Integer> slots) {
        return InventoryOps.perform(p,request(p,slots,action));
    }

    private static int main(FakePlayer p,int index) {
        return p.containerMenu.findSlot(p.getInventory(),index).orElseThrow();
    }

    private static ItemStack named(ItemStack stack,String name) {
        stack.set(DataComponents.CUSTOM_NAME,Component.literal(name));
        return stack;
    }

    @GameTest(template="empty",batch="inventory_ops")
    public static void quickPartialRows(GameTestHelper t) {
        for (int capacity=9;capacity<=27;capacity++) {
            var bag=NonNullList.withSize(capacity,ItemStack.EMPTY);
            bag.set(capacity-1,named(new ItemStack(Items.STONE,32),"Zulu"));
            bag.set(4,named(new ItemStack(Items.STONE,38),"Zulu"));
            bag.set(6,named(new ItemStack(Items.APPLE,4),"Alpha"));
            t.assertTrue(InventoryOps.backpack(NonNullList.create(),bag,true)
                    && bag.get(0).is(Items.APPLE) && bag.get(1).getCount()==64 && bag.get(2).getCount()==6,
                    "name order and cross-row compaction "+capacity);
            t.assertTrue(InventoryGrid.sort(bag,9,ROWS) && bag.get(0).is(Items.STONE)
                    && bag.get(1).getCount()==6 && bag.get(2).is(Items.APPLE),"category row order");
            int height=(capacity+8)/9;
            t.assertTrue(InventoryGrid.sort(bag,9,COLUMNS) && bag.get(0).getCount()==64
                    && bag.get(height==1?1:9).getCount()==6 && bag.get(height==3?18:height==2?1:2).is(Items.APPLE)
                    && bag.stream().mapToInt(ItemStack::getCount).sum()==74,"partial column order "+capacity);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="inventory_ops")
    public static void quickTransferComponents(GameTestHelper t) {
        var c=new SimpleContainer(27);
        var p=open(t,c);
        var inv=p.getInventory();
        inv.setItem(0,new ItemStack(Items.COPPER_INGOT,24));
        inv.setItem(9,new ItemStack(Items.COPPER_INGOT,8));
        inv.setItem(10,new ItemStack(Items.IRON_INGOT,7));
        var variant=new ItemStack(Items.COPPER_INGOT,11);
        variant.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE,true);
        inv.setItem(11,variant.copy());
        c.setItem(13,new ItemStack(Items.COPPER_INGOT,62));
        t.assertTrue(run(p,main(p,9),MATCHING)==8 && c.getItem(13).getCount()==64 && c.getItem(0).getCount()==6
                && inv.getItem(10).getCount()==7 && ItemStack.matches(inv.getItem(11),variant),"strict matching and top-up");
        t.assertTrue(run(p,0,DEPOSIT)==0 && run(p,0,WITHDRAW)==-1 && run(p,0,DEPOSIT)==1,
                "one-notch wheel from either side");
        t.assertTrue(run(p,0,WITHDRAW_STACK)==-6 && run(p,main(p,9),DEPOSIT_STACK)==6,"whole stacks");
        t.assertTrue(run(p,13,POINTED)==-70 && inv.getItem(0).getCount()==24 && ItemStack.matches(inv.getItem(11),variant),
                "pointed transfer preserves hotbar and variant");
        t.assertTrue(run(p,main(p,10),SWEEP)==7 && ItemStack.matches(inv.getItem(11),variant),"one swept stack");
        inv.setItem(18,new ItemStack(Items.SHULKER_BOX));
        t.assertTrue(run(p,main(p,9),ALL)==81 && inv.getItem(18).is(Items.SHULKER_BOX),"reject nested cargo");
        t.assertTrue(run(p,0,ALL)==-88 && c.isEmpty() && inv.getItem(0).getCount()==24,"withdraw all");
        t.succeed();
    }

    @GameTest(template="empty",batch="inventory_ops")
    public static void quickSharedChest(GameTestHelper t) {
        var chest=new SimpleContainer(27);
        var a=open(t,chest);
        var b=open(t,chest);
        for (int i=0;i<27;i++) chest.setItem(i,new ItemStack(Items.STICK,64));
        chest.setItem(5,new ItemStack(Items.COAL,60));
        a.getInventory().setItem(9,new ItemStack(Items.COAL,20));
        t.assertTrue(run(a,main(a,9),ALL)==4 && run(a,main(a,9),ALL)==0
                && a.getInventory().getItem(9).getCount()==16,"partial full container");
        var concurrent=request(b,5,WITHDRAW_STACK);
        t.assertTrue(run(a,5,WITHDRAW_STACK)==-64 && InventoryOps.perform(b,concurrent).result()==InventoryOps.STALE
                && b.getInventory().isEmpty() && chest.getItem(5).isEmpty()
                && a.getInventory().countItem(Items.COAL)==80,"shared slot cannot be taken twice");
        var stale=request(a,0,ALL);
        a.containerMenu.incrementStateId();
        t.assertTrue(InventoryOps.perform(a,stale).result()==InventoryOps.STALE,"changed menu state");
        var closed=request(a,0,ALL);
        a.containerMenu=a.inventoryMenu;
        t.assertTrue(InventoryOps.perform(a,closed).result()==InventoryOps.STALE && chest.getItem(0).getCount()==64,"closed menu");
        t.succeed();
    }

    @GameTest(template="empty",batch="inventory_ops")
    public static void quickSweepBatch(GameTestHelper t) {
        var chest=new SimpleContainer(27);
        var p=open(t,chest);
        var menu=p.containerMenu;
        for (int i=0;i<9;i++) chest.setItem(i,new ItemStack(Items.COAL,i+1));
        var first=menu.getSlot(0);
        var path=new SweepPath(first,InventoryGrid.of(menu,p).storage(),first.x+8,first.y+8);
        var hits=new ArrayList<Integer>();
        for (int i:new int[]{8,0,8}) {
            var end=menu.getSlot(i);
            path.move(end.x+8,end.y+8,s->true,s->hits.add(s.index));
        }
        t.assertTrue(hits.equals(List.of(0,1,2,3,4,5,6,7,8)),"one visit per slot across a fast return stroke");
        var receipt=batch(p,SWEEP,hits);
        t.assertTrue(receipt.result()==-45 && receipt.stacks()==9 && chest.isEmpty()
                && p.getInventory().getItem(9).getCount()==45,"one acknowledgement aggregates nine stacks");
        var inv=p.getInventory();
        for (int i=0;i<27;i++) chest.setItem(i,new ItemStack(Items.STICK,64));
        chest.setItem(12,new ItemStack(Items.COAL,60));
        inv.setItem(10,new ItemStack(Items.COAL,3));
        inv.setItem(11,new ItemStack(Items.SHULKER_BOX));
        receipt=batch(p,SWEEP,List.of(main(p,11),main(p,10),main(p,9)));
        t.assertTrue(receipt.result()==4 && receipt.stacks()==2 && chest.getItem(12).getCount()==64
                && inv.getItem(11).is(Items.SHULKER_BOX) && inv.getItem(10).isEmpty()
                && inv.getItem(9).getCount()==44,"blocked and partial stacks follow input order");
        t.succeed();
    }

    @GameTest(template="empty",batch="inventory_ops")
    public static void quickRejectBatch(GameTestHelper t) {
        var chest=new SimpleContainer(27);
        var p=open(t,chest);
        chest.setItem(0,new ItemStack(Items.COAL,7));
        chest.setItem(1,new ItemStack(Items.COAL,17));
        p.getInventory().setItem(9,new ItemStack(Items.EMERALD,5));
        for (var invalid:List.of(List.<Integer>of(),List.of(0,0),List.of(0,2),List.of(0,main(p,9)),
                List.of(0,main(p,0)),List.of(0,-1),List.of(0,p.containerMenu.slots.size()))) {
            t.assertTrue(batch(p,SWEEP,invalid).result()==InventoryOps.STALE,"invalid stroke "+invalid);
        }
        t.assertTrue(batch(p,WITHDRAW,List.of(0,1)).result()==InventoryOps.STALE
                && batch(p,ALL,List.of(0,1)).result()==InventoryOps.STALE
                && batch(p,WITHDRAW,Collections.nCopies(55,0)).result()==InventoryOps.STALE,"invalid grouped commands");
        var stale=request(p,List.of(0,1),SWEEP);
        p.containerMenu.incrementStateId();
        t.assertTrue(InventoryOps.perform(p,stale).result()==InventoryOps.STALE
                && chest.getItem(0).getCount()==7 && chest.getItem(1).getCount()==17
                && p.getInventory().getItem(9).getCount()==5 && p.getInventory().countItem(Items.COAL)==0,
                "invalid and expired batches have no partial effects");
        t.succeed();
    }

    @GameTest(template="empty",batch="inventory_ops")
    public static void quickWheelBatch(GameTestHelper t) {
        var chest=new SimpleContainer(27);
        var p=open(t,chest);
        var inv=p.getInventory();
        var pick=named(new ItemStack(Items.IRON_PICKAXE),"A");
        pick.setDamageValue(81);
        var other=pick.copy();
        other.setDamageValue(82);
        chest.setItem(0,pick.copy());
        chest.setItem(1,other.copy());
        chest.setItem(2,pick.copy());
        t.assertTrue(batch(p,WITHDRAW,Collections.nCopies(54,0)).result()==-1
                && ItemStack.matches(inv.getItem(9),pick) && ItemStack.matches(chest.getItem(2),pick),
                "source wheel stops at the hovered stack");
        t.assertTrue(batch(p,WITHDRAW_STACK,Collections.nCopies(3,main(p,9))).result()==-1
                && ItemStack.matches(inv.getItem(10),pick) && ItemStack.matches(chest.getItem(1),other),
                "destination wheel preserves custom names and damage");
        chest.setItem(0,new ItemStack(Items.COAL,60));
        inv.setItem(11,new ItemStack(Items.COAL,3));
        inv.setItem(12,new ItemStack(Items.COAL,9));
        t.assertTrue(batch(p,DEPOSIT,Collections.nCopies(8,0)).result()==8 && inv.getItem(11).isEmpty()
                && inv.getItem(12).getCount()==4 && chest.getItem(0).getCount()==64 && chest.getItem(2).getCount()==4,
                "destination notches span matching stacks and top up before using free slots");
        t.assertTrue(batch(p,WITHDRAW_STACK,Collections.nCopies(2,main(p,12))).result()==-68
                && inv.countItem(Items.COAL)==72 && chest.countItem(Items.COAL)==0,"two whole matching stacks");
        t.succeed();
    }

    @GameTest(template="empty",batch="inventory_ops")
    public static void quickSpecialGuards(GameTestHelper t) {
        var p=open(t,new SimpleContainer(27));
        var inv=p.getInventory();
        inv.setItem(0,new ItemStack(Items.DIAMOND));
        inv.setItem(35,new ItemStack(Items.DIAMOND));
        t.assertTrue(run(p,main(p,0),ALL)==InventoryOps.STALE && run(p,-1,ROWS)==InventoryOps.STALE,"excluded indices");
        p.containerMenu=new FurnaceMenu(3,inv);
        var m=p.containerMenu;
        m.getSlot(0).set(new ItemStack(Items.RAW_IRON));
        m.setCarried(new ItemStack(Items.COBBLESTONE));
        t.assertTrue(run(p,main(p,9),SORT)==InventoryOps.STALE,"cursor is in use");
        m.setCarried(ItemStack.EMPTY);
        t.assertTrue(run(p,0,SORT)==InventoryOps.STALE && run(p,main(p,35),ALL)==InventoryOps.STALE
                && run(p,main(p,9),ROWS)==InventoryGrid.SORTED && inv.getItem(9).is(Items.DIAMOND)
                && inv.getItem(0).getCount()==1 && m.getSlot(0).getItem().is(Items.RAW_IRON),
                "furnace only permits main inventory sort");
        t.succeed();
    }
}
