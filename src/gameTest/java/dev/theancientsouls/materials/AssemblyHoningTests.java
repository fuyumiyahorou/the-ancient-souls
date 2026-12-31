package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Honing;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.materials.AssemblyMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AssemblyHoningTests {
    @GameTest(template="empty",batch="assembly_service")
    public static void ordinaryUsePreservesBothHands(GameTestHelper t) {
        var p=AssemblyServiceTests.player(t);
        var gear=Equipment.create("axe","iron");
        for (int i=0;i<20;i++) gear.hurtAndBreak(1,p,net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        var at=t.absolutePos(new net.minecraft.core.BlockPos(2,1,2));
        var hit=new net.minecraft.world.phys.BlockHitResult(at.getCenter(),net.minecraft.core.Direction.UP,at,false);
        p.getInventory().setItem(p.getInventory().selected,gear.copy());
        for (var off : java.util.List.of(ItemStack.EMPTY,new ItemStack(Items.IRON_INGOT,2))) {
            p.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,off.copy());
            p.gameMode.useItemOn(p,p.level(),p.getMainHandItem(),net.minecraft.world.InteractionHand.MAIN_HAND,hit);
            t.assertTrue(p.containerMenu instanceof AssemblyMenu && ItemStack.matches(p.getMainHandItem(),gear)
                    && ItemStack.matches(p.getOffhandItem(),off),"opening spent a choice or material");
            var menu=(AssemblyMenu)p.containerMenu;
            t.assertTrue(menu.honing() && menu.stationInputs().isEmpty() && !menu.ready()
                    && menu.operation()==(off.isEmpty() ? AssemblyService.Action.KEEN : AssemblyService.Action.REINFORCE),
                    "wrong suggested page");
            AssemblyInputs.shift(p,p.getInventory().selected);
            t.assertTrue(menu.clickMenuButton(p,menu.request(SPECIALIZE)) && menu.ready()
                    && Honing.specialty(Equipment.parts(menu.getSlot(PREVIEW).getItem()).getFirst())==1,
                    "specialty preview unavailable");
            p.closeContainer();
            t.assertTrue(ItemStack.matches(p.getMainHandItem(),gear) && ItemStack.matches(p.getOffhandItem(),off),
                    "preview changed the equipment or offhand");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="assembly_service")
    public static void staleChoiceAndOccupiedSpare(GameTestHelper t) {
        var p=AssemblyServiceTests.player(t);
        var gear=Equipment.create("axe","iron");
        for(int i=0;i<20;i++) gear.hurtAndBreak(1,p,net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        p.getInventory().setItem(9,gear.copy());
        var spare=AssemblyServiceTests.head("axe","diamond");
        p.getInventory().setItem(10,spare.copy());
        p.getInventory().setItem(11,new ItemStack(Items.IRON_INGOT,2));
        var menu=AssemblyServiceTests.open(t,p,MODIFY_TAB);
        AssemblyInputs.shift(p,9,10);
        t.assertTrue(!menu.clickMenuButton(p,menu.request(HONE_TAB))
                && ItemStack.matches(menu.getSlot(INPUT+1).getItem(),spare),"hidden spare");
        AssemblyInputs.transfer(p,INPUT+1,10);
        t.assertTrue(menu.clickMenuButton(p,menu.request(HONE_TAB)) && menu.honing() && menu.ready()
                && !menu.getSlot(INPUT+1).isActive(),"training not available");
        int stale=menu.confirmationRequest();
        t.assertTrue(menu.clickMenuButton(p,menu.request(SPECIALIZE)) && menu.ready()
                && !menu.clickMenuButton(p,stale),"old branch replayed");
        var preview=menu.getSlot(PREVIEW).getItem().copy();
        t.assertTrue(Honing.specialty(Equipment.parts(preview).getFirst())==1
                && ItemStack.matches(menu.getSlot(INPUT).getItem(),gear),"bad quote or workpiece mutation");
        int fresh=menu.confirmationRequest();
        t.assertTrue(menu.clickMenuButton(p,fresh) && !menu.clickMenuButton(p,fresh)
                && !menu.ready() && ItemStack.matches(menu.getSlot(INPUT).getItem(),preview),"double choice");
        t.assertTrue(menu.clickMenuButton(p,menu.request(CHOOSE_ACTION+1)) && menu.rawCost()==1
                && menu.clickMenuButton(p,menu.confirmationRequest()) && p.getInventory().countItem(Items.IRON_INGOT)==1,
                "wrong payment");
        p.closeContainer();
        t.assertTrue(p.getInventory().countItem(gear.getItem())==1 && p.getInventory().countItem(spare.getItem())==1,
                "cancel lost or duplicated item");
        t.succeed();
    }
}
