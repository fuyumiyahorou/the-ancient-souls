package dev.theancientsouls.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkMap.class)
abstract class ChunkUnloadMixin {
    @Shadow @Final private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;
    @Shadow @Final ServerLevel level;
    @Shadow @Final private static Logger LOGGER;
    @Unique private long ancient$staleUnloads;

    // A new ticket can reclaim a holder while its old unload callback is still queued.
    // With a completed save future and new generation claims, scheduling that callback
    // again can spin inside stopServer's unbounded queue drain. Vanilla checks ownership
    // only after the ready check. An owned unload still needs all vanilla save barriers.
    @Inject(method = "scheduleUnload", at = @At("HEAD"), cancellable = true)
    private void ancient$skipReclaimed(long pos, ChunkHolder holder, CallbackInfo ci) {
        if (!level.getServer().isSameThread() || pendingUnloads.get(pos) == holder) return;
        ci.cancel();
        long count = ++ancient$staleUnloads;
        if ((count & (count - 1)) == 0)
            LOGGER.debug("TAS_UNLOAD_STALE dimension={} count={} refs={} chunk={}",
                    level.dimension().location(), count, holder.getGenerationRefCount(), holder.getPos());
    }
}
