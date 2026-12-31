package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import static dev.theancientsouls.ecology.MobCuboid.skin;

/** Icebound iron additions in the local frame of each vanilla biped model part. */
final class IskarRenderer {
    private static final MobCuboid.Skin HELM_RIM = skin("iskar/helm_rim_front", "iskar/helm_rim_end", "iskar/helm_rim_top");
    private static final MobCuboid.Skin HELM_SIDE = skin("iskar/helm_side_end", "iskar/helm_side", "iskar/helm_side_top");
    private static final MobCuboid.Skin CROWN_ROOT = skin("iskar/crown_root_front", "iskar/crown_root_side", "iskar/crown_root_top");
    private static final MobCuboid.Skin CROWN = skin("iskar/crown_front", "iskar/crown_side", "iskar/crown_top");
    private static final MobCuboid.Skin CROWN_TIP = skin("iskar/crown_tip_front", "iskar/crown_tip_side", "iskar/crown_tip_top");
    private static final MobCuboid.Skin TEMPLE = skin("iskar/temple_front", "iskar/temple_side", "iskar/temple_top");
    private static final MobCuboid.Skin COLLAR = skin("iskar/collar_front", "iskar/collar_end", "iskar/collar_top");
    private static final MobCuboid.Skin EMBLEM = skin("iskar/emblem_front", "iskar/emblem_side", "iskar/emblem_top");
    private static final MobCuboid.Skin PAULDRON = skin("iskar/pauldron_front", "iskar/pauldron_side", "iskar/pauldron_top", "iskar/pauldron_under");
    private static final MobCuboid.Skin GUARD = skin("iskar/guard_front", "iskar/guard_side", "iskar/guard_top");
    private static final MobCuboid.Skin FIN = skin("iskar/fin_front", "iskar/fin_side", "iskar/fin_top");
    private static final MobCuboid.Skin CUIRASS = skin("iskar/cuirass_front", "iskar/cuirass_side", "iskar/cuirass_top");
    private static final MobCuboid.Skin MANTLE = skin("iskar/mantle_back", "iskar/mantle_edge", "iskar/mantle_top");
    private static final MobCuboid.Skin BELT = skin("iskar/belt_front", "iskar/belt_side", "iskar/belt_top");
    private static final MobCuboid.Skin BRACER = skin("iskar/bracer_front", "iskar/bracer_side", "iskar/bracer_top");
    private static final MobCuboid.Skin TASSET = skin("iskar/tasset_front", "iskar/tasset_edge", "iskar/tasset_top");

    private IskarRenderer() {}

    static void draw(GuardianAdornment.Part part, PoseStack pose, VertexConsumer out,
                     int light, int overlay, float age) {
        // ModelPart uses -Y for the top and -Z for the face. Flip the UV basis,
        // then counter-flip each center to leave the original geometry in place.
        pose.pushPose();
        pose.mulPose(Axis.XP.rotationDegrees(180));
        switch (part) {
            case HEAD -> head(pose, out, light, overlay);
            case BODY -> body(pose, out, light, overlay);
            case LEFT_ARM -> arm(pose, out, light, overlay, 1);
            case RIGHT_ARM -> arm(pose, out, light, overlay, -1);
            // Split skirts travel with their own knee instead of pinning the stride to the torso.
            case LEFT_LEG, RIGHT_LEG -> box(pose, out, part == GuardianAdornment.Part.LEFT_LEG
                    ? TASSET : TASSET.mirrorX(), light, overlay, 0, 1.18F, -2.61F, 3, 6, 1);
        }
        pose.popPose();
    }

    private static void box(PoseStack pose, VertexConsumer out, MobCuboid.Skin skin, int light, int overlay,
                            float x, float y, float z, int width, int height, int depth) {
        MobCuboid.draw(pose, out, skin, light, overlay, -1, x, -y, -z, width, height, depth);
    }

    private static void head(PoseStack pose, VertexConsumer out, int light, int overlay) {
        // The brows stop above the original eyes. The rim and temple plates sit outside a helmet cube.
        box(pose, out, HELM_RIM, light, overlay, 0, -7.55F, -4.78F, 9, 2, 1);
        box(pose, out, HELM_RIM, light, overlay, 0, -7.55F, 4.78F, 9, 2, 1);
        for (int side = -1; side <= 1; side += 2) {
            box(pose, out, side < 0 ? HELM_SIDE.mirrorX() : HELM_SIDE, light, overlay,
                side * 4.72F, -7.42F, 0, 1, 2, 9);
            box(pose, out, side < 0 ? TEMPLE.mirrorX() : TEMPLE, light, overlay,
                side * 4.87F, -5.12F, -1.5F, 1, 3, 3);
            box(pose, out, side < 0 ? CROWN_TIP.mirrorX() : CROWN_TIP, light, overlay,
                side * 2.85F, -9.82F, -3.13F, 1, 3, 1);
            pose.pushPose();
            pose.translate(side * 4.89F / 16, 7.45F / 16, -1.15F / 16);
            pose.mulPose(Axis.ZP.rotationDegrees(-side * 24));
            box(pose, out, side < 0 ? FIN.mirrorX() : FIN, light, overlay, 0, -1.9F, 0, 2, 5, 2);
            box(pose, out, CROWN_TIP, light, overlay, 0, -5.12F, 0, 1, 3, 1);
            pose.popPose();
        }
        box(pose, out, CROWN_ROOT, light, overlay, 0, -9.1F, -2.28F, 4, 1, 4);
        box(pose, out, CROWN, light, overlay, 0, -11.28F, -2.68F, 2, 4, 2);
    }

    private static void body(PoseStack pose, VertexConsumer out, int light, int overlay) {
        box(pose, out, COLLAR, light, overlay, 0, .38F, -2.93F, 8, 2, 1);
        box(pose, out, COLLAR, light, overlay, 0, .38F, 2.93F, 8, 2, 1);
        box(pose, out, CUIRASS, light, overlay, 0, 4.88F, -2.68F, 8, 7, 1);
        box(pose, out, EMBLEM, light, overlay, 0, 3.45F, -3.47F, 4, 4, 1);
        box(pose, out, MANTLE, light, overlay, 0, 6.38F, 2.68F, 8, 10, 1);
        box(pose, out, BELT, light, overlay, 0, 9.26F, -.32F, 9, 2, 6);
    }

    private static void arm(PoseStack pose, VertexConsumer out, int light, int overlay, int side) {
        MobCuboid.Skin shoulder = side < 0 ? PAULDRON.mirrorX() : PAULDRON;
        MobCuboid.Skin guard = side < 0 ? GUARD.mirrorX() : GUARD;
        // The stray robe extends 3.25 pixels outward from the joint, beyond the skeleton arm.
        box(pose, out, shoulder, light, overlay, side * 1.35F, -1.73F, 0, 5, 2, 5);
        box(pose, out, guard, light, overlay, side * 3.64F, 1.54F, 0, 1, 5, 3);
        box(pose, out, side < 0 ? BRACER.mirrorX() : BRACER, light, overlay,
            side, 6.68F, 0, 5, 2, 5);
        box(pose, out, side < 0 ? CROWN_TIP.mirrorX() : CROWN_TIP, light, overlay,
            side * 3.17F, -3.23F, -.64F, 1, 3, 1);
    }
}
