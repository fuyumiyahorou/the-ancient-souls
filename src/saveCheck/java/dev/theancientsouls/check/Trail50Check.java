package dev.theancientsouls.check;

import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.clienthud.GuideScreen;
import dev.theancientsouls.clienthud.OpeningRoutesScreen;
import dev.theancientsouls.combat.javelin.FieldJavelin;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.materials.Materials;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import dev.theancientsouls.combat.javelin.JavelinProjectile;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;
import static dev.theancientsouls.guide.Milestone.*;

/** Isolated fresh world only. The inventory observer drives progress, never a guide-bit edit. */
public final class Trail50Check {
    private static int step,ticks,projectile,stockTicks;
    private static CompletableFuture<Void> pending;
    private static Screen routes;
    private static final BlockPos ORIGIN = new BlockPos(6,290,4);

    private static void server(Minecraft mc, Consumer<ServerPlayer> task) {
        var host=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=host.submit(() -> task.accept(host.getPlayerList().getPlayer(id)));
    }

    private static void setup(ServerPlayer p) {
        p.setGameMode(GameType.SURVIVAL);
        expect(!STONE.done(p) && !FIBER.done(p) && p.getInventory().isEmpty(),"trail50 requires a fresh empty player");
        var level=p.serverLevel();
        level.setDayTime(2000);
        for (int x=-3;x<=5;x++) for (int z=-1;z<=8;z++) for (int y=-1;y<=3;y++) {
            var block=y==-1 || z==7 || x==-3 ? Blocks.SMOOTH_STONE : Blocks.AIR;
            level.setBlockAndUpdate(ORIGIN.offset(x,y,z),block.defaultBlockState());
        }
        p.teleportTo(level,6.5,290,4.5,0,0);
    }

    private static void click(Screen screen,String name) {
        String key=name.equals("guide") ? "hud.the_ancient_souls.guide" : "guide.the_ancient_souls.routes."+name;
        var b=screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(w->w.visible && w.active && w.getMessage().getContents() instanceof TranslatableContents tr
                        && tr.getKey().equals(key)).findFirst().orElseThrow(()->new IllegalStateException("missing "+key));
        int x=b.getX()+b.getWidth()/2,y=b.getY()+b.getHeight()/2;
        expect(screen.mouseClicked(x,y,0),"unusable "+key);
        screen.mouseReleased(x,y,0);
    }

    private static void escape(Screen screen) {
        expect(screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0),"escape refused");
    }

    private static void target(Screen screen,Milestone goal) {
        expect(screen==routes && screen instanceof OpeningRoutesScreen page && page.currentTarget()==goal,
                "route did not select "+goal);
    }

    private static void shot(Minecraft mc,String phase) {
        var written=new CompletableFuture<Void>();
        pending=written;
        String file="trail50_"+phase+"_"+mc.getLanguageManager().getSelected()+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if(msg.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success")) {
                System.out.println("TAS_TRAIL50_IMAGE "+file);
                written.complete(null);
            } else written.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    private static void viewProjectile(ServerPlayer p) {
        expect(p.getMainHandItem().isEmpty(),"thrown item still in hand");
        var shots=p.serverLevel().getEntitiesOfClass(JavelinProjectile.class,p.getBoundingBox().inflate(10),
                s->s.getOwner()==p && s.getPickupItemStackOrigin().is(FieldJavelin.ITEM.get()));
        expect(shots.size()==1,"expected one real field javelin, got "+shots.size());
        var arrow=shots.getFirst();
        expect(arrow.getPickupItemStackOrigin().getDamageValue()==1 && Math.abs(arrow.getZ()-11)<.25,"wrong wear or missed wall");
        projectile=arrow.getId();
        p.teleportTo(p.serverLevel(),arrow.getX()+2.4,290,arrow.getZ()-.95,82,6);
    }

    public static boolean tick(Minecraft mc) {
        if (mc.player==null || mc.getOverlay()!=null) return false;
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (++ticks<(switch(step) { case 0,1,24 -> 25; case 22,23 -> 18; default -> 6; })) return false;
        expect(ticks<180,"trail50 timeout "+step);
        var screen=mc.screen;
        if (step==1 && (screen!=null || mc.player.getY()<289)) return false;
        if (step==2 && screen==null) return false;
        if (step==9 && !STONE.done(mc.player) || step==11 && !FIBER.done(mc.player)) return false;
        if (step==11) {
            // A sync packet can advance the screen after the previous frame has already rendered.
            if (!(screen instanceof OpeningRoutesScreen page) || page.currentTarget()!=TABLE
                    || mc.player.getInventory().countItem(Materials.STONE_BLANK.get())!=1
                    || mc.player.getInventory().countItem(Materials.PLANT_FIBER.get())!=1) {
                stockTicks=0;
                return false;
            }
            if (++stockTicks<10) return false;
        }
        if (step==20 && !mc.player.getMainHandItem().is(FieldJavelin.ITEM.get())) return false;
        ticks=0;
        switch(step++) {
            case 0 -> server(mc,Trail50Check::setup);
            case 1 -> KeyMapping.click(ClientKeys.STATUS.getKey());
            case 2 -> click(screen,"guide");
            case 3 -> {
                expect(screen instanceof GuideScreen guide && guide.selectedNode()==null,"no guide overview");
                click(screen,"open");
            }
            case 4 -> {
                routes=screen;
                target(screen,STONE);
                shot(mc,"start");
            }
            case 5 -> click(screen,"read");
            case 6 -> {
                expect(screen instanceof GuideScreen guide && guide.selectedNode()==STONE,"wrong stone article");
                shot(mc,"article");
            }
            case 7 -> escape(screen);
            case 8 -> {
                target(screen,STONE);
                server(mc,p->{
                    expect(!STONE.done(p) && p.getInventory().isEmpty(),"reading granted items or progress");
                    expect(p.addItem(Materials.STONE_BLANK.toStack()),"unable to supply stone");
                });
            }
            case 9 -> target(screen,FIBER);
            case 10 -> server(mc,p->expect(p.addItem(Materials.PLANT_FIBER.toStack()),"unable to supply fibre"));
            case 11 -> {
                target(screen,TABLE);
                shot(mc,"stock");
            }
            case 12 -> click(screen,"camp");
            case 13 -> { target(screen,FIRE); click(screen,"life"); }
            case 14 -> { target(screen,BANDAGE); click(screen,"trails"); }
            case 15 -> { target(screen,PACK); click(screen,"read"); }
            case 16 -> {
                expect(screen instanceof GuideScreen guide && guide.selectedNode()==PACK,"wrong pack article");
                click(screen,"open");
            }
            case 17 -> { target(screen,PACK); click(screen,"tools"); }
            case 18 -> { target(screen,TABLE); escape(screen); }
            case 19 -> {
                expect(screen instanceof GuideScreen guide && guide.selectedNode()==null,"chapter return failed");
                escape(screen);
                expect(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("StatusScreen"),"guide lost body");
                escape(mc.screen);
                server(mc,p->{
                    expect(STONE.done(p) && FIBER.done(p) && !TABLE.done(p) && !PACK.done(p),"reading wrote goals");
                    expect(p.getInventory().countItem(Materials.STONE_BLANK.get())==1
                            && p.getInventory().countItem(Materials.PLANT_FIBER.get())==1,"reading consumed stock");
                    p.getInventory().clearContent();
                    p.setItemInHand(InteractionHand.MAIN_HAND,FieldJavelin.ITEM.toStack());
                });
            }
            case 20 -> {
                expect(screen==null,"guide did not close");
                var model=mc.getItemRenderer().getModel(mc.player.getMainHandItem(),mc.level,mc.player,0);
                expect(model!=mc.getModelManager().getMissingModel() && !model.getParticleIcon().contents().name().getPath().equals("missingno"),
                        "missing field javelin model or sprite");
                shot(mc,"icon");
            }
            case 21 -> {
                mc.options.keyUse.setDown(true);
                mc.gameMode.useItem(mc.player,InteractionHand.MAIN_HAND);
            }
            case 22 -> {
                mc.options.keyUse.setDown(false);
                expect(mc.player.isUsingItem(),"client did not draw javelin");
                mc.gameMode.releaseUsingItem(mc.player);
            }
            case 23 -> server(mc,Trail50Check::viewProjectile);
            case 24 -> {
                expect(mc.level.getEntity(projectile) instanceof JavelinProjectile arrow
                        && arrow.getType()==FieldJavelin.PROJECTILE.get() && mc.player.distanceTo(arrow)<3 && Math.abs(arrow.getZ()-11)<.3,"projectile not tracked near camera");
                shot(mc,"projectile");
            }
            case 25 -> {
                System.out.println("TAS_TRAIL50_OK routes=4 returns=2 inventory=observed projectile="+projectile);
                return true;
            }
            default -> throw new IllegalStateException("trail50 step "+step);
        }
        return false;
    }
}
