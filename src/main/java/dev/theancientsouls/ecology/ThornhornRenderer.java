package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A stocky cliff grazer with a low driving neck and paired, backswept horns. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class ThornhornRenderer extends EntityRenderer<Thornhorn> {
    private static final MobCuboid.Skin BODY = MobCuboid.skin("thornhorn/body_front", "thornhorn/body_side",
        "thornhorn/body_top", "thornhorn/body_under");
    private static final MobCuboid.Skin MANE = MobCuboid.skin("thornhorn/mane_front", "thornhorn/mane_side",
        "thornhorn/mane_top", "thornhorn/mane_under");
    private static final MobCuboid.Skin HEAD = MobCuboid.skin("thornhorn/head_front", "thornhorn/head_side",
        "thornhorn/head_top", "thornhorn/head_under");
    private static final MobCuboid.Skin MUZZLE = MobCuboid.skin("thornhorn/muzzle_front", "thornhorn/muzzle_side",
        "thornhorn/muzzle_top", "thornhorn/muzzle_under");
    private static final MobCuboid.Skin JAW = MobCuboid.skin("thornhorn/jaw_front", "thornhorn/jaw_side",
        "thornhorn/jaw_top", "thornhorn/jaw_under");
    private static final MobCuboid.Skin HORN_BASE = MobCuboid.skin("thornhorn/horn_base_front",
        "thornhorn/horn_base_side", "thornhorn/horn_base_top");
    private static final MobCuboid.Skin HORN_MID = MobCuboid.skin("thornhorn/horn_mid_front",
        "thornhorn/horn_mid_side", "thornhorn/horn_mid_top");
    private static final MobCuboid.Skin HORN_TIP = MobCuboid.skin("thornhorn/horn_tip_front",
        "thornhorn/horn_tip_side", "thornhorn/horn_tip_top");
    private static final MobCuboid.Skin LEG = MobCuboid.skin("thornhorn/leg_front", "thornhorn/leg_side",
        "thornhorn/leg_top");
    private static final MobCuboid.Skin LEG_LOW = MobCuboid.skin("thornhorn/leg_low_front", "thornhorn/leg_low_side",
        "thornhorn/leg_low_top");
    private static final MobCuboid.Skin HOOF = MobCuboid.skin("thornhorn/hoof_front", "thornhorn/hoof_side",
        "thornhorn/hoof_top");
    private static final MobCuboid.Skin TUFT = MobCuboid.skin("thornhorn/tuft_front", "thornhorn/tuft_side",
        "thornhorn/tuft_top");
    private static final MobCuboid.Skin EYE = MobCuboid.skin("thornhorn/eye_front", "thornhorn/eye_side",
        "thornhorn/eye_top");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Thornhorn.TYPE.get(), ThornhornRenderer::new);
    }

    private ThornhornRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .57F;
    }

    @Override public ResourceLocation getTextureLocation(Thornhorn goat) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(Thornhorn goat, float yaw, float tick, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(goat, yaw, tick, pose, buffers, light);
        if (!goat.isInvisible()) renderModel(goat, tick, pose, buffers, blocks, light,
            LivingEntityRenderer.getOverlayCoords(goat, 0));
    }

    /** Also used by the material and geometry capture harness, with the same live model path. */
    public static void renderModel(Thornhorn goat, float tick, PoseStack pose, MultiBufferSource buffers,
                                   BlockModelShaper blocks, int light, int overlay) {
        var model = new MobCuboid(pose, buffers, blocks, light, overlay);
        float bodyYaw = Mth.rotLerp(tick, goat.yBodyRotO, goat.yBodyRot);
        float headYaw = Mth.rotLerp(tick, goat.yHeadRotO, goat.yHeadRot);
        float walk = goat.walkAnimation.position(tick) * .87F;
        float stride = Math.min(goat.walkAnimation.speed(tick) * 1.7F, 1);
        float ram = Mth.clamp(goat.ramProgress(tick), 0, 1);
        float age = goat.tickCount + tick;

        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        if (goat.deathTime > 0) pose.mulPose(Axis.ZP.rotationDegrees(90 * Math.min((goat.deathTime + tick) / 14, 1)));
        model.part(BODY, 0, 14, 0, 14, 9, 16);

        for (int side = -1; side <= 1; side += 2) {
            for (int end = -1; end <= 1; end += 2) {
                float phase = walk + (side * end > 0 ? Mth.PI : 0);
                float angle = Mth.sin(phase) * stride * .48F;
                // Clearance of the lowest rotating hoof corner during the stride.
                float reach = 10.5F * Mth.cos(angle) + (angle > 0 ? 2.9F : 2.1F) * Math.abs(Mth.sin(angle));
                float lift = Math.max(0, reach - 10.5F) + Math.max(0, Mth.cos(phase)) * stride * .65F;
                pose.pushPose();
                pose.translate(side * 4.7F / 16, (10.5F + lift) / 16, end * 5 / 16F);
                pose.mulPose(Axis.XP.rotation(angle));
                model.part(side < 0 ? LEG.mirrorX() : LEG, 0, -2.5F, 0, 4, 7, 4);
                model.part(side < 0 ? LEG_LOW.mirrorX() : LEG_LOW, 0, -7, 0, 3, 6, 3);
                model.part(side < 0 ? HOOF.mirrorX() : HOOF, 0, -9, .4F, 4, 3, 5);
                model.part(side < 0 ? TUFT.mirrorX() : TUFT, side * 1.35F, .1F, .2F, 3, 4, 4);
                pose.popPose();
            }
        }

        // Short raised tail, tucked into the rump rather than touching it at one plane.
        pose.pushPose();
        pose.translate(0, 16 / 16F, -7 / 16F);
        pose.mulPose(Axis.XP.rotation(.13F + .10F * Mth.sin(age * .21F)));
        model.part(TUFT, 0, 0, -2, 3, 4, 4);
        pose.popPose();

        // RamProgress carries the lowered head into contact and naturally eases it back.
        // The retreat offset lets a failed charge visibly pull back from the target.
        pose.pushPose();
        pose.translate(0, 17 / 16F, 7 / 16F);
        pose.mulPose(Axis.YP.rotationDegrees(Mth.clamp(Mth.wrapDegrees(bodyYaw - headYaw), -25, 25)));
        pose.mulPose(Axis.XP.rotationDegrees(30 * ram + Mth.clamp(goat.getXRot() * .18F, -7, 7)));
        pose.translate(0, -.6F * ram / 16, (2.6F * goat.ramExtension(tick) - 1.1F) * ram / 16);
        pose.translate(0, -17 / 16F, -7 / 16F);
        model.part(MANE, 0, 17.5F, 8, 10, 8, 8);
        model.part(HEAD, 0, 18.5F, 13.5F, 8, 7, 9);
        model.part(MUZZLE, 0, 16.2F, 19, 6, 4, 7);
        model.part(JAW, 0, 13.5F, 18.8F, 5, 2, 7);
        for (int side = -1; side <= 1; side += 2) {
            pose.pushPose();
            pose.translate(side * 4.95F / 16, 19.2F / 16, 13 / 16F);
            pose.mulPose(Axis.ZP.rotation(-side * 1.08F));
            model.part(side < 0 ? TUFT.mirrorX() : TUFT, 0, .3F, 0, 3, 4, 4);
            pose.popPose();
            model.part(side < 0 ? HORN_BASE.mirrorX() : HORN_BASE, side * 3.55F, 21.9F, 12.5F, 3, 5, 5);
            pose.pushPose();
            pose.translate(side * 4.9F / 16F, 24.8F / 16, 9 / 16F);
            pose.mulPose(Axis.XP.rotation(-.42F));
            model.part(side < 0 ? HORN_MID.mirrorX() : HORN_MID, 0, 0, 0, 3, 6, 6);
            pose.popPose();
            // The horn arcs back over the shoulder and hooks down at its narrow end.
            var point = side < 0 ? HORN_TIP.mirrorX() : HORN_TIP;
            pose.pushPose();
            pose.translate(side * 5.8F / 16, 26.2F / 16F, 4.8F / 16);
            pose.mulPose(Axis.XP.rotation(-1.45F));
            model.part(point, 0, 0, 0, 2, 5, 4);
            pose.popPose();
            pose.pushPose();
            pose.translate(side * 6.4F / 16, 24.2F / 16F, 1.9F / 16);
            pose.mulPose(Axis.XP.rotation(-2.68F));
            model.part(point, 0, 0, 0, 2, 5, 4);
            pose.popPose();
            // The outer corner of the amber iris is shared by the two views of the horizontal pupil.
            model.part(side < 0 ? EYE.mirrorX() : EYE, side * 3.29F, 19.35F, 17.22F, 2, 1, 2);
        }
        pose.popPose();
        pose.popPose();
    }
}
