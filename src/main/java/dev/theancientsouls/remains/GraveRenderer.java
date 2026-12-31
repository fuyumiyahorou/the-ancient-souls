package dev.theancientsouls.remains;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Models only. No blocks, lighting changes, wearable items, or extra entities in the level. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class GraveRenderer {
    private GraveRenderer() {}

    @SubscribeEvent
    public static void draw(RenderLivingEvent.Pre<?, ?> event) {
        var stand = event.getEntity();
        if (!Remains.isMarker(stand)) return;
        event.setCanceled(true);
        var mc = Minecraft.getInstance();
        var pose = event.getPoseStack();
        int light = event.getPackedLight();
        part(event, Blocks.POLISHED_BLACKSTONE_BRICKS, 0, .82f, .17f, .82f, light);
        part(event, Blocks.POLISHED_DEEPSLATE, .17f, .66f, .10f, .66f, light);
        part(event, Blocks.CHISELED_STONE_BRICKS, .27f, .53f, .66f, .53f, light);
        part(event, Blocks.POLISHED_DEEPSLATE, .93f, .64f, .10f, .64f, light);
        part(event, Blocks.POLISHED_BLACKSTONE, 1.03f, .52f, .09f, .52f, light);
        part(event, Blocks.SOUL_LANTERN, 1.12f, .90f, .90f, .90f, LightTexture.FULL_BRIGHT);
        if (mc.getEntityRenderDispatcher().distanceToSqr(stand) < 24 * 24) {
            for (int i = 0; i < 2; i++) {
                pose.pushPose();
                if (i == 1) pose.mulPose(Axis.YP.rotationDegrees(180));
                pose.translate(0, 0, .268);
                part(event, Blocks.SKELETON_SKULL, .405f, .72f, .72f, .38f, light);
                pose.popPose();
            }
        }
        if (!Minecraft.renderNames() || !stand.isCustomNameVisible() || !stand.hasCustomName()
                || !ClientHooks.isNameplateInRenderDistance(stand, mc.getEntityRenderDispatcher().distanceToSqr(stand))) return;
        var label = stand.getDisplayName();
        pose.pushPose();
        pose.translate(0, 1.98, 0);
        pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        pose.scale(.022f, -.022f, .022f);
        int backdrop = (int)(mc.options.getBackgroundOpacity(.25f) * 255) << 24;
        float x = -.5f * mc.font.width(label);
        mc.font.drawInBatch(label, x, 0, 0x20ffffff, false, pose.last().pose(), event.getMultiBufferSource(),
                Font.DisplayMode.SEE_THROUGH, backdrop, light);
        mc.font.drawInBatch(label, x, 0, 0xffffffff, false, pose.last().pose(), event.getMultiBufferSource(),
                Font.DisplayMode.NORMAL, 0, light);
        pose.popPose();
    }

    private static void part(RenderLivingEvent.Pre<?, ?> event, Block block, float bottom, float width,
                             float height, float depth, int light) {
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-width / 2, bottom, -depth / 2);
        pose.scale(width, height, depth);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(block.defaultBlockState(), pose,
                event.getMultiBufferSource(), light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        pose.popPose();
    }
}
