package dev.theancientsouls.mixin;

import dev.theancientsouls.abyss.gate.AbyssGates;
import java.util.Arrays;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapBanner;
import net.minecraft.world.level.saveddata.maps.MapFrame;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MapItemSavedData.class)
abstract class AbyssMapDataMixin {
    @Shadow @Final public ResourceKey<Level> dimension;
    @Shadow @Final private Map<String,MapBanner> bannerMarkers;
    @Shadow @Final private Map<String,MapFrame> frameMarkers;
    @Unique private static final byte ancient$black=MapColor.COLOR_BLACK.getPackedId(MapColor.Brightness.LOWEST);

    // These are the authoritative factories, not createForClient (which only knows the
    // viewer's dimension). Preserve ID, centre, scale and lock status including old saves.
    @Inject(method={"createFresh","load"},at=@At("RETURN"))
    private static void ancient$blackout(CallbackInfoReturnable<MapItemSavedData> cir) {
        var map=cir.getReturnValue();
        if (map.dimension!=AbyssGates.ABYSS) return;
        var data=(AbyssMapDataMixin)(Object)map;
        if (!data.bannerMarkers.isEmpty() || !data.frameMarkers.isEmpty()) {
            data.bannerMarkers.clear();
            data.frameMarkers.clear();
            map.setDirty();
        }
        for (byte color:map.colors) if (color!=ancient$black) {
            Arrays.fill(map.colors,ancient$black);
            map.setDirty();
            break;
        }
    }

    @Inject(method="addDecoration",at=@At("HEAD"),cancellable=true)
    private void ancient$noDecorations(CallbackInfo ci) {
        if (dimension==AbyssGates.ABYSS) ci.cancel();
    }

    @Inject(method="toggleBanner",at=@At("HEAD"),cancellable=true)
    private void ancient$noBanners(CallbackInfoReturnable<Boolean> cir) {
        if (dimension==AbyssGates.ABYSS) cir.setReturnValue(false);
    }
}
