package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.clienthud.AlmanacScreen;
import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.mixin.ChatLines;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.trauma.Trauma;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenshotEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/** Disposable integrated-server fixture. Client progress, price and alerts all come from normal packets. */
final class EventView {
    private static final String LANG = Boolean.getBoolean("tas.uiEnglish") ? "en" : "zh";
    private static final String PACK = "tas-event-view";
    private static int step, ticks;
    private static CompletableFuture<Void> pending;
    private static String capture;
    private static BlockPos site;
    private static long windowId;
    private static HudLayout.Box island;
    private static final String PREFIX = "event.the_ancient_souls.";
    private static final List<String> PHASES = List.of("warning", "active", "left");
    private static final List<String> delivered = new ArrayList<>();
    private static final List<String> messages = new ArrayList<>();

    // Observe the actual received packet after regular HUD listeners, including canceled action bars.
    private static void chat(ClientChatReceivedEvent.System event) {
        if (!(event.getMessage().getContents() instanceof TranslatableContents tr)
                || !tr.getKey().startsWith(PREFIX)) return;
        String phase = tr.getKey().substring(PREFIX.length());
        if (!PHASES.contains(phase)) return;
        var args = tr.getArgs();
        boolean hunt = args.length > 0 && args[0] instanceof Component kind
                && kind.getContents() instanceof TranslatableContents key && key.getKey().equals(PREFIX + "hunt");
        delivered.add((event.isOverlay() ? "overlay/" : "") + (event.isCanceled() ? "canceled/" : "")
                + (hunt ? "" : "wrong-kind/") + phase);
        messages.add(event.getMessage().getString().replaceAll("\\s+", ""));
        System.out.println("TAS_EVENT_CHAT " + delivered + " " + event.getMessage().getString());
    }

    private static boolean received(int count) {
        expect(delivered.size() <= count && PHASES.subList(0, delivered.size()).equals(delivered),
                "misrouted, duplicate or out-of-order event messages " + delivered);
        return delivered.size() == count;
    }

    private static void stableIsland() {
        var current = HudLayout.lastBox(HudLayout.Slot.ISLAND);
        expect(island.equals(current), "event moved island: " + island + " -> " + current);
        for (var slot : HudLayout.Slot.values()) {
            if (!slot.name().equals("EVENT")) continue;
            var legacy=HudLayout.lastBox(slot);
            expect(!HudLayout.slots().contains(slot) && (legacy==null || legacy.w()*legacy.h()==0),
                    "event repeated on the HUD " + legacy);
        }
    }

    // The actual chat queue is newest line first. Compare the full localized packet text,
    // allowing for whitespace inserted by wrapping. Only sample rows belonging to this notice.
    private static HudLayout.Box chatBounds(Minecraft mc, int phase) {
        var chat=mc.gui.getChat();
        var lines=((ChatLines)chat).ancient$lines();
        int visible=Math.min(chat.getLinesPerPage(), lines.size());
        double scale=chat.getScale();
        int lineHeight=(int)(9*(1+mc.options.chatLineSpacing().get()));
        int margin=HudLayout.chatMargin();
        int bottom=(int)Math.floor((mc.getWindow().getGuiScaledHeight()-margin)/scale);
        for (int first=0; first<visible; ) {
            int end=first+1;
            while (end<lines.size() && !lines.get(end).endOfEntry()) end++;
            var text=new StringBuilder();
            for (int i=end-1; i>=first; i--) {
                lines.get(i).content().accept((index,style,code)->{
                    text.appendCodePoint(code);
                    return true;
                });
            }
            if (text.toString().replaceAll("\\s+", "").equals(messages.get(phase))) {
                expect(end<=visible && mc.gui.getGuiTicks()-lines.get(first).addedTime()<200,
                        "announcement clipped or expired " + capture);
                int top=(int)Math.floor((bottom-end*lineHeight)*scale);
                int base=(int)Math.ceil((bottom-first*lineHeight)*scale);
                return new HudLayout.Box((int)(4*scale), top, Math.min(160,chat.getWidth()), base-top);
            }
            first=end;
        }
        throw new IllegalStateException("announcement absent from visible chat " + capture
                + " margin=" + margin + " visible=" + visible + " expected=" + messages.get(phase));
    }

    private static void server(Minecraft mc, Consumer<ServerPlayer> action) {
        var s = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = s.submit(() -> action.accept(s.getPlayerList().getPlayer(id)));
    }

    private static void command(ServerPlayer p, String command) {
        var server = p.serverLevel().getServer();
        try {
            int result = server.getCommands().getDispatcher().execute(command,
                    p.createCommandSourceStack().withPermission(2).withSuppressedOutput());
            expect(result > 0, "command rejected " + command);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException error) {
            throw new IllegalStateException(command, error);
        }
    }

    private static void reload(ServerPlayer p, int priceStep) {
        var s = p.serverLevel().getServer();
        var root = s.getWorldPath(LevelResource.DATAPACK_DIR).toAbsolutePath().normalize();
        expect(SaveCheck.WORLD_LABEL.equals(s.getWorldData().getLevelName())
                && root.getParent().getFileName().toString().startsWith("tas-events-"), "unexpected save " + root);
        var dir = root.resolve(PACK);
        var data = dir.resolve("data/the_ancient_souls");
        try {
            if (priceStep == 12) {
                expect(!Files.exists(dir), "existing test pack");
                Files.createDirectories(data.resolve("events"));
                Files.createDirectories(data.resolve("potential"));
                Files.writeString(dir.resolve("pack.mcmeta"),
                        "{\"pack\":{\"pack_format\":48,\"description\":\"World event UI test\"}}");
                Files.writeString(data.resolve("events/defaults.json"),
                        "{\"warning\":140,\"duration\":1200,\"radius\":24}");
            }
            if (priceStep > 0)
                Files.writeString(data.resolve("potential/defaults.json"), "{\"step\":" + priceStep + "}");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        var packs = s.getPackRepository();
        var selected = new ArrayList<>(packs.getSelectedIds());
        selected.remove("file/" + PACK);
        packs.reload();
        if (priceStep > 0) selected.add("file/" + PACK);
        expect(packs.getAvailableIds().containsAll(selected), "missing pack " + selected);
        s.reloadResources(selected).join();
        if (priceStep > 0) expect(WorldEvents.rules().warning() == 140 && WorldEvents.rules().radius() == 24
                && WorldEvents.rules().duration() == 1200, "event data pack ignored");
        else expect(WorldEvents.rules().warning() == 1200 && WorldEvents.rules().radius() == 96,
                "event defaults not restored");
    }

    private static void prepare(ServerPlayer p) {
        reload(p, 12);
        var level = p.serverLevel();
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true, level.getServer());
        level.setDayTime(18000);
        expect(WorldPressure.record(level, "boss", "tas_event_view", 3) && WorldPressure.stage(level) == 1,
                "pressure fixture");
        var chunk = p.chunkPosition();
        site = chunk.getBlockAt(8, 280, 8);
        // Two isolated, lit perches. No natural encounter or generated terrain is inferred from this UI fixture.
        for (var center : new BlockPos[]{site,site.east(28)}) {
            for (var pos : BlockPos.betweenClosed(center.offset(-3,-1,-3),center.offset(3,-1,3)))
                level.setBlock(pos, Blocks.SEA_LANTERN.defaultBlockState(), 2);
        }
        command(p, "fillbiome " + chunk.getMinBlockX() + " 272 " + chunk.getMinBlockZ() + " "
                + chunk.getMaxBlockX() + " 288 " + chunk.getMaxBlockZ() + " minecraft:frozen_peaks");
        p.teleportTo(level,site.getX()+.5,site.getY(),site.getZ()+.5,0,10);
        p.fallDistance = 0;
        expect(WorldEvents.habitat(level,p.blockPosition(),EventKind.HUNT), "invalid mountain fixture");
    }

    private static void start(ServerPlayer p) {
        command(p, "tasevent start hunt");
        var window = WorldEvents.current(p.serverLevel());
        expect(window != null && window.kind() == EventKind.HUNT && window.center().equals(site)
                && window.radius()==24 && WorldEvents.active(p.serverLevel(),site)==null, "warning missing");
        windowId = window.id();
        command(p, "tasevent status");
        System.out.println("TAS_EVENT_VIEW_WARNING id=" + windowId + " radius=24 ticks=140");
    }

    private static void leave(ServerPlayer p) {
        var active = WorldEvents.active(p.serverLevel(), p.blockPosition());
        expect(active != null && active.id() == windowId, "wrong running event");
        p.teleportTo(p.serverLevel(),site.getX()+28.5,site.getY(),site.getZ()+.5,0,10);
        expect(WorldEvents.active(p.serverLevel(),p.blockPosition())==null
                && WorldEvents.current(p.serverLevel()).id()==windowId, "leaving stopped the shared event");
    }

    private static void seedGrowth(ServerPlayer p) {
        command(p, "tasevent stop");
        expect(PlayerState.event(p).isEmpty() && WorldEvents.current(p.serverLevel())==null, "stale warning");
        p.serverLevel().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, p.serverLevel().getServer());
        expect(Potential.spent(p) == 0 && Potential.revision(p) == 0 && p.getInventory().isEmpty(), "unexpected inventory");
        // Start at the second price step, then exercise a real allocation through the H screen.
        PlayerState.setPerk(p,"potential",3);
        Trauma.reconcile(p);
        PlayerState.permanent(p).getCompound("potential").putIntArray("parts", new int[]{6,6,6,6,6,6});
        Trauma.grow(p,new int[6]);
        p.getInventory().setItem(0,Potential.CRYSTAL.toStack(2));
        p.getInventory().setItem(1,Potential.CRYSTAL.toStack(2));
        p.inventoryMenu.broadcastFullState();
        expect(Potential.cost(p)==3 && Potential.slot(p)==-1 && !Potential.canAllocate(p,0), "split stack accepted");
        System.out.println("TAS_EVENT_VIEW_EXIT distance=28 stopped=1 split=2+2 price=3");
    }

    private static void combine(ServerPlayer p) {
        var inv = p.getInventory();
        var moved = inv.removeItem(1,2);
        expect(moved.is(Potential.CRYSTAL.get()) && moved.getCount()==2, "crystal stack disappeared");
        inv.getItem(0).grow(moved.getCount());
        inv.setChanged();
        p.inventoryMenu.broadcastChanges();
        expect(inv.countItem(Potential.CRYSTAL.get())==4 && Potential.canAllocate(p,0), "combined stack rejected");
    }

    private static void verify(ServerPlayer p) {
        expect(Potential.spent(p)==37 && Potential.permanent(p,0)==7 && Potential.revision(p)==1
                && p.getInventory().countItem(Potential.CRYSTAL.get())==0 && Potential.cost(p)==4,
                "reloaded cost or allocation not conserved");
        reload(p,0);
        expect(Potential.cost(p)==3 && PlayerState.event(p).isEmpty(), "restore defaults");
        System.out.println("TAS_EVENT_VIEW_OK lang=" + LANG + " price=3->4->3 crystals=4->0 spent=36->37 revision=1");
    }

    private static boolean alert(Minecraft mc, boolean warning, boolean inside) {
        var tag=PlayerState.event(mc.player);
        if (tag.isEmpty()) return false;
        expect(tag.getAllKeys().equals(Set.of("kind","seconds","inside","warning","centerX","centerZ","radius"))
                && tag.getInt("centerX")==site.getX() && tag.getInt("centerZ")==site.getZ() && tag.getInt("radius")==24
                && tag.getString("kind").equals("hunt") && tag.getInt("seconds") > 0
                && !PlayerState.permanent(mc.player).contains("event")
                && !PlayerState.vitals(mc.player).contains("event"),"bad event payload " + tag);
        return tag.getBoolean("warning")==warning && tag.getBoolean("inside")==inside;
    }

    private static void shot(String name) {
        pending = new CompletableFuture<>();
        capture = name;
    }

    private static void frame(RenderFrameEvent.Post event) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        if (mc.getOverlay()!=null) return;
        var save=pending;
        String name="events_" + LANG + "_" + capture + ".png";
        try {
            Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),message -> {
                if (message.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                    save.complete(null);
                else save.completeExceptionally(new IllegalStateException(message.getString()));
            });
        } finally {
            capture=null;
        }
    }

    // Sample the actual composited frame, not just the synchronized data. NativeImage stores ABGR.
    private static void pixels(ScreenshotEvent event) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        var image=event.getImage();
        int w=mc.getWindow().getGuiScaledWidth(), h=mc.getWindow().getGuiScaledHeight();
        int x=(w-304)/2, y=(h-230)/2;
        int color, width, height;
        switch (capture) {
            case "warning", "active", "left" -> {
                stableIsland();
                expect(mc.screen == null && received(PHASES.indexOf(capture) + 1), "missing hunt chat " + capture);
                var box=chatBounds(mc,PHASES.indexOf(capture));
                x=box.x(); y=box.y(); width=box.w(); height=box.h();
                System.out.println("TAS_EVENT_CHAT_FRAME " + capture + " box=" + box
                        + " margin=" + HudLayout.chatMargin() + " island=" + island);
                // The 1.21.1 font shader rendered vanilla white as FBFBFB in the captured chat row.
                color=0xfbfbfb;
            }
            case "almanac" -> { x+=33; y+=32; width=238; height=11; color=Panels.RED; }
            case "outside" -> { x+=161; y+=8; width=133; height=11; color=Panels.AQUA; }
            default -> { x+=206; y+=49; width=88; height=11; color=Panels.MUTED; }
        }
        expect(image.getWidth()==640 && image.getHeight()==480 && x>=0 && y>=0 && x+width<=w && y+height<=h,
                "invalid frame size");
        int count=0;
        for (int i=x*640/w; i<(x+width)*640/w; i++) for (int j=y*480/h; j<(y+height)*480/h; j++) {
            int pixel=image.getPixelRGBA(i,j);
            if (Math.abs((pixel&255)-(color>>16&255))<=3 && Math.abs((pixel>>8&255)-(color>>8&255))<=3
                    && Math.abs((pixel>>16&255)-(color&255))<=3) count++;
        }
        if (count < 12) {
            try {
                image.writeToFile(mc.gameDirectory.toPath().resolve("screenshots/failed_event_" + capture + ".png"));
            } catch (IOException e) { throw new UncheckedIOException(e); }
        }
        expect(count>=12,"expected colored text missing in " + capture + " pixels=" + count);
        System.out.println("TAS_EVENT_VIEW_FRAME " + LANG + " " + capture + " 640x480 pixels=" + count);
    }

    private static void click(Minecraft mc, int x, int y) {
        x+=(mc.screen.width-304)/2;
        y+=(mc.screen.height-230)/2;
        expect(mc.screen.mouseClicked(x,y,0),"blocked click at step "+step);
        mc.screen.mouseReleased(x,y,0);
    }

    private static Button confirm(Minecraft mc) {
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getWidth()==114 && b.getY()==(mc.screen.height-230)/2+179 && b.visible).findFirst().orElseThrow();
    }

    private static boolean status(Minecraft mc) {
        return mc.screen!=null && mc.screen.getClass().getSimpleName().equals("StatusScreen");
    }

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        if (mc.player.tickCount<30 || mc.getOverlay()!=null) return false;
        mc.getToasts().clear();
        expect(++ticks<360,"event view timeout at "+step+" "+PlayerState.event(mc.player)+" chat="+delivered);
        if (ticks<7) return false;
        var p=mc.player;
        switch (step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                mc.getWindow().setWindowed(640,480);
                NeoForge.EVENT_BUS.addListener(EventView::frame);
                NeoForge.EVENT_BUS.addListener(EventView::pixels);
                NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, ClientChatReceivedEvent.System.class, EventView::chat);
                server(mc,EventView::prepare);
            }
            case 1 -> {
                island=HudLayout.lastBox(HudLayout.Slot.ISLAND);
                if (island==null || island.w()<=0 || island.h()<=0) return false;
                expect(island.x()>=0 && island.y()>=0
                        && island.x()+island.w()<=mc.getWindow().getGuiScaledWidth()
                        && island.y()+island.h()<=mc.getWindow().getGuiScaledHeight(),"island outside frame " + island);
                mc.gui.getChat().clearMessages(false);
                server(mc,EventView::start);
            }
            case 2 -> {
                if (!alert(mc,true,true) || !received(1)) return false;
                shot("warning");
            }
            case 3 -> {
                if (!alert(mc,false,true) || !received(2)) return false;
                shot("active");
            }
            case 4 -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
            case 5 -> {
                if (!status(mc)) return false;
                click(mc,132,210);
                expect(mc.screen instanceof dev.theancientsouls.clienthud.JournalScreen,"journal");
                click(mc,224,86);
            }
            case 6 -> {
                expect(mc.screen instanceof AlmanacScreen && alert(mc,false,true),"almanac during hunt");
                shot("almanac");
            }
            case 7 -> {
                mc.screen.onClose();
                expect(mc.screen instanceof dev.theancientsouls.clienthud.JournalScreen,"calendar to journal");
                mc.screen.onClose();
                server(mc,EventView::leave);
            }
            case 8 -> {
                if (!alert(mc,false,false) || !received(3)) return false;
                expect(status(mc),"status did not return");
                shot("outside");
            }
            case 9 -> mc.screen.onClose();
            case 10 -> shot("left");
            // The same event is still running. Cross its boundary twice more without a second notice.
            case 11 -> server(mc,u -> u.teleportTo(u.serverLevel(),site.getX()+.5,site.getY(),site.getZ()+.5,0,10));
            case 12 -> {
                if (!alert(mc,false,true)) return false;
                stableIsland();
                expect(received(3),"repeat entry");
                server(mc,EventView::leave);
            }
            case 13 -> {
                if (!alert(mc,false,false)) return false;
                stableIsland();
                expect(received(3),"repeat exit");
                KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
            }
            case 14 -> {
                if (!status(mc)) return false;
                mc.gui.getChat().clearMessages(false);
                server(mc,EventView::seedGrowth);
            }
            case 15 -> {
                if (!PlayerState.event(p).isEmpty() || Potential.cost(p)!=3
                        || p.getInventory().countItem(Potential.CRYSTAL.get())!=4) return false;
                click(mc,122,12);
            }
            case 16 -> {
                click(mc,152,76); // Select the actual head on the paper doll. Later selections use its card.
                expect(Potential.slot(p)==-1 && !confirm(mc).active,"split stack payable");
                shot("split");
            }
            case 17 -> server(mc,EventView::combine);
            case 18 -> {
                if (Potential.slot(p)!=0 || !confirm(mc).getMessage().getString().equals(
                        net.minecraft.network.chat.Component.translatable("hud.the_ancient_souls.growth.reselect").getString()))
                    return false;
                click(mc,64,76);
                expect(confirm(mc).active,"valid quote disabled");
                shot("quote3");
            }
            case 19 -> server(mc,u -> {
                reload(u,6);
                expect(Potential.cost(u)==4 && Potential.spent(u)==36,"changed price not applied");
            });
            case 20 -> {
                if (Potential.cost(p)!=4 || confirm(mc).active) return false;
                expect(Potential.revision(p)==0 && p.getInventory().countItem(Potential.CRYSTAL.get())==4,
                        "stale confirmation paid");
                shot("reselect");
            }
            case 21 -> {
                click(mc,64,76);
                expect(confirm(mc).active,"valid repriced selection disabled");
                shot("quote4");
            }
            case 22 -> click(mc,237,188);
            case 23 -> {
                if (Potential.spent(p)!=37 || p.getInventory().countItem(Potential.CRYSTAL.get())!=0) return false;
                expect(Potential.permanent(p,0)==7 && Potential.revision(p)==1 && !confirm(mc).active,
                        "wrong owner allocation");
                shot("paid");
            }
            case 24 -> {
                mc.screen.onClose();
                server(mc,EventView::verify);
            }
            case 25 -> {
                if (Potential.cost(p)!=3 || !PlayerState.event(p).isEmpty()) return false;
                expect(received(3),"missing hunt announcements");
                System.out.println("TAS_EVENT_CHAT_OK " + delivered + " island=" + island);
                return true;
            }
            default -> throw new IllegalStateException("Unexpected event view step");
        }
        step++;
        ticks=0;
        return false;
    }
}
