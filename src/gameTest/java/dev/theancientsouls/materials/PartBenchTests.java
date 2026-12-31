package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.materials.AssemblyMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PartBenchTests {
    @GameTest(template="empty", batch="part_bench")
    public static void allPatternRecipesAndSkillParity(GameTestHelper test) {
        var player = AssemblyInputs.artisan(test,"patterns");
        var world = test.getLevel();
        for (var material : Equipment.materials()) {
            for (int i=0; i<4; i++) {
                var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,
                        "equipment/"+material.name()+PartBench.PATTERNS.get(i));
                var recipe = world.getRecipeManager().byKey(id).orElseThrow().value();
                var sample = recipe.getIngredients().getFirst().getItems()[0].copy();
                var expected = recipe.getResultItem(world.registryAccess());
                PlayerState.setSkill(player,"crafting",1);
                var novice = PartBench.quote(player,sample,i);
                PlayerState.setSkill(player,"crafting",11);
                var expert = PartBench.quote(player,sample,i);
                test.assertTrue(novice!=null && expert!=null && novice.recipe().equals(id)
                        && novice.material()>0 && novice.extras()==(i==3 ? 1 : 0)
                        && ItemStack.matches(novice.output(),expected) && ItemStack.matches(expert.output(),expected)
                        && expected.getMaxDamage()==material.uses(), "unreachable or skill-dependent pattern "+id);
            }
        }
        test.succeed();
    }

    @GameTest(template="empty", batch="part_bench")
    public static void staleInventoryAndFullBatchKeepEveryInput(GameTestHelper test) {
        var table = new BlockPos(2,1,2);
        test.setBlock(table,Materials.ASSEMBLY_TABLE.get());
        var player = AssemblyInputs.artisan(test,"fullbag");
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(table.south()).getBottomCenter());
        var inv = player.getInventory();
        for (int i=0; i<36; i++) inv.setItem(i,new ItemStack(Items.COAL));
        inv.setItem(9,new ItemStack(Items.IRON_INGOT,6));
        inv.setItem(10,ItemStack.EMPTY);
        var menu = AssemblyInputs.open(test,table,player);
        menu.clickMenuButton(player,menu.request(PART_TAB));
        AssemblyInputs.shift(player,9);
        menu.clickMenuButton(player,menu.request(PART_MORE));
        int quoted = menu.confirmationRequest();
        test.assertTrue(menu.ready(),"two free slots should suffice");
        inv.setItem(10,new ItemStack(Items.DIAMOND));
        test.assertTrue(!menu.clickMenuButton(player,quoted) && !menu.ready()
                && !menu.clickMenuButton(player,menu.confirmationRequest())
                && menu.getSlot(INPUT).getItem().getCount()==6 && inv.getItem(10).is(Items.DIAMOND)
                && inv.getItem(9).isEmpty(),"partial batch after inventory changed");
        player.closeContainer();
        test.assertTrue(inv.countItem(Items.IRON_INGOT)==6 && inv.countItem(Items.COAL)==34
                && inv.countItem(Items.DIAMOND)==1,"close did not return actual materials");
        test.succeed();
    }

    @GameTest(template="empty", batch="part_bench")
    public static void batchAndGuardUseRealInputsOnly(GameTestHelper test) {
        var table = new BlockPos(2,1,2);
        test.setBlock(table,Materials.ASSEMBLY_TABLE.get());
        var player = AssemblyInputs.artisan(test,"metalworker");
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(table.south()).getBottomCenter());
        var inv = player.getInventory();
        inv.clearContent();
        inv.setItem(9,new ItemStack(Items.IRON_INGOT,10));
        inv.setItem(10,new ItemStack(Items.IRON_NUGGET));
        var trained = Equipment.parts(Equipment.create("axe","stone")).get(1);
        inv.setItem(11,trained.copy());
        var menu = AssemblyInputs.open(test,table,player);
        test.assertTrue(menu.clickMenuButton(player,menu.request(PART_TAB)),"missing parts page");
        AssemblyInputs.shift(player,11);
        test.assertTrue(menu.stationInputs().isEmpty() && ItemStack.matches(trained,inv.getItem(11)),"consumed grown grip");
        AssemblyInputs.shift(player,9);
        var head = Equipment.parts(Equipment.create("axe","iron")).getFirst();
        test.assertTrue(menu.ready() && menu.rawCost()==3 && menu.fiberCost()==0
                && ItemStack.matches(head,menu.getSlot(PREVIEW).getItem()),"wrong axe preview");
        int stale = menu.confirmationRequest();
        for (int i=0; i<3; i++) menu.clickMenuButton(player,menu.request(PART_MORE));
        test.assertTrue(menu.quantity()==4 && !menu.clickMenuButton(player,stale)
                && !menu.clickMenuButton(player,menu.confirmationRequest())
                && menu.getSlot(INPUT).getItem().getCount()==10,"underpaid batch");
        menu.clickMenuButton(player,menu.request(PART_LESS));
        int confirm = menu.confirmationRequest();
        test.assertTrue(menu.clickMenuButton(player,confirm) && !menu.clickMenuButton(player,confirm)
                && inv.countItem(head.getItem())==3 && menu.getSlot(INPUT).getItem().getCount()==1,"duplicate or lost batch");
        menu.clickMenuButton(player,menu.request(PART_SELECT+3));
        menu.clicked(5,0,ClickType.PICKUP,player);
        test.assertTrue(menu.getCarried().isEmpty() && !menu.clickMenuButton(player,menu.confirmationRequest())
                && menu.stationInputs().getItem(3).isEmpty(),"display became a real input or fastener was free");
        AssemblyInputs.shift(player,10);
        test.assertTrue(menu.clickMenuButton(player,menu.confirmationRequest()) && menu.stationInputs().isEmpty()
                && inv.countItem(Equipment.guard("iron").getItem())==1
                && menu.clickMenuButton(player,menu.request(ASSEMBLE_TAB)) && !menu.makingParts(),"guard or return failed");
        player.closeContainer();
        test.succeed();
    }
}
