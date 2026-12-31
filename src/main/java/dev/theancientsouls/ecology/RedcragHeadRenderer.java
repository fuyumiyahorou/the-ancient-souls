package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

/** Head and neck, in model pixels relative to the front of the chest at (0, 17, 11). */
final class RedcragHeadRenderer {
    private static final MobCuboid.Skin NECK = MobCuboid.skin("redcrag_drake/head_neck_front",
        "redcrag_drake/head_neck_side", "redcrag_drake/head_neck_top", "redcrag_drake/head_neck_under");
    private static final MobCuboid.Skin UPPER_NECK = MobCuboid.skin("redcrag_drake/head_upper_neck_front",
        "redcrag_drake/head_upper_neck_side", "redcrag_drake/head_upper_neck_top", "redcrag_drake/head_upper_neck_under");
    private static final MobCuboid.Skin SKULL = MobCuboid.skin("redcrag_drake/head_skull_front",
        "redcrag_drake/head_skull_side", "redcrag_drake/head_skull_top", "redcrag_drake/head_skull_under");
    private static final MobCuboid.Skin DEEP_SKULL = MobCuboid.skin("redcrag_drake/head_deep_skull_front",
        "redcrag_drake/head_deep_skull_side", "redcrag_drake/head_deep_skull_top", "redcrag_drake/head_skull_under");
    private static final MobCuboid.Skin MUZZLE = MobCuboid.skin("redcrag_drake/head_muzzle_front",
        "redcrag_drake/head_muzzle_side", "redcrag_drake/head_muzzle_top", "redcrag_drake/head_muzzle_under");
    private static final MobCuboid.Skin JAW = MobCuboid.skin("redcrag_drake/head_jaw_front",
        "redcrag_drake/head_jaw_side", "redcrag_drake/head_jaw_top", "redcrag_drake/head_jaw_under");
    private static final MobCuboid.Skin JAW_ROOT = MobCuboid.skin("redcrag_drake/head_jaw_root_front",
        "redcrag_drake/head_jaw_root_side", "redcrag_drake/head_jaw_root_top");
    private static final MobCuboid.Skin MOUTH = MobCuboid.skin("redcrag_drake/head_mouth_front",
        "redcrag_drake/head_mouth_side", "redcrag_drake/head_mouth_roof");
    private static final MobCuboid.Skin TONGUE = MobCuboid.skin("redcrag_drake/head_tongue_front",
        "redcrag_drake/head_tongue_side", "redcrag_drake/head_tongue_top");
    private static final MobCuboid.Skin THROAT = MobCuboid.skin("redcrag_drake/head_throat_front",
        "redcrag_drake/head_throat_side", "redcrag_drake/head_throat_top");
    private static final MobCuboid.Skin DEEP_THROAT = MobCuboid.skin("redcrag_drake/head_deep_throat_front",
        "redcrag_drake/head_deep_throat_side", "redcrag_drake/head_deep_throat_top");
    private static final MobCuboid.Skin FIRE_THROAT = MobCuboid.skin("redcrag_drake/head_fire_throat_front",
        "redcrag_drake/head_fire_throat_side", "redcrag_drake/head_fire_throat_top");
    private static final MobCuboid.Skin HORN_BASE = MobCuboid.skin("redcrag_drake/head_horn_base_front",
        "redcrag_drake/head_horn_base_side", "redcrag_drake/head_horn_base_top");
    private static final MobCuboid.Skin HORN_MID = MobCuboid.skin("redcrag_drake/head_horn_mid_front",
        "redcrag_drake/head_horn_mid_side", "redcrag_drake/head_horn_mid_top");
    private static final MobCuboid.Skin HORN_TIP = MobCuboid.skin("redcrag_drake/head_horn_tip_front",
        "redcrag_drake/head_horn_tip_side", "redcrag_drake/head_horn_tip_top");
    private static final MobCuboid.Skin BROW = MobCuboid.skin("redcrag_drake/head_brow_front",
        "redcrag_drake/head_brow_side", "redcrag_drake/head_brow_top");
    private static final MobCuboid.Skin EYE = MobCuboid.skin("redcrag_drake/head_eye_front",
        "redcrag_drake/head_eye_side", "redcrag_drake/head_eye_top");
    private static final MobCuboid.Skin NOSTRIL = MobCuboid.skin("redcrag_drake/head_nostril");
    private static final MobCuboid.Skin TOOTH = MobCuboid.skin("redcrag_drake/head_tooth");

    private RedcragHeadRenderer() {}

    static void render(PoseStack pose, MobCuboid model, MobCuboid glow, float age, float yaw, float pitch,
                       float bite, float fire, boolean deep) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.translate(0, 0, bite * 1.4F / 16);
        pose.mulPose(Axis.XP.rotationDegrees(pitch - fire * 5 + (float) Math.sin(age * .11F) * .7F));

        // Both neck boxes intersect the chest and each other. A changing view angle cannot open a seam.
        model.part(NECK, 0, 1.5F, 3, 10, 9, 8);
        model.part(UPPER_NECK, 0, 5, 9, 8, 8, 9);
        // Swap the visible throat surface while breathing fire; no hidden inner cuboid.
        if (fire > .2F) glow.part(FIRE_THROAT, 0, .25F, 9.5F, 4, 2, 7);
        else model.part(deep ? DEEP_THROAT : THROAT, 0, .25F, 9.5F, 4, 2, 7);

        model.part(deep ? DEEP_SKULL : SKULL, 0, 8, 16, 12, 8, 10);
        model.part(MUZZLE, 0, 5.5F, 20, 10, 5, 9);
        model.part(MOUTH, 0, 2.75F, 20, 8, 1, 8);
        for (int side = -1; side <= 1; side += 2) {
            // Both horns sweep outwards from the crown.
            pose.pushPose();
            pose.translate(side * 5 / 16F, 11 / 16F, 13 / 16F);
            pose.mulPose(Axis.XP.rotation(-.19F));
            pose.translate(-side * 5 / 16F, -11 / 16F, -13 / 16F);
            model.part(side < 0 ? HORN_BASE.mirrorX() : HORN_BASE, side * 5, 11, 13, 4, 4, 6);
            model.part(side < 0 ? HORN_MID.mirrorX() : HORN_MID, side * 7, 13, 9, 3, 5, 5);
            model.part(side < 0 ? HORN_TIP.mirrorX() : HORN_TIP, side * 8, 16, 5.5F, 2, 4, 4);
            pose.popPose();
            model.part(side < 0 ? BROW.mirrorX() : BROW, side * 5.25F, 10.6F, 19.4F, 3, 2, 4);
            glow.part(side < 0 ? EYE.mirrorX() : EYE, side * 6.1F, 8.85F, 20.25F, 1, 2, 2);
            model.part(side < 0 ? BROW.mirrorX() : BROW, side * 4.65F, 10.45F, 20.7F, 3, 2, 2);
            glow.part(side < 0 ? EYE.mirrorX() : EYE, side * 4.9F, 8.95F, 21.1F, 2, 2, 1);
            model.part(NOSTRIL, side * 4.8F, 5.5F, 23, 1, 1, 2);
            model.part(TOOTH, side * 3, 2.2F, 19, 1, 2, 1);
            model.part(TOOTH, side * 3, 2.2F, 23, 1, 2, 1);
        }

        // The lower jaw pivots at the skull, opening downward at the nose without stretching any face.
        pose.pushPose();
        pose.translate(0, 3 / 16F, 12 / 16F);
        pose.mulPose(Axis.XP.rotationDegrees(4 + 23 * Math.max(bite, fire)));
        model.part(JAW_ROOT, 0, -.25F, 1, 9, 5, 7);
        model.part(JAW, 0, -1.5F, 7.5F, 10, 3, 10);
        model.part(TONGUE, 0, .4F, 8, 4, 1, 7);
        for (int side = -1; side <= 1; side += 2) {
            model.part(TOOTH, side * 2.75F, .55F, 9.5F, 1, 2, 1);
        }
        pose.popPose();
        pose.popPose();
    }
}
