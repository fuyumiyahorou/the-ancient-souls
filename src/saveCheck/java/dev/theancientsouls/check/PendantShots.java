package dev.theancientsouls.check;

import dev.theancientsouls.accessories.AccessoriesMenu;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Swap necklaces through the two actual storage screens. Recheck persisted cargo on a new process. */
final class PendantShots {
    private static final boolean AUDIT = Boolean.getBoolean("tas.pendantAudit");
    private static final boolean EN = Boolean.getBoolean("tas.uiEnglish");
    private static int step, wait;
    private static boolean switching;
    private static CompletableFuture<Void> pending;

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
            wait=0;
        }
        if (step==99) return true;
        mc.getToasts().clear();
        if (++wait < (step==0 ? 30 : 10)) return false;
        if (step==0) {
            if (mc.screen!=null) return false;
            mc.gui.getChat().clearMessages(false);
            submit(mc,p->{
                if (AUDIT) {
                    verify(p,true,384);
                    openPack(p);
                } else {
                    var inv=p.getInventory();
                    expect(inv.isEmpty(),"fixture needs a fresh inventory");
                    inv.setItem(9,FRAME_PACK.toStack());
                    inv.setItem(10,POUCH_BELT.toStack());
                    inv.setItem(11,WIND_AMULET.toStack());
                    inv.setItem(12,AETHER_AMULET.toStack());
                    for (int i=13;i<=18;i++) inv.setItem(i,new ItemStack(Items.COBBLESTONE,64));
                    p.inventoryMenu.broadcastFullState();
                    open(p);
                }
            });
            step=AUDIT?21:1;
            return false;
        }
        mc.gui.getChat().clearMessages(false);
        boolean pack=step>=5 && step<=11 || step>=15 && step<=18 || step==21 || step==22 || step==25;
        if (switching && mc.screen instanceof InventoryScreen inv) {
            int x=inv.getGuiLeft()+(pack?159:137), y=inv.getGuiTop()+70;
            expect(inv.mouseClicked(x,y,0),"missing inventory button");
            inv.mouseReleased(x,y,0);
            switching=false;
            wait=0;
            return false;
        }
        if (mc.screen==null || !mc.screen.getClass().getSimpleName().equals(pack?"BackpackScreen":"AccessoriesScreen")
                || !(mc.player.containerMenu instanceof AccessoriesMenu menu)) {
            expect(wait<140,"waiting for storage at "+step+" "+mc.screen);
            return false;
        }
        wait=0;
        int h=pack?(menu.lightened()?218:206):190;
        switch (step++) {
            case 1,2,3 -> deposit(mc,h,step+7);
            case 4 -> { check(menu,0,0,false); change(mc); }
            case 5,6,7,8,9 -> deposit(mc,h,step+7);
            case 10 -> { check(menu,40,40,false); shot(mc,"before"); }
            case 11 -> change(mc);
            case 12 -> deposit(mc,h,12);
            case 13 -> {
                check(menu,40,32,true);
                expect(menu.getSlot(2).getItem().is(AETHER_AMULET.get()),"missing amulet");
                shot(mc,"equipped");
            }
            case 14 -> change(mc);
            case 15 -> { check(menu,40,32,true); shot(mc,"light"); }
            case 16 -> deposit(mc,h,18);
            case 17 -> { check(menu,48,39,true); shot(mc,"heavy"); }
            case 18 -> finish(mc,true,384);
            case 21 -> {
                check(menu,48,39,true);
                click(mc,h,16+5*18,52);
            }
            case 22 -> { check(menu,40,32,true); change(mc); }
            case 23 -> deposit(mc,h,12);
            case 24 -> { check(menu,40,40,false); change(mc); }
            case 25 -> { check(menu,40,40,false); finish(mc,false,320); }
            default -> throw new IllegalStateException("unexpected step "+step);
        }
        return false;
    }

    private static void check(AccessoriesMenu menu,int raw,int effective,boolean light) {
        expect(menu.rawMass()==raw && menu.mass()==effective && menu.allowance()==36 && menu.lightened()==light,
            "step "+(step-1)+" load "+menu.rawMass()+" to "+menu.mass()+"/"+menu.allowance());
        System.out.println("TAS_CHECK_PENDANT_LOAD step="+(step-1)+" raw="+raw+" effective="+effective+" cap=36 floating="+light);
    }

    private static void deposit(Minecraft mc,int h,int slot) {
        click(mc,h,16+(slot-9)%9*18,h-74+(slot-9)/9*18);
    }

    private static void click(Minecraft mc,int h,int x,int y) {
        x+=(mc.screen.width-176)/2;
        y+=(mc.screen.height-h)/2;
        expect(mc.screen.mouseClicked(x,y,0),"missing storage cell step "+(step-1));
        mc.screen.mouseReleased(x,y,0);
    }

    private static void submit(Minecraft mc,Consumer<ServerPlayer> task) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->task.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void change(Minecraft mc) {
        expect(mc.screen.keyPressed(69,0,0),"could not return to inventory");
        switching=true;
    }

    private static void finish(Minecraft mc,boolean light,int cargo) {
        mc.screen.onClose();
        submit(mc,p->verify(p,light,cargo));
        step=99;
    }

    private static void verify(ServerPlayer p,boolean light,int cargo) {
        var inv=p.getInventory();
        expect(equipped(p,0).is(FRAME_PACK.get()) && equipped(p,1).is(POUCH_BELT.get())
            && equipped(p,2).is(light?AETHER_AMULET.get():WIND_AMULET.get())
            && inv.getItem(12).is(light?WIND_AMULET.get():AETHER_AMULET.get()),"gear swap mismatch");
        var contents=equipped(p,0).get(DataComponents.CONTAINER);
        expect(contents!=null && contents.nonEmptyStream().allMatch(s->s.is(Items.COBBLESTONE))
            && contents.nonEmptyStream().mapToInt(ItemStack::getCount).sum()==cargo
            && inv.countItem(Items.COBBLESTONE)==384-cargo,"cargo mismatch");
        System.out.println("TAS_CHECK_PENDANT_OK cargo="+cargo+" loose="+(384-cargo)+" floating="+light+" audit="+AUDIT);
    }

    private static void shot(Minecraft mc,String name) {
        var saved=new CompletableFuture<Void>();
        pending=saved;
        String path="pendant_"+name+(EN ? "_en" : "")+".png";
        Screenshot.grab(mc.gameDirectory,path,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey())) {
                System.out.println("TAS_CHECK_PENDANT_IMAGE "+path);
                saved.complete(null);
            } else saved.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }
}
