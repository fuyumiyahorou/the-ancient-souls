package dev.theancientsouls.check.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.theancientsouls.check.CampSoak;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemFrameRenderer;
import net.minecraft.world.entity.decoration.ItemFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe dispatch before alternative renderers can replace the vanilla frame path. */
@Mixin(value = ItemFrameRenderer.class, priority = 2000)
abstract class FrameProbe {
    @Inject(method = "render(Lnet/minecraft/world/entity/decoration/ItemFrame;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("HEAD"))
    private void tas$frame(ItemFrame frame, float yaw, float tick, PoseStack stack, MultiBufferSource buffers,
                           int light, CallbackInfo ci) {
        CampSoak.observeFrame(frame);
    }
}
