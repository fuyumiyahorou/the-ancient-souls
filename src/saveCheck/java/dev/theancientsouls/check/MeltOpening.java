package dev.theancientsouls.check;

import static dev.theancientsouls.check.OpeningCheck.*;
import static dev.theancientsouls.check.SaveCheck.expect;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.survival.Survival;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShovelItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Optional cold mining sample. The two extra logs and all shovel parts come from the run. */
final class MeltOpening {
    private static int stock, thirst, parasites;
    private static Item ingredient;
    private static float before;
    private static long ready;

    static boolean shovel(ItemStack stack) {
        return stack.getItem() instanceof ShovelItem;
    }

    private static Item boards(ServerPlayer p) {
        var inv=p.getInventory();
        craft(p,inv.getItem(slot(p,s->s.is(ItemTags.LOGS_THAT_BURN))).getItem());
        return inv.getItem(slot(p,s->s.is(ItemTags.PLANKS) && s.getCount()>=4)).getItem();
    }

    // Produce the sticks before assembly so the opening ledger counts all three spent sticks.
    static void prepareWood(ServerPlayer p) {
        Item first=boards(p);
        craft(p,first,first,first,first);
        Item second=boards(p);
        craft(p,second,null,second);
        p.inventoryMenu.broadcastChanges();
    }

    static void assemble(ServerPlayer p, BlockPos table, BlockPos bench) {
        Item second=p.getInventory().getItem(slot(p,s->s.is(ItemTags.PLANKS))).getItem();
        select(p,s->s.is(Items.CRAFTING_TABLE));
        use(p,bench.below());
        expect(p.level().getBlockState(bench).is(Blocks.CRAFTING_TABLE),"failed to place shovel workbench "+bench);
        use(p,bench);
        expect(p.containerMenu instanceof CraftingMenu,"cannot access shovel workbench");
        try {
            craft(p,second,null,null,Items.STICK,null,null,Items.STICK);
        } finally {
            p.closeContainer();
        }
        selectHead(p,"core_wooden_shovel");
        AssemblyFixture.assembleSelected(p,table);
        expect(shovel(p.getMainHandItem()) && p.getMainHandItem().isCorrectToolForDrops(Blocks.SNOW.defaultBlockState()),
                "assembled shovel cannot collect snow");
    }

    static BlockPos snow(Level level, BlockPos here, Set<BlockPos> missed) {
        // A thin layer under our feet has no collision and its drop is within pickup range.
        if (level.getBlockState(here).is(Blocks.SNOW) && !missed.contains(here)) return here;
        for (var side : Direction.Plane.HORIZONTAL) {
            var at=here.relative(side);
            if (missed.contains(at) || !level.isLoaded(at) ||
                    !level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP)) continue;
            var state=level.getBlockState(at);
            if (state.is(Blocks.SNOW) || state.is(Blocks.SNOW_BLOCK)) return at;
        }
        return null;
    }

    static void stow(ServerPlayer p) {
        // The baseline mining fixture identifies tools by mining skill. Keep this second mining
        // tool in the offhand so its durability never enters pick or field repair accounting.
        var inv=p.getInventory();
        expect(p.getOffhandItem().isEmpty() && (inv.countItem(Items.SNOWBALL)>0 || inv.countItem(Items.SNOW_BLOCK)>0),
                "natural snow pickup missing");
        int i=slot(p,MeltOpening::shovel);
        p.inventoryMenu.clicked(i<9 ? i+36 : i,Inventory.SLOT_OFFHAND,ClickType.SWAP,p);
        expect(shovel(p.getOffhandItem()) && p.inventoryMenu.getCarried().isEmpty(),"shovel not stowed");
        p.inventoryMenu.broadcastChanges();
    }

    static void prepare(ServerPlayer p) {
        var inv=p.getInventory();
        ingredient=inv.countItem(Items.SNOWBALL)>0 ? Items.SNOWBALL : Items.SNOW_BLOCK;
        select(p,s->s.is(ingredient));
        var v=PlayerState.vitals(p);
        before=Survival.water(p);
        stock=inv.countItem(ingredient);
        ready=p.level().getGameTime();
        thirst=v.getInt("thirst");
        parasites=v.getInt("parasites");
        expect(before<20 && v.getLong("nextSip")<=ready && !Milestone.WATER.done(p),"not eligible for first melt");
        p.inventoryMenu.broadcastChanges();
        report(p,"MELT_READY");
    }

    static void drink(Minecraft mc, BlockPos fire) {
        var p=mc.player;
        expect(p.getMainHandItem().is(ingredient) && CampfireBlock.isLitCampfire(mc.level.getBlockState(fire)),
                "missing held snow or lit campfire");
        var hit=(BlockHitResult)p.pick(p.blockInteractionRange(),1,false);
        expect(hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(fire),"campfire obscured by "+hit);
        expect(mc.gameMode.useItemOn(p,InteractionHand.MAIN_HAND,hit).consumesAction(),"campfire right click rejected");
    }

    static void verify(ServerPlayer p) {
        var v=PlayerState.vitals(p);
        expect(p.getInventory().countItem(ingredient)==stock-1 && Survival.water(p)>before
                && v.getLong("nextSip")>ready && Milestone.WATER.done(p),"snow not consumed or water not restored");
        expect(v.getInt("thirst")<=thirst && v.getInt("parasites")<=parasites,"melt increased untreated water risk");
        System.out.println("TAS_OPEN_MELT item="+ingredient+" count="+stock+"->"+(stock-1)
                +" water="+before+"->"+Survival.water(p)+" thirst="+thirst+"->"+v.getInt("thirst")
                +" parasites="+parasites+"->"+v.getInt("parasites"));
    }
}
