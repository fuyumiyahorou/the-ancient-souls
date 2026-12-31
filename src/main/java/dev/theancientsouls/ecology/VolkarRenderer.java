package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;
import com.mojang.math.Axis;

/** Local BlazeModel adornments: the original head and orbiting rods keep their own animation. */
final class VolkarRenderer {
    private static final MobCuboid.Skin BROW = MobCuboid.skin(
            "volkar/brow_front", "volkar/brow_side", "volkar/brow_top");
    private static final MobCuboid.Skin CHEEK = MobCuboid.skin(
            "volkar/cheek_front", "volkar/cheek_side", "volkar/cheek_top");
    private static final MobCuboid.Skin NOSE = MobCuboid.skin(
            "volkar/nose_front", "volkar/nose_side", "volkar/nose_top");
    private static final MobCuboid.Skin JAW = MobCuboid.skin(
            "volkar/jaw_front", "volkar/jaw_side", "volkar/jaw_top");
    private static final MobCuboid.Skin HORN = MobCuboid.skin(
            "volkar/horn_front", "volkar/horn_side", "volkar/horn_top");
    private static final MobCuboid.Skin HORN_TIP = MobCuboid.skin(
            "volkar/horn_tip_front", "volkar/horn_tip_side", "volkar/horn_tip_top");
    private static final MobCuboid.Skin CORE = MobCuboid.skin(
            "volkar/core_front", "volkar/core_side", "volkar/core_top", "volkar/core_under");
    private static final MobCuboid.Skin HEART = MobCuboid.skin(
            "volkar/heart_front", "volkar/heart_side", "volkar/heart_top");
    private static final MobCuboid.Skin PLATE = MobCuboid.skin(
            "volkar/plate_front", "volkar/plate_side", "volkar/plate_top", "volkar/plate_under");
    private static final MobCuboid.Skin PLATE_RIM = MobCuboid.skin(
            "volkar/plate_rim_front", "volkar/plate_rim_side", "volkar/plate_rim_top");
    private static final MobCuboid.Skin PLATE_FANG = MobCuboid.skin(
            "volkar/plate_fang_front", "volkar/plate_fang_side", "volkar/plate_fang_top");

    private VolkarRenderer() {}

    static void draw(GuardianAdornment.Part part, PoseStack pose, VertexConsumer out,
                     int light, int overlay, float age) {
        // BlazeModel uses downward Y and forward -Z. MobCuboid's top/front use +Y/+Z.
        pose.pushPose();
        pose.mulPose(Axis.XP.rotationDegrees(180));
        if (part == GuardianAdornment.Part.HEAD) {
            head(pose, out, light, overlay);
        } else if (part == GuardianAdornment.Part.BODY) {
            body(pose, out, light, overlay, age);
        }
        pose.popPose();
    }

    private static void box(PoseStack pose, VertexConsumer out, MobCuboid.Skin skin,
                            int light, int overlay, float x, float y, float z, int w, int h, int d) {
        MobCuboid.draw(pose, out, skin, light, overlay, -1, x, -y, -z, w, h, d);
    }

    private static void head(PoseStack pose, VertexConsumer out, int light, int overlay) {
        // The inset rear faces sit inside the vanilla head. All visible faces clear its surface.
        box(pose, out, BROW, light, overlay, 0, -3.27f, -4.17f, 7, 1, 1);
        for (int side = -1; side <= 1; side += 2) {
            box(pose, out, side < 0 ? CHEEK.mirrorX() : CHEEK, light, overlay,
                    side * 4.16f, .68f, -3.43f, 1, 3, 2);
            box(pose, out, side < 0 ? HORN.mirrorX() : HORN, light, overlay,
                    side * 2.79f, -4.71f, -1.72f, 2, 2, 2);
            box(pose, out, HORN_TIP, light, overlay,
                    side * 3.08f, -5.98f, -1.45f, 1, 1, 1);
        }
        // The former nose ridge is now a short clasp on the brow. Keep the face clear.
        box(pose, out, NOSE, light, overlay, 0, -2.92f, -4.49f, 2, 1, 1);
        box(pose, out, JAW, light, overlay, 0, 3.38f, -4.13f, 5, 1, 1);
    }

    private static void body(PoseStack pose, VertexConsumer out, int light, int overlay, float age) {
        // A taller furnace sits inside the lower orbit. Keep it shallow for the passing rods.
        box(pose, out, CORE, light, overlay, 0, 8.91f, 0, 6, 9, 4);
        box(pose, out, HEART, light, overlay, 0, 8.76f, -2.34f, 4, 5, 1);
        // Four separate plates travel beyond the radius-nine outer rods.
        for (int i = 0; i < 4; i++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotation(-Mth.PI * .25f - age * .028f - i * Mth.HALF_PI));
            float bob = Mth.sin(age * .12f + i * Mth.HALF_PI) * .35f;
            box(pose, out, PLATE, light, overlay, 0, 8.65f + bob, -12.2f, 7, 7, 2);
            box(pose, out, PLATE_RIM, light, overlay, 0, 5.32f + bob, -12.48f, 8, 2, 2);
            box(pose, out, PLATE_FANG, light, overlay, 0, 13.6f + bob, -12.5f, 3, 4, 2);
            pose.popPose();
        }
    }
}
