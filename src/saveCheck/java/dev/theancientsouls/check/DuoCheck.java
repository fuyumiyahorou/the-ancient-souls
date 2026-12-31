package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.remains.RemainsScreen;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Two independent hidden JVMs. Files coordinate input timing only. All play actions go over Minecraft. */
final class DuoCheck {
    private static final boolean ABYSS = Boolean.getBoolean("tas.duoAbyss");
    private static final boolean MAP = Boolean.getBoolean("tas.duoMap");
    private static final boolean EVENTS = Boolean.getBoolean("tas.duoEvents");
    private static final boolean BALANCE = Boolean.getBoolean("tas.duoBalance");
    private static final boolean STATION = Boolean.getBoolean("tas.duoStation");
    private static final boolean ROADS = Boolean.getBoolean("tas.duoRoad");
    private static final Path FOLDER = Path.of(System.getProperty("tas.duoFolder", ""));
    private static final String LOOPBACK = "127.0.0.1";
    private static final String[] HOST = { "host-list", "host-denied" };
    private static final String[] GUEST = { "guest-list", "guest-second", "guest-leave", "guest-rejoin",
            "guest-first", "guest-reverse", "guest-again", "guest-open", "guest-slot", "guest-pack-login", "guest-reopen", "guest-gather" };
    private static volatile boolean starting, listening, passed;
    private static volatile int drainedTicks;
    private static volatile Exception failure;
    private static int ticks, next, action, wait, connections;
    private static boolean connecting, stopping;
    private static CompletableFuture<Void> capture;
    private static long deadline;

    private static boolean signal(String name) { return Files.exists(FOLDER.resolve(name)); }

    private static void mark(String name, String value) throws IOException {
        Path temp = FOLDER.resolve(name + ".partial");
        Files.writeString(temp, value);
        Files.move(temp, FOLDER.resolve(name), StandardCopyOption.ATOMIC_MOVE);
    }

    @SubscribeEvent
    public static void server(ServerTickEvent.Post event) {
        if (!starting || failure != null || !System.getProperty("tas.saveCheck", "").equals("duohost")) return;
        if (passed) {
            // Let the server finish broadcasting the visitor's departure before the local
            // host closes its in-memory channel. File acknowledgements precede network drain.
            if ((ABYSS || EVENTS || MAP) && event.getServer().getPlayerList().getPlayerByName("TASVisitor")==null) drainedTicks++;
            return;
        }
        try {
            var server = event.getServer();
            var host = server.getPlayerList().getPlayerByName("TASHost");
            if (host == null) return;
            if (!listening) {
                // This temporary offline fixture never opens LAN discovery or a public interface.
                expect(server.isSingleplayer() && server.isSingleplayerOwner(host.getGameProfile()), "fixture host");
                if (BALANCE) BalanceDuo.prepare(host);
                var local = InetAddress.getByName(LOOPBACK);
                int port;
                try (var reservation = new ServerSocket(0, 1, local)) { port = reservation.getLocalPort(); }
                server.setUsesAuthentication(false);
                server.getConnection().startTcpServerListener(local, port);
                listening = true;
                mark("ready", Integer.toString(port));
                System.out.println("TAS_DUO_LISTEN loopback=true host=" + host.getScoreboardName());
                return;
            }
            var guest = server.getPlayerList().getPlayerByName("TASVisitor");
            if (guest != null) DuoLatency.install(guest.connection.getConnection(), "host");
            if (ABYSS ? AbyssDuo.tick(host,guest,FOLDER) : MAP ? MapDuo.tick(host,guest,FOLDER) : EVENTS ? EventDuo.tick(host,guest,FOLDER) : STATION ? StationDuo.tick(host,guest,FOLDER) : BALANCE ? BalanceDuo.tick(host,guest,FOLDER) : ROADS ? RoadDuo.tick(host, guest, FOLDER) : DuoScenario.tick(host, guest, FOLDER)) {
                DuoLatency.verify();
                mark("guest-end", "1");
                passed = true;
            }
        } catch (Exception e) {
            failure = e;
        }
    }

    static void tick(Minecraft mc, boolean guest) throws Exception {
        if (stopping) return;
        try {
            if (ticks++ == 0) {
                expect(Files.isDirectory(FOLDER) && FOLDER.getFileName().toString().matches("[0-9a-f]{32}"),
                        "missing unique run directory");
                deadline = System.nanoTime() + 240_000_000_000L;
                if (!Boolean.getBoolean("tas.uiEnglish")) mc.getWindow().setWindowed(1280, 720);
                System.out.println("TAS_DUO_ROLE guest=" + guest + " user=" + mc.getUser().getName());
                expect(mc.getUser().getName().equals(guest ? "TASVisitor" : "TASHost"), "wrong fixture identity");
            }
            if (failure != null) throw failure;
            expect(!signal("failed"), "other process failed");
            String[] tasks = ABYSS ? (guest ? AbyssDuo.GUEST : AbyssDuo.HOST) : MAP ? (guest ? MapDuo.GUEST : MapDuo.HOST) : EVENTS ? (guest ? EventDuo.GUEST : EventDuo.HOST) : STATION ? (guest ? StationDuo.GUEST : StationDuo.HOST) : BALANCE ? (guest ? BalanceDuo.GUEST : BalanceDuo.HOST) : ROADS ? (guest ? RoadDuo.GUEST : RoadDuo.HOST) : (guest ? GUEST : HOST);
            String name = next == tasks.length ? "end" : tasks[next];
            if (ticks % 300 == 0) System.out.println("TAS_DUO_WAIT " + name + " action=" + action + " screen=" + mc.screen);
            expect(System.nanoTime() < deadline, "duo timeout " + name + " action=" + action + " screen=" + mc.screen);
            if (guest && mc.level == null) {
                if (!connecting && signal("ready") && (connections == 0 || connections == 1 && signal("guest-rejoin")
                        || connections == 2 && signal("guest-pack-login"))) {
                    expect(connections < 3, "unexpected disconnect");
                    String address = LOOPBACK + ":" + Integer.parseInt(Files.readString(FOLDER.resolve("ready")).trim());
                    var server = new ServerData("TAS local fixture", address, ServerData.Type.LAN);
                    ConnectScreen.startConnecting(new TitleScreen(false), mc, ServerAddress.parseString(address), server, false, null);
                    connections++;
                    connecting = true;
                    System.out.println("TAS_DUO_CONNECT attempt=" + connections);
                }
                return;
            }
            if (mc.player == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null) return;
            if (!guest && !starting && mc.screen == null) starting = true;
            if (guest && connecting && mc.screen == null) {
                expect(!mc.getConnection().getConnection().isMemoryConnection(), "guest did not join over TCP");
                DuoLatency.install(mc.getConnection().getConnection(), "guest");
                connecting = false;
                System.out.println("TAS_DUO_JOIN tcp=true session=" + connections + " uuid=" + mc.player.getUUID());
            }
            if (name.equals("end")) {
                if (guest ? signal("guest-end") : passed && signal("guest-closed") && (!(ABYSS || EVENTS || MAP) || drainedTicks>=4)) {
                    if (guest) DuoLatency.verify();
                    stopping = true;
                    disconnect(mc);
                    if (guest) mark("guest-closed", "1");
                    System.out.println("TAS_CHECK_OK duo" + (guest ? "guest" : "host") + " clean shutdown");
                    mc.stop();
                }
                return;
            }
            if (!signal(name) || !mc.player.isAlive()) return;
            if (ABYSS ? AbyssDuo.input(mc,name,FOLDER) : MAP ? MapDuo.input(mc,name,FOLDER,guest) : EVENTS ? EventDuo.input(mc,name,FOLDER,guest) : STATION ? StationDuo.input(mc,name,FOLDER) : BALANCE ? BalanceDuo.input(mc,name,guest) : ROADS ? RoadDuo.input(mc, name, FOLDER) : input(mc, name)) {
                mark(name + ".ok", "1");
                System.out.println("TAS_DUO_SENT " + name);
                action = wait = 0;
                next++;
                if (!ROADS && (name.equals("guest-leave") || name.equals("guest-slot"))) disconnect(mc);
            }
        } catch (Exception problem) {
            stopping = true;
            if (Files.isDirectory(FOLDER)) Files.writeString(FOLDER.resolve("failed"), "1");
            disconnect(mc);
            throw problem;
        }
    }

    private static void disconnect(Minecraft mc) {
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect(new TitleScreen(false));
    }

    @SubscribeEvent
    public static void rendered(net.neoforged.neoforge.client.event.ScreenEvent.Render.Post event) {
        if (BALANCE) BalanceDuo.rendered();
    }

    static boolean picture(Minecraft mc, String name) {
        if (capture == null) {
            String id = (Boolean.getBoolean("tas.uiEnglish") ? "en_" : "") + "duo_" + name;
            var done = new CompletableFuture<Void>();
            capture = done;
            Screenshot.grab(mc.gameDirectory, id + ".png", mc.getMainRenderTarget(), message -> {
                if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success")) {
                    System.out.println("TAS_CHECK_DUO_SHOT " + id);
                    done.complete(null);
                } else done.completeExceptionally(new IllegalStateException(message.getString()));
            });
            return false;
        }
        if (!capture.isDone()) return false;
        capture.join();
        capture = null;
        return true;
    }

    private static boolean input(Minecraft mc, String name) throws IOException {
        if (name.endsWith("-list")) return records(mc, name.startsWith("guest-"));
        if (name.equals("guest-rejoin")) return !connecting && connections == 2 && mc.screen == null;
        if (name.equals("guest-pack-login")) return !connecting && connections == 3 && mc.screen == null
                && PlayerState.souls(mc.player) == 25 && mc.player.getInventory().getItem(1).is(Accessories.TRAVEL_PACK.get());
        if (name.equals("guest-leave")) return mc.screen == null && PlayerState.souls(mc.player) == 5;
        if (name.equals("guest-slot")) {
            if (!(mc.screen instanceof RemainsScreen screen)) return false;
            var menu = screen.getMenu();
            if (action == 0) {
                expect(menu.getSlot(42).getItem().is(Accessories.TRAVEL_PACK.get()), "expected spare travel pack");
                expect(screen.mouseClicked((screen.width-292)/2+199, (screen.height-224)/2+176, 0), "pack click");
                action = 1;
            } else if (action == 1 && !menu.getSlot(42).hasItem()) {
                mc.gameMode.handleInventoryButtonClick(menu.containerId, 42);
                action = 2;
            } else if (action == 2 && ++wait > 5) {
                // Leave through the connection, without first closing the menu or opening a new one.
                expect(mc.screen == screen && !menu.getSlot(42).hasItem(), "claim not reflected in live menu");
                return true;
            }
            return false;
        }
        if (name.equals("guest-reverse") || name.equals("guest-again") || name.equals("guest-gather")) {
            if (mc.screen != null) return false;
            String command = name.equals("guest-reverse") ? "remains swap 1 1"
                    : name.equals("guest-again") ? "remains swap 1 2" : "remains gather 1 4";
            mc.getConnection().sendCommand(command);
            return true;
        }
        if (action == 0) {
            int id = Integer.parseInt(Files.readString(FOLDER.resolve(name)).trim());
            if (mc.screen != null || !(mc.level.getEntity(id) instanceof ArmorStand marker)
                    || mc.player.distanceTo(marker) >= 3.5 || mc.player.isShiftKeyDown()) return false;
            if (++wait < 5) return false;
            var hit = new EntityHitResult(marker, marker.position().add(0,.8,0));
            mc.gameMode.interactAt(mc.player, marker, hit, InteractionHand.MAIN_HAND);
            action = 1;
            wait = 0;
            return false;
        }
        if (name.equals("host-denied")) {
            expect(mc.screen == null && PlayerState.souls(mc.player) == 17, "host received guest contents");
            return ++wait > 6;
        }
        if (name.equals("guest-open") || name.equals("guest-reopen")) {
            if (!(mc.screen instanceof RemainsScreen screen)) return false;
            boolean reopen = name.equals("guest-reopen");
            if (!screen.getMenu().getSlot(0).hasItem() || screen.getMenu().getSlot(42).hasItem() == reopen) return false;
            // A fresh offline connection shows a chat toast over the top row.
            // Clear it in the disposable client only, then allow a frame to render.
            if (wait == 0) {
                mc.getToasts().clear();
                mc.gui.getChat().clearMessages(false);
            }
            if (++wait < 6 || !picture(mc, reopen ? "after" : "before")) return false;
            if (reopen) screen.onClose();
            return true;
        }
        int souls = name.equals("guest-first") ? 25 : 5;
        if (PlayerState.souls(mc.player) != souls || mc.player.getMainHandItem().isEmpty()) return false;
        System.out.println("TAS_DUO_BALANCE " + name + " souls=" + souls);
        return true;
    }

    private static boolean records(Minecraft mc, boolean owner) {
        if (action == 0) {
            if (mc.screen != null || mc.player.tickCount < 10) return false;
            mc.getToasts().clear();
            mc.gui.getChat().clearMessages(false);
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
            action = 1;
        } else if (action == 1 && mc.screen != null && mc.screen.getClass().getSimpleName().equals("StatusScreen")) {
            if (++wait < 6 || owner && !picture(mc, "status")) return false;
            int x = (mc.screen.width-304)/2+201, y = (mc.screen.height-230)/2+211;
            var body = mc.screen;
            expect(body.mouseClicked(x, y, 0), "open journal");
            body.mouseReleased(x, y, 0);
            var journal=mc.screen;
            expect(journal instanceof dev.theancientsouls.clienthud.JournalScreen
                    && journal.mouseClicked(x-122,y-35,0),"open memorials");
            journal.mouseReleased(x-122,y-35,0);
            action = 2;
            wait = 0;
        } else if (action == 2 && mc.screen instanceof dev.theancientsouls.remains.MemorialScreen screen) {
            var page = screen.page();
            if (page == null) return false;
            expect(page.total() == (owner ? 2 : 0), "wrong personal memorial count " + page.total());
            if (owner) {
                var rows = page.entries();
                expect(rows.size() == 2 && rows.get(0).souls() == 5 && rows.get(1).souls() == 20
                        && rows.get(0).dimension().equals("minecraft:overworld")
                        && rows.get(1).dimension().equals("minecraft:the_nether")
                        && rows.stream().allMatch(row -> row.accessories() > 0 && row.items() > 0
                            && row.position() != null && !row.exchanged()), "wrong memorials " + page);
            }
            if (++wait < 10 || !picture(mc, owner ? "owner" : "private")) return false;
            System.out.println("TAS_DUO_RECORDS owner=" + owner + " records=" + page.total());
            screen.onClose();
            expect(mc.screen instanceof dev.theancientsouls.clienthud.JournalScreen,"memorials return");
            mc.screen.onClose();
            expect(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("StatusScreen"),"journal return");
            mc.screen.onClose();
            return true;
        }
        return false;
    }
}
