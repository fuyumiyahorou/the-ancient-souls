package dev.theancientsouls.check;

import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.accessories.AccessoriesMenu;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.enchant.RuneMenu;
import dev.theancientsouls.travel.Travel;
import dev.theancientsouls.remains.Remains;
import dev.theancientsouls.core.PlayerState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.decoration.ArmorStand;
import static dev.theancientsouls.check.SaveCheck.expect;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import java.util.concurrent.CompletableFuture;

/** Isolated user-interface walkthrough. The client activates the same widgets as a player. */
final class ReviewShots {
    private static int ticks, beforeFare;
    private static boolean viewerChecked;
    private static int beforeRecovery;
    private static CompletableFuture<Void> task;
    private static BlockPos base;
    private static final String[] NAMES = {"guide","assembly","disassemble","runes","grind","waystone","accessories","marker","remains","perks","book"};
    private static final String[] WINDOWS = {"GuideScreen","AssemblyScreen","AssemblyScreen","RuneScreen","RuneScreen",
            "WaystoneScreen","AccessoriesScreen","","RemainsScreen","Skills","RuneScreen"};

    static boolean run(Minecraft mc) {
        if (task != null) {
            if (!task.isDone()) return false;
            task.join();
            task = null;
        }
        if (!viewerChecked && net.neoforged.fml.ModList.get().isLoaded("jei")) {
            viewerChecked=JeiCheck.tick(mc);
            return false;
        }
        if (ticks == 0 && mc.screen != null) return false;
        if (++ticks < 25) return false;
        // Leave time for inventory → wear → inventory → store → reopen via the dedicated key.
        int elapsed=ticks-25, extra=42;
        int adjusted=elapsed<8*38 ? elapsed : Math.max(8*38-1,elapsed-extra);
        int step=adjusted/38;
        int scene=step==4 ? 10 : step>4 && step<=10 ? step-1 : step;
        int at=scene==6 ? elapsed-7*38 : adjusted%38;
        if (scene >= NAMES.length) {
            if (mc.player.isSleeping()) { ticks--; return false; }
            if (scene == NAMES.length && at == 0) {
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                task = server.submit(() -> {
                    var p = server.getPlayerList().getPlayer(id);
                    expect(PlayerState.perk(p,"attack")==1 && PlayerState.souls(p)==160, "perk upgrade settlement");
                    LedgerCheck.open(p);
                });
            }
            return LedgerCheck.tick(mc);
        }
        if (at == 0) {
            if (scene == 0) net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM
                    .getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_H));
            else {
                if (scene == 1) mc.setScreen(null);
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                task = server.submit(() -> prepare(server.getPlayerList().getPlayer(id),scene));
            }
        }
        if (scene==0 && at==29) mc.setScreen(new ItemProof(mc));
        if (scene==0 && at==31) grab(mc,"review_art");
        if (scene==0 && at==32) ((ItemProof)mc.screen).page=1;
        if (scene==0 && at==34) grab(mc,"review_alloys");
        if (scene==0 && at==35) ((ItemProof)mc.screen).page=2;
        if (scene==0 && at==37) grab(mc,"review_kit");
        if (scene==1 && at==1) {
            mc.getToasts().clear();
            click(mc,296,224,45,17);
        }
        if (scene==1 && at==5) {
            grab(mc,"review_templates");
            click(mc,296,224,66,49);
        }
        if (scene==6) {
            if (at==1) {
                mc.gui.getChat().clearMessages(false);
                mc.getToasts().clear();
                for(String action : List.of("wear","transfer")) {
                    var tip=net.minecraft.network.chat.Component.translatable("accessories.the_ancient_souls."+action);
                    expect(mc.font.width(mc.player.getInventory().getDisplayName())+mc.font.width(tip)<=154,
                            "inventory text overlap "+action);
                }
                mc.setScreen(new InventoryScreen(mc.player));
            }
            if (at==5) {
                grab(mc,"review_inventory");
                button(mc,"accessories","title");
            }
            if (at>=9 && at<=21 && (at-9)%3==0) {
                int i=(at-9)/3;
                click(mc,176,190,16+(i<4?i:i+1)*18,116);
            }
            if (at==28) {
                expect(mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_E,0,0),"return to inventory");
                expect(mc.screen instanceof InventoryScreen,"inventory did not reopen");
            }
            if (at==32) button(mc,"accessories","pack");
            if (at==38 || at==41 || at==44) {
                expect(mc.screen.getClass().getSimpleName().equals("BackpackScreen"),"missing backpack page");
                click(mc,176,206,124+(at-38)/3*18,132);
            }
            if (at==49) mc.screen.onClose();
            if (at==53) net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM
                    .getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_B));
            if (at==61) {
                expect(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("BackpackScreen"),"backpack key");
                for(int i=5;i<8;i++) expect(mc.player.containerMenu.getSlot(i).hasItem(),"missing stored item "+i);
                grab(mc,"review_backpack");
                System.out.println("TAS_CHECK_PACK_OK five wearables, three deposits, two menus, B shortcut");
            }
            if (at==66) {
                expect(mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_B,0,0),"close backpack key");
                expect(mc.screen==null,"backpack stayed open");
            }
        }
        if (at==7) {
            switch (scene) {
                case 0 -> {
                    System.out.println("TAS_CHECK_GUI "+mc.getLanguageManager().getSelected()+" "+mc.screen.width+"x"+mc.screen.height);
                    grab(mc,"review_status");
                    button(mc,"hud","guide");
                }
                case 2 -> {
                    click(mc,296,224,75,141);
                    click(mc,296,224,33,65);
                }
                case 5 -> click(mc,300,237,150,71);
                case 9 -> button(mc,"souls","title");
            }
        }
        if (scene==1 && at>=7 && at<=16 && (at-7)%3==0) {
            int i=(at-7)/3;
            click(mc,296,224,new int[]{21,39,129,57}[i],141);
            click(mc,296,224,33+48*i,65);
        }
        if (scene==2 && at==3) click(mc,296,224,251,19);
        if (scene==3 || scene==4 || scene==10) {
            if (scene==3 && at<=6) mc.getToasts().clear();
            if (at==7 && scene==3) {
                expect(!mc.player.containerMenu.getSlot(6).hasItem(),"offer visible without dictionary");
                grab(mc,"review_decode");
            }
            if (at==4 || at==7 || at==10 && scene!=4) {
                int i=(at-4)/3;
                click(mc,312,234,18+18*i,157);
                click(mc,312,234,18+34*i,19);
            }
            if (at==13) click(mc,312,234,203,50);
            if (scene==4 && at==17) {
                var menu=(RuneMenu)mc.player.containerMenu;
                var grid=menu.getContainer();
                var source=grid.getItem(45);
                var other=grid.getItem(7).get(DataComponents.STORED_ENCHANTMENTS);
                expect(grid.getItem(6).is(Items.ENCHANTED_BOOK) && other!=null, "first recovery quote");
                var layout=EnchantmentGrid.layout(source,source.getTagEnchantments());
                int bit=Integer.numberOfTrailingZeros(layout.get(other.keySet().iterator().next()));
                beforeRecovery=mc.player.experienceLevel;
                click(mc,312,234,52-EnchantmentGrid.width(source)*17/2+bit%5*17+8,
                        79-EnchantmentGrid.height(source)*17/2+bit/5*17+8);
            }
            if (scene==4 && at==23) {
                var menu=(RuneMenu)mc.player.containerMenu;
                expect(menu.getContainer().getItem(7).is(Items.ENCHANTED_BOOK)
                        && menu.getSlot(RuneMenu.TARGET).getItem().getTagEnchantments().size()==2
                        && mc.player.experienceLevel==beforeRecovery,"clicking a rune must only change selection");
                System.out.println("TAS_GRIND_CLICK selection=2 no_charge=true");
            }
            if (scene==3 && at==16) click(mc,312,234,210,156);
            if (scene==3 && at==20) click(mc,312,234,52,79);
        }
        if (scene==9 && at==12) {
            mc.getToasts().clear();
            mc.gui.getChat().clearMessages(false);
            button(mc,"souls","skill.defense");
            button(mc,"souls","perks");
            button(mc,"souls","perk.recovery");
        }
        if (scene==9 && at==15) {
            grab(mc,"review_defense");
            button(mc,"souls","skills");
        }
        if (scene==9 && at==18) {
            grab(mc,"skills");
            button(mc,"souls","skill.attack");
            button(mc,"souls","perks");
        }
        if (at==20) { mc.gui.getChat().clearMessages(false); mc.getToasts().clear(); }
        if (at==26) {
            String screen = mc.screen==null ? "" : mc.screen.getClass().getSimpleName();
            expect(screen.equals(WINDOWS[scene]),NAMES[scene]+" unexpected screen "+screen);
            grab(mc,"review_"+NAMES[scene]);
            System.out.println("TAS_CHECK_SCREEN "+NAMES[scene]+" "+screen);
        }
        if (scene==9 && at==35) button(mc,"souls","sleep");
        if (at==28) {
            switch (scene) {
                case 1 -> button(mc,"assembly","confirm");
                case 2 -> button(mc,"assembly","confirm_split");
                case 3,10 -> button(mc,"runes","ui.apply");
                case 4 -> button(mc,"runes","ui.recover");
                case 5 -> button(mc,"waystone","go");
                case 8 -> click(mc,292,224,21,104);
                case 9 -> button(mc,"souls","confirm");
            }
        }
        return false;
    }

    private static void grab(Minecraft mc,String name) {
        net.minecraft.client.Screenshot.grab(mc.gameDirectory,name+".png",mc.getMainRenderTarget(),msg->{});
    }

    private static void click(Minecraft mc,int w,int h,int x,int y) {
        expect(mc.screen != null && mc.screen.mouseClicked((mc.screen.width-w)/2+x,(mc.screen.height-h)/2+y,0),
                "click failed at "+x+","+y+" in "+mc.screen);
        if (mc.screen!=null) mc.screen.mouseReleased((mc.screen.width-w)/2+x,(mc.screen.height-h)/2+y,0);
    }

    private static void button(Minecraft mc,String group,String label) {
        var needle = net.minecraft.network.chat.Component.translatable(group+".the_ancient_souls."+label).getString();
        expect(mc.screen!=null,"missing window for "+label);
        var action = mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.getMessage().getString().contains(needle) && b.visible).findFirst()
                .orElseThrow(()->new IllegalStateException("TAS_CHECK_FAIL missing "+label));
        expect(action.active,"disabled "+label);
        action.onPress();
    }

    static PlayerInteractEvent.RightClickBlock click(ServerPlayer p,BlockPos pos){
        return new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,pos,new BlockHitResult(pos.getCenter(),Direction.UP,pos,false));
    }
    static void prepare(ServerPlayer p,int scene) {
        var w=p.serverLevel();
        var inv=p.getInventory();
        if (scene==2) expect(Equipment.parts(inv.getItem(0)).size()==4 && inv.getItem(9).isEmpty() && inv.getItem(10).isEmpty()
                && inv.getItem(11).isEmpty() && inv.getItem(15).isEmpty(), "four part assembly");
        if (scene==3) expect(inv.items.stream().anyMatch(Equipment::isHead) && inv.getItem(12).isEmpty() && inv.countItem(Equipment.guard("iron").getItem())==1, "guard recovery");
        if (scene==10 || scene==4 || scene==5) {
            var result=p.containerMenu.getSlot(RuneMenu.TARGET).getItem();
            expect(p.containerMenu.getSlot(RuneMenu.DICTIONARY).getItem().is(Enchanting.LEDGER.get()),"lost dictionary");
            if (scene==5) expect(result.getEnchantments().size()==1 && p.experienceLevel<33, "grind result");
            else {
                expect(p.containerMenu.getSlot(RuneMenu.LAPIS).getItem().getCount()==15, "lapis payment");
                if (scene==10) expect(result.isEnchanted() && p.experienceLevel==34,"enchant payment");
                else expect(result.is(Items.ENCHANTED_BOOK) && result.has(DataComponents.STORED_ENCHANTMENTS)
                        && p.experienceLevel==33,"book payment");
            }
        }
        if (scene==6) {
            expect(p.experienceLevel==beforeFare-1 && !p.blockPosition().equals(base), "waystone fare or travel");
            p.teleportTo(w,base.getX()+.5,180,base.getZ()+.5,180,20);
        }
        if (scene==7) {
            var pack = Accessories.equipped(p,0);
            expect(pack.is(Accessories.FRAME_PACK.get()) && pack.get(DataComponents.CONTAINER).nonEmptyStream().count()==3,
                    "inventory equipment and pack contents");
            for (int i=0;i<5;i++) expect(!Accessories.equipped(p,i).isEmpty(),"missing accessory "+i);
        }
        if (scene==8) expect(Accessories.equipped(p,0).is(Accessories.FRAME_PACK.get()) &&
                Accessories.equipped(p,0).get(DataComponents.CONTAINER).nonEmptyStream().count()==3, "grave did not restore pack");
        if (scene==9) expect(inv.countItem(Items.BREAD)==6, "recovered one stack");
        if (scene!=8) p.closeContainer();
        if(scene==1){
            base=p.blockPosition().atY(180);
            for (var block:BlockPos.betweenClosed(base.offset(-5,-1,-5),base.offset(5,-1,5)))w.setBlock(block,Blocks.STONE_BRICKS.defaultBlockState(),2);
            p.teleportTo(w,base.getX()+.5,180,base.getZ()+.5,180,24);
            p.giveExperienceLevels(35);
        }
        var table=base.north(2);
        var grind=table.east();
        var sword=Equipment.create("sword","ember_steel");
        var blade=Equipment.parts(sword).getFirst().copy();
        if(scene==1||scene==2){
            if (scene==2) {
                p.gameMode.useItemOn(p,w,p.getMainHandItem(),InteractionHand.MAIN_HAND,click(p,table).getHitVec());
                return;
            }
            w.setBlockAndUpdate(table,Materials.ASSEMBLY_TABLE.get().defaultBlockState());
            w.setBlockAndUpdate(grind,Blocks.GRINDSTONE.defaultBlockState());
            inv.setItem(9,blade); inv.setItem(10,new ItemStack(Items.BONE));inv.setItem(11,new ItemStack(Items.LEATHER));
            inv.setItem(15,Equipment.guard("steel"));
            inv.setItem(12,EquipmentTemplate.SWORD.assemble(List.of(blade,new ItemStack(Items.STICK),Equipment.guard("iron"),new ItemStack(Items.STRING))));inv.setItem(13,new ItemStack(Items.LAPIS_LAZULI,16));inv.setItem(14,new ItemStack(Items.BOOK,5));
            p.gameMode.useItemOn(p,w,p.getMainHandItem(),InteractionHand.MAIN_HAND,click(p,table).getHitVec());

        }else if(scene==3||scene==4||scene==10){
            w.setBlockAndUpdate(table,Blocks.ENCHANTING_TABLE.defaultBlockState());
            if(scene==4){
                var ench=w.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
                blade.enchant(ench.getHolderOrThrow(Enchantments.SHARPNESS),3);
                blade.enchant(ench.getHolderOrThrow(Enchantments.UNBREAKING),2);
            }
            inv.clearContent();
            inv.setItem(9,scene==10 ? new ItemStack(Items.BOOK) : blade);
            inv.setItem(10,Enchanting.LEDGER.toStack());
            if (scene!=4) inv.setItem(11,new ItemStack(Items.LAPIS_LAZULI,16));
            p.inventoryMenu.broadcastFullState();
            p.gameMode.useItemOn(p,w,p.getMainHandItem(),InteractionHand.MAIN_HAND,click(p,scene==4?grind:table).getHitVec());
            expect(p.containerMenu instanceof RuneMenu,"empty hand opens rune station");

        }else if(scene==5){
            inv.clearContent();
            beforeFare=p.experienceLevel;
            for(var pos:new BlockPos[]{base.west(3),base.east(3),base.south(3),table}){
                p.closeContainer();
                w.setBlockAndUpdate(pos,Travel.WAYSTONE.get().defaultBlockState());
                Travel.interact(click(p,pos));
            }

        }else if(scene==6) {
            inv.clearContent();
            var items = List.of(Accessories.FRAME_PACK.toStack(), Accessories.POUCH_BELT.toStack(),
                    Accessories.WIND_AMULET.toStack(),Accessories.MINER_RING.toStack(),Accessories.GUARD_RING.toStack(),
                    new ItemStack(Items.BREAD,12), new ItemStack(Items.TORCH,32), new ItemStack(Items.IRON_INGOT,8));
            for (int i=0;i<items.size();i++) inv.setItem((i<4?9:10)+i,items.get(i));
            inv.setItem(0,sword);
            inv.setItem(1,Equipment.create("pickaxe","iron"));
            inv.setItem(2,new ItemStack(Items.COMPASS));
            inv.setItem(3,new ItemStack(Items.COOKED_BEEF,5));
            inv.setItem(4,new ItemStack(Items.FLINT));
            inv.setItem(19,new ItemStack(Items.COAL,10));
            inv.setItem(21,new ItemStack(Items.STICK,18));
            inv.setItem(26,new ItemStack(Items.APPLE,6));
        }else if(scene==7||scene==8){
            if(scene==7){
                for(var pos:new BlockPos[]{base.west(3),base.east(3),base.south(3),table,grind}) w.removeBlock(pos,false);
                inv.setItem(0,sword);inv.setItem(1,Equipment.create("pickaxe","iron"));
                Remains.death(new LivingDeathEvent(p,p.damageSources().generic()));
                expect(Accessories.equipped(p,0).isEmpty(), "duplicate backpack after death");
                inv.setItem(9,Accessories.TRAVEL_PACK.toStack());
                inv.setItem(10,Accessories.MINER_RING.toStack());
                Accessories.open(p);
                var rack = (AccessoriesMenu)p.containerMenu;
                for (int i=9;i<11;i++) rack.clickMenuButton(p,rack.request(AccessoriesMenu.ITEMS+i,0));
                p.closeContainer();
                inv.setItem(0,new ItemStack(Items.BREAD,6));inv.setItem(1,new ItemStack(Items.TORCH,18));inv.setItem(2,new ItemStack(Items.COOKED_BEEF,5));
                inv.setItem(11,new ItemStack(Items.AMETHYST_SHARD,9));
                inv.setItem(40,new ItemStack(Items.MAP));
            }
            var mark=w.getEntitiesOfClass(ArmorStand.class,new AABB(base).inflate(5)).getFirst();
            p.teleportTo(w,base.getX()+.5,180,base.getZ()+3.5,176,13);
            Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(p,InteractionHand.MAIN_HAND,mark,Vec3.ZERO));
        }else if(scene==9){
            var chest = Equipment.assemble(dev.theancientsouls.equipment.Fittings.core("violet_gold_chestplate"),
                    new ItemStack(Items.STICK), new ItemStack(Items.STRING));
            expect(!chest.isEmpty(), "missing skill preview equipment");
            inv.setItem(0, chest);
            PlayerState.setSouls(p,220);
            PlayerState.setSkill(p,"attack",11);
            PlayerState.setSkill(p,"defense",2);
            PlayerState.setSkill(p,"agility",6);
            PlayerState.setSkill(p,"gathering",7);
            PlayerState.setPerk(p,"defense",3);
            PlayerState.setPerk(p,"attack",0);
            SleepCheck.begin(p);
        }
        p.containerMenu.broadcastFullState();
    }
}
