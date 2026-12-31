package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.materials.AssemblyMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ReclaimTests {
    private static final BlockPos AT = new BlockPos(2,1,2);

    @GameTest(template="empty",batch="reclaim55")
    public static void allDisabledProducts(GameTestHelper t) {
        var p = AssemblyInputs.artisan(t,"tas-reclaim");
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(AT.south()).getBottomCenter());
        t.setBlock(AT,Materials.ASSEMBLY_TABLE.get());
        var menu = AssemblyInputs.open(t,AT,p);
        int n = 0;
        for (var item : BuiltInRegistries.ITEM) {
            var stack = item.getDefaultInstance();
            if (!GearPolicy.disabled(stack)) continue;
            n++;
            stack.setDamageValue(stack.getMaxDamage()/2);
            var before = stack.copy();
            p.getInventory().clearContent();
            p.getInventory().setItem(9,stack);
            menu.broadcastChanges();
            AssemblyInputs.shift(p,9);
            var part = menu.getSlot(4).getItem().copy();
            t.assertTrue(menu.ready() && !menu.upgraded() && menu.columns()==1 && Equipment.isHead(part)
                    && part.is(GearPolicy.replacement(before).getItem())
                    && part.getDamageValue()==Math.ceilDiv(before.getDamageValue()*part.getMaxDamage(),before.getMaxDamage()),
                    "invalid or healed preview "+item);
            int confirm = menu.confirmationRequest();
            menu.clicked(4,0,ClickType.QUICK_MOVE,p);
            t.assertTrue(menu.clickMenuButton(p,confirm) && !menu.clickMenuButton(p,confirm)
                    && menu.stationInputs().isEmpty() && ItemStack.matches(part,p.getInventory().getItem(0))
                    && p.getInventory().items.stream().filter(s -> !s.isEmpty()).count()==1,"duplicate recovery "+item);
        }
        t.assertTrue(n==64,"coverage "+n);
        p.closeContainer();
        t.succeed();
    }

    @GameTest(template="empty",batch="reclaim55")
    public static void standaloneAndPayloads(GameTestHelper t) {
        var p = AssemblyInputs.artisan(t,"tas-grind");
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(AT.south()).getBottomCenter());
        t.setBlock(AT.below(),Blocks.STONE);
        t.setBlock(AT,Blocks.GRINDSTONE);
        var at = t.absolutePos(AT);
        var hit = new BlockHitResult(at.getCenter(),Direction.UP,at,false);
        p.setShiftKeyDown(true);
        var inv = p.getInventory();
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.CROSSBOW));
        p.gameMode.useItemOn(p,t.getLevel(),p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
        t.assertTrue(p.containerMenu instanceof AssemblyMenu,"grindstone gesture");
        var menu = (AssemblyMenu)p.containerMenu;
        t.assertTrue(menu.grindstoneOnly() && !menu.clickMenuButton(p,menu.request(ASSEMBLE_TAB))
                && !menu.clickMenuButton(p,menu.request(HONE_TAB))
                && !menu.getSlot(INPUT).mayPlace(Equipment.create("axe","iron")),"grindstone exposed full station");
        var loaded = new ItemStack(Items.CROSSBOW);
        loaded.set(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.of(new ItemStack(Items.ARROW)));
        var container = new ItemStack(Items.SHIELD);
        container.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(java.util.List.of(new ItemStack(Items.DIAMOND))));
        for (var unsafe : java.util.List.of(loaded,container)) {
            inv.setItem(9,unsafe.copy());
            AssemblyInputs.shift(p,9);
            t.assertTrue(!menu.ready() && !menu.clickMenuButton(p,menu.confirmationRequest())
                    && ItemStack.matches(unsafe,menu.getSlot(INPUT).getItem()),"payload consumed");
            menu.clicked(INPUT,0,ClickType.QUICK_MOVE,p);
        }
        AssemblyInputs.shift(p,inv.selected);
        int stale = menu.confirmationRequest();
        for (int i=0;i<36;i++) if (inv.getItem(i).isEmpty()) inv.setItem(i,new ItemStack(Items.COAL,64));
        t.assertTrue(!menu.clickMenuButton(p,stale) && !menu.ready() && menu.getSlot(INPUT).hasItem(),"full inventory");
        inv.setItem(35,ItemStack.EMPTY);
        menu.broadcastChanges();
        t.assertTrue(menu.clickMenuButton(p,menu.confirmationRequest()) && Equipment.isHead(inv.getItem(35)),"grindstone failed");
        p.closeContainer();
        t.succeed();
    }
}
