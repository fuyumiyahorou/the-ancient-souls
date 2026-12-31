package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.FieldRepair;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.materials.AssemblyMenu;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Two identical blades leave the same axe, one is honed, and both return to their original slots. */
final class FieldServiceCheck {
    private static final String TAG = "tas_service_table";
    private static final boolean EN = Boolean.getBoolean("tas.uiEnglish");
    private static int phase, ticks;
    private static CompletableFuture<Void> pending;

    private static void server(Minecraft mc, Consumer<ServerPlayer> step) {
        var id = mc.player.getUUID();
        var server = mc.getSingleplayerServer();
        pending = server.submit(() -> step.accept(server.getPlayerList().getPlayer(id)));
    }

    private static CompoundTag growth(ItemStack part) {
        return part.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound("the_ancient_souls:honing");
    }

    private static void prepare(ServerPlayer p) {
        var world = p.serverLevel();
        var at = p.blockPosition().atY(179);
        for (var pos : BlockPos.betweenClosed(at.offset(-4,-1,-4),at.offset(4,3,4))) {
            world.setBlock(pos,(pos.getY()<179 ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState(),2);
            if (pos.getY()==179 && (Math.abs(pos.getX()-at.getX())==4 || Math.abs(pos.getZ()-at.getZ())==4))
                world.setBlock(pos,Blocks.OAK_FENCE.defaultBlockState(),2);
        }
        p.teleportTo(world,at.getX()+.5,179,at.getZ()+.5,180,6);
        var table = at.north(2);
        world.setBlockAndUpdate(table, Materials.ASSEMBLY_TABLE.get().defaultBlockState());
        world.setBlockAndUpdate(table.east(),Blocks.GRINDSTONE.defaultBlockState());
        p.getPersistentData().putLong(TAG,table.asLong());
        expect(p.getInventory().isEmpty(),"field kit starts empty");
        var blade = Equipment.parts(Equipment.create("axe","iron")).getFirst();
        var second = blade.copy();
        blade.set(DataComponents.CUSTOM_NAME,Component.literal(EN ? "Dawn" : "朝露"));
        second.set(DataComponents.CUSTOM_NAME,Component.literal(EN ? "Dusk" : "暮雪"));
        var tool = EquipmentTemplate.DOUBLE_AXE.assemble(List.of(blade,second,new ItemStack(Items.STICK),new ItemStack(Items.STRING)));
        p.setItemInHand(InteractionHand.MAIN_HAND,tool);
        p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Equipment.FIELD_PATCH.get(),5));
        p.getInventory().setItem(10,new ItemStack(Items.IRON_INGOT));
        for(int i=1;i<=20;i++) tool.hurtAndBreak(i<20 ? 1 : 250, p, EquipmentSlot.MAINHAND);
        var worn = Equipment.parts(tool);
        expect(worn.size()==4 && Equipment.broken(tool) && worn.stream().allMatch(Equipment::inactive)
            && worn.stream().allMatch(part->growth(part).getInt("practice")==20), "wear fixture");
        p.inventoryMenu.broadcastFullState();
        System.out.println("TAS_SERVICE_BROKEN uses=20 ready=4 disabled=4 patches=5");
    }

    private static void inspect(ServerPlayer p,int count) {
        var held = p.getMainHandItem();
        var parts = Equipment.parts(held);
        var patches = p.getOffhandItem();
        expect(parts.size()==4 && !Equipment.broken(held) && patches.getCount()==5-count,"field cost "+count);
        for(int i=0;i<4;i++){
            var part=parts.get(i);
            int expected=i<count ? part.getMaxDamage()/5 : 0;
            expect(part.getMaxDamage()-part.getDamageValue()==expected && growth(part).getInt("practice")==20,
                   "field repair changed other parts "+i+" at "+count);
        }
        var next=FieldRepair.preview(held,patches);
        expect(count<4 ? next!=null && next.index()==count : next==null,"wrong next patch");
        System.out.println("TAS_SERVICE_PATCH restored="+count+" patches="+patches.getCount()+" ready=4");
    }

    private static void useTable(ServerPlayer p) {
        var table = BlockPos.of(p.getPersistentData().getLong(TAG));
        p.gameMode.useItemOn(p,p.serverLevel(),p.getMainHandItem(),InteractionHand.MAIN_HAND,ReviewShots.click(p,table).getHitVec());
    }

    private static void open(ServerPlayer p) {
        inspect(p,4);
        var inventory=p.getInventory();
        inventory.setItem(11,p.getOffhandItem());
        p.setItemInHand(InteractionHand.OFF_HAND,ItemStack.EMPTY);
        inventory.setItem(9,p.getMainHandItem());
        p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        p.inventoryMenu.broadcastFullState();
        useTable(p);
    }

    private static boolean named(ItemStack stack, boolean front) {
        return stack.getHoverName().getString().equals(front ? (EN ? "Dawn" : "朝露") : (EN ? "Dusk" : "暮雪"));
    }

    private static void hone(ServerPlayer p) {
        expect(p.containerMenu == p.inventoryMenu && p.getOffhandItem().isEmpty(),"split menu not closed");
        var inv=p.getInventory();
        expect(named(inv.getItem(0),true) && named(inv.getItem(1),false) && inv.getItem(2).is(Items.STICK)
                && inv.getItem(3).is(Items.STRING) && inv.getItem(9).isEmpty(),"wrong disassembly destinations");
        OpeningCheck.select(p,s->named(s,false));
        var previous=p.getMainHandItem().copy();
        useTable(p);
        expect(p.containerMenu instanceof AssemblyMenu && ItemStack.matches(p.getMainHandItem(),previous),
                "rear blade changed before preview");
        var menu=(AssemblyMenu)p.containerMenu;
        menu.clicked(36+inv.selected,0,ClickType.QUICK_MOVE,p);
        expect(menu.getSlot(6).hasItem() && growth(menu.getSlot(6).getItem()).getInt("keen")==1
                && ItemStack.matches(menu.getSlot(2).getItem(),previous)
                && menu.clickMenuButton(p,menu.confirmationRequest()),"rear blade confirmation");
        p.closeContainer();
        var blade=p.getMainHandItem();
        expect(named(blade,false) && growth(blade).getInt("keen")==1 && growth(blade).getInt("practice")==0,
            "rear blade honing");
        System.out.println("TAS_SERVICE_HONE rear_keen=1 front_practice="+growth(inv.getItem(0)).getInt("practice"));
    }

    private static void reinforce(ServerPlayer p) {
        var inv=p.getInventory();
        expect(inv.getItem(10).is(Items.IRON_INGOT),"lost ingot");
        p.setItemInHand(InteractionHand.OFF_HAND,inv.removeItem(10,1));
        p.setShiftKeyDown(true);
        try { useTable(p); } finally { p.setShiftKeyDown(false); }
        expect(p.getOffhandItem().isEmpty() && growth(p.getMainHandItem()).getInt("reinforcement")==1,"reinforcement");
        System.out.println("TAS_SERVICE_PLUS rear_plus=1 iron_spent=1");
    }

    private static void reopenTable(ServerPlayer p) {
        expect(named(p.getInventory().getItem(0),true) && named(p.getMainHandItem(),false),"blade identity");
        OpeningCheck.select(p,ItemStack::isEmpty);
        useTable(p);
    }

    private static void verify(ServerPlayer p,boolean reopened) {
        var tool=p.getMainHandItem();
        var parts=Equipment.parts(tool);
        expect(p.getPersistentData().contains(TAG) && EquipmentTemplate.forParts(parts)==EquipmentTemplate.DOUBLE_AXE
            && named(parts.get(0),true) && named(parts.get(3),false),"two blades switched");
        for(int i=0;i<4;i++) {
            var part=parts.get(i);
            var progress=growth(part);
            expect(part.getMaxDamage()-part.getDamageValue()==part.getMaxDamage()/5
                && progress.getInt("practice")== (i==3 ? 0 : 20)
                && progress.getInt("keen")== (i==3 ? 1 : 0)
                && progress.getInt("reinforcement")== (i==3 ? 1 : 0),"wear or growth changed at slot "+i);
        }
        expect(p.getOffhandItem().isEmpty() && p.getInventory().countItem(Equipment.FIELD_PATCH.get())==1
            && p.getInventory().items.stream().filter(s->!s.isEmpty()).count()==2,"inventory balance");
        System.out.println("TAS_SERVICE_OK audit="+reopened+" axe=1 patches=1 iron=0 rear_keen=1 rear_plus=1 front_practice=20 all_at_limit=true");
    }

    private static void photograph(Minecraft mc, String id) {
        var saved=new CompletableFuture<Void>();
        pending=saved;
        String file="service_"+id+(EN ? "_en":"")+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),m->{
            if (m.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(m.getString()));
        });
    }

    static boolean tick(Minecraft mc, boolean audit) {
        mc.options.keyUse.setDown(false);
        mc.options.keyShift.setDown(false);
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join(); pending=null;
        }
        if (phase==99) return true;
        var p=mc.player;
        expect(++ticks<140,"service stage="+phase+" held="+p.getMainHandItem()+" offhand="+p.getOffhandItem());
        if (ticks<(phase==0 ? 40 : 11)) return false;
        switch (phase) {
            case 0 -> {
                if (mc.screen!=null) return false;
                mc.getWindow().setWindowed(EN ? 640 : 1280, EN ? 480 : 720);
                if (audit) {
                    server(mc,u->verify(u,true));
                    phase=99;
                    return false;
                }
                server(mc,FieldServiceCheck::prepare);
            }
            case 1,3,5,7,9 -> {
                if (mc.screen!=null) return false;
                mc.options.keyShift.setDown(true);
                if(ticks<18)return false;
                mc.options.keyUse.setDown(true);
            }
            case 2,4,6,8,10 -> {
                int count=Math.min(phase/2,4);
                server(mc,u->inspect(u,count));
            }
            case 11 -> server(mc,FieldServiceCheck::open);
            case 12 -> {
                if (mc.screen==null || !mc.screen.getClass().getSimpleName().equals("AssemblyScreen")) return false;
                mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId,9,0,ClickType.QUICK_MOVE,p);
            }
            case 13 -> {
                var menu=p.containerMenu;
                expect(menu.getSlot(8).getItem().is(Items.LIME_DYE) && !menu.getSlot(9).hasItem()
                        && Equipment.isEquipment(menu.getSlot(2).getItem()) && menu.getCarried().isEmpty()
                        && named(menu.getSlot(4).getItem(),true) && named(menu.getSlot(5).getItem(),false)
                        && menu.getSlot(6).getItem().is(Items.STICK) && menu.getSlot(7).getItem().is(Items.STRING),
                        "disassembly preview");
                photograph(mc,"split");
            }
            case 14,25 -> WorkshopShots.click(mc,234,202);
            case 15 -> {
                if (p.containerMenu.getSlot(2).hasItem()) return false;
                p.closeContainer();
            }
            case 16 -> server(mc,FieldServiceCheck::hone);
            case 17 -> server(mc,FieldServiceCheck::reinforce);
            case 18 -> photograph(mc,"hone");
            case 19 -> server(mc,FieldServiceCheck::reopenTable);
            case 20,21,22,23 -> {
                if (mc.screen==null || !mc.screen.getClass().getSimpleName().equals("AssemblyScreen")) return false;
                // The second axe head expands the three-slot axe into a double axe.
                int column=phase-20;
                var menu=p.containerMenu;
                var part=menu.getSlot(36+column).getItem().copy();
                mc.gameMode.handleInventoryMouseClick(menu.containerId,36+column,0,ClickType.QUICK_MOVE,p);
                expect(!part.isEmpty() && !menu.getSlot(36+column).hasItem()
                        && ItemStack.matches(part,menu.getSlot(2+column).getItem()),"part transfer "+column);
            }
            case 24 -> {
                var menu=p.containerMenu;
                var parts=Equipment.parts(menu.getSlot(6).getItem());
                expect(menu.getSlot(8).getItem().is(Items.LIME_DYE) && menu.getCarried().isEmpty()
                        && parts.size()==4 && named(parts.get(0),true) && named(parts.get(3),false)
                        && growth(parts.get(3)).getInt("reinforcement")==1,"reassembly preview");
                photograph(mc,"reassemble");
            }
            case 26 -> {
                if (!Equipment.isEquipment(p.getInventory().getItem(0))) return false;
                for (int i=2;i<=6;i++) expect(!p.containerMenu.getSlot(i).hasItem(),"unspent input "+i);
                p.closeContainer();
            }
            case 27 -> server(mc,u->{
                expect(u.containerMenu==u.inventoryMenu && Equipment.isEquipment(u.getInventory().getItem(0)),
                        "assembled axe missing from first free slot");
                OpeningCheck.select(u,Equipment::isEquipment);
                verify(u,false);
            });
            case 28 -> {return true;}
        }
        phase++;ticks=0;
        return false;
    }
}
