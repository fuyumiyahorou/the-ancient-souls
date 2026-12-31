package dev.theancientsouls.mixin;

import dev.theancientsouls.abyss.gate.AbyssGates;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MapItem.class)
abstract class AbyssMapItemMixin {
    // Exploration maps also have a one-time biome painter outside the held-map update.
    @Inject(method="renderBiomePreviewMap",at=@At("HEAD"),cancellable=true)
    private static void ancient$skipPreview(ServerLevel level, ItemStack stack, CallbackInfo ci) {
        if (level.dimension()==AbyssGates.ABYSS) ci.cancel();
    }

    // Keep tickCarriedBy and normal map packets. Never sample chunks for an Abyss map.
    @Inject(method="update",at=@At("HEAD"),cancellable=true)
    private void ancient$skipTerrain(Level level, Entity viewer, MapItemSavedData data, CallbackInfo ci) {
        if (data.dimension==AbyssGates.ABYSS) ci.cancel();
    }
}
