package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.theancientsouls.clienthud.HudLayout;
import dev.theancientsouls.clienthud.SurvivalHud;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class IslandEffectsMixin {
    // 1.21.1: the first two ints are the positive and negative counters. Move the next
    // two before the background, extension hook and delayed icon capture their coordinates.
    @Inject(method="renderEffects",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/effect/MobEffectInstance;isAmbient()Z"),require=1)
    private void ancient$effect(CallbackInfo ci,@Local(ordinal=2) LocalIntRef x,@Local(ordinal=3) LocalIntRef y) {
        if (!SurvivalHud.islandVisible()) return;
        var box=HudLayout.vanillaEffect(x.get(),y.get());
        x.set(box.x());
        y.set(box.y());
    }
}
