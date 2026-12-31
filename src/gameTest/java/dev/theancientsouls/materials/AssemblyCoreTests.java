package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static dev.theancientsouls.materials.AssemblyMenu.*;
import static dev.theancientsouls.materials.AssemblyServiceTests.*;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AssemblyCoreTests {
    @GameTest(template="empty",batch="assembly_cores")
    public static void strikerFromCorePageToRefit(GameTestHelper t) {
        var p=player(t);
        var inv=p.getInventory();
        inv.setItem(9,new ItemStack(Items.IRON_INGOT));
        inv.setItem(10,new ItemStack(Items.FLINT));
        inv.setItem(11,new ItemStack(Items.STICK));
        inv.setItem(12,new ItemStack(Items.STRING));
        var menu=open(t,p,PART_TAB);
        menu.clickMenuButton(p,menu.request(NEXT_PATTERNS));
        menu.clickMenuButton(p,menu.request(NEXT_PATTERNS));
        var core=Fittings.core("flint_and_steel");
        var schema=EquipmentTemplate.FLINT_AND_STEEL;
        for (int i=0;i<menu.groupCount() && EquipmentTemplate.forHead(menu.getSlot(PREVIEW).getItem())!=schema;i++)
            menu.clickMenuButton(p,menu.request(GROUP_NEXT));
        t.assertTrue(ItemStack.matches(menu.getSlot(PREVIEW).getItem(),core)
                && menu.clickMenuButton(p,menu.confirmationRequest()) && inv.countItem(core.getItem())==1
                && inv.countItem(Items.FLINT)==0 && inv.countItem(Items.IRON_INGOT)==0,"striker core recipe");
        t.assertTrue(menu.clickMenuButton(p,menu.request(ASSEMBLE_TAB))
                && menu.clickMenuButton(p,menu.request(TEMPLATE_BUTTON+schema.ordinal()))
                && menu.template()==schema,"striker template");
        AssemblyInputs.shift(p,inv.findSlotMatchingItem(core),11,12);
        var product=menu.getSlot(PREVIEW).getItem().copy();
        t.assertTrue(EquipmentTemplate.forParts(Equipment.parts(product))==schema
                && menu.clickMenuButton(p,menu.confirmationRequest()),"striker assembly");
        var spare=core.copy();
        spare.setDamageValue(7);
        spare.set(DataComponents.CUSTOM_NAME,Component.literal("Spare"));
        inv.setItem(13,spare.copy());
        menu.broadcastChanges();
        menu.clickMenuButton(p,menu.request(MODIFY_TAB));
        AssemblyInputs.shift(p,inv.findSlotMatchingItem(product),13);
        t.assertTrue(menu.clickMenuButton(p,menu.confirmationRequest())
                && ItemStack.matches(menu.getSlot(INPUT+1).getItem(),core)
                && ItemStack.matches(Equipment.parts(menu.getSlot(INPUT).getItem()).getFirst(),spare),
                "striker refit lost wear or returned the wrong core");
        p.closeContainer();
        t.succeed();
    }

    @GameTest(template="empty",batch="assembly_cores")
    public static void arrowWeaponsAndMatchingHandles(GameTestHelper t) {
        var p=player(t);
        var inv=p.getInventory();
        inv.setItem(9,new ItemStack(Items.IRON_INGOT,3));
        inv.setItem(10,new ItemStack(Materials.PLANT_FIBER.get(),16));
        inv.setItem(11,new ItemStack(Items.STICK,6));
        var menu=open(t,p,PART_TAB);
        AssemblyInputs.shift(p,9,10);
        t.assertTrue(menu.clickMenuButton(p,menu.request(NEXT_PATTERNS)) && menu.partIndex()==4,"more patterns");
        for (int i=0;i<4;i++) {
            if (i==2) AssemblyInputs.shift(p,11);
            menu.clickMenuButton(p,menu.request(PART_SELECT+i));
            var expected=i%2==0 ? EquipmentTemplate.SPEAR : EquipmentTemplate.DAGGER;
            var output=menu.getSlot(PREVIEW).getItem().copy();
            t.assertTrue(expected.accepts(i/2,output) && menu.clickMenuButton(p,menu.confirmationRequest())
                    && inv.countItem(output.getItem())==1,"bad shape "+i);
        }
        p.closeContainer();
        t.assertTrue(inv.countItem(Items.IRON_INGOT)==0,"blade ingredient mismatch");
        t.succeed();
    }

    @GameTest(template="empty",batch="assembly_cores")
    public static void coreCatalogAndArrowStock(GameTestHelper t) {
        var p=player(t);
        var inv=p.getInventory();
        var stock=new ItemStack(Items.STICK,3);
        stock.set(DataComponents.CUSTOM_NAME,Component.literal("preserve"));
        inv.setItem(9,stock.copy());
        inv.setItem(10,new ItemStack(Items.STRING,6));
        inv.setItem(11,new ItemStack(Items.STICK,5));
        var catalog=AssemblyCore.catalog(p);
        int found=0;
        for (var group : catalog) for (var recipe : group) {
            var quote=AssemblyCore.simulate(p,recipe,1);
            t.assertTrue(quote!=null && !quote.output().isEmpty(),"unreachable recipe "+recipe.id());
            found++;
        }
        t.assertTrue(found>=100,"missing armor, bow or tool recipes");
        var menu=open(t,p,PART_TAB);
        menu.clickMenuButton(p,menu.request(NEXT_PATTERNS));
        menu.clickMenuButton(p,menu.request(NEXT_PATTERNS));
        var bow=Fittings.core("bow");
        for (int i=0; i<menu.groupCount() && EquipmentTemplate.forHead(menu.getSlot(PREVIEW).getItem())!=EquipmentTemplate.BOW; i++)
            menu.clickMenuButton(p,menu.request(GROUP_NEXT));
        for (int i=0; i<menu.variantCount() && !menu.getSlot(PREVIEW).getItem().is(bow.getItem()); i++)
            menu.clickMenuButton(p,menu.request(CORE_NEXT));
        t.assertTrue(ItemStack.matches(bow,menu.getSlot(PREVIEW).getItem()) && menu.ready(),"missing bow preview");
        var stale=menu.confirmationRequest();
        menu.clickMenuButton(p,menu.request(PART_MORE));
        t.assertTrue(!menu.clickMenuButton(p,stale) && !menu.clickMenuButton(p,menu.confirmationRequest())
                && inv.countItem(Items.STRING)==6 && inv.countItem(Items.STICK)==8,"consumed named sticks");
        inv.getItem(11).grow(1);
        menu.broadcastChanges();
        int action=menu.confirmationRequest();
        t.assertTrue(menu.clickMenuButton(p,action) && !menu.clickMenuButton(p,action)
                && inv.countItem(bow.getItem())==2 && inv.countItem(Items.STRING)==0
                && inv.countItem(Items.STICK)==3 && ItemStack.matches(stock,inv.getItem(9)),"core settlement");
        p.closeContainer();
        t.succeed();
    }
}
