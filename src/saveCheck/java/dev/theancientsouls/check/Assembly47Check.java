package dev.theancientsouls.check;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import java.util.HashSet;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import static dev.theancientsouls.check.SaveCheck.expect;
import static dev.theancientsouls.check.WorkshopShots.click;
import static dev.theancientsouls.equipment.EquipmentTemplate.*;

/** assembly47 only: drive real table widgets and server inventory updates, with the small GUI scale. */
public final class Assembly47Check {
    private static int phase,delay,age;
    private static CompletableFuture<Void> work;
    private static final HashSet<EquipmentTemplate> visibleTemplates=new HashSet<>();

    public static boolean tick(Minecraft mc) {
        if (mc.player.tickCount<15 || mc.getOverlay()!=null) return false;
        expect(++age<800,"assembly47 timeout "+phase);
        if (work!=null) {
            if (!work.isDone()) return false;
            work.join();
            work=null;
        }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (++delay<7) return false;
        if (phase==0) {
            if (mc.screen!=null) return false;
            var server=mc.getSingleplayerServer();
            expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"foreign world");
            mc.options.guiScale().set(2);
            mc.getWindow().setWindowed(640,480);
            mc.resizeDisplay();
            var id=mc.player.getUUID();
            work=server.submit(()->open(server.getPlayerList().getPlayer(id)));
            phase++;delay=0;return false;
        }
        if (phase==27) return true;
        if (mc.screen==null || !mc.screen.getClass().getSimpleName().equals("AssemblyScreen")) return false;
        expect(mc.screen.width==320 && mc.screen.height==240,"expected 320x240");
        delay=0;
        var menu=mc.player.containerMenu;
        var output=menu.getSlot(6).getItem();
        switch(phase++) {
            case 1 -> click(mc,38,18);
            case 2 -> picker(mc,0,9,"weapons");
            case 3 -> press(mc,"filter.1");
            case 4 -> picker(mc,1,11,"armor");
            case 5 -> press(mc,"template.tower_shield");
            case 6 -> move(mc,9,0);
            case 7 -> move(mc,10,1);
            case 8 -> move(mc,11,2);
            case 9 -> {
                expect(forStack(output)==TOWER_SHIELD && menu.getSlot(8).getItem().is(Items.LIME_DYE),"tower preview");
                shot(mc,"tower");
            }
            case 10 -> click(mc,233,201);
            case 11 -> {
                expect(forStack(menu.getSlot(36).getItem())==TOWER_SHIELD,"tower commit");
                click(mc,38,18);
            }
            case 12 -> press(mc,"filter.2");
            case 13 -> {
                picker(mc,2,9,"utility");
                expect(visibleTemplates.size()==EquipmentTemplate.values().length,"unreachable template");
            }
            case 14 -> press(mc,"template.backpack");
            case 15 -> move(mc,12,0);
            case 16 -> move(mc,13,1);
            case 17 -> move(mc,14,2);
            case 18 -> {
                expect(forStack(output)==BACKPACK && Accessories.capacity(output)==9,"backpack preview");
                shot(mc,"backpack");
            }
            case 19 -> click(mc,233,201);
            case 20 -> {
                expect(forStack(menu.getSlot(37).getItem())==BACKPACK,"backpack commit");
                press(mc,"hone_tab");
            }
            case 21 -> move(mc,37,0);
            case 22 -> {
                expect(Accessories.capacity(output)==10 && menu.getSlot(5).getItem().is(Items.RABBIT_HIDE)
                        && menu.getSlot(8).getItem().is(Items.LIME_DYE),"upgrade preview");
                shot(mc,"upgrade");
            }
            case 23 -> click(mc,233,201);
            case 24 -> {
                expect(Accessories.capacity(menu.getSlot(2).getItem())==10 && !menu.getSlot(15).hasItem(),
                        "upgrade cost and capacity");
                shot(mc,"paid");
            }
            case 25 -> expect(menu.getSlot(8).getItem().is(Items.BARRIER),"missing second payment");
            case 26 -> {
                System.out.println("TAS_ASSEMBLY47_OK 320x240 templates="+visibleTemplates.size()+" tower=true backpack=9->10");
                mc.player.closeContainer();
            }
            default -> throw new IllegalStateException("unknown phase");
        }
        return false;
    }

    private static void move(Minecraft mc,int index,int column) {
        var menu=mc.player.containerMenu;
        var slot=menu.getSlot(index);
        var expected=slot.getItem().copy();
        expect(!expected.isEmpty(),"source slot "+index);
        click(mc,slot.x+8,slot.y+8);
        expect(ItemStack.matches(menu.getCarried(),expected),"pickup "+index);
        var to=menu.getSlot(2+column);
        click(mc,to.x+8,to.y+8);
        expect(menu.getCarried().isEmpty() && ItemStack.matches(expected,to.getItem()),"input "+column);
    }

    private static Button find(Minecraft mc,String key) {
        String label=Component.translatable("assembly.the_ancient_souls."+key).getString();
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.visible && b.getMessage().getString().equals(label)).findFirst().orElseThrow();
    }

    private static void press(Minecraft mc,String key) {
        var b=find(mc,key);
        expect(b.active,"inactive "+key);
        click(mc,b.getX()-12+b.getWidth()/2,b.getY()-8+b.getHeight()/2);
    }

    private static void picker(Minecraft mc,int group,int expected,String name) {
        expect(!find(mc,"filter."+group).active,"wrong picker "+group);
        int seen=0;
        var buttons=mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.visible).toList();
        for (var a:buttons) {
            expect(a.getX()>=12 && a.getRight()<=308 && a.getY()>=8 && a.getBottom()<=201,"button outside panel");
            for (var b:buttons) if (a!=b)
                expect(a.getRight()<=b.getX() || b.getRight()<=a.getX() || a.getBottom()<=b.getY()
                        || b.getBottom()<=a.getY(),"overlap "+a.getMessage()+"/"+b.getMessage());
            for (var t:EquipmentTemplate.values()) if (a.getMessage().getString().equals(t.label().getString())) {
                expect(visibleTemplates.add(t),"duplicate blueprint "+t);
                seen++;
            }
        }
        expect(seen==expected,"template count "+seen+" for "+name);
        shot(mc,name);
    }

    private static void shot(Minecraft mc,String name) {
        var saved=new CompletableFuture<Void>();
        work=saved;
        String file="assembly47_"+mc.getLanguageManager().getSelected()+"_"+name+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey())) {
                System.out.println("TAS_ASSEMBLY47 "+file);
                saved.complete(null);
            } else saved.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    private static void open(ServerPlayer player) {
        var world=player.serverLevel();
        player.setGameMode(GameType.SURVIVAL);
        var base=player.blockPosition().atY(180);
        for (var pos:BlockPos.betweenClosed(base.offset(-3,-1,-3),base.offset(3,-1,3)))
            world.setBlock(pos,Blocks.STONE_BRICKS.defaultBlockState(),2);
        player.teleportTo(world,base.getX()+.5,180,base.getZ()+.5,180,24);
        var table=base.north(2);
        world.setBlockAndUpdate(table,Materials.ASSEMBLY_TABLE.get().defaultBlockState());
        world.setBlockAndUpdate(table.east(),Blocks.GRINDSTONE.defaultBlockState());
        var inv=player.getInventory();
        expect(inv.isEmpty(),"unexpected starter inventory");
        inv.setItem(9,Fittings.core("steel_shield"));
        inv.setItem(10,new ItemStack(Items.STICK));
        inv.setItem(11,new ItemStack(Items.STRING));
        inv.setItem(12,new ItemStack(Items.RABBIT_HIDE));
        inv.setItem(13,Materials.HARDWOOD.toStack());
        inv.setItem(14,Materials.SINEW.toStack());
        inv.setItem(15,new ItemStack(Items.RABBIT_HIDE));
        player.inventoryMenu.broadcastFullState();
        player.gameMode.useItemOn(player,world,player.getMainHandItem(),InteractionHand.MAIN_HAND,ReviewShots.click(player,table).getHitVec());
    }
}
