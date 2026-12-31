package dev.theancientsouls.check;

import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.core.StateSync;
import dev.theancientsouls.souls.Souls;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Exercise the real H menu, branch selectors, return paths and awake server-side spend guard. */
public final class Skills49Check {
    private static final String PREFIX="souls.the_ancient_souls.";
    private static int step, ticks;
    private static Screen status;
    private static CompletableFuture<Void> pending;

    private static void server(Minecraft mc, Consumer<ServerPlayer> task) {
        var host=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=host.submit(() -> task.accept(host.getPlayerList().getPlayer(id)));
    }

    private static void verify(ServerPlayer p) {
        expect(p.isAlive() && !p.isSleeping() && !Souls.choosing(p)
                && !p.getPersistentData().contains(Souls.PANEL), "awake panel armed a sleep session");
        expect(PlayerState.souls(p)==1000, "reading spent souls");
        for (int i=0;i<Souls.IDS.size();i++) {
            if (i<8) expect(Souls.level(p,false,i)==(i==0?3:1),"skill modified "+i);
            expect(Souls.level(p,true,i)==0,"passive modified "+i);
        }
    }

    private static void rejected(ServerPlayer p) {
        verify(p);
        Souls.handleIntent(p,0,0);
        for (boolean perk : List.of(false,true)) {
            int target=Souls.level(p,perk,0)+1;
            int price=Souls.price(perk,target);
            expect(price>0 && price<=PlayerState.souls(p),"unaffordable probe");
            Souls.handleIntent(p,Souls.encode(perk,0,target),price);
            verify(p);
        }
    }

    private static List<Button> controls(Screen screen) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.visible).toList();
    }

    private static String key(Button button) {
        return button.getMessage().getContents() instanceof TranslatableContents tr ? tr.getKey() : "";
    }

    private static Button named(Screen screen,String name) {
        return controls(screen).stream().filter(b->key(b).equals(PREFIX+name))
                .filter(b->!name.startsWith("skill.") || b.getMessage().getString().contains("/"))
                .findFirst().orElseThrow(()->new IllegalStateException("missing "+name));
    }

    private static Button back(Screen screen) {
        return controls(screen).stream().filter(b->b.getMessage().equals(CommonComponents.GUI_BACK))
                .findFirst().orElseThrow(()->new IllegalStateException("missing return"));
    }

    private static void click(Screen screen, Button button) {
        int x=button.getX()+button.getWidth()/2, y=button.getY()+button.getHeight()/2;
        expect(button.active && screen.mouseClicked(x,y,0),"unusable "+button.getMessage());
        screen.mouseReleased(x,y,0);
    }

    private static void inspect(Screen screen) {
        expect(screen!=null && screen.getClass().getSimpleName().equals("Skills"),"missing read-only skills");
        for (var button : controls(screen))
            expect(!List.of(PREFIX+"confirm",PREFIX+"sleep",PREFIX+"reselect").contains(key(button)),
                    "writable control "+key(button));
        expect(back(screen).active,"disabled return");
    }

    private static void shot(Minecraft mc,String phase) {
        var done=new CompletableFuture<Void>();
        pending=done;
        var file="skills49_"+phase+"_"+mc.getLanguageManager().getSelected()+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success")) {
                System.out.println("TAS_SKILLS49_IMAGE "+file);
                done.complete(null);
            } else done.completeExceptionally(new IllegalStateException(msg.getString()));
        });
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
        if (++ticks < (step==0?25:step==6?45:6)) return false;
        expect(ticks<180,"skills49 timeout "+step);
        var screen=mc.screen;
        if (step==1 && (screen!=null || PlayerState.souls(mc.player)!=1000)) return false;
        if (step==2 && screen==null) return false;
        ticks=0;
        switch(step++) {
            case 0 -> server(mc,p->{
                p.setGameMode(GameType.SURVIVAL);
                PlayerState.setSouls(p,1000);
                PlayerState.setSkill(p,"attack",3);
                verify(p);
                StateSync.send(p);
            });
            case 1 -> KeyMapping.click(ClientKeys.STATUS.getKey());
            case 2 -> {
                expect(screen.getClass().getSimpleName().equals("StatusScreen"),"H did not open status");
                status=screen;
                expect(named(screen,"browse").active,"no skill entry");
                shot(mc,"entry");
            }
            case 3 -> click(screen,named(screen,"browse"));
            case 4 -> {
                inspect(screen);
                expect(named(screen,"skill.attack").getMessage().getString().contains("3/"),"wrong attack rank");
                shot(mc,"skills");
            }
            case 5 -> {
                inspect(screen);
                click(screen,controls(screen).stream().filter(b->b.active && b.getMessage().getString().contains(
                        net.minecraft.network.chat.Component.translatable(PREFIX+"perks").getString())).findFirst().orElseThrow());
            }
            case 6 -> {
                inspect(screen);
                click(screen,named(screen,"perk.slayer_illager"));
                var page=controls(screen).stream().filter(b->b.getMessage().getString().equals(">"))
                        .max(Comparator.comparingInt(Button::getY)).orElseThrow();
                click(screen,page);
            }
            case 7 -> {
                inspect(screen);
                click(screen,named(screen,"perk.slayer_aquatic"));
                server(mc,Skills49Check::rejected);
            }
            case 8 -> { inspect(screen); shot(mc,"passive"); }
            case 9 -> click(screen,back(screen));
            case 10 -> {
                expect(screen==status,"return failed");
                click(screen,named(screen,"browse"));
            }
            case 11 -> {
                inspect(screen);
                expect(screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0),"escape refused");
            }
            case 12 -> {
                expect(screen==status,"escape did not restore status");
                screen.onClose();
                server(mc,Skills49Check::verify);
            }
            case 13 -> {
                expect(screen==null,"status did not close");
                System.out.println("TAS_SKILLS49_OK awake=45 skills=3 pages=2 spending=blocked back=ok escape=ok");
                return true;
            }
            default -> throw new IllegalStateException("skills49 step "+step);
        }
        return false;
    }
}
