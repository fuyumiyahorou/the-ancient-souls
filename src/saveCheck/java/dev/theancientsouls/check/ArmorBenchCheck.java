package dev.theancientsouls.check;

import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.AssemblyMenu;
import dev.theancientsouls.materials.Materials;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.check.SaveCheck.expect;
import static dev.theancientsouls.check.WorkshopShots.click;

/** Same ingredients, distinct server blueprints. Use the rendered screen in the disposable survival world. */
final class ArmorBenchCheck {
    private static final String LANGUAGE = Boolean.getBoolean("tas.uiEnglish") ? "en_us" : "zh_cn";
    private static int step, age;
    private static CompletableFuture<Void> task;

    static boolean tick(Minecraft mc) {
        if (task!=null) {
            if (!task.isDone()) return false;
            task.join();
            task=null;
        }
        if (step==18) return !net.neoforged.fml.ModList.get().isLoaded("jei") || JeiCheck.tick(mc);
        if (++age<8) return false;
        if (step==17) {
            server(mc,false);
            step++;
            return false;
        }
        if (step==0) {
            if (age<24 || mc.screen!=null) return false;
            server(mc,true);
            age=0;
            step++;
            return false;
        }
        if (mc.screen==null || !(mc.player.containerMenu instanceof AssemblyMenu menu)) {
            expect(age<100,"armor bench not open "+step);
            return false;
        }
        mc.getToasts().clear();
        age=0;
        int phase=(step-1)%8;
        boolean heavy=step<=8;
        int offset=heavy?0:3;
        var type=heavy?EquipmentTemplate.HEAVY_BOOTS:EquipmentTemplate.BOOTS;
        switch (phase) {
            case 0 -> click(mc,38,19);
            case 1 -> {
                expect(LANGUAGE.equals(mc.getLanguageManager().getSelected()),"wrong language");
                for (var template:EquipmentTemplate.values()) {
                    var b=button(mc,template);
                    expect(b.getX()>=0 && b.getX()+b.getWidth()<=mc.screen.width && b.getY()>=0
                            && b.getY()+b.getHeight()<=mc.screen.height && !b.getMessage().getString().startsWith("assembly."),
                            "template bounds "+template);
                }
                if (heavy) shot(mc,"picker");
            }
            case 2 -> {
                var b=button(mc,type);
                ProgressionCheck.click(mc,b.getX()+b.getWidth()/2,b.getY()+b.getHeight()/2);
            }
            case 3,4,5 -> {
                int slot=phase-3;
                var supply=menu.getSlot(9+offset+slot).getItem().copy();
                click(mc,21+(offset+slot)*18,141);
                click(mc,33+slot*48,65);
                expect(!supply.isEmpty() && menu.getCarried().isEmpty()
                        && ItemStack.matches(supply,menu.getSlot(2+slot).getItem()),"armor slot "+slot);
            }
            case 6 -> {
                var result=menu.getSlot(6).getItem();
                expect(EquipmentTemplate.forStack(result)==type && ArmorSets.piece(result).heavy()==heavy
                        && Equipment.parts(result).get(1).is(Items.STICK),"wrong preview "+type);
                shot(mc,heavy?"heavy":"light");
            }
            case 7 -> click(mc,234,202);
        }
        step++;
        return false;
    }

    private static Button button(Minecraft mc,EquipmentTemplate type) {
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.visible && b.active && b.getMessage().equals(type.label())).findFirst()
                .orElseThrow(()->new IllegalStateException("cannot select "+type));
    }

    private static void shot(Minecraft mc,String name) {
        var pending=new CompletableFuture<Void>();
        task=pending;
        Screenshot.grab(mc.gameDirectory,"armorbench_"+name+"_"+LANGUAGE+".png",mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                pending.complete(null);
            else pending.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    private static void server(Minecraft mc,boolean open) {
        var id=mc.player.getUUID();
        var server=mc.getSingleplayerServer();
        task=server.submit(()->{
            var p=server.getPlayerList().getPlayer(id);
            if (open) openTable(p);
            else verify(p);
        });
    }

    private static void openTable(ServerPlayer player) {
        var world=player.serverLevel();
        var inv=player.getInventory();
        expect(inv.isEmpty() && !player.isCreative() && SaveCheck.WORLD_LABEL.equals(world.getServer()
                .getWorldData().getLevelName()),"unexpected armor fixture");
        var base=player.blockPosition().atY(220);
        for (var pos:BlockPos.betweenClosed(base.offset(-2,-1,-3),base.offset(2,2,2)))
            world.setBlock(pos,pos.getY()<220?Blocks.STONE_BRICKS.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        player.teleportTo(world,base.getX()+.5,220,base.getZ()+.5,180,24);
        var table=base.north(2);
        world.setBlockAndUpdate(table,Materials.ASSEMBLY_TABLE.get().defaultBlockState());
        for (int slot:new int[]{9,12}) {
            inv.setItem(slot,Fittings.core("iron_boots"));
            inv.setItem(slot+1,new ItemStack(Items.STICK));
            inv.setItem(slot+2,new ItemStack(Items.LEATHER));
        }
        player.inventoryMenu.broadcastFullState();
        player.gameMode.useItemOn(player,world,player.getMainHandItem(),InteractionHand.MAIN_HAND,
                ReviewShots.click(player,table).getHitVec());
    }

    private static void verify(ServerPlayer player) {
        var inv=player.getInventory();
        var heavy=inv.getItem(0);
        var light=inv.getItem(1);
        expect(player.containerMenu instanceof AssemblyMenu menu && menu.stationInputs().isEmpty()
                && EquipmentTemplate.forStack(heavy)==EquipmentTemplate.HEAVY_BOOTS
                && EquipmentTemplate.forStack(light)==EquipmentTemplate.BOOTS
                && inv.countItem(heavy.getItem())==2 && inv.countItem(Items.STICK)==0 && inv.countItem(Items.LEATHER)==0,
                "armor blueprint accounting");
        for (int i=0;i<3;i++) expect(ItemStack.matches(Equipment.parts(heavy).get(i),Equipment.parts(light).get(i)),
                "blueprint changed material "+i);
        player.closeContainer();
        System.out.println("TAS_ARMOR_BENCH language="+LANGUAGE+" templates=25 heavy=1 light=1 equalParts=true");
    }
}
