package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;

/** Four articulated limbs and a jointed tail, in model pixels from the ground at the body center. */
final class RedcragLimbRenderer {
    private static final MobCuboid.Skin FORE = MobCuboid.skin(
        "redcrag_drake/limb_fore_front", "redcrag_drake/limb_fore_side",
        "redcrag_drake/limb_fore_top", "redcrag_drake/limb_fore_under");
    private static final MobCuboid.Skin HAUNCH = MobCuboid.skin(
        "redcrag_drake/limb_haunch_front", "redcrag_drake/limb_haunch_side",
        "redcrag_drake/limb_haunch_top", "redcrag_drake/limb_haunch_under");
    private static final MobCuboid.Skin KNEE = MobCuboid.skin(
        "redcrag_drake/limb_knee_front", "redcrag_drake/limb_knee_side", "redcrag_drake/limb_knee_top");
    private static final MobCuboid.Skin SHIN = MobCuboid.skin(
        "redcrag_drake/limb_shin_front", "redcrag_drake/limb_shin_side",
        "redcrag_drake/limb_shin_top", "redcrag_drake/limb_shin_under");
    private static final MobCuboid.Skin FOOT = MobCuboid.skin(
        "redcrag_drake/limb_foot_front", "redcrag_drake/limb_foot_side",
        "redcrag_drake/limb_foot_top", "redcrag_drake/limb_foot_sole");
    private static final MobCuboid.Skin CLAW = MobCuboid.skin(
        "redcrag_drake/limb_claw_front", "redcrag_drake/limb_claw_side", "redcrag_drake/limb_claw_top");
    private static final MobCuboid.Skin[] TAIL = {
        MobCuboid.skin("redcrag_drake/limb_tail_root_front", "redcrag_drake/limb_tail_root_side",
            "redcrag_drake/limb_tail_root_top", "redcrag_drake/limb_tail_root_under"),
        MobCuboid.skin("redcrag_drake/limb_tail_heavy_front", "redcrag_drake/limb_tail_heavy_side",
            "redcrag_drake/limb_tail_heavy_top", "redcrag_drake/limb_tail_heavy_under"),
        MobCuboid.skin("redcrag_drake/limb_tail_middle_front", "redcrag_drake/limb_tail_middle_side",
            "redcrag_drake/limb_tail_middle_top", "redcrag_drake/limb_tail_middle_under"),
        MobCuboid.skin("redcrag_drake/limb_tail_tip_front", "redcrag_drake/limb_tail_tip_side",
            "redcrag_drake/limb_tail_tip_top", "redcrag_drake/limb_tail_tip_under")
    };
    private static final MobCuboid.Skin RIDGE = MobCuboid.skin(
        "redcrag_drake/limb_ridge_edge", "redcrag_drake/limb_ridge_side", "redcrag_drake/limb_ridge_top");
    private static final MobCuboid.Skin DEEP_RIDGE = MobCuboid.skin(
        "redcrag_drake/limb_deep_ridge_edge", "redcrag_drake/limb_deep_ridge_side", "redcrag_drake/limb_deep_ridge_top");
    private static final int[] TAIL_WIDTH = {12, 9, 6, 3};
    private static final int[] TAIL_HEIGHT = {8, 7, 5, 3};
    private static final int[] RIDGE_WIDTH = {6, 5, 4, 2};

    private RedcragLimbRenderer() {}

    static void render(PoseStack pose, MobCuboid model, float age, float phase, float stride, float bob,
                       boolean deep, RedcragDrakeRenderer.Flight flight) {
        float walk = Mth.clamp(stride, 0, 1);
        for (int side = -1; side <= 1; side += 2) {
            leg(pose, model, side, true, phase, walk, flight);
            leg(pose, model, side, false, phase, walk, flight);
        }
        tail(pose, model, age, walk, bob, deep, flight);
    }

    private static void leg(PoseStack pose, MobCuboid model, int side, boolean front, float phase, float stride,
                            RedcragDrakeRenderer.Flight flight) {
        // Diagonal pairs alternate; the lower joint counterturns so the broad sole stays near level.
        float gait = phase + (front ? 0 : Mth.PI) + (side < 0 ? Mth.PI : 0);
        float swing = Mth.sin(gait) * stride;
        float upper = swing * (front ? .32F : .27F);
        float bend = -upper * .84F + Math.max(0, swing) * .06F;
        float lower = upper + bend;
        float upperLength = front ? 6 : 5.5F;
        float footDistance = front ? 7.5F : 7;
        // Support either the sole or the forward claws after joint rotation; never sink a toe.
        float sin = Mth.sin(lower), cos = Mth.cos(lower);
        float sole = (footDistance + 1.5F) * cos + 3.5F * Math.abs(sin) + 1.2F * sin;
        float claws = (footDistance + 1.4F) * cos + 1.5F * Math.abs(sin) + 5.2F * sin;
        float rootHeight = upperLength * Mth.cos(upper) + Math.max(sole, claws)
            + Math.max(0, swing) * .55F;
        float air = flight.amount();
        if (air > 0) {
            // Keep the shoulders and hips seated as ground support gives way to a trailing shin.
            float trail = Mth.sin(flight.beat() - (front ? .6F : 1.3F)) * .055F * (1 - flight.dive());
            rootHeight = Mth.lerp(air, rootHeight, front ? 15 : 14);
            float tuck = .12F * Math.max(0, -side * flight.turn());
            float thigh = front ? .4F + .21F * flight.dive() : .89F + .06F * flight.dive();
            float knee = front ? .8F + .1F * flight.dive() : .65F + .02F * flight.dive();
            upper = Mth.lerp(air, upper, thigh + tuck + trail);
            bend = Mth.lerp(air, bend, knee - trail * .5F);
        }
        float x = side * (front ? 7 : 6);
        float z = front ? 8 : -9;

        pose.pushPose();
        pose.translate(x / 16, rootHeight / 16, z / 16);
        pose.mulPose(Axis.XP.rotation(upper));
        var upperSkin = front ? FORE : HAUNCH;
        model.part(side < 0 ? upperSkin.mirrorX() : upperSkin,
            side * 2.5F, -3, 0, front ? 6 : 7, 7, front ? 7 : 6);
        pose.translate(side * 3.5F / 16, -upperLength / 16, 0);
        pose.mulPose(Axis.XP.rotation(bend));
        model.part(side < 0 ? KNEE.mirrorX() : KNEE, side * .25F, 0, .25F, 5, 4, 6);
        model.part(side < 0 ? SHIN.mirrorX() : SHIN, side, front ? -3.5F : -3.25F,
            0, 5, front ? 8 : 7, 5);
        if (air > 0) {
            // The foreclaws curl under the breast while the rear toes point back along the tail.
            pose.translate(0, -footDistance / 16, 0);
            pose.mulPose(Axis.XP.rotation(air * (front ? -1.05F : 1.1F)));
            pose.translate(0, footDistance / 16, 0);
        }
        model.part(side < 0 ? FOOT.mirrorX() : FOOT, side, -footDistance, 1.2F, 7, 3, 7);
        for (int toe = -1; toe <= 1; toe++) {
            model.part(side < 0 ? CLAW.mirrorX() : CLAW,
                side + toe * 2.2F, -footDistance - .4F, 5.2F, 2, 2, 3);
        }
        pose.popPose();
    }

    private static void tail(PoseStack pose, MobCuboid model, float age, float stride, float bob,
                             boolean deep, RedcragDrakeRenderer.Flight flight) {
        pose.pushPose();
        pose.translate(0, (14 + bob) / 16, -13.0 / 16);
        for (int i = 0; i < TAIL.length; i++) {
            float wave = Mth.sin(age * .12F - i * .68F);
            float yaw = wave * (.025F + stride * (deep ? .085F : .11F));
            float pitch = -.028F + Mth.sin(age * .09F - i * .53F) * stride * .025F;
            if (flight.amount() > 0) {
                // Pass the wing beat down the chain, straightening the tail into the dive.
                float flutter = Mth.sin(flight.beat() - 1.2F - i * .62F);
                yaw = Mth.lerp(flight.amount(), yaw, flight.turn() * .105F + wave * .044F * (1 - flight.dive()));
                pitch = Mth.lerp(flight.amount(), pitch, Mth.lerp(flight.dive(), -.038F + flutter * .045F, -.012F));
            }
            pose.mulPose(Axis.YP.rotation(yaw));
            pose.mulPose(Axis.XP.rotation(pitch));
            int height = TAIL_HEIGHT[i];
            model.part(TAIL[i], 0, 0, -4.5F, TAIL_WIDTH[i], height, 10);
            model.part(deep ? DEEP_RIDGE : RIDGE, 0, height * .5F + .45F,
                -4.5F, RIDGE_WIDTH[i], 2, 6);
            pose.translate(0, 0, -.5);
        }
        pose.popPose();
    }
}
