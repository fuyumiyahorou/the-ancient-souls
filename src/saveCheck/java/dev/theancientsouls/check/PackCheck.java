package dev.theancientsouls.check;

import dev.theancientsouls.accessories.AccessoriesMenu;
import dev.theancientsouls.accessories.AccessoriesScreen;
import dev.theancientsouls.accessories.BackpackScreen;
import dev.theancientsouls.travel.Travel;
import dev.theancientsouls.travel.WaystoneScreen;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Fresh integrated world. Only the initial inventory and two test sites are staged on the server. */
final class PackCheck {
    private static final boolean EN = Boolean.getBoolean("tas.uiEnglish");
    private static final String LABEL = EN ? "River Camp" : "河谷营地";
    private static final BlockPos STAND = new BlockPos(8,215,8);
    private static int step, wait, ringStep, draftStep, feedbackStep;
    private static ItemStack hovered=ItemStack.EMPTY;
    private static CompletableFuture<Void> pending;

    private static void submit(Minecraft mc, Consumer<ServerPlayer> task) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->task.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void prepare(ServerPlayer p) {
        var inv=p.getInventory();
        expect(inv.isEmpty() && saved(p).isEmpty(),"fresh cargo fixture");
        inv.setItem(9,FRAME_PACK.toStack());
        inv.setItem(10,HEARTH_RING.toStack());
        inv.setItem(11,STRIDE_RING.toStack());
        inv.setItem(12,BREEZE_RING.toStack());
        inv.setItem(13,ANTIDOTE_RING.toStack());
        inv.setItem(14,new ItemStack(Items.STONE,16));
        // Force a real reorder in both Chinese and English under the new display-name sort.
        var apples=new ItemStack(Items.APPLE,4);
        apples.set(DataComponents.CUSTOM_NAME,Component.literal("01"));
        inv.setItem(15,apples);
        inv.setItem(16,new ItemStack(Items.STONE,48));
        inv.setItem(17,Travel.BASE_WAYSTONE.toStack());
        inv.setItem(18,HEARTH_RING.toStack());
        p.inventoryMenu.broadcastFullState();
        p.setExperienceLevels(10);
        var level=p.serverLevel();
        for (BlockPos pos:BlockPos.betweenClosed(STAND.offset(-3,-1,-3),STAND.offset(3,-1,3)))
            level.setBlockAndUpdate(pos,Blocks.STONE_BRICKS.defaultBlockState());
        for (var stone:java.util.List.of(STAND.east(2),STAND.north(2)))
            level.setBlockAndUpdate(stone,Travel.WAYSTONE.get().defaultBlockState());
        p.teleportTo(level,8.5,215,8.5,180,30);
        p.resetFallDistance();
        open(p);
    }

    private static void click(Minecraft mc,int x,int y) {
        click(mc,x,y,0);
    }

    private static void click(Minecraft mc,int x,int y,int button) {
        var s=mc.screen;
        expect(s.mouseClicked(x,y,button),"missed step "+(step-1)+" at "+x+","+y);
        s.mouseReleased(x,y,button);
    }

    private static void slot(Minecraft mc,int index,int button) {
        var screen=(AbstractContainerScreen<?>)mc.screen;
        var cell=screen.getMenu().getSlot(index);
        expect(cell.isActive(),"disabled cargo slot "+index);
        click(mc,screen.getGuiLeft()+cell.x+8,screen.getGuiTop()+cell.y+8,button);
    }

    private static void move(Minecraft mc,int source,int target,int button) {
        var menu=mc.player.containerMenu;
        var original=menu.getSlot(source).getItem().copy();
        expect(menu.getCarried().isEmpty() && !original.isEmpty(),"invalid cargo source "+source);
        slot(mc,source,button);
        expect(ItemStack.matches(menu.getCarried(),original),"pickup "+source);
        slot(mc,target,button);
        if (!menu.getCarried().isEmpty()) slot(mc,source,0);
        expect(menu.getCarried().isEmpty(),"cursor after "+source+" -> "+target);
    }

    // The duplicate button row was removed in 0.48. Keep the receipt/replay
    // check on its original protocol. The visible toolbar is covered by Sort47.
    private static void operation(Minecraft mc,int action) {
        var menu=(AccessoriesMenu)mc.player.containerMenu;
        mc.gameMode.handleInventoryButtonClick(menu.containerId,menu.request(action,0));
    }

    private static void hover(ScreenEvent.Render.Post event) {
        if (hovered.isEmpty() || !(event.getScreen() instanceof AccessoriesScreen screen)) return;
        int index=hovered==screen.getMenu().getSlot(AccessoriesMenu.ITEMS+12).getItem()?3:9;
        event.getGuiGraphics().renderTooltip(Minecraft.getInstance().font,hovered,
                (screen.width-176)/2+16+index%9*18,(screen.height-190)/2+116+index/9*18);
    }

    private static void preview(Minecraft mc,boolean duplicate) {
        var menu=mc.player.containerMenu;
        hovered=menu.getSlot(AccessoriesMenu.ITEMS+(duplicate?18:12)).getItem();
        String prefix="accessories.the_ancient_souls.";
        var lines=Screen.getTooltipFromItem(mc,hovered).stream().map(Component::getString).toList();
        expect(lines.contains(Component.translatable(prefix+"unique_ring").getString())
                && lines.stream().noneMatch(s->s.contains(prefix)),"ring translation "+lines);
        var replace=Component.translatable(prefix+"replace_ring",Component.translatable(prefix+"ring2")).getString();
        expect(lines.contains(replace)!=duplicate && lines.contains(Component.translatable(prefix+"duplicate").getString())==duplicate,
                "wrong ring action "+lines);
        if (!duplicate) expect(lines.contains(menu.getSlot(4).getItem().getHoverName().getString())
                && lines.contains(Component.translatable(prefix+"swap_worn").getString()),"wrong replacement "+lines);
    }

    private static void rings(Minecraft mc) {
        var menu=mc.player.containerMenu;
        var first=menu.getSlot(3).getItem();
        var second=menu.getSlot(4).getItem();
        var spare=menu.getSlot(AccessoriesMenu.ITEMS+12).getItem();
        switch (ringStep++) {
            case 0 -> preview(mc,false);
            case 1 -> { shot(mc,"replace"); hovered=ItemStack.EMPTY; }
            case 2 -> move(mc,3,4,1);
            case 3 -> {
                expect(first.is(STRIDE_RING.get()) && second.is(HEARTH_RING.get()),"worn cursor swap");
                preview(mc,false);
            }
            case 4 -> { shot(mc,"swapped"); hovered=ItemStack.EMPTY; }
            case 5 -> move(mc,AccessoriesMenu.ITEMS+12,4,1);
            case 6 -> {
                expect(first.is(STRIDE_RING.get()) && second.is(BREEZE_RING.get()) && spare.is(HEARTH_RING.get()),"right replacement");
                move(mc,AccessoriesMenu.ITEMS+12,4,0);
            }
            case 7 -> {
                expect(first.is(STRIDE_RING.get()) && second.is(HEARTH_RING.get()) && spare.is(BREEZE_RING.get()),"left replacement");
                preview(mc,true);
            }
            case 8 -> { shot(mc,"duplicate"); hovered=ItemStack.EMPTY; }
            case 9 -> move(mc,AccessoriesMenu.ITEMS+18,3,0);
            case 10 -> {
                expect(first.is(STRIDE_RING.get()) && second.is(HEARTH_RING.get())
                        && menu.getSlot(AccessoriesMenu.ITEMS+18).getItem().is(HEARTH_RING.get()),"duplicate equipped");
                move(mc,4,3,1);
            }
        }
    }

    private static void draft(Minecraft mc,int x,int y) {
        var box=mc.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).findFirst().orElseThrow();
        if (draftStep++==0) {
            click(mc,x+90,y+195);
            for (char c:LABEL.toCharArray()) expect(mc.screen.charTyped(c,0),"draft character "+c);
            click(mc,x+255,y+195);
        } else {
            var data=mc.player.containerMenu.getSlot(20).getItem().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
            expect(data.getBoolean("pin") && data.getString("alias").isEmpty() && LABEL.equals(box.getValue()),"draft lost on pin");
            click(mc,x+255,y+195);
        }
    }

    private static void visit(Minecraft mc,Direction toward) {
        var pos=STAND.relative(toward,2);
        expect(mc.level.getBlockState(pos).is(Travel.WAYSTONE.get()),"missing site "+pos);
        var face=toward.getOpposite();
        mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                new BlockHitResult(pos.getCenter().relative(face,.5),face,pos,false));
    }

    private static void shot(Minecraft mc,String scene) {
        var done=new CompletableFuture<Void>();
        pending=done;
        String path="cargo_"+scene+(EN?"_en":"_zh")+".png";
        Screenshot.grab(mc.gameDirectory,path,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey())) {
                System.out.println("TAS_CARGO_IMAGE "+path);
                done.complete(null);
            } else done.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
            wait=0;
        }
        mc.gui.getChat().clearMessages(false);
        mc.getToasts().clear();
        if (++wait<(step==0?30:10)) return false;
        boolean ready=switch(step) {
            case 0,12,14,21 -> mc.screen==null;
            case 1,2,3,4,5 -> mc.screen instanceof AccessoriesScreen;
            case 6 -> mc.screen instanceof InventoryScreen;
            case 7,8,9,10,11 -> mc.screen instanceof BackpackScreen;
            default -> mc.screen instanceof WaystoneScreen;
        };
        expect(wait<140,"cargo wait "+step+" "+mc.screen);
        if (!ready) return false;
        wait=0;
        int w=mc.getWindow().getGuiScaledWidth(), h=mc.getWindow().getGuiScaledHeight();
        int left=(w-300)/2, top=(h-237)/2;
        var menu=mc.player.containerMenu;
        if (step==5 && ringStep<11) { rings(mc); return false; }
        if (step==11 && feedbackStep<10) {
            var bag=(BackpackScreen)mc.screen;
            switch (feedbackStep++) {
                case 0 -> {
                    expect("deposited".equals(bag.activeFeedback()),"missing deposit receipt");
                    operation(mc,AccessoriesMenu.DEPOSIT);
                }
                case 1 -> expect("no_match".equals(bag.activeFeedback()),"missing first no-match");
                case 8 -> {
                    expect(bag.activeFeedback().isEmpty(),"expired feedback still visible");
                    operation(mc,AccessoriesMenu.DEPOSIT);
                }
                case 9 -> {
                    expect("no_match".equals(bag.activeFeedback()),"identical failure did not refresh");
                    shot(mc,"repeat");
                }
            }
            return false;
        }
        if (step==15 && draftStep<2) { draft(mc,left,top); return false; }
        switch(step++) {
            case 0 -> {
                expect(mc.getWindow().getWidth()==640 && mc.getWindow().getHeight()==480,"cargo resolution");
                NeoForge.EVENT_BUS.addListener(PackCheck::hover);
                submit(mc,PackCheck::prepare);
            }
            case 1 -> move(mc,AccessoriesMenu.ITEMS+9,0,0);
            case 2 -> move(mc,AccessoriesMenu.ITEMS+10,3,0);
            case 3 -> move(mc,AccessoriesMenu.ITEMS+11,4,0);
            case 4 -> {
                expect(menu.getSlot(0).getItem().is(FRAME_PACK.get()) && menu.getSlot(3).getItem().is(HEARTH_RING.get())
                        && menu.getSlot(4).getItem().is(STRIDE_RING.get()),"wearable sync");
                shot(mc,"rings");
            }
            case 5 -> {
                expect(menu.getSlot(3).getItem().is(HEARTH_RING.get()) && menu.getSlot(4).getItem().is(STRIDE_RING.get()),"ring restore");
                expect(mc.screen.keyPressed(69,0,0),"return to inventory");
            }
            case 6 -> {
                var inv=(InventoryScreen)mc.screen;
                click(mc,inv.getGuiLeft()+159,inv.getGuiTop()+70);
            }
            case 7 -> move(mc,AccessoriesMenu.ITEMS+14,AccessoriesMenu.PACK,0);
            case 8 -> move(mc,AccessoriesMenu.ITEMS+15,AccessoriesMenu.PACK+1,0);
            case 9 -> {
                expect(menu.getSlot(5).getItem().is(Items.STONE) && menu.getSlot(6).getItem().is(Items.APPLE),"manual cargo");
                operation(mc,AccessoriesMenu.SORT);
            }
            case 10 -> {
                expect(menu.getSlot(5).getItem().is(Items.APPLE) && menu.getSlot(5).getItem().getCount()==4
                        && menu.getSlot(5).getItem().getHoverName().getString().equals("01")
                        && menu.getSlot(6).getItem().is(Items.STONE) && ((AccessoriesMenu)menu).rawMass()==3,"sort sync");
                operation(mc,AccessoriesMenu.DEPOSIT);
            }
            case 11 -> {
                expect(menu.getSlot(6).getItem().getCount()==64 && menu.getSlot(AccessoriesMenu.ITEMS+16).getItem().isEmpty()
                        && ((AccessoriesMenu)menu).rawMass()==9,"stash sync");
                shot(mc,"backpack");
                mc.screen.onClose();
            }
            case 12 -> visit(mc,Direction.EAST);
            case 13 -> mc.screen.onClose();
            case 14 -> visit(mc,Direction.NORTH);
            case 15 -> click(mc,left+140,top+50);
            case 16 -> {
                expect(menu.getSlot(0).getItem().is(Items.ENDER_EYE),"select site");
                click(mc,left+90,top+195);
                for (char c:LABEL.toCharArray()) expect(mc.screen.charTyped(c,0),"nickname character "+c);
            }
            case 17 -> click(mc,left+204,top+195);
            case 18 -> {
                expect(menu.getSlot(0).getItem().get(DataComponents.ITEM_NAME).getString().equals(LABEL),"nickname sync");
                click(mc,left+140,top+50);
            }
            case 19 -> click(mc,left+255,top+195);
            case 20 -> {
                var tag=menu.getSlot(0).getItem().getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
                expect(tag.getBoolean("pin") && tag.getString("alias").equals(LABEL)
                        && tag.getLong("position")==STAND.east(2).asLong(),"pin sync");
                shot(mc,"waystone");
                mc.screen.onClose();
            }
            case 21 -> {
                expect(mc.player.experienceLevel==10 && mc.player.blockPosition().equals(STAND),"edit charged or moved");
                System.out.println("TAS_CARGO_OK language="+mc.getLanguageManager().getSelected()+" mass=9 alias="+LABEL);
                return true;
            }
            default -> throw new IllegalStateException("unexpected cargo step");
        }
        return false;
    }
}
