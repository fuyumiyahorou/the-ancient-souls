package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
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
final class Honing53Check {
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

    private static final EquipmentTemplate[] CASES={EquipmentTemplate.AXE,EquipmentTemplate.PICKAXE,
            EquipmentTemplate.CHESTPLATE,EquipmentTemplate.SHIELD,EquipmentTemplate.BOW,
            EquipmentTemplate.BRUSH,EquipmentTemplate.SWORD};
    private static final String[] MAIN={"tool","tool","life","life","life","life","attack"};
    private static final String[] TRAITS={"speed","mining","armor","shield","shot","repair","speed"};
    private static int row;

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
        for (int n=0;n<CASES.length;n++) {
            var type=CASES[n];
            var parts=new java.util.ArrayList<ItemStack>();
            for(int i=0;i<type.size();i++) parts.add(type.options(i).getFirst().copy());
            var gear=type.assemble(parts);
            expect(!gear.isEmpty(),"cannot assemble "+type);
            for (int i=0;i<20;i++) {
                if (Fittings.fitted(gear)) Fittings.wear(gear,1,level,p);
                else gear.hurtAndBreak(1,p,EquipmentSlot.MAINHAND);
            }
            expect(Honing.preview(Equipment.parts(gear).getFirst(),Honing.Improvement.KEEN)!=null && !Equipment.broken(gear),
                    "no practice for "+type);
            p.getInventory().setItem(9+n,gear);
        }
        p.inventoryMenu.broadcastFullState();
    }

    private static void path(Minecraft mc,String id,boolean selected,boolean press) {
        String key="honing.the_ancient_souls.name_"+id;
        var b=mc.screen.children().stream().filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast)
                .filter(w->w.visible && w.getMessage().getContents() instanceof TranslatableContents t
                        && key.equals(t.getKey())).findFirst().orElseThrow(()->new IllegalStateException("missing "+id));
        expect(b.active!=selected && mc.font.width(b.getMessage())<=b.getWidth()-4,"path state/width "+id);
        expect(!b.getMessage().getString().contains("the_ancient_souls"),"untranslated "+id);
        if (press) expect(mc.screen.mouseClicked(b.getX()+9,b.getY()+7,0),"click "+id);
    }

    private static void shot(Minecraft mc,String tag) {
        expect(mc.screen instanceof AssemblyScreen && mc.screen.width==320 && mc.screen.height==240,"honing viewport");
        pending=new CompletableFuture<>();
        frame="honing53_"+LANG+"_"+CASES[row].name().toLowerCase(java.util.Locale.ROOT)+"_"+tag;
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
        expect(++age<250,"honing timeout "+step+" case="+row);
        if (age<7) return false;
        var p=mc.player;
        var menu=p.containerMenu;
        switch(step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                mc.options.guiScale().set(2);
                mc.getWindow().setWindowed(640,480);
                mc.resizeDisplay();
                NeoForge.EVENT_BUS.addListener(Honing53Check::render);
                server(mc,Honing53Check::setup);
            }
            case 1 -> {
                if (p.getInventory().getItem(9).isEmpty() || !mc.level.getBlockState(bench).is(Materials.ASSEMBLY_TABLE.get())) return false;
                var hit=new BlockHitResult(bench.getCenter().relative(Direction.SOUTH,.5),Direction.SOUTH,bench,false);
                mc.gameMode.useItemOn(p,InteractionHand.MAIN_HAND,hit);
            }
            case 2 -> {
                if (!(mc.screen instanceof AssemblyScreen)) return false;
                ProgressionCheck.press(mc,PREFIX+"hone_tab");
            }
            case 3 -> {
                if (menu.getSlot(3).isActive() || menu.getSlot(2).hasItem()) return false;
                mc.gameMode.handleInventoryMouseClick(menu.containerId,9+row,0,ClickType.QUICK_MOVE,p);
            }
            case 4 -> {
                if (!menu.getSlot(6).hasItem()) return false;
                path(mc,MAIN[row],true,false);
                path(mc,"save",false,false);
                path(mc,TRAITS[row],false,false);
                expect(Honing.power(Equipment.parts(menu.getSlot(6).getItem()).getFirst())==3,"base bonus");
                shot(mc,"base");
            }
            case 5 -> path(mc,"save",false,true);
            case 6 -> {
                if (!menu.getSlot(6).hasItem() || Honing.protection(Equipment.parts(menu.getSlot(6).getItem()).getFirst())!=10) return false;
                path(mc,"save",true,false);
                if(row==0) shot(mc,"save");
            }
            case 7 -> path(mc,TRAITS[row],false,true);
            case 8 -> {
                if (!menu.getSlot(6).hasItem() || Honing.specialty(Equipment.parts(menu.getSlot(6).getItem()).getFirst())!=1) return false;
                path(mc,TRAITS[row],true,false);
                shot(mc,"trait");
            }
            case 9 -> ProgressionCheck.press(mc,PREFIX+"modify_confirm");
            case 10 -> {
                if (menu.getSlot(6).hasItem()) return false;
                var part=Equipment.parts(menu.getSlot(2).getItem()).getFirst();
                expect(Honing.specialty(part)==1 && Honing.choices(part)==1 && Honing.protection(part)==0,"trait commit");
                if (row==0) shot(mc,"receipt");
            }
            case 11 -> path(mc,MAIN[row],false,true);
            case 12 -> mc.gameMode.handleInventoryMouseClick(menu.containerId,2,0,ClickType.QUICK_MOVE,p);
            case 13 -> {
                if (menu.getSlot(2).hasItem()) return false;
                if (++row<CASES.length) step=2;
                else mc.screen.onClose();
            }
            default -> {
                System.out.println("TAS_HONING53_OK lang="+LANG+" categories="+row+" shots=16");
                return true;
            }
        }
        step++;
        age=0;
        return false;
    }
}
