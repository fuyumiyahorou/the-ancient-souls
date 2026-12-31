package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Drive actual menu widgets in an isolated test world. Only stock the workbench once,
 * then reopen the persisted world in a different process for a second audit. */
final class WorkshopShots {
    private static final boolean AUDIT = Boolean.getBoolean("tas.workshopAudit");
    private static final boolean EN = Boolean.getBoolean("tas.uiEnglish");
    private static final String MARKER = "tas_workshop_test";
    private static int step, wait;
    private static CompletableFuture<Void> pending;

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
            wait=0;
        }
        if (step==0) {
            if (++wait<30 || mc.screen!=null) return false;
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            mc.getToasts().clear();
            pending=server.submit(()->open(server.getPlayerList().getPlayer(id)));
            step=1;
            return false;
        }
        if (step==99) return true;
        // Clear before the next frame is drawn. Screenshot.grab reads the previous frame.
        mc.getToasts().clear();
        if (++wait<10) return false;
        if (mc.screen==null || !mc.screen.getClass().getSimpleName().equals("AssemblyScreen")) {
            expect(wait<150,"waiting for assembly table at step "+step+" "+mc.screen);
            return false;
        }
        wait=0;
        if (step==1) {
            System.out.println("TAS_CHECK_WORKSHOP_WINDOW "+mc.getLanguageManager().getSelected()+" "+
                    mc.screen.width+"x"+mc.screen.height+" audit="+AUDIT);
            expect(mc.screen.width>=296 && mc.screen.height>=224, "screen smaller than table");
        }
        if (AUDIT) audit(mc);
        else create(mc);
        return false;
    }

    private static void create(Minecraft mc) {
        switch (step++) {
            case 1,2,3,4 -> {
                int column=step-2;
                var menu=mc.player.containerMenu;
                var material=menu.getSlot(9+column).getItem().copy();
                expect(!material.isEmpty() && !menu.getSlot(2+column).hasItem(),"unexpected workshop input "+column);
                click(mc,21+18*column,141);
                expect(ItemStack.matches(material,menu.getCarried()),"pickup missed source "+column);
                click(mc,33+48*column,65);
                expect(menu.getCarried().isEmpty() && !menu.getSlot(9+column).hasItem()
                        && ItemStack.matches(material,menu.getSlot(2+column).getItem()),"placement failed "+column);
            }
            case 5 -> {
                expect(!button(mc,"plan_open").active && button(mc,"plan_save").active,"fresh state");
                shot(mc,"selection");
            }
            case 6 -> click(mc,208,107);
            case 7 -> {
                count(mc,3);
                var menu=mc.player.containerMenu;
                for (int i=0;i<4;i++) {
                    var input=menu.getSlot(2+i);
                    var stock=menu.getSlot(9+i).getItem();
                    expect(!input.isActive() && input.getItem().getCount()==1
                            && ItemStack.isSameItemSameComponents(input.getItem(),stock)
                            && stock.getCount()==(i==1 || i==3 ? 4 : 1),"plan failed to refund source "+i);
                }
                shot(mc,"batch");
            }
            case 8 -> click(mc,234,179);
            case 9 -> {
                count(mc,2);
                inspect(mc,1);
            }
            case 10 -> click(mc,234,202);
            case 11 -> {
                count(mc,0);
                shot(mc,"missing");
            }
            case 12 -> click(mc,251,19);
            case 13 -> {
                expect(button(mc,"plan_open").active,"lost plan");
                finish(mc);
            }
            default -> throw new IllegalStateException("unexpected workshop step "+step);
        }
    }

    private static void audit(Minecraft mc) {
        switch (step++) {
            case 1 -> {
                expect(button(mc,"plan_open").active,"plan not persisted");
                click(mc,260,107);
            }
            case 2 -> {
                count(mc,0);
                inspect(mc,3);
            }
            case 3 -> click(mc,178,19);
            case 4 -> shot(mc,"delete");
            case 5 -> click(mc,251,19);
            case 6 -> {
                expect(button(mc,"plan_forget").active,"cancel failed");
                click(mc,178,19);
            }
            case 7 -> click(mc,45,19);
            case 8 -> {
                expect(!button(mc,"plan_open").active,"forgotten plan still active");
                finish(mc);
            }
            default -> throw new IllegalStateException("unexpected plan audit "+step);
        }
    }

    private static void shot(Minecraft mc,String name) {
        var saved=new CompletableFuture<Void>();
        pending=saved;
        String path="workshop_"+name+(EN ? "_en" : "")+".png";
        Screenshot.grab(mc.gameDirectory,path,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey())) {
                System.out.println("TAS_CHECK_WORKSHOP_IMAGE "+path);
                saved.complete(null);
            } else saved.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    static void click(Minecraft mc,int x,int y) {
        var screen=mc.screen;
        expect(screen!=null && screen.getClass().getSimpleName().equals("AssemblyScreen"),"not at assembly table");
        int left=(screen.width-296)/2, top=(screen.height-224)/2;
        expect(screen.mouseClicked(left+x,top+y,0),"missed workshop control "+x+","+y+" step="+step);
        screen.mouseReleased(left+x,top+y,0);
    }

    private static Button button(Minecraft mc,String key,Object...args) {
        var label=Component.translatable("assembly.the_ancient_souls."+key,args).getString();
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.visible && label.equals(b.getMessage().getString())).findFirst()
                .orElseThrow(()->new IllegalStateException("TAS_CHECK_FAIL missing workshop action "+label+" at "+step));
    }

    private static void count(Minecraft mc,int available) {
        expect(button(mc,"plan_all",available).active==(available>0)
                && button(mc,"plan_one").active==(available>0),"unexpected plan status");
    }

    private static void inspect(Minecraft mc,int products) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->verify(server.getPlayerList().getPlayer(id),products));
    }

    private static void finish(Minecraft mc) {
        mc.player.closeContainer();
        inspect(mc,3);
        step=99;
    }

    private static ItemStack blade() {
        return new ItemStack(Equipment.parts(Equipment.create("sword","ember_steel")).getFirst().getItem());
    }

    private static void verify(ServerPlayer p,int products) {
        int found=0;
        var inv=p.getInventory();
        for (var stack:inv.items) {
            if (!Equipment.isEquipment(stack)) continue;
            var parts=Equipment.parts(stack);
            expect(parts.size()==4 && ItemStack.matches(parts.get(0),blade()) && parts.get(1).is(Items.BONE)
                    && parts.get(2).is(Items.LEATHER) && ItemStack.matches(parts.get(3),Equipment.guard("steel")),
                    "wrong combination or altered component "+parts);
            found++;
        }
        expect(found==products && inv.countItem(Items.BONE)==4-products && inv.countItem(Items.LEATHER)==4-products
                && inv.countItem(blade().getItem())==4-products && inv.countItem(Equipment.guard("steel").getItem())==3-products
                && inv.getItem(17).has(DataComponents.CUSTOM_NAME),"materials out of balance "+found);
        int[] bladeSlots={9,13,14};
        for (int i=0;i<products;i++) expect(Equipment.isEquipment(inv.getItem(bladeSlots[i])),
                "batch product did not replace blade "+i);
        System.out.println("TAS_CHECK_WORKSHOP_OK made="+found+" bones="+inv.countItem(Items.BONE)
                +" leather="+inv.countItem(Items.LEATHER)+" protected=1 audit="+AUDIT);
    }

    private static void open(ServerPlayer p) {
        var world=p.serverLevel();
        var inv=p.getInventory();
        BlockPos table;
        if (!AUDIT) {
            var base=p.blockPosition().atY(180);
            for (var pos:BlockPos.betweenClosed(base.offset(-4,-1,-4),base.offset(4,-1,4)))
                world.setBlock(pos,Blocks.STONE_BRICKS.defaultBlockState(),2);
            p.teleportTo(world,base.getX()+.5,180,base.getZ()+.5,180,24);
            table=base.north(2);
            world.setBlockAndUpdate(table,Materials.ASSEMBLY_TABLE.get().defaultBlockState());
            world.setBlockAndUpdate(table.east(),Blocks.GRINDSTONE.defaultBlockState());
            p.getPersistentData().putLong(MARKER,table.asLong());
            expect(inv.isEmpty(),"unexpected starter items");
            for (int i:new int[]{9,13,14,17}) inv.setItem(i,blade());
            for (int i:new int[]{11,15,16}) inv.setItem(i,Equipment.guard("steel"));
            inv.setItem(10,new ItemStack(Items.BONE,4));
            inv.setItem(12,new ItemStack(Items.LEATHER,4));
            inv.getItem(17).set(DataComponents.CUSTOM_NAME,Component.literal(EN ? "Keepsake" : "祖传剑刃"));
        } else {
            expect(p.getPersistentData().contains(MARKER),"foreign workshop fixture");
            table=BlockPos.of(p.getPersistentData().getLong(MARKER));
            verify(p,3);
        }
        expect(p.getMainHandItem().isEmpty() && world.getBlockState(table).is(Materials.ASSEMBLY_TABLE.get())
            && world.getBlockState(table.east()).is(Blocks.GRINDSTONE),"missing station or upgrade");
        p.inventoryMenu.broadcastFullState();
        p.gameMode.useItemOn(p,world,p.getMainHandItem(),InteractionHand.MAIN_HAND,ReviewShots.click(p,table).getHitVec());
    }
}
