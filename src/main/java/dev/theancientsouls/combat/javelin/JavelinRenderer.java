package dev.theancientsouls.combat.javelin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class JavelinRenderer extends EntityRenderer<JavelinProjectile> {
    private final ItemRenderer items;

    public JavelinRenderer(EntityRendererProvider.Context context) {
        super(context);
        items=context.getItemRenderer();
    }

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(FieldJavelin.PROJECTILE.get(),JavelinRenderer::new);
    }

    @SubscribeEvent public static void colors(RegisterColorHandlersEvent.Item event) {
        event.register((stack,layer)->switch(layer) {
            case 0 -> 0xFFB7B3A6;
            case 1 -> 0xFFEDA963;
            case 2 -> 0xFFCCD76C;
            default -> -1;
        },FieldJavelin.ITEM.get());
    }

    @Override public ResourceLocation getTextureLocation(JavelinProjectile shot) { return TextureAtlas.LOCATION_BLOCKS; }

    @Override public void render(JavelinProjectile shot,float yaw,float partial,PoseStack poses,MultiBufferSource buffers,int light) {
        poses.pushPose();
        poses.mulPose(Axis.YP.rotationDegrees(Mth.lerp(partial,shot.yRotO,shot.getYRot())-90));
        poses.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(partial,shot.xRotO,shot.getXRot())));
        // Align the diagonal item art with the velocity, tip slightly inside the struck face.
        poses.translate(-.65,0,0);
        poses.mulPose(Axis.XP.rotationDegrees(20));
        poses.mulPose(Axis.ZP.rotationDegrees(-45));
        poses.scale(1.25f,1.25f,1.25f);
        items.renderStatic(shot.getPickupItemStackOrigin(),ItemDisplayContext.NONE,light,OverlayTexture.NO_OVERLAY,
                poses,buffers,shot.level(),shot.getId());
        poses.popPose();
        super.render(shot,yaw,partial,poses,buffers,light);
    }
}
