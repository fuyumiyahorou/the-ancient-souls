package dev.theancientsouls.accessories;

import dev.theancientsouls.expedition.Visitor;
import dev.theancientsouls.core.PlayerState;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.*;
import static net.minecraft.world.inventory.ClickType.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WearSlotTests {
    private static ItemStack loaded(ItemStack bag,int count) {
        var cargo=new ItemStack(Items.DIAMOND,count);
        cargo.set(DataComponents.CUSTOM_NAME,Component.literal("Keep "+count));
        AccessoriesMenu.store(bag,List.of(ItemStack.EMPTY,cargo));
        return bag;
    }

    private static void click(ServerPlayer player,int slot,int button,ClickType type) {
        var menu=player.containerMenu;
        player.connection.handleContainerClick(new ServerboundContainerClickPacket(menu.containerId,menu.getStateId(),
                slot,button,type,ItemStack.EMPTY,Int2ObjectMaps.emptyMap()));
    }

    @GameTest(template="empty",batch="wear_slots")
    public static void loadedSwapFullInventoryAndClose(GameTestHelper test) {
        try (var visitor=new Visitor(test.getLevel(),"WearSwap")) {
            var p=visitor.p;
            var inv=p.getInventory();
            var small=loaded(TRAVEL_PACK.toStack(),12);
            var large=loaded(FRAME_PACK.toStack(),27);
            var belt=loaded(POUCH_BELT.toStack(),6);
            inv.setItem(9,small.copy());
            inv.setItem(10,belt.copy());
            inv.setItem(11,large.copy());
            open(p);
            var menu=(AccessoriesMenu)p.containerMenu;
            test.assertTrue(menu.quickCapacity()==0 && !menu.isValidSlotIndex(PACK)
                    && !menu.isValidSlotIndex(BELT),"cargo exposed in equipment view");
            click(p,ITEMS+9,0,PICKUP);
            click(p,1,0,PICKUP);
            click(p,2,1,PICKUP);
            click(p,3,0,PICKUP);
            test.assertTrue(ItemStack.matches(menu.getCarried(),small) && menu.stillValid(p)
                    && saved(p).isEmpty(),"wrong slot consumed loaded backpack");
            click(p,0,1,PICKUP);
            click(p,ITEMS+10,0,QUICK_MOVE);
            click(p,ITEMS+11,0,QUICK_MOVE);
            test.assertTrue(menu.getCarried().isEmpty() && ItemStack.matches(equipped(p,0),small)
                    && ItemStack.matches(equipped(p,1),belt) && ItemStack.matches(inv.getItem(11),large),
                    "Shift displaced occupied equipment or dropped a component");
            for (int i=0;i<36;i++) if (i!=11) inv.setItem(i,new ItemStack(Items.STICK,64));
            menu.broadcastChanges();
            click(p,0,0,QUICK_MOVE);
            test.assertTrue(ItemStack.matches(equipped(p,0),small) && menu.hint().equals("no_room"),
                    "full inventory took worn pack");
            click(p,ITEMS+11,0,PICKUP);
            click(p,0,0,PICKUP);
            test.assertTrue(ItemStack.matches(menu.getCarried(),small) && ItemStack.matches(equipped(p,0),large)
                    && menu.rawMass()==4,"loaded exchange changed weight or lost cargo");
            p.closeContainer();
            test.assertTrue(menu.getCarried().isEmpty() && ItemStack.matches(inv.getItem(11),small)
                    && inv.countItem(TRAVEL_PACK.get())==1 && inv.countItem(Items.STICK)==35*64,
                    "close changed cursor ownership");
            openPack(p);
            test.assertTrue(ItemStack.matches(p.containerMenu.getSlot(PACK+1).getItem(),contents(large).getStackInSlot(1))
                    && ItemStack.matches(p.containerMenu.getSlot(BELT+1).getItem(),contents(belt).getStackInSlot(1)),
                    "storage reopened with the wrong load");
            p.closeContainer();
        }
        test.succeed();
    }

    @GameTest(template="empty",batch="wear_slots")
    public static void ringsDragNeckAndHotbar(GameTestHelper test) {
        try (var visitor=new Visitor(test.getLevel(),"WearDrag")) {
            var p=visitor.p;
            var inv=p.getInventory();
            inv.setItem(0,AETHER_AMULET.toStack());
            inv.setItem(1,new ItemStack(Items.APPLE,8));
            inv.setItem(9,MINER_RING.toStack());
            inv.setItem(10,GUARD_RING.toStack());
            inv.setItem(11,MINER_RING.toStack());
            inv.setItem(12,WIND_AMULET.toStack());
            open(p);
            var menu=(AccessoriesMenu)p.containerMenu;
            click(p,ITEMS+9,0,QUICK_MOVE);
            click(p,ITEMS+10,0,QUICK_MOVE);
            click(p,ITEMS+11,0,QUICK_MOVE);
            test.assertTrue(equipped(p,3).is(MINER_RING.get()) && equipped(p,4).is(GUARD_RING.get())
                    && inv.getItem(11).is(MINER_RING.get()) && menu.hint().equals("duplicate"),"Shift ring rules");
            click(p,ITEMS+11,1,PICKUP);
            click(p,4,0,PICKUP);
            test.assertTrue(menu.getCarried().is(MINER_RING.get()) && equipped(p,4).is(GUARD_RING.get()),
                    "cursor equipped duplicate ring");
            click(p,ITEMS+11,0,PICKUP);
            click(p,3,1,PICKUP);
            click(p,4,0,PICKUP);
            click(p,3,0,PICKUP);
            test.assertTrue(menu.getCarried().isEmpty() && equipped(p,4).is(MINER_RING.get())
                    && equipped(p,3).is(GUARD_RING.get()),"ring cursor swap");
            click(p,ITEMS+12,0,PICKUP);
            click(p,-999,0,QUICK_CRAFT);
            click(p,1,1,QUICK_CRAFT);
            click(p,2,1,QUICK_CRAFT);
            click(p,-999,2,QUICK_CRAFT);
            test.assertTrue(menu.getCarried().isEmpty() && equipped(p,2).is(WIND_AMULET.get())
                    && equipped(p,1).isEmpty(),"drag did not respect slot types");
            click(p,2,0,SWAP);
            click(p,2,1,SWAP);
            test.assertTrue(menu.lightened() && equipped(p,2).is(AETHER_AMULET.get())
                    && inv.getItem(0).is(WIND_AMULET.get()) && inv.getItem(1).getCount()==8,"hotbar exchange");
            click(p,2,0,QUICK_MOVE);
            test.assertTrue(!menu.lightened() && equipped(p,2).isEmpty() && inv.countItem(AETHER_AMULET.get())==1,
                    "Shift withdrawal retained passive");
            p.closeContainer();
        }
        test.succeed();
    }

    @GameTest(template="empty",batch="wear_slots")
    public static void rejectBadComponentsAndExternalEdits(GameTestHelper test) {
        try (var visitor=new Visitor(test.getLevel(),"WearReject")) {
            var p=visitor.p;
            var transientRing=HEARTH_RING.toStack();
            transientRing.set(DataComponents.CREATIVE_SLOT_LOCK,Unit.INSTANCE);
            p.getInventory().setItem(0,transientRing.copy());
            var nested=TRAVEL_PACK.toStack();
            AccessoriesMenu.store(nested,List.of(POUCH_BELT.toStack()));
            p.getInventory().setItem(9,nested.copy());
            p.getInventory().setItem(10,STRIDE_RING.toStack());
            open(p);
            var menu=(AccessoriesMenu)p.containerMenu;
            click(p,3,0,SWAP);
            click(p,ITEMS+9,0,QUICK_MOVE);
            test.assertTrue(saved(p).isEmpty() && ItemStack.matches(p.getInventory().getItem(0),transientRing)
                    && ItemStack.matches(p.getInventory().getItem(9),nested),"invalid gear persisted or lost");
            click(p,ITEMS,0,PICKUP);
            click(p,4,0,PICKUP);
            test.assertTrue(saved(p).isEmpty() && ItemStack.matches(menu.getCarried(),transientRing)
                    && p.getInventory().getItem(0).isEmpty(),"failed codec did not restore cursor");
            click(p,ITEMS,0,PICKUP);
            click(p,ITEMS+10,0,QUICK_MOVE);
            test.assertTrue(stride(p),"missing ring after valid edit");
            equipped(p,3).shrink(1);
            test.assertTrue(stride(p) && equipped(p,3).is(STRIDE_RING.get()),"public read mutated cache");
            PlayerState.permanent(p).getCompound("accessories").remove("ring_one");
            click(p,3,0,PICKUP);
            test.assertTrue(!stride(p) && menu.getCarried().isEmpty() && !menu.getSlot(3).hasItem()
                    && saved(p).isEmpty(),"stale snapshot restored an externally removed ring");
            p.closeContainer();
        }
        test.succeed();
    }

    @GameTest(template="empty",batch="wear_slots")
    public static void fullCursorCloseDropsOnceAndClearsLoad(GameTestHelper test) {
        var pos=new BlockPos(2,1,2);
        test.setBlock(pos.below(),Blocks.STONE);
        try (var visitor=new Visitor(test.getLevel(),"WearDrop")) {
            var p=visitor.p;
            p.setPos(test.absolutePos(pos).getBottomCenter());
            var pack=TRAVEL_PACK.toStack();
            AccessoriesMenu.store(pack,java.util.Collections.nCopies(9,new ItemStack(Items.COBBLESTONE,64)));
            p.getInventory().setItem(0,pack.copy());
            open(p);
            var menu=(AccessoriesMenu)p.containerMenu;
            click(p,ITEMS,0,QUICK_MOVE);
            for (int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Items.STICK,64));
            menu.broadcastChanges();
            click(p,0,0,PICKUP);
            test.assertTrue(menu.rawMass()==72 && loadFactor(p)<1 && ItemStack.matches(menu.getCarried(),pack),
                    "cursor lost its cargo or weight");
            p.closeContainer();
            var drops=test.getLevel().getEntitiesOfClass(ItemEntity.class,p.getBoundingBox().inflate(3),
                    item->ItemStack.matches(item.getItem(),pack));
            test.assertTrue(saved(p).isEmpty() && menu.getCarried().isEmpty() && p.getInventory().countItem(Items.STICK)==36*64
                    && drops.size()==1 && loadFactor(p)==1,"cursor duplicated, destroyed or retained load after full close");
            drops.getFirst().discard();
        }
        test.succeed();
    }

    @GameTest(template="empty",batch="wear_slots")
    public static void deathSeparatesWornAndCursor(GameTestHelper test) {
        var pos=new BlockPos(2,1,2);
        test.setBlock(pos.below(),Blocks.STONE);
        try (var visitor=new Visitor(test.getLevel(),"WearDeath")) {
            var p=visitor.p;
            p.setPos(test.absolutePos(pos).getBottomCenter());
            var pack=loaded(TRAVEL_PACK.toStack(),23);
            p.getInventory().setItem(9,pack.copy());
            p.getInventory().setItem(10,GUARD_RING.toStack());
            open(p);
            var menu=p.containerMenu;
            click(p,ITEMS+9,0,QUICK_MOVE);
            click(p,ITEMS+10,0,QUICK_MOVE);
            click(p,0,0,PICKUP);
            p.kill();
            var records=p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getList(MOD_ID+":remains",Tag.TAG_COMPOUND);
            var grave=records.getCompound(0);
            var worn=decode(p,grave.getCompound("Accessories"));
            var cursor=ItemStack.parse(p.registryAccess(),grave.getCompound("Cursor")).orElse(ItemStack.EMPTY);
            test.assertTrue(records.size()==1 && ItemStack.matches(cursor,pack) && worn!=null
                    && worn.getFirst().isEmpty() && worn.get(3).is(GUARD_RING.get())
                    && grave.getList("Items",Tag.TAG_COMPOUND).isEmpty() && saved(p).isEmpty()
                    && menu.getCarried().isEmpty() && p.getInventory().isEmpty(),"duplicate or lost death capture");
        }
        test.succeed();
    }
}
