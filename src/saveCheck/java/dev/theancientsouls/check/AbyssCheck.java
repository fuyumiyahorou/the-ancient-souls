package dev.theancientsouls.check;

import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;

/** New and reopened disposable worlds. Wait for each actual client dimension handoff. */
final class AbyssCheck {
    private static CompletableFuture<Boolean> work;
    private static int returnTicks;
    private AbyssCheck() {}

    static boolean tick(Minecraft mc,boolean reopen) {
        if (work!=null) {
            if (!work.isDone()) return false;
            if (work.join()) {
                // Let the dimension change and queued chunk updates drain before closing the local channel.
                if (mc.level.dimension() != net.minecraft.world.level.Level.OVERWORLD
                        || mc.screen != null || mc.getOverlay() != null) {
                    returnTicks = 0;
                    return false;
                }
                return ++returnTicks >= 20;
            }
            work=null;
        }
        if (!AbyssMapCheck.ready(mc)) return false;
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<6) return false;
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        var clientLevel=mc.level.dimension();
        work=server.submit(()->{
            SaveCheck.expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"foreign abyss save");
            var player=server.getPlayerList().getPlayer(id);
            if (player==null || player.level().dimension()!=clientLevel) return false;
            return AbyssFixture.tick(player,reopen);
        });
        return false;
    }
}
