package dev.theancientsouls.check;

import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Fixed-camera rendering in a disposable world, separate from the natural dungeon route. */
@EventBusSubscriber(modid = "tas_save_check", value = Dist.CLIENT)
final class FaunaBench {
    private static final int WINDOW = 60;
    private static final long[] frames = new long[4096];
    private static CompletableFuture<EcologyShots.Frame> setup;
    private static CompletableFuture<Void> reloaded, saved;
    private static int waited, start, n, round;
    private static long previous;
    private static String profile;

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre event) {
        if (previous == 0) return;
        long now = System.nanoTime();
        if (n < frames.length) frames[n++] = now - previous;
        previous = now;
    }

    static boolean tick(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        if (setup == null) {
            if (++waited < 25) return false;
            var mods = System.getProperty("the_ancient_souls.expectedMods", "");
            for (String mod : mods.split(",")) if (!mod.isEmpty()) expect(ModList.get().isLoaded(mod), "absent " + mod);
            profile = System.getProperty("tas.expectedRelease") + (mods.isBlank() ? "" : "+" + mods.replace(',', '+'));
            mc.getWindow().setWindowed(1280, 720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            mc.options.fov().set(58);
            mc.options.framerateLimit().set(260);
            mc.options.enableVsync().set(false);
            mc.getToasts().clear();
            var id = mc.player.getUUID();
            setup = server.submit(() -> EcologyShots.lineup(server.getPlayerList().getPlayer(id)));
            waited = 0;
            return false;
        }
        if (!setup.isDone()) return false;
        var scene = setup.join();
        if (scene.subjects().stream().anyMatch(id -> mc.level.getEntity(id) == null)
                || Math.abs(mc.player.getEyeY() - scene.center().getY() - 4) > .2) {
            expect(reloaded == null, "lost subject after reload");
            return false;
        }
        if (reloaded == null) {
            if (++waited < 40) return false;
            reloaded = mc.reloadResourcePacks();
            waited = 0;
            return false;
        }
        if (!reloaded.isDone()) return false;
        reloaded.join();
        if (saved == null) {
            if (++waited < 45) return false;
            expect(scene.subjects().size() == 27 && mc.getWindow().getWidth() == 1280 &&
                   mc.getWindow().getHeight() == 720, "bad lineup");
            for (int id : scene.subjects().subList(0, 9)) MobPixelCheck.verify(mc, id);
            System.out.println("TAS_FAUNA_RELOAD " + profile + " subjects=27 model_types=9");
            saved = new CompletableFuture<>();
            Screenshot.grab(mc.gameDirectory, "lineup-" + profile + ".png", mc.getMainRenderTarget(), message -> {
                if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                    saved.complete(null);
                else saved.completeExceptionally(new IllegalStateException(message.getString()));
            });
            waited = 0;
            return false;
        }
        if (!saved.isDone()) return false;
        saved.join();
        if (++waited < 50) return false;
        int tick = server.getTickCount();
        if (previous == 0) {
            n = 0;
            start = tick;
            previous = System.nanoTime();
        } else if (tick > start + WINDOW) {
            previous = 0;
            var ring = server.getTickTimesNanos();
            expect(n > 1 && n < frames.length && tick - start < ring.length, "frame or tick sample out of bounds");
            long[] costs = new long[WINDOW];
            for (int i = 0; i < WINDOW; i++) costs[i] = ring[(start + i + 1) % ring.length];
            Arrays.sort(costs);
            Arrays.sort(frames, 0, n);
            expect(costs[0] > 0, "missing server ticks");
            var jvm = Runtime.getRuntime();
            System.out.printf(Locale.ROOT, "TAS_FAUNA %s,%d,%d,%.3f,%.3f,%.3f,%.3f,%d%n",
                    profile, ++round, n, ms(frames,n,50), ms(frames,n,95), ms(costs,WINDOW,50), ms(costs,WINDOW,95),
                    (jvm.totalMemory() - jvm.freeMemory()) >> 20);
            return round == 3;
        }
        return false;
    }

    private static double ms(long[] sorted, int count, int p) {
        return sorted[(count * p + 99) / 100 - 1] / 1e6;
    }
}
