package dev.theancientsouls.ecology;

import com.mojang.math.Axis;
import net.minecraft.util.Mth;

import static dev.theancientsouls.ecology.AdultDrakeRenderer.*;
import static dev.theancientsouls.ecology.MobCuboid.skin;

/** Three independently pitched spars per wing. Each segment starts at the previous spar's endpoint. */
final class AdultDrakeWingRenderer {
    private static final MobCuboid.Skin SAIL = skin("redcrag_drake/wing_inner_front",
            "redcrag_drake/wing_inner_side", "redcrag_drake/adult_sail", "redcrag_drake/adult_sail_under");
    private static final MobCuboid.Skin RIB = skin("redcrag_drake/wing_outer_bone_side");
    private static final MobCuboid.Skin FOLD = skin("redcrag_drake/adult_sail_under",
            "redcrag_drake/adult_sail_under", "redcrag_drake/adult_sail");
    private static final MobCuboid.Skin SPAR = skin("redcrag_drake/limb_tail_middle_side",
            "redcrag_drake/limb_tail_middle_front", "redcrag_drake/limb_tail_middle_top");
    private static final int[] LENGTH = {29, 32, 33};
    private static final int[][] CHORD = {{10, 17, 22, 23, 20}, {21, 28, 33, 31, 27}, {27, 24, 19, 14, 8}};
    private static final float[] REST_SWEEP = {1.12F, 1.28F, 1.53F};
    private static final float[] REST_LIFT = {.66F, -.1F, -.62F};
    private static final float[] REST_TWIST = {-1.93F, -1.72F, -1.58F};
    private static final float[] FLIGHT_SWEEP = {.24F, -.21F, .34F};
    private static final float[] DIVE_SWEEP = {.86F, 1.14F, 1.43F};
    private static final float[] DIVE_LIFT = {.46F, .08F, -.19F};

    private AdultDrakeWingRenderer() {}

    static void render(AdultDrakeRenderer r) {
        for (int side = -1; side <= 1; side += 2) {
            r.pose.pushPose();
            r.move(side * 12.5F, 38, 12);
            float inside = Math.max(0, -side * r.turn);
            float lastSweep = 0, lastLift = 0, lastTwist = 0;
            float flare = Math.max(r.fire, r.bite * .62F);
            for (int i = 0; i < LENGTH.length; ++i) {
                // Tip lags the wrist, opening on the power stroke and feathering on recovery.
                float phase = r.beat - i * .39F;
                float lag = Mth.sin(phase);
                float recovery = (1 - lag) * .5F;
                float breathe = Mth.sin(r.age * .082F + i * .4F) * .022F;
                float sway = Mth.cos(r.walk * 2 + i) * .024F * r.stride;
                float groundSweep = REST_SWEEP[i] - flare * (.37F + i * .09F);
                float groundLift = REST_LIFT[i] + breathe + sway + flare * (.14F + .13F * i);
                float groundTwist = REST_TWIST[i] + flare * .62F;
                float spread = FLIGHT_SWEEP[i] + recovery * .18F + inside * (.15F + i * .11F);
                float beat = .26F - i * .035F + Mth.cos(phase) * (.47F + .045F * i - inside * .21F);
                float sweep = Mth.lerp(r.air, groundSweep, Mth.lerp(r.dive, spread, DIVE_SWEEP[i]));
                float lift = Mth.lerp(r.air, groundLift, Mth.lerp(r.dive, beat, DIVE_LIFT[i]));
                float twist = Mth.lerp(r.air, groundTwist, Mth.lerp(r.dive, -.17F - lag * .25F, -1.35F));

                // A pleat fans out between adjacent ribs. Its leaves rotate without changing UV density.
                if (i > 0) for (int j = 1; j <= 4; ++j) {
                    float t = j * .2F;
                    r.pose.pushPose();
                    orient(r, side, Mth.lerp(t, lastSweep, sweep), Mth.lerp(t, lastLift, lift),
                            Mth.lerp(t, lastTwist, twist));
                    r.body.part(mirror(FOLD, side), 0, -.4F - j * .1F, -8, 5, 3, 16);
                    r.pose.popPose();
                }
                lastSweep = sweep;
                lastLift = lift;
                lastTwist = twist;
                r.pose.pushPose();
                orient(r, side, sweep, lift, twist);
                spar(r, side, i);
                r.pose.popPose();
                // Move the next joint in chest space. Twist is about the spar and cannot change its length.
                float run = LENGTH[i] * Mth.cos(lift);
                r.move(side * run * Mth.cos(sweep), LENGTH[i] * Mth.sin(lift), -run * Mth.sin(sweep));
            }
            r.pose.popPose();
        }
    }

    private static void orient(AdultDrakeRenderer r, int side, float sweep, float lift, float twist) {
        r.pose.mulPose(Axis.YP.rotation(side * sweep));
        r.pose.mulPose(Axis.ZP.rotation(side * lift));
        r.pose.mulPose(Axis.XP.rotation(twist));
    }

    private static void spar(AdultDrakeRenderer r, int side, int section) {
        int length = LENGTH[section], thickness = 6 - section;
        r.body.part(mirror(SPAR, side), side * length * .5F, 0, 0, length + 2, thickness, thickness);
        r.body.part(mirror(GOLD, side), 0, 0, 0, 9 - section, thickness + 2, thickness + 2);
        if (section == 1) {
            r.body.part(mirror(SPINE, side), side, .2F, 4, 5, 5, 9);
            r.body.part(mirror(FANG, side), side, -.25F, 9, 3, 3, 5);
        }
        // Stepped trailing edge. The three sails overlap at the hinges and are offset in depth.
        float height = -.58F - section * .22F;
        for (int j = 0; j < 5; ++j) {
            int start = j * length / 5, end = (j + 1) * length / 5;
            int depth = CHORD[section][j];
            float x = side * (start + end) * .5F;
            r.body.part(mirror(SAIL, side), x, height, -depth * .5F, end - start, 1, depth);
            if (j == 1 || j == 3) {
                r.body.part(mirror(RIB, side), x, height + .32F, -depth * .5F, 2, 2, depth + 4);
                r.body.part(mirror(GOLD, side), x, height + .24F, -depth - 2, 2, 2, 4);
            }
        }
        if (section == 2) {
            r.body.part(mirror(SPAR, side), side * 36, 0, 0, 10, 3, 3);
            r.body.part(mirror(FANG, side), side * 42, 0, 0, 5, 2, 2);
            r.body.part(mirror(SAIL, side), side * 36, -.9F, -2.5F, 6, 1, 5);
        }
    }
}
