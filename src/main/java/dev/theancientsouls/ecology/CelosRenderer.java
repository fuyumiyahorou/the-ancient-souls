package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

/** Small amethyst fittings that inherit the vanilla phantom's head, body and tail joints. */
final class CelosRenderer {
    private static final MobCuboid.Skin CIRCLET = MobCuboid.skin(
        "celos/circlet_front", "celos/circlet_side", "celos/circlet_top", "celos/circlet_under");
    private static final MobCuboid.Skin CROWN = MobCuboid.skin(
        "celos/crown_face", "celos/crown_flank", "celos/crown_cap", "celos/crown_root");
    private static final MobCuboid.Skin PRONG = MobCuboid.skin(
        "celos/prong_face", "celos/prong_flank", "celos/prong_cap");
    private static final MobCuboid.Skin SPINE = MobCuboid.skin(
        "celos/spine_face", "celos/spine_flank", "celos/spine_cap", "celos/spine_root");
    private static final MobCuboid.Skin SPINE_SMALL = MobCuboid.skin(
        "celos/spine_small_face", "celos/spine_small_flank", "celos/spine_small_cap");
    private static final MobCuboid.Skin SPINE_TIP = MobCuboid.skin(
        "celos/spine_tip_face", "celos/spine_tip_flank", "celos/spine_tip_cap");
    private static final MobCuboid.Skin TAIL_SAIL = MobCuboid.skin(
        "celos/tail_sail_face", "celos/tail_sail_flank", "celos/tail_sail_top", "celos/tail_sail_under");
    private static final MobCuboid.Skin FLUKE = MobCuboid.skin(
        "celos/fluke_face", "celos/fluke_flank", "celos/fluke_top", "celos/fluke_under");
    private static final MobCuboid.Skin BROW = MobCuboid.skin(
        "celos/brow_face", "celos/brow_side", "celos/brow_top", "celos/brow_under");
    private static final MobCuboid.Skin CHEEK = MobCuboid.skin(
        "celos/cheek_face", "celos/cheek_side", "celos/cheek_top", "celos/cheek_under");
    private static final MobCuboid.Skin WING_ROOT = MobCuboid.skin(
        "celos/wing_root_face", "celos/wing_root_side", "celos/wing_root_top", "celos/wing_root_under");
    private static final MobCuboid.Skin WING_TIP = MobCuboid.skin(
        "celos/wing_tip_face", "celos/wing_tip_side", "celos/wing_tip_top", "celos/wing_tip_under");

    private CelosRenderer() {}

    private static void box(PoseStack pose, VertexConsumer out, MobCuboid.Skin skin, int light, int overlay,
                            float x, float y, float z, int width, int height, int depth) {
        MobCuboid.draw(pose, out, skin, light, overlay, -1, x, -y, -z, width, height, depth);
    }

    /** The caller applies the original part pose and cancels the size-four Phantom's 1.6 scale. */
    static void draw(GuardianAdornment.Part part, PoseStack pose, VertexConsumer out,
                     int light, int overlay, float age) {
        pose.pushPose();
        pose.mulPose(Axis.XP.rotationDegrees(180));
        switch (part) {
            case HEAD -> {
                // Head box after vanilla scale: X -6.4..4.8, Y -3.2..1.6, Z -8..0.
                // The crown stays above its top and behind the eyes.
                box(pose, out, CIRCLET, light, overlay, -.8F, -3.54F, -4.32F, 8, 1, 2);
                pose.pushPose();
                pose.translate(-.8F / 16, 3.71F / 16, 4.28F / 16);
                pose.mulPose(Axis.XP.rotationDegrees(-22));
                box(pose, out, CROWN, light, overlay, 0, -1.12F, 0, 3, 3, 3);
                pose.popPose();
                box(pose, out, PRONG, light, overlay, -3.98F, -4.62F, -3.89F, 1, 2, 3);
                box(pose, out, PRONG.mirrorX(), light, overlay, 2.38F, -4.62F, -3.89F, 1, 2, 3);
                // The eye glow is on the front of the vanilla head. Brows sit just
                // above it, while cheek facets stay on the side behind that plane.
                box(pose, out, BROW, light, overlay, -4.2F, -3.17F, -7.68F, 3, 1, 2);
                box(pose, out, BROW.mirrorX(), light, overlay, 2.6F, -3.17F, -7.68F, 3, 1, 2);
                box(pose, out, CHEEK, light, overlay, -6.5F, .4F, -5.2F, 1, 2, 3);
                box(pose, out, CHEEK.mirrorX(), light, overlay, 4.9F, .4F, -5.2F, 1, 2, 3);
            }
            case BODY -> {
                // Body top is Y=-3.2 after the same scale. Each vane's root enters
                // the body by a fraction of a pixel; its upper silhouette stays clear.
                box(pose, out, SPINE_SMALL, light, overlay, -.8F, -3.92F, -10.32F, 2, 2, 5);
                box(pose, out, SPINE, light, overlay, -.8F, -4.41F, -6F, 3, 3, 4);
                box(pose, out, SPINE_TIP, light, overlay, -.8F, -6.55F, -5.28F, 1, 2, 2);
                box(pose, out, SPINE_SMALL, light, overlay, -.8F, -3.93F, -1.76F, 2, 2, 5);
            }
            case TAIL_BASE -> {
                // Tail base after scale: X -3.2..1.6, Y 0..3.2, Z 0..9.6.
                box(pose, out, TAIL_SAIL, light, overlay, -.8F, -.9F, 4.5F, 2, 3, 5);
            }
            case TAIL_TIP -> {
                // The two split crystal flukes grow outward from the narrow vanilla tip.
                box(pose, out, FLUKE, light, overlay, -3F, .8F, 6.1F, 4, 2, 5);
                box(pose, out, FLUKE.mirrorX(), light, overlay, 1.4F, .8F, 6.1F, 4, 2, 5);
            }
            case LEFT_WING_BASE -> box(pose, out, WING_ROOT, light, overlay,
                4.43F, .09F, -.21F, 6, 2, 4);
            case RIGHT_WING_BASE -> box(pose, out, WING_ROOT.mirrorX(), light, overlay,
                -4.43F, .09F, -.21F, 6, 2, 4);
            case LEFT_WING_TIP -> box(pose, out, WING_TIP, light, overlay,
                9.12F, .48F, -.19F, 5, 2, 2);
            case RIGHT_WING_TIP -> box(pose, out, WING_TIP.mirrorX(), light, overlay,
                -9.12F, .48F, -.19F, 5, 2, 2);
            default -> { }
        }
        pose.popPose();
    }
}
