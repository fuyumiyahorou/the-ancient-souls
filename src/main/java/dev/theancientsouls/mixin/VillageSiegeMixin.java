package dev.theancientsouls.mixin;

import dev.theancientsouls.illager.raid.VillageSieges;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raids;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Raids.class)
abstract class VillageSiegeMixin {
    @Shadow @Final private Map<Integer,Raid> raidMap;

    @Inject(method="createOrExtendRaid",at=@At("HEAD"),cancellable=true)
    private void ancient$oneArmy(ServerPlayer player,BlockPos pos,CallbackInfoReturnable<Raid> callback) {
        VillageSieges.omen(player,pos);
        callback.setReturnValue(null);
    }

    @Inject(method="tick",at=@At("HEAD"))
    private void ancient$closeSavedWaves(CallbackInfo callback) {
        // Let the original iterator remove stopped entries and mark the raid save dirty.
        if (!raidMap.isEmpty()) for (var raid:raidMap.values()) VillageSieges.retireOld(raid);
    }
}
