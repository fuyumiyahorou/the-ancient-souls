package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.materials.AssemblyScreen;
import dev.theancientsouls.materials.Materials;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Disposable survival profile. Progress comes from wear, all choices use visible client buttons. */
final class ForgeCheck {
    private static final String LANG=Boolean.getBoolean("tas.uiEnglish")?"en":"zh";
    private static final String PREFIX="assembly.the_ancient_souls.";
    private static BlockPos bench;
    private static int step,age;
    private static String frame;
    private static CompletableFuture<Void> pending;

    private static void server(Minecraft mc,Consumer<ServerPlayer> work) {
        var id=mc.player.getUUID();
        var server=mc.getSingleplayerServer();
        pending=server.submit(()->work.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void setup(ServerPlayer p) {
        var level=p.serverLevel();
        var at=p.blockPosition().atY(200);
        for (var pos:BlockPos.betweenClosed(at.offset(-3,-1,-3),at.offset(3,-1,3)))
            level.setBlockAndUpdate(pos,Blocks.STONE.defaultBlockState());
        bench=at.north(2);
        level.setBlockAndUpdate(bench,Materials.ASSEMBLY_TABLE.get().defaultBlockState());
        p.teleportTo(level,at.getX()+.5,200,at.getZ()+.5,180,24);
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        var axe=Equipment.create("axe","iron");
        for (int i=0;i<20;i++) axe.hurtAndBreak(1,p,EquipmentSlot.MAINHAND);
        p.getInventory().setItem(9,axe);
        p.getInventory().setItem(10,new ItemStack(Items.IRON_INGOT,2));
        p.inventoryMenu.broadcastFullState();
    }

    private static void shot(Minecraft mc,String tag) {
        var screen=mc.screen;
        expect(screen instanceof AssemblyScreen && mc.getWindow().getWidth()==640 && mc.getWindow().getHeight()==480,"temper screen");
        for(var child:screen.children()) if (child instanceof AbstractWidget b && b.visible) {
            expect(b.getX()>=0 && b.getY()>=0 && b.getRight()<=screen.width && b.getBottom()<=screen.height,
                    "temper widget off screen "+b.getMessage());
            expect(!b.getMessage().getString().startsWith(PREFIX),"missing button translation "+b.getMessage());
        }
        pending=new CompletableFuture<>();
        frame="temper_"+LANG+"_"+tag;
    }

    private static void render(RenderFrameEvent.Post e) {
        var mc=Minecraft.getInstance();
        if (frame==null || mc.getOverlay()!=null) return;
        var future=pending;
        var name=frame;
        frame=null;
        Screenshot.grab(mc.gameDirectory,name+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                future.complete(null);
            else future.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    static boolean tick(Minecraft mc) {
        if(pending!=null) {
            if(!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        if(mc.player.tickCount<25) return false;
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        expect(++age<250,"temper timeout "+step+" screen="+mc.screen);
        if (age<7) return false;
        var p=mc.player;
        var menu=p.containerMenu;
        switch(step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                NeoForge.EVENT_BUS.addListener(ForgeCheck::render);
                server(mc,ForgeCheck::setup);
            }
            case 1 -> {
                if (p.getInventory().countItem(Items.IRON_INGOT)!=2 || !mc.level.getBlockState(bench).is(Materials.ASSEMBLY_TABLE.get())) return false;
                var hit=new BlockHitResult(bench.getCenter().relative(Direction.SOUTH,.5),Direction.SOUTH,bench,false);
                mc.gameMode.useItemOn(p,InteractionHand.MAIN_HAND,hit);
            }
            case 2 -> {
                if (!(mc.screen instanceof AssemblyScreen)) return false;
                ProgressionCheck.press(mc,PREFIX+"hone_tab");
            }
            case 3 -> {
                if (menu.getSlot(3).isActive()) return false;
                shot(mc,"empty");
            }
            case 4 -> mc.gameMode.handleInventoryMouseClick(menu.containerId,9,0,ClickType.QUICK_MOVE,p);
            case 5 -> {
                if (!menu.getSlot(6).hasItem()) return false;
                shot(mc,"power");
            }
            case 6 -> ProgressionCheck.press(mc,PREFIX+"modify_action_3");
            case 7 -> {
                if (!menu.getSlot(6).hasItem() || Honing.protection(Equipment.parts(menu.getSlot(6).getItem()).getFirst())!=10) return false;
                shot(mc,"resilient");
            }
            case 8 -> ProgressionCheck.press(mc,PREFIX+"modify_action_4");
            case 9 -> {
                if (!menu.getSlot(6).hasItem() || Honing.specialty(Equipment.parts(menu.getSlot(6).getItem()).getFirst())!=1) return false;
                shot(mc,"special");
            }
            case 10,14 -> ProgressionCheck.press(mc,PREFIX+"modify_confirm");
            case 11 -> {
                if (menu.getSlot(6).hasItem()) return false;
                expect(Honing.specialty(Equipment.parts(menu.getSlot(2).getItem()).getFirst())==1,"specialty lost");
                shot(mc,"spent");
            }
            case 12 -> ProgressionCheck.press(mc,PREFIX+"modify_action_1");
            case 13 -> {
                if (!menu.getSlot(6).hasItem() || !menu.getSlot(5).getItem().is(Items.IRON_INGOT)) return false;
                shot(mc,"reinforce");
            }
            case 15 -> {
                if (p.getInventory().countItem(Items.IRON_INGOT)!=1) return false;
                shot(mc,"short");
            }
            case 16 -> mc.screen.onClose();
            case 17 -> {
                if (mc.screen!=null || p.getInventory().getItem(9).isEmpty()) return false;
                check(p);
                server(mc,ForgeCheck::check);
            }
            default -> {
                System.out.println("TAS_TEMPER_OK lang="+LANG+" choices=3 paid=1 shots=7");
                return true;
            }
        }
        step++;
        age=0;
        return false;
    }

    private static void check(net.minecraft.world.entity.player.Player p) {
        var item=p.getInventory().getItem(9);
        var part=Equipment.parts(item).getFirst();
        expect(p.getInventory().countItem(Items.IRON_INGOT)==1 && p.getInventory().countItem(item.getItem())==1
                && Honing.rank(part)==1 && Honing.specialty(part)==1 && Honing.protection(part)==0
                && item.isDamaged(),"final training mismatch");
    }
}
