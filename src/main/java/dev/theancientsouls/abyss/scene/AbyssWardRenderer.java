package dev.theancientsouls.abyss.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class AbyssWardRenderer extends HumanoidMobRenderer<AbyssWard,HumanoidModel<AbyssWard>> {
    private static final ResourceLocation PALE=ResourceLocation.withDefaultNamespace("textures/entity/skeleton/stray.png");
    private static final ResourceLocation ASH=ResourceLocation.withDefaultNamespace("textures/entity/skeleton/wither_skeleton.png");

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(AbyssScene.VANGUARD.get(),AbyssWardRenderer::new);
        event.registerEntityRenderer(AbyssScene.CANTOR.get(),AbyssWardRenderer::new);
    }

    private AbyssWardRenderer(EntityRendererProvider.Context ctx) {
        super(ctx,new HumanoidModel<AbyssWard>(ctx.bakeLayer(ModelLayers.SKELETON)) {
            @Override public void translateToHand(HumanoidArm hand,PoseStack pose) {
                var arm=getArm(hand);
                float offset=hand==HumanoidArm.RIGHT ? 1 : -1;
                arm.x+=offset;
                arm.translateAndRotate(pose);
                arm.x-=offset;
            }
        },.48f);
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidModel<AbyssWard>(ctx.bakeLayer(ModelLayers.SKELETON_INNER_ARMOR)),
                new HumanoidModel<AbyssWard>(ctx.bakeLayer(ModelLayers.SKELETON_OUTER_ARMOR)),ctx.getModelManager()));
    }

    @Override public ResourceLocation getTextureLocation(AbyssWard actor) {
        return actor.cantor ? PALE : ASH;
    }
}
