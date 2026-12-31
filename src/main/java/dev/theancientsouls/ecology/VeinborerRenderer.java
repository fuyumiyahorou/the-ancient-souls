package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.MobCuboid.draw;
import static dev.theancientsouls.ecology.MobCuboid.skin;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class VeinborerRenderer extends MobRenderer<Veinborer, VeinborerRenderer.Model> {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Veinborer.TYPE.get(), VeinborerRenderer::new);
    }

    private VeinborerRenderer(EntityRendererProvider.Context context) {
        super(context, new Model(), .27F);
    }

    @Override public ResourceLocation getTextureLocation(Veinborer insect) { return InventoryMenu.BLOCK_ATLAS; }

    /** Six hooked feet, three hinged copper plates and paired mineral cutters. Model Y points down. */
    static final class Model extends EntityModel<Veinborer> {
        // Front points towards -Z. The fourth face map (-Y) is the exposed back.
        private static final MobCuboid.Skin BODY = skin("veinborer/rump", "veinborer/ribs", "veinborer/belly", "veinborer/spine");
        private static final MobCuboid.Skin SADDLE = skin("veinborer/rim", "veinborer/pivot", "veinborer/liner", "veinborer/crown");
        private static final MobCuboid.Skin HOOD = skin("veinborer/brim", "veinborer/hinge", "veinborer/liner", "veinborer/hood");
        private static final MobCuboid.Skin TAIL = skin("veinborer/tip", "veinborer/hinge", "veinborer/tail_base", "veinborer/tail");
        private static final MobCuboid.Skin JAW = skin("veinborer/lip", "veinborer/jowl", "veinborer/throat", "veinborer/socket");
        private static final MobCuboid.Skin BROW = skin("veinborer/brow", "veinborer/slate", "veinborer/brow");
        private static final MobCuboid.Skin SNOUT = skin("veinborer/snout", "veinborer/slate", "veinborer/snout");
        private static final MobCuboid.Skin EYE = skin("veinborer/eye");
        private static final MobCuboid.Skin CUTTER = skin("veinborer/ivory", "veinborer/blade", "veinborer/root", "veinborer/enamel");
        private static final MobCuboid.Skin HIP = skin("veinborer/hip", "veinborer/slate", "veinborer/hip");
        private static final MobCuboid.Skin FOOT = skin("veinborer/hook", "veinborer/shank", "veinborer/slate");
        private boolean closed;
        private float bodyY, stridePhase, snap, headPitch, headYaw;

        @Override public void setupAnim(Veinborer insect, float stride, float speed, float age, float yaw, float pitch) {
            closed = insect.braced();
            snap = closed ? 0 : Mth.sin(attackTime * Mth.PI);
            stridePhase = Mth.sin(stride * 1.8F) * speed;
            bodyY = closed ? 23 : 21.5F - Math.abs(stridePhase) * .25F;
            headPitch = closed ? .35F : Mth.clamp(pitch, -25, 25) * Mth.DEG_TO_RAD;
            headYaw = closed ? 0 : Mth.clamp(yaw, -40, 40) * Mth.DEG_TO_RAD;
        }

        @Override public void renderToBuffer(PoseStack pose, VertexConsumer vertices, int light, int overlay, int color) {
            pose.pushPose();
            // Lunge as a unit. Retracting the front segment leaves room for the tucked head.
            pose.translate(0, bodyY / 16, -snap * .6F / 16);
            draw(pose, vertices, BODY, light, overlay, color, 0, 0, closed ? 1 : 0, 4, 2, closed ? 4 : 6);
            if (!closed) legs(pose, vertices, light, overlay, color);

            float sin = Mth.sin(headPitch), cos = Mth.cos(headPitch);
            float bite = .13F + .48F * snap;
            // Keep the leading cutter corner above the floor even at maximum downward pitch.
            float tip = cos + (2 + 2 * Mth.cos(bite) + Mth.sin(bite)) * sin;
            float headY = closed ? 1 - cos - 2 * sin : Math.min(0, 24 - bodyY - tip);
            // The furthest rear corner of the turned head stays flush with the thorax.
            float inset = 1.5F * Math.abs(Mth.sin(headYaw)) + Math.abs(sin) * Mth.cos(headYaw);
            float headZ = (closed ? -1 : -3) - inset;
            draw(pose, vertices, SADDLE, light, overlay, color, 0, -2, 0, 6, 2, 2);
            float tilt = closed ? .55F : .22F;
            for (int end = -1; end <= 1; end += 2) {
                // The lower outside edge rests on the back, or on the folded head in front.
                float support = -1;
                if (closed && end < 0) {
                    float reach = 2 * Mth.cos(tilt) - 2 * sin;
                    support = headY - cos + reach * sin / cos;
                }
                pose.pushPose();
                pose.translate(0, (support - 2 * Mth.sin(tilt)) / 16, end / 16F);
                pose.mulPose(Axis.XP.rotation(-end * tilt));
                draw(pose, vertices, end < 0 ? HOOD : TAIL, light, overlay, color, 0, -.5F, end, end < 0 ? 6 : 5, 1, 2);
                pose.popPose();
            }

            pose.translate(0, headY / 16, headZ / 16);
            pose.mulPose(Axis.YP.rotation(headYaw));
            pose.mulPose(Axis.XP.rotation(headPitch));
            // Build the face around the two eye cells rather than painting over another solid.
            draw(pose, vertices, JAW, light, overlay, color, 0, .5F, -1, 3, 1, 2);
            draw(pose, vertices, BROW, light, overlay, color, 0, -.5F, -.5F, 3, 1, 1);
            draw(pose, vertices, SNOUT, light, overlay, color, 0, -.5F, -1.5F, 1, 1, 1);
            for (int side = -1; side <= 1; side += 2) {
                draw(pose, vertices, EYE, light, overlay, color, side, -.5F, -1.5F, 1, 1, 1);
                if (closed) continue;
                pose.pushPose();
                pose.translate(side * 1.0F / 16, 0, -2 / 16F);
                pose.mulPose(Axis.YP.rotation(side * bite));
                draw(pose, vertices, side < 0 ? CUTTER.mirrorX() : CUTTER, light, overlay, color,
                    side * .5F, .5F, -1, 1, 1, 2);
                pose.popPose();
            }
            pose.popPose();
        }

        private void legs(PoseStack pose, VertexConsumer vertices, int light, int overlay, int color) {
            for (int row = -1; row <= 1; row++) for (int side = -1; side <= 1; side += 2) {
                float step = stridePhase * side * (row == 0 ? -1 : 1);
                float sweep = side * (-row * .45F + step * .42F);
                float lift = side * Math.min(0, step) * .38F;
                // Project the inside edge of the rotating 1x1 hip onto the side of the body.
                float gap = .5F * (Math.abs(Mth.sin(sweep)) + Mth.cos(sweep) * Math.abs(Mth.sin(lift)));
                pose.pushPose();
                pose.translate(side * (2 + gap) / 16, 0, row * 2 / 16F);
                pose.mulPose(Axis.YP.rotation(sweep));
                pose.mulPose(Axis.ZP.rotation(lift));
                draw(pose, vertices, side < 0 ? HIP.mirrorX() : HIP, light, overlay, color, side, 0, 0, 2, 1, 1);
                draw(pose, vertices, FOOT, light, overlay, color, side * 1.5F, 1.5F, 0, 1, 2, 1);
                pose.popPose();
            }
        }
    }
}
