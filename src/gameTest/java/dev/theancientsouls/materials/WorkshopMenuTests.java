package dev.theancientsouls.materials;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.materials.AssemblyMenu.*;
import static net.minecraft.world.inventory.AbstractContainerMenu.SLOT_CLICKED_OUTSIDE;
import static net.minecraft.world.inventory.AbstractContainerMenu.getQuickcraftMask;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorkshopMenuTests {
    private static final BlockPos AT = new BlockPos(2,1,2);

    private static FakePlayer artisan(GameTestHelper test, boolean upgraded) {
        var p = new FakePlayer(test.getLevel(),new GameProfile(UUID.randomUUID(),"planner"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(AT.south()).getBottomCenter());
        test.setBlock(AT,Materials.ASSEMBLY_TABLE.get());
        if (upgraded) test.setBlock(AT.above(),Blocks.GRINDSTONE);
        var inv=p.getInventory();
        inv.clearContent();
        for (int n=0; n<3; ++n) {
            inv.setItem(9+n,Equipment.parts(Equipment.create("sword","ember_steel")).getFirst().copy());
            inv.setItem(18+n,Equipment.guard("iron"));
        }
        inv.setItem(12,new ItemStack(Items.STICK,3));
        inv.setItem(13,new ItemStack(Items.LEATHER,3));
        return p;
    }

    private static AssemblyMenu open(GameTestHelper test,FakePlayer p) {
        if (p.containerMenu != p.inventoryMenu) p.closeContainer();
        var menu = new AssemblyMenu(1,p,test.absolutePos(AT));
        p.containerMenu=menu;
        return menu;
    }

    private static void selectParts(FakePlayer p, AssemblyMenu menu) {
        AssemblyInputs.shift(p,9,12,18,13);
    }

    private static boolean press(FakePlayer p, AssemblyMenu menu, int action) {
        return menu.clickMenuButton(p,menu.request(action));
    }

    @GameTest(template="empty",batch="workshop_routes")
    public static void dragSplitShiftAndClose(GameTestHelper t) {
        var p=artisan(t,true);
        var inv=p.getInventory();
        var blade=inv.getItem(9).copy();
        var guard=inv.getItem(18).copy();
        var menu=open(t,p);
        AssemblyInputs.transfer(p,9,INPUT);
        t.assertTrue(ItemStack.matches(menu.getSlot(INPUT).getItem(),blade) && inv.getItem(9).isEmpty(),
                "manual placement did not move the blade");
        menu.clicked(12,0,ClickType.PICKUP,p);
        menu.clicked(SLOT_CLICKED_OUTSIDE,getQuickcraftMask(0,1),ClickType.QUICK_CRAFT,p);
        for (int slot:new int[]{INPUT+1,INPUT+2,14})
            menu.clicked(slot,getQuickcraftMask(1,1),ClickType.QUICK_CRAFT,p);
        menu.clicked(SLOT_CLICKED_OUTSIDE,getQuickcraftMask(2,1),ClickType.QUICK_CRAFT,p);
        t.assertTrue(menu.getSlot(INPUT+1).getItem().is(Items.STICK) && menu.getSlot(INPUT+1).getItem().getCount()==1
                && !menu.getSlot(INPUT+2).hasItem() && inv.getItem(14).getCount()==1 && menu.getCarried().getCount()==1,
                "right drag did not skip the guard socket or split one per valid slot");
        menu.clicked(12,0,ClickType.PICKUP,p);
        AssemblyInputs.shift(p,18,13);
        t.assertTrue(menu.ready() && menu.getSlot(INPUT+3).getItem().getCount()==3,"shift lost the binding stack");
        int stale=menu.confirmationRequest();
        menu.clicked(PREVIEW,0,ClickType.PICKUP,p);
        menu.clicked(PREVIEW,0,ClickType.QUICK_MOVE,p);
        t.assertTrue(menu.getCarried().isEmpty() && inv.items.stream().noneMatch(Equipment::isEquipment),
                "preview escaped into inventory");
        menu.clicked(INPUT+3,0,ClickType.QUICK_MOVE,p);
        t.assertTrue(!menu.ready() && !menu.clickMenuButton(p,stale) && inv.countItem(Items.LEATHER)==3,
                "shift removal retained the quote");
        menu.clicked(INPUT+2,0,ClickType.PICKUP,p);
        t.assertTrue(ItemStack.matches(menu.getCarried(),guard),"manual removal did not reach cursor");
        p.closeContainer();
        t.assertTrue(menu.stationInputs().isEmpty() && menu.getCarried().isEmpty() && inv.countItem(Items.STICK)==3
                && inv.countItem(Items.LEATHER)==3 && inv.countItem(blade.getItem())==3 && inv.countItem(guard.getItem())==3
                && inv.items.stream().noneMatch(Equipment::isEquipment) && !menu.clickMenuButton(p,stale),
                "closing lost or duplicated cursor or station contents");
        t.succeed();
    }

    @GameTest(template="empty",batch="workshop_replay")
    public static void fullPackCannotDiscardDeposits(GameTestHelper t) {
        var p=artisan(t,true);
        var inv=p.getInventory();
        var menu=open(t,p);
        selectParts(p,menu);
        var expected=menu.getSlot(PREVIEW).getItem().copy();
        int prior=menu.confirmationRequest();
        for (int i=0;i<36;i++) if (inv.getItem(i).isEmpty()) inv.setItem(i,new ItemStack(Items.COAL,64));
        menu.broadcastChanges();
        t.assertTrue(!expected.isEmpty() && !menu.ready() && !menu.clickMenuButton(p,prior)
                && !press(p,menu,CONFIRM) && !press(p,menu,TEMPLATE_BUTTON+EquipmentTemplate.AXE.ordinal())
                && !press(p,menu,DISASSEMBLE_TAB) && !press(p,menu,SAVE_PLAN) && !menu.hasPlan()
                && ItemStack.matches(expected,menu.getSlot(PREVIEW).getItem()),"full pack discarded deposits");
        inv.setItem(35,ItemStack.EMPTY);
        menu.broadcastChanges();
        t.assertTrue(menu.ready() && !menu.clickMenuButton(p,prior) && press(p,menu,CONFIRM)
                && ItemStack.matches(expected,inv.getItem(35)) && !menu.getSlot(INPUT).hasItem()
                && !menu.getSlot(INPUT+2).hasItem() && menu.getSlot(INPUT+1).getItem().getCount()==2
                && menu.getSlot(INPUT+3).getItem().getCount()==2,"fresh confirmation consumed the wrong quantities");
        inv.setItem(12,ItemStack.EMPTY);
        inv.setItem(13,ItemStack.EMPTY);
        p.closeContainer();
        t.assertTrue(inv.countItem(Items.LEATHER)==2 && inv.countItem(Items.STICK)==2,
                "leftovers were not returned on close");
        t.succeed();
    }

    @GameTest(template="empty",batch="workshop_replay")
    public static void sameWindowIdAndCreativeSpace(GameTestHelper t) {
        var p=artisan(t,true);
        var inv=p.getInventory();
        for (int i=0;i<36;i++) if (inv.getItem(i).isEmpty()) inv.setItem(i,new ItemStack(Items.COAL));
        var first=open(t,p);
        selectParts(p,first);
        int delayed=first.confirmationRequest();
        var menu=open(t,p);
        selectParts(p,menu);
        t.assertTrue(menu.containerId==first.containerId && menu.ready() && !menu.clickMenuButton(p,delayed),
                "old window spent the new selection");
        menu.clicked(CONFIRM,0,ClickType.PICKUP,p);
        int survival=menu.confirmationRequest();
        var inputs=menu.stationInputs().getContainerSize();
        var parts=new ItemStack[inputs];
        for (int i=0;i<inputs;i++) parts[i]=menu.stationInputs().getItem(i).copy();
        for (int i=0;i<36;i++) if (inv.getItem(i).isEmpty()) inv.setItem(i,new ItemStack(Items.COAL));
        var before=inv.items.stream().map(ItemStack::copy).toList();
        p.setGameMode(GameType.CREATIVE);
        t.assertTrue(!menu.clickMenuButton(p,survival) && !menu.ready() && menu.canSavePlan() && !press(p,menu,CONFIRM),
                "mode change or no output space accepted");
        for (int i=0;i<36;i++) t.assertTrue(ItemStack.matches(inv.getItem(i),before.get(i)),"changed slot "+i);
        inv.setItem(35,ItemStack.EMPTY);
        menu.broadcastChanges();
        int valid=menu.confirmationRequest();
        t.assertTrue(menu.clickMenuButton(p,valid) && !menu.clickMenuButton(p,valid)
                && Equipment.parts(inv.getItem(35)).size()==4,"creative output missing or replayed");
        for (int i=0;i<35;i++) t.assertTrue(ItemStack.matches(inv.getItem(i),before.get(i)),"spent slot "+i);
        for (int i=0;i<inputs;i++) t.assertTrue(ItemStack.matches(parts[i],menu.stationInputs().getItem(i)),
                "creative spent input "+i);
        t.succeed();
    }

    @GameTest(template="empty",batch="workshop_replay")
    public static void replacedRecipeCannotBeDeletedOrOverwritten(GameTestHelper t) {
        var p=artisan(t,true);
        var menu=open(t,p);
        selectParts(p,menu);
        t.assertTrue(press(p,menu,SAVE_PLAN),"initial selection");
        int forget=menu.request(FORGET_PLAN);
        var sword=EquipmentTemplate.SWORD;
        var blade=p.getInventory().getItem(9).copy();
        var other=List.of(blade,new ItemStack(Items.STICK),Equipment.guard("steel"),new ItemStack(Items.LEATHER));
        t.assertTrue(AssemblyPlan.save(p,sword,other) && !menu.clickMenuButton(p,forget)
                && menu.planning() && menu.missing(2) && ItemStack.matches(AssemblyPlan.load(p,sword).get(2),other.get(2)),
                "stale deletion removed the replacement");
        t.assertTrue(press(p,menu,CLOSE_PLAN) && !menu.ready() && menu.stationInputs().isEmpty(),
                "closing a plan duplicated its refunded selection");
        selectParts(p,menu);
        t.assertTrue(menu.ready(),"refunded parts unavailable");
        int save=menu.request(SAVE_PLAN);
        var changed=List.of(blade,new ItemStack(Items.BONE),Equipment.guard("steel"),new ItemStack(Items.STRING));
        t.assertTrue(AssemblyPlan.save(p,sword,changed) && !menu.clickMenuButton(p,save)
                && ItemStack.matches(AssemblyPlan.load(p,sword).get(1),changed.get(1))
                && menu.getSlot(INPUT+1).getItem().getCount()==3 && p.getInventory().countItem(Items.STICK)==0,
                "old overwrite replaced a newer recipe");
        t.succeed();
    }

    @GameTest(template="empty",batch="workshop_replay")
    public static void repeatFullBatchesWithFreshRequests(GameTestHelper t) {
        var p=artisan(t,true);
        var inv=p.getInventory();
        for (int i=0;i<36;i++) inv.setItem(i,new ItemStack(Items.COAL,64));
        var head=EquipmentTemplate.AXE.options(0).getFirst();
        for (int i=9;i<27;i++) inv.setItem(i,head.copy());
        inv.setItem(27,new ItemStack(Items.STICK,18));
        inv.setItem(28,new ItemStack(Items.STRING,18));
        var first=open(t,p);
        AssemblyInputs.shift(p,9,27,28);
        t.assertTrue(press(p,first,SAVE_PLAN),"batch plan");
        int delayed=first.request(MAKE_ALL);
        var menu=open(t,p);
        AssemblyInputs.shift(p,9,27,28);
        t.assertTrue(press(p,menu,OPEN_PLAN) && !menu.clickMenuButton(p,delayed)
                && inv.countItem(Items.STICK)==18,"reopened plan accepted the previous window's batch");
        int made=0;
        for (int amount:new int[]{8,8,2}) {
            int request=menu.request(MAKE_ALL);
            t.assertTrue(menu.batchCount()==amount && menu.clickMenuButton(p,request)
                    && !menu.clickMenuButton(p,request),"batch replay or blocked continuation at "+made);
            made+=amount;
            t.assertTrue(inv.countItem(Items.STICK)==18-made && inv.countItem(Items.STRING)==18-made
                    && inv.countItem(Items.COAL)==16*64,"wrong charge at "+made);
            for (int i=9;i<27;i++) t.assertTrue(i<9+made ? Equipment.parts(inv.getItem(i)).size()==3
                    : ItemStack.matches(inv.getItem(i),head),"wrong product at "+i);
        }
        t.assertTrue(!menu.ready() && !press(p,menu,MAKE_ONE),"empty plan produced another tool");
        t.succeed();
    }

    @GameTest(template="empty",batch="workshop_replay")
    public static void disassemblyRechecksSpaceAndPartContents(GameTestHelper t) {
        var p=artisan(t,true);
        var inv=p.getInventory();
        var sword=EquipmentTemplate.SWORD.assemble(List.of(inv.getItem(9),inv.getItem(12),inv.getItem(18),inv.getItem(13)));
        for (int i=0;i<36;i++) inv.setItem(i,new ItemStack(Items.COAL,64));
        inv.setItem(9,sword.copy());
        for (int i=0;i<3;i++) inv.setItem(i,ItemStack.EMPTY);
        var menu=open(t,p);
        AssemblyInputs.shift(p,9);
        t.assertTrue(menu.ready() && inv.getItem(9).isEmpty(),"gear did not enter the recovery slot");
        int old=menu.confirmationRequest();
        inv.setItem(2,new ItemStack(Items.DIAMOND));
        t.assertTrue(!menu.clickMenuButton(p,old) && !menu.ready() && ItemStack.matches(menu.getSlot(INPUT).getItem(),sword)
                && inv.getItem(0).isEmpty() && inv.getItem(1).isEmpty(),"partial recovery into full inventory");
        inv.setItem(2,ItemStack.EMPTY);
        menu.broadcastChanges();
        t.assertTrue(menu.ready() && !menu.clickMenuButton(p,old),"free slots failed to refresh recovery");
        int beforeRename=menu.confirmationRequest();
        var parts=Equipment.parts(sword);
        parts.get(3).set(DataComponents.CUSTOM_NAME,Component.literal("Family guard"));
        var changed=Equipment.withParts(sword,parts);
        // Simulate a component change to an already deposited item between requests.
        menu.getSlot(INPUT).getItem().applyComponents(changed.getComponentsPatch());
        t.assertTrue(!menu.clickMenuButton(p,beforeRename) && inv.getItem(0).isEmpty()
                && ItemStack.matches(menu.getSlot(INPUT).getItem(),changed),"changed embedded guard detached");
        var extra=changed.copy();
        extra.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND))));
        AssemblyInputs.transfer(p,INPUT,9);
        inv.setItem(9,extra.copy());
        AssemblyInputs.shift(p,9);
        t.assertTrue(!menu.ready() && !press(p,menu,CONFIRM) && ItemStack.matches(menu.getSlot(INPUT).getItem(),extra),
                "dismantling discarded a separate inventory");
        AssemblyInputs.transfer(p,INPUT,9);
        inv.setItem(9,changed.copy());
        AssemblyInputs.shift(p,9);
        menu.clicked(CONFIRM,0,ClickType.PICKUP,p);
        int valid=menu.confirmationRequest();
        t.assertTrue(ItemStack.matches(menu.getSlot(INPUT).getItem(),changed) && menu.clickMenuButton(p,valid)
                && !menu.clickMenuButton(p,valid),"raw or duplicated disassembly");
        var expected=EquipmentTemplate.SWORD.displayParts(Equipment.parts(changed));
        for (int i=0;i<4;i++) t.assertTrue(ItemStack.matches(inv.getItem(i==3 ? 9 : i),expected.get(i)),
                "wrong recovered part "+i);
        t.succeed();
    }

    @GameTest(template="empty",batch="workshop_routes")
    public static void unlockedByGrindstone(GameTestHelper t) {
        var p=artisan(t,false);
        var menu=open(t,p);
        selectParts(p,menu);
        t.assertTrue(menu.ready() && !menu.upgraded() && !press(p,menu,SAVE_PLAN), "base table saved a plan");
        t.assertTrue(press(p,menu,CONFIRM) && Equipment.parts(p.getInventory().getItem(0)).size()==4,
                "advanced material was gated");
        t.setBlock(AT.above(),Blocks.GRINDSTONE);
        menu.broadcastChanges();
        AssemblyInputs.shift(p,10,19);
        t.assertTrue(menu.upgraded() && press(p,menu,SAVE_PLAN) && menu.batchCount()==2, "live upgrade");
        int action=menu.request(MAKE_ALL);
        t.setBlock(AT.above(),Blocks.AIR);
        t.assertTrue(!menu.clickMenuButton(p,action) && !menu.planning() && !menu.upgraded() &&
                p.getInventory().countItem(Items.LEATHER)==2, "lost grindstone accepted batch");
        t.setBlock(AT.above(),Blocks.GRINDSTONE);
        menu.broadcastChanges();
        t.assertTrue(press(p,menu,OPEN_PLAN) && menu.batchCount()==2,"replacing upgrade lost plan");
        t.setBlock(AT,Blocks.AIR);
        t.assertTrue(!press(p,menu,MAKE_ALL) && p.getInventory().countItem(Items.LEATHER)==2, "missing station");
        t.succeed();
    }

    @GameTest(template="empty",batch="workshop_replay")
    public static void staleClicks(GameTestHelper t) {
        var p=artisan(t,true);
        var menu=open(t,p);
        var inv=p.getInventory();
        selectParts(p,menu);
        t.assertTrue(press(p,menu,SAVE_PLAN) && menu.planning() && menu.batchCount()==3,"save");
        int old=menu.request(MAKE_ALL);
        menu.clicked(CONFIRM,0,ClickType.PICKUP,p);
        t.assertTrue(!press(p,menu,CONFIRM) && inv.countItem(Items.STICK)==3,"raw click used plan");
        inv.getItem(9).set(DataComponents.CUSTOM_NAME,Component.literal("Keepsake"));
        t.assertTrue(!menu.clickMenuButton(p,old) && menu.batchCount()==2 && inv.countItem(Items.STICK)==3,
                "stale inventory silently reduced batch");
        menu.clicked(9,0,ClickType.PICKUP,p);
        t.assertTrue(menu.getCarried().has(DataComponents.CUSTOM_NAME),"expected carried blade");
        t.assertTrue(!press(p,menu,MAKE_ALL),"accepted nonempty cursor");
        menu.clicked(9,0,ClickType.PICKUP,p);
        var current=menu.request(MAKE_ONE);
        t.assertTrue(menu.clickMenuButton(p,current) && !menu.clickMenuButton(p,current) && menu.batchCount()==1,
                "duplicate click");
        t.assertTrue(press(p,menu,MAKE_ALL) && !menu.ready() && menu.missing(0) && !menu.missing(1),
                "incorrect missing mask");
        t.assertTrue(inv.getItem(9).has(DataComponents.CUSTOM_NAME) && inv.countItem(Items.STICK)==1 &&
                inv.countItem(Items.LEATHER)==1 && Equipment.isEquipment(inv.getItem(10)) &&
                Equipment.isEquipment(inv.getItem(11)), "slot conservation");
        t.succeed();
    }

    @GameTest(template="empty",batch="workshop_owner")
    public static void ownerAndTemplate(GameTestHelper t) {
        var p=artisan(t,true);
        var menu=open(t,p);
        selectParts(p,menu);
        t.assertTrue(press(p,menu,SAVE_PLAN) && press(p,menu,CLOSE_PLAN) && !menu.ready()
                && menu.stationInputs().isEmpty(),"return to empty manual slots");
        selectParts(p,menu);
        t.assertTrue(menu.ready(),"cannot reinsert refunded parts");
        t.assertTrue(press(p,menu,TEMPLATE_BUTTON+EquipmentTemplate.AXE.ordinal()) &&
                !menu.hasPlan() && !press(p,menu,OPEN_PLAN),"plan escaped template");
        var other=artisan(t,true);
        var foreign=open(t,other);
        t.assertTrue(!foreign.hasPlan() && !press(other,foreign,OPEN_PLAN),"plan escaped owner");
        var reopened=open(t,p);
        t.assertTrue(!press(p,menu,MAKE_ONE) && !press(other,reopened,OPEN_PLAN),"owner or screen validation");
        t.assertTrue(reopened.hasPlan() && press(p,reopened,OPEN_PLAN),"lost saved recipe");
        p.getInventory().getItem(13).setCount(1);
        reopened.broadcastChanges();
        t.assertTrue(reopened.batchCount()==1 && press(p,reopened,FORGET_PLAN) && !reopened.hasPlan() &&
                !reopened.planning() && !open(t,p).hasPlan() && p.getInventory().countItem(Items.STICK)==3,
                "refresh or deletion");
        t.succeed();
    }
}
