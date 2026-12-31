package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Honing;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.materials.AssemblyMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AssemblyServiceTests {
    private static final BlockPos TABLE=new BlockPos(2,1,2);

    static FakePlayer player(GameTestHelper t) {
        t.setBlock(TABLE,Materials.ASSEMBLY_TABLE.get());
        var p=AssemblyInputs.artisan(t,"refitter");
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(TABLE.south()).getBottomCenter());
        p.getInventory().clearContent();
        return p;
    }

    static AssemblyMenu open(GameTestHelper t,FakePlayer p,int tab) {
        var menu=AssemblyInputs.open(t,TABLE,p);
        t.assertTrue(menu.clickMenuButton(p,menu.request(tab)),"tab rejected");
        return menu;
    }

    static ItemStack head(String kind,String material) {
        return Equipment.parts(Equipment.create(kind,material)).getFirst();
    }

    @GameTest(template="empty",batch="assembly_service")
    public static void fullInventoryRearBladeAndCancel(GameTestHelper t) {
        var p=player(t);
        var inv=p.getInventory();
        var rear=head("axe","copper");
        rear.setDamageValue(13);
        rear.set(DataComponents.CUSTOM_NAME,Component.literal("Rear"));
        var front=head("axe","iron");
        var spare=head("axe","diamond");
        var tool=EquipmentTemplate.DOUBLE_AXE.assemble(List.of(front,rear,new ItemStack(Items.STICK),new ItemStack(Items.STRING)));
        inv.setItem(9,tool.copy());
        inv.setItem(10,spare.copy());
        PlayerState.setSkill(p,"attack",20);
        PlayerState.setSkill(p,"agility",20);
        PlayerState.setSkill(p,"gathering",1);
        var menu=open(t,p,MODIFY_TAB);
        AssemblyInputs.shift(p,9,10);
        t.assertTrue(menu.clickMenuButton(p,menu.request(CHANGE_ROLE+1)),"rear selection");
        var after=menu.getSlot(PREVIEW).getItem().copy();
        t.assertTrue(Equipment.skillGap(p,after)==Math.ceilDiv(Equipment.level(after)*3,4)-1
                && ItemStack.matches(menu.getSlot(4).getItem(),rear),"wrong grade or returned part");
        int stale=menu.confirmationRequest();
        t.assertTrue(menu.clickMenuButton(p,menu.request(ASSEMBLE_TAB))
                && !menu.clickMenuButton(p,stale) && ItemStack.matches(inv.getItem(9),tool)
                && ItemStack.matches(inv.getItem(10),spare),"cancel consumed a blade");
        menu.clickMenuButton(p,menu.request(MODIFY_TAB));
        AssemblyInputs.shift(p,9,10);
        for (int i=0;i<36;i++) inv.setItem(i,new ItemStack(Items.COAL));
        menu.broadcastChanges();
        menu.clickMenuButton(p,menu.request(CHANGE_ROLE+1));
        int confirm=menu.confirmationRequest();
        t.assertTrue(menu.clickMenuButton(p,confirm) && !menu.clickMenuButton(p,confirm)
                && ItemStack.matches(menu.getSlot(INPUT).getItem(),after)
                && ItemStack.matches(menu.getSlot(INPUT+1).getItem(),rear)
                && ItemStack.matches(Equipment.parts(after).getFirst(),front)
                && ItemStack.matches(Equipment.parts(after).get(3),spare)
                && inv.countItem(Items.COAL)==36,"rear swap copied or lost a part");
        inv.setItem(9,ItemStack.EMPTY);
        inv.setItem(10,ItemStack.EMPTY);
        p.closeContainer();
        t.assertTrue(inv.countItem(rear.getItem())==1 && inv.countItem(tool.getItem())==1,"close lost returned part");
        t.succeed();
    }

    @GameTest(template="empty",batch="assembly_service")
    public static void incompatibleRuneOnSpareRetainsBoth(GameTestHelper t) {
        var p=player(t);
        var registry=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var pick=head("pickaxe","iron");
        pick.enchant(registry.getHolderOrThrow(Enchantments.SILK_TOUCH),1);
        var tool=Equipment.assemble(pick,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
        var spare=new ItemStack(Items.BONE);
        spare.enchant(registry.getHolderOrThrow(Enchantments.FORTUNE),2);
        p.getInventory().setItem(9,tool.copy());
        p.getInventory().setItem(10,spare.copy());
        var menu=open(t,p,MODIFY_TAB);
        AssemblyInputs.shift(p,9,10);
        t.assertTrue(menu.clickMenuButton(p,menu.request(CHANGE_ROLE+1)) && !menu.ready()
                && !menu.clickMenuButton(p,menu.confirmationRequest()) && menu.getSlot(PREVIEW).getItem().isEmpty()
                && ItemStack.matches(menu.getSlot(INPUT).getItem(),tool)
                && ItemStack.matches(menu.getSlot(INPUT+1).getItem(),spare),"rune conflict consumed a stack");
        p.closeContainer();
        t.succeed();
    }

    @GameTest(template="empty",batch="assembly_service")
    public static void reinforceInventoryQuoteAndProtectedSupplies(GameTestHelper t) {
        var p=player(t);
        var inv=p.getInventory();
        var gear=Equipment.create("axe","iron");
        inv.setItem(9,gear.copy());
        inv.setItem(10,new ItemStack(Items.IRON_INGOT,2));
        var named=new ItemStack(Items.IRON_INGOT,3);
        named.set(DataComponents.CUSTOM_NAME,Component.literal("Reserved"));
        inv.setItem(11,named.copy());
        var menu=open(t,p,MODIFY_TAB);
        AssemblyInputs.shift(p,9);
        t.assertTrue(menu.clickMenuButton(p,menu.request(CHOOSE_ACTION+1))
                && menu.rawCost()==1 && menu.fiberCost()==2 && menu.ready(),"incorrect price or named supplies counted");
        var old=menu.confirmationRequest();
        t.assertTrue(menu.clickMenuButton(p,menu.request(ASSEMBLE_TAB))
                && ItemStack.matches(inv.getItem(9),gear) && inv.getItem(10).getCount()==2
                && !menu.clickMenuButton(p,old),"cancel changed item or stock");
        menu.clickMenuButton(p,menu.request(MODIFY_TAB));
        AssemblyInputs.shift(p,9);
        menu.clickMenuButton(p,menu.request(CHOOSE_ACTION+1));
        int first=menu.confirmationRequest();
        t.assertTrue(menu.clickMenuButton(p,first) && !menu.clickMenuButton(p,first)
                && !menu.ready() && menu.rawCost()==2 && menu.fiberCost()==1
                && !menu.clickMenuButton(p,menu.confirmationRequest()),"duplicate or partial reinforcement");
        var one=menu.getSlot(INPUT).getItem().copy();
        var parts=Equipment.parts(one);
        t.assertTrue(Honing.rank(parts.getFirst())==1 && Honing.rank(parts.get(1))==0
                && Equipment.level(one)==Equipment.level(gear) && ItemStack.matches(named,inv.getItem(11)),"unrelated growth");
        inv.setItem(12,new ItemStack(Items.IRON_INGOT));
        menu.broadcastChanges();
        int second=menu.confirmationRequest();
        inv.getItem(12).shrink(1);
        t.assertTrue(!menu.clickMenuButton(p,second) && inv.getItem(10).getCount()==1
                && ItemStack.matches(one,menu.getSlot(INPUT).getItem()),"stale stock accepted");
        inv.setItem(12,new ItemStack(Items.IRON_INGOT));
        menu.broadcastChanges();
        t.assertTrue(menu.clickMenuButton(p,menu.confirmationRequest()) && inv.countItem(Items.IRON_INGOT)==3
                && ItemStack.matches(named,inv.getItem(11)) && Honing.rank(Equipment.parts(menu.getSlot(INPUT).getItem()).getFirst())==2,
                "split payment failed");
        p.closeContainer();
        t.succeed();
    }
}
