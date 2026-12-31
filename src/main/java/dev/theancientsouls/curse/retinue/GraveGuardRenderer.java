package dev.theancientsouls.curse.retinue;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Vanilla skeleton geometry and stray skin, with a normal one-handed sword swing. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class GraveGuardRenderer extends HumanoidMobRenderer<GraveGuard,HumanoidModel<GraveGuard>> {
    private static final ResourceLocation SKIN=ResourceLocation.withDefaultNamespace("textures/entity/skeleton/stray.png");

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Retinue.GUARD.get(),GraveGuardRenderer::new);
    }

    private GraveGuardRenderer(EntityRendererProvider.Context ctx) {
        super(ctx,new HumanoidModel<GraveGuard>(ctx.bakeLayer(ModelLayers.SKELETON)) {
            @Override public void translateToHand(HumanoidArm hand,PoseStack pose) {
                // The two-pixel-wide skeletal forearm has a narrower grip than a standard humanoid.
                var arm=getArm(hand);
                float offset=hand==HumanoidArm.RIGHT ? 1 : -1;
                arm.x+=offset;
                arm.translateAndRotate(pose);
                arm.x-=offset;
            }
        },.45f);
    }

    @Override public ResourceLocation getTextureLocation(GraveGuard guard) { return SKIN; }
}
