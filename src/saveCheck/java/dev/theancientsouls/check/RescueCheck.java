package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.core.StateSync;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.LocalArmor;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.Care;
import dev.theancientsouls.trauma.CareRequest;
import dev.theancientsouls.trauma.Trauma;
import dev.theancientsouls.trauma.FieldMedicine;
import dev.theancientsouls.trauma.MedicalSupplies;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Real panel clicks and inventory packets. The two runs spend the first bandage differently. */
@net.neoforged.fml.common.EventBusSubscriber(modid="tas_save_check", value=net.neoforged.api.distmarker.Dist.CLIENT)
public final class RescueCheck {
    @net.neoforged.bus.api.SubscribeEvent
    public static void onReload(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if ("rescue".equals(System.getProperty("tas.saveCheck")) && Boolean.getBoolean("tas.fieldAudit")
                && event.getEntity() instanceof ServerPlayer p) {
            int remaining=Care.remaining(p,2);
            System.out.println("TAS_RESCUE_LOGIN leftArm="+Trauma.hp(p,2)+" doses="+remaining+" bandageSlot="+Care.find(p));
            expect(Trauma.hp(p,2)+remaining==5 && Care.find(p)<0,"paid treatment missing on login");
        }
    }
    private static final boolean EN = Boolean.getBoolean("tas.uiEnglish");
    private static final int FIRST = EN ? 5 : 1;
    private static int phase, ticks, miningTicks;
    private static BlockPos at;
    private static CompletableFuture<Void> pending;

    private static void server(Minecraft mc, Consumer<ServerPlayer> step) {
        var id = mc.player.getUUID();
        var server = mc.getSingleplayerServer();
        pending = server.submit(() -> step.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void hit(ServerPlayer p, double x, double y, float damage) {
        p.invulnerableTime = 0;
        p.setYRot(0);
        var arrow = EntityType.ARROW.create(p.level());
        arrow.setPos(p.position().add(x, y, 1));
        arrow.setDeltaMovement(0, 0, -2);
        expect(p.hurt(p.damageSources().arrow(arrow, null), damage), "arrow missed");
    }

    private static void prepare(ServerPlayer p) {
        var world = p.serverLevel();
        expect(p.getInventory().isEmpty(),"fresh rescue world");
        at = p.blockPosition().atY(179);
        for (var pos : BlockPos.betweenClosed(at.offset(-3,-1,-6), at.offset(3,4,2))) {
            int dx=Math.abs(pos.getX()-at.getX()), dz=at.getZ()-pos.getZ(), dy=pos.getY()-at.getY();
            boolean wall=dx>=2 || dz < -1 || dz >= 5 || dy < 0 || dy == 3;
            if (dz==2 && dx>0 || dz==3 && (dx>0 || dy==2)) wall=true;
            var block = dy<0 ? Blocks.SPRUCE_PLANKS : wall ? (dy==3 ? Blocks.SPRUCE_LOG : Blocks.STONE_BRICKS) : Blocks.AIR;
            if (dx==1 && dy==2 && (dz==0 || dz==4)) block=Blocks.LANTERN;
            world.setBlock(pos,block.defaultBlockState(),2);
        }
        var door=at.north(3);
        world.setBlock(door,Blocks.OAK_DOOR.defaultBlockState(),2);
        world.setBlock(door.above(),Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER),2);
        world.setBlock(at.north(2).above(),Blocks.COBBLESTONE.defaultBlockState(),2);
        world.setBlock(at.north(4),Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.FACING,Direction.SOUTH),2);
        var chest=(ChestBlockEntity)world.getBlockEntity(at.north(4));
        chest.setItem(0,Materials.PLANT_FIBER.toStack(3));
        chest.setItem(1,Materials.PLANT_FIBER.toStack(3));
        var armor=Equipment.assemble(Fittings.core("iron_chestplate"),new ItemStack(Items.STICK),Materials.REDCRAG_SCALE.toStack());
        chest.setItem(2,armor);
        chest.setChanged();
        p.teleportTo(world,at.getX()+.5,179,at.getZ()+.5,180,4);
        p.setItemInHand(InteractionHand.MAIN_HAND,Equipment.create("pickaxe","iron"));
        PlayerState.vitals(p).putFloat("water",10);
        p.inventoryMenu.broadcastFullState();
    }

    private static void injure(ServerPlayer p) {
        var block = Blocks.COBBLESTONE.defaultBlockState();
        float speed = p.getDigSpeed(block,at.north(2).above());
        hit(p,0,1.1,11);
        hit(p,0.25,1.1,6);
        hit(p,-0.25,1.1,6);
        hit(p,-0.15,0.5,8);
        // Standardize the starting square after the scripted volley and its knockback.
        p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        p.teleportTo(p.serverLevel(),at.getX()+.5,179,at.getZ()+.5,180,4);
        float reduced = p.getDigSpeed(block,at.north(2).above());
        expect(Trauma.hp(p,1)==1 && Trauma.armsDisabled(p) && Trauma.hp(p,5)==0 && Trauma.hp(p,4)==8,"injuries");
        expect(speed>0 && Math.abs(reduced-speed*.1f)<.0001 && p.getMainHandItem().isCorrectToolForDrops(block),"escape tool");
        miningTicks=(int)Math.ceil(1/block.getDestroyProgress(p,p.level(),at.north(2).above()));
        StateSync.send(p);
        System.out.println("TAS_RESCUE_TRAPPED chest=1 arms=0/0 rightLeg=0 speed="+speed+" injured="+reduced+" digTicks="+miningTicks);
    }

    private static void openPanel() {
        KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
    }

    private static void press(Minecraft mc, int x, int y) {
        var screen=mc.screen;
        expect(screen!=null && screen.getClass().getSimpleName().equals("StatusScreen"),"body panel");
        x+=(screen.width-304)/2;
        y+=(screen.height-230)/2;
        expect(screen.mouseClicked(x,y,0),"missed body control "+x+","+y);
        if (phase!=21 && phase!=45) screen.mouseReleased(x,y,0);
    }

    private static void releaseDressing(Minecraft mc) {
        var screen=mc.screen;
        int x=247+(screen.width-304)/2, y=147+(screen.height-230)/2;
        if (!net.neoforged.neoforge.client.ClientHooks.onScreenMouseReleasedPre(screen,x,y,0))
            screen.mouseReleased(x,y,0);
    }

    private static void inventoryClick(Minecraft mc,int index,int button,ClickType action) {
        mc.gameMode.handleInventoryMouseClick(mc.player.containerMenu.containerId,index,button,action,mc.player);
    }

    private static void blockUse(Minecraft mc,BlockPos pos) {
        var point = pos.getCenter().add(0,0,.45);
        OpeningCheck.aim(mc.player,point);
        expect(mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                new BlockHitResult(point,Direction.SOUTH,pos,false)).consumesAction(),"blocked interaction "+pos);
    }

    private static void mine(Minecraft mc, ServerboundPlayerActionPacket.Action action) {
        var pos=at.north(2).above();
        OpeningCheck.aim(mc.player,pos.getCenter());
        mc.player.connection.send(new ServerboundPlayerActionPacket(action,pos,Direction.SOUTH));
    }

    private static void photograph(Minecraft mc, String id) {
        var saved=new CompletableFuture<Void>();
        pending=saved;
        String file="rescue_"+id+(EN ? "_en":"")+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),m->{
            if (m.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(m.getString()));
        });
    }

    private static void verify(ServerPlayer p,boolean audit) {
        int care=Care.remaining(p,2);
        var chest=p.getItemBySlot(EquipmentSlot.CHEST);
        var contribution=LocalArmor.describe(p,chest,EquipmentSlot.CHEST);
        expect(Trauma.hp(p,1)==(EN?1:6) && Trauma.hp(p,5)==(EN?5:0)
                && Trauma.hp(p,3)==0 && Trauma.hp(p,2)+care==5,"wrong treated parts");
        expect((!audit || care==0) && Care.find(p)<0 && p.getInventory().countItem(Materials.PLANT_FIBER.get())==0,"unexpected payment");
        // ceil((8 * 70 + 1 * 20 + 12 * 10) / 100) = 7. Six missing defence ranks cost 48%.
        expect(contribution.plate()==6 && contribution.lining()==2 && contribution.efficiency()==52
                && Math.abs(contribution.reduction()-.2496f)<.0001,"wrong local protection "+contribution);
        expect(p.getMainHandItem().isDamaged(),"no wear from mining");
        var supply=(ChestBlockEntity)p.level().getBlockEntity(p.blockPosition().north(4));
        expect(supply!=null && supply.isEmpty(),"supply chest");
        System.out.println("TAS_RESCUE_"+(audit?"REOPEN":"SAVE")+" chest="+Trauma.hp(p,1)+" leg="+Trauma.hp(p,5)
                +" leftArm="+Trauma.hp(p,2)+" doses="+care+" rightArm=0 bandages=0 fiber=0 armor="+contribution+" reduction="+contribution.reduction());
    }

    private static boolean medicalPanel(Minecraft mc) {
        var p=mc.player;
        expect(++ticks<340,"medical panel stage="+phase+" item="+p.getMainHandItem()+" screen="+mc.screen);
        if (ticks<(phase==0 ? 45 : 9)) return false;
        switch (phase) {
            case 0 -> {
                if (mc.screen!=null) return false;
                mc.getWindow().setWindowed(EN ? 640 : 1280,EN ? 480 : 720);
                server(mc,player -> {
                    prepare(player);
                    player.setItemInHand(InteractionHand.MAIN_HAND,FieldMedicine.EMERGENCY_BANDAGE.toStack());
                    player.getInventory().setItem(10,Trauma.BANDAGE.toStack(5));
                    PlayerState.vitals(player).putFloat("hp_chest",1);
                    player.inventoryMenu.broadcastFullState();
                    StateSync.send(player);
                });
            }
            case 1 -> {
                if (!p.getMainHandItem().is(FieldMedicine.EMERGENCY_BANDAGE.get()) || Trauma.hp(p,1)!=1) return false;
                openPanel();
                phase=18;
            }
            case 19 -> press(mc,247,48);
            case 20 -> photograph(mc,"medical_kit");
            case 21 -> press(mc,247,147);
            case 22 -> {
                if (ticks==13) {
                    int progress=dev.theancientsouls.trauma.BandageInput.percent(1);
                    expect(progress>0 && progress<100 && Care.remaining(p,1)==0 && p.getMainHandItem().getDamageValue()==0,
                            "charge preview or early payment "+progress);
                    photograph(mc,"medical_charge");
                    return false;
                }
                if (p.getMainHandItem().getDamageValue()!=1 || Care.remaining(p,1)==0) return false;
                releaseDressing(mc);
            }
            case 23 -> {
                expect(p.getInventory().countItem(Trauma.BANDAGE.get())==5
                        && MedicalSupplies.usesLeft(p.getMainHandItem())==9,"held kit must take priority and spend once");
                mc.screen.onClose();
                System.out.println("TAS_MEDICAL_PANEL_OK emergency=9 basic=5");
                return true;
            }
            default -> throw new IllegalStateException("medical panel phase="+phase);
        }
        phase++;
        ticks=0;
        return false;
    }

    static boolean tick(Minecraft mc,boolean audit) {
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        if (Boolean.getBoolean("tas.medicalPanel")) return medicalPanel(mc);
        if (phase==99) return true;
        var p=mc.player;
        var menu=p.containerMenu;
        expect(++ticks<500,"rescue stage="+phase+" inv="+p.getInventory().items+" screen="+mc.screen);
        if (ticks<(phase==0?45:phase==1?35:phase==8?miningTicks+6:phase==32?111:9)) return false;
        switch (phase) {
            case 0 -> {
                if (mc.screen!=null) return false;
                mc.getWindow().setWindowed(EN ? 640 : 1280,EN ? 480 : 720);
                if (audit) {
                    phase=90; ticks=0;
                    return false;
                }
                server(mc,RescueCheck::prepare);
            }
            case 1 -> server(mc,RescueCheck::injure);
            case 2 -> {
                if (!Trauma.armsDisabled(p)) return false;
                openPanel();
            }
            case 3 -> {
                expect(Care.find(p)==-1,"already supplied");
                press(mc,247,48);
            }
            case 4 -> photograph(mc,"trapped");
            case 5 -> mc.screen.onClose();
            case 6 -> {
                expect(Trauma.armsDisabled(p) && at.north(2).above().distSqr(p.blockPosition())==5,"trap "+at+" player="+p.position());
                OpeningCheck.aim(p,at.north(2).above().getCenter());
                photograph(mc,"door");
            }
            case 7 -> mine(mc,ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
            case 8 -> mine(mc,ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK);
            case 9 -> {
                if (!p.level().isEmptyBlock(at.north(2).above())) return false;
                blockUse(mc,at.north(3));
            }
            case 10,34 -> {
                if (!p.level().getBlockState(at.north(3)).getValue(DoorBlock.OPEN)) return false;
                expect(Trauma.armsDisabled(p),"arms recovered before treatment");
                blockUse(mc,at.north(4));
            }
            case 11,35 -> {
                if (!(menu instanceof ChestMenu)) return false;
                expect(menu.getSlot(phase==11?0:1).getItem().getCount()==3,"supplies");
                inventoryClick(mc,phase==11?0:1,0,ClickType.QUICK_MOVE);
                if (phase==35) inventoryClick(mc,2,0,ClickType.QUICK_MOVE);
            }
            case 12,36 -> p.closeContainer();
            case 13,37 -> {
                expect(menu==p.inventoryMenu && p.getInventory().countItem(Materials.PLANT_FIBER.get())==3,
                        "did not take three fibers");
                mc.setScreen(new InventoryScreen(p));
            }
            case 14,38 -> {
                int source = menu.slots.stream().filter(s->s.getItem().is(Materials.PLANT_FIBER.get())).findFirst().orElseThrow().index;
                inventoryClick(mc,source,0,ClickType.PICKUP);
                for (int i=1;i<=3;i++) inventoryClick(mc,i,1,ClickType.PICKUP);
            }
            case 15,39 -> {
                if (!menu.getSlot(0).getItem().is(Trauma.BANDAGE.get())) return false;
                if (phase==15) photograph(mc,"craft");
            }
            case 16,40 -> {
                inventoryClick(mc,0,0,ClickType.QUICK_MOVE);
                if (phase==40) {
                    int index=menu.slots.stream().filter(s->Fittings.fitted(s.getItem())).findFirst().orElseThrow().index;
                    inventoryClick(mc,index,0,ClickType.QUICK_MOVE);
                }
            }
            case 17,41 -> {
                expect(Care.find(p)>=0 && p.getInventory().countItem(Trauma.BANDAGE.get())==1,"one bandage");
                if (phase==41) expect(!p.getItemBySlot(EquipmentSlot.CHEST).isEmpty(),"not equipped");
                mc.screen.onClose();
            }
            case 18,42 -> openPanel();
            case 19 -> {
                press(mc,247,48);
                if (EN) press(mc,144,119);
                expect(Trauma.armsDisabled(p),"unable to self-treat");
            }
            case 20 -> photograph(mc,"choice");
            case 21 -> {
                int slot=Care.find(p);
                expect(slot>=0,"charged just to select");
                press(mc,247,147);
                CareRequest.send(p,FIRST,slot);
            }
            case 22 -> {
                if (ticks==13) {
                    int progress=dev.theancientsouls.trauma.BandageInput.percent(FIRST);
                    expect(progress>0 && progress<100 && Care.remaining(p,FIRST)==0 && Care.find(p)>=0,
                            "missing charge preview or early payment "+progress);
                    photograph(mc,"charging");
                    return false;
                }
                if (Care.remaining(p,FIRST)==0 || Care.find(p)>=0) return false;
                releaseDressing(mc);
                photograph(mc,"progress");
            }
            case 23 -> {
                phase=32; ticks=0; return false;
            }
            case 32 -> {
                expect(Care.remaining(p,FIRST)==0 && Trauma.hp(p,1)==(EN?1:6)
                        && Trauma.hp(p,5)==(EN?5:0) && Trauma.armsDisabled(p),"other wounds healed");
                System.out.println("TAS_RESCUE_CHOICE part="+FIRST+" chest="+Trauma.hp(p,1)+" leg="+Trauma.hp(p,5)
                        +" spent=1 duplicate=false disabled="+Trauma.armsDisabled(p));
                photograph(mc,"first");
            }
            case 33 -> mc.screen.onClose();
            case 43 -> press(mc,174,82);
            case 44 -> photograph(mc,"arm");
            case 45 -> press(mc,247,147);
            case 46 -> {
                if (Care.remaining(p,2)==0 || Care.find(p)>=0 || Trauma.hp(p,2)<1) return false;
                releaseDressing(mc);
                expect(!Trauma.armsDisabled(p),"arm remained disabled");
                server(mc,u->verify(u,false));
                phase=99;
                return false;
            }
            case 90 -> {
                if (ticks<120) return false;
                server(mc,u->verify(u,true));
            }
            case 91 -> openPanel();
            case 92 -> photograph(mc,"reopen");
            case 93 -> {
                var stack=p.getItemBySlot(EquipmentSlot.CHEST);
                var lines=net.minecraft.client.gui.screens.Screen.getTooltipFromItem(mc,stack);
                var visible=lines.stream().map(line->line.getString()).toList();
                expect(visible.stream().anyMatch(s->s.contains("24.96%") && s.contains("52%"))
                        && visible.stream().anyMatch(s->s.contains("6 + ") && s.endsWith("2")),"armor tooltip "+visible);
                System.out.println("TAS_RESCUE_TOOLTIP "+visible);
                mc.setScreen(new InventoryScreen(p) {
                    @Override public void render(net.minecraft.client.gui.GuiGraphics g,int x,int y,float tick) {
                        super.render(g,leftPos+15,topPos+33,tick);
                    }
                });
            }
            case 94 -> photograph(mc,"armor");
            case 95 -> {return true;}
        }
        phase++;
        ticks=0;
        return false;
    }
}
