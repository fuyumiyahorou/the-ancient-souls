package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;

/** Paired rigid bat wings for the redcrag drake. Coordinates are model pixels above ground. */
final class RedcragWingRenderer {
    private static final MobCuboid.Skin INNER = MobCuboid.skin(
        "redcrag_drake/wing_inner_front", "redcrag_drake/wing_inner_side",
        "redcrag_drake/wing_inner_top", "redcrag_drake/wing_inner_under");
    private static final MobCuboid.Skin OUTER = MobCuboid.skin(
        "redcrag_drake/wing_outer_front", "redcrag_drake/wing_outer_side",
        "redcrag_drake/wing_outer_top", "redcrag_drake/wing_outer_under");
    private static final MobCuboid.Skin LOBE = MobCuboid.skin(
        "redcrag_drake/wing_lobe_edge", "redcrag_drake/wing_lobe_side",
        "redcrag_drake/wing_lobe_top", "redcrag_drake/wing_lobe_under");
    private static final MobCuboid.Skin FINGER = MobCuboid.skin(
        "redcrag_drake/wing_finger_edge", "redcrag_drake/wing_finger_side",
        "redcrag_drake/wing_finger_top", "redcrag_drake/wing_finger_under");
    private static final MobCuboid.Skin WEB = MobCuboid.skin(
        "redcrag_drake/wing_web_edge", "redcrag_drake/wing_web_side",
        "redcrag_drake/wing_web_top", "redcrag_drake/wing_web_under");
    private static final MobCuboid.Skin ROOT_BONE = MobCuboid.skin(
        "redcrag_drake/wing_root_bone_front", "redcrag_drake/wing_root_bone_side",
        "redcrag_drake/wing_root_bone_top");
    private static final MobCuboid.Skin OUTER_BONE = MobCuboid.skin(
        "redcrag_drake/wing_outer_bone_front", "redcrag_drake/wing_outer_bone_side",
        "redcrag_drake/wing_outer_bone_top");
    private static final MobCuboid.Skin RIB = MobCuboid.skin(
        "redcrag_drake/wing_rib_front", "redcrag_drake/wing_rib_side",
        "redcrag_drake/wing_rib_top");

    private RedcragWingRenderer() {}

    static void render(PoseStack pose, MobCuboid model, float age, float stride, float spread, boolean deep,
                       RedcragDrakeRenderer.Flight flight) {
        float open = Mth.clamp(spread, 0, 1);
        float step = Mth.clamp(stride, 0, 1);
        float air = flight.amount(), dive = flight.dive();
        float stroke = Mth.cos(flight.beat()), lag = Mth.sin(flight.beat());
        for (int side = -1; side <= 1; side += 2) {
            // At rest the shoulder and elbow lift the folded outline over the back.
            float breath = Mth.sin(age * .12F + side * .5F) * (.022F + open * .032F);
            float walk = Mth.sin(age * .55F + side) * step * .035F;
            float shoulderSweep = (1 - open) * (deep ? .94F : .88F) + open * .08F;
            float shoulderLift = (1 - open) * (deep ? .44F : .39F) + open * .76F + breath + walk;
            float twist = -.23F - open * .55F;
            float elbowSweep = (1 - open) * .87F + open * .13F;
            float elbowLift = (1 - open) * -.34F - open * .82F + breath * .55F;
            if (air > 0) {
                // The inner wing shortens in a bank. Both elbows trail the shoulders, folding on recovery.
                float inside = Math.max(0, -side * flight.turn());
                float recovery = (1 - lag) * .5F;
                shoulderSweep = Mth.lerp(air, shoulderSweep,
                        Mth.lerp(dive, .08F + recovery * .16F + inside * .24F, .69F));
                shoulderLift = Mth.lerp(air, shoulderLift,
                        Mth.lerp(dive, .16F + stroke * (.55F - inside * .12F), .38F));
                // Lift the long trailing lobes over the rump without sweeping them across the spines.
                twist = Mth.lerp(air, twist, Mth.lerp(dive, -.14F - lag * .23F, .15F));
                elbowSweep = Mth.lerp(air, elbowSweep,
                        Mth.lerp(dive, .09F + recovery * .36F + inside * .27F, .56F));
                elbowLift = Mth.lerp(air, elbowLift,
                        Mth.lerp(dive, -.17F + lag * .38F - stroke * .08F, -.27F));
            }
            pose.pushPose();
            pose.translate(side * 6.5F / 16F, 20F / 16F, 5F / 16F);
            pose.mulPose(Axis.YP.rotation(side * shoulderSweep));
            pose.mulPose(Axis.ZP.rotation(side * shoulderLift));
            pose.mulPose(Axis.XP.rotation(twist));

            // The thin lobes sit just below the broad membrane; their overlap cannot flicker.
            model.part(side < 0 ? INNER.mirrorX() : INNER, side * 6, -1, -2, 12, 1, 8);
            model.part(side < 0 ? LOBE.mirrorX() : LOBE, side * 3.5F, -1.25F, -6.5F, 5, 1, 4);
            model.part(side < 0 ? LOBE.mirrorX() : LOBE, side * 8.5F, -1.38F, -6.5F, 5, 1, 5);
            model.part(side < 0 ? ROOT_BONE.mirrorX() : ROOT_BONE, side * 5.65F, .25F, .75F, 11, 2, 2);
            for (int rib = 0; rib < 2; rib++)
                model.part(side < 0 ? RIB.mirrorX() : RIB, side * (rib == 0 ? 4 : 9), -.125F, -2, 1, 1, 6);

            pose.translate(side * 11F / 16F, 0, -1F / 16F);
            pose.mulPose(Axis.YP.rotation(side * elbowSweep));
            pose.mulPose(Axis.ZP.rotation(side * elbowLift));
            model.part(side < 0 ? OUTER.mirrorX() : OUTER, side * 6.5F, -1, -2, 13, 1, 8);
            model.part(side < 0 ? LOBE.mirrorX() : LOBE, side * 4, -1.25F, -7, 7, 1, 5);
            model.part(side < 0 ? LOBE.mirrorX() : LOBE, side * 10.2F, -1.32F, -6.7F, 6, 1, 4);
            model.part(side < 0 ? OUTER_BONE.mirrorX() : OUTER_BONE, side * 6.15F, .25F, .75F, 12, 2, 2);
            for (int rib = 0; rib < 2; rib++)
                model.part(side < 0 ? RIB.mirrorX() : RIB, side * (rib == 0 ? 4 : 10), -.125F, -2, 1, 1, 6);

            // Stagger the trailing edge into a scallop beneath each supporting digit.
            model.part(side < 0 ? WEB.mirrorX() : WEB, side * 14.75F, -1.6F, -.25F, 5, 1, 3);
            model.part(side < 0 ? WEB.mirrorX() : WEB, side * 13.75F, -1.6F, -4.25F, 4, 1, 3);
            model.part(side < 0 ? LOBE.mirrorX() : LOBE, side * 4.5F, -1.56F, -10, 4, 1, 5);
            model.part(side < 0 ? RIB.mirrorX() : RIB, side * 4.15F, -.87F, -9.25F, 1, 1, 9);
            model.part(side < 0 ? RIB.mirrorX() : RIB, side * 10.1F, -.91F, -7.85F, 1, 1, 7);
            // Unequal tips form a bat-wing edge, with the forward digit reaching furthest.
            model.part(side < 0 ? FINGER.mirrorX() : FINGER, side * 16, -1.4F, 1.5F, 7, 1, 2);
            model.part(side < 0 ? FINGER.mirrorX() : FINGER, side * 15.5F, -1.4F, -2, 6, 1, 2);
            model.part(side < 0 ? FINGER.mirrorX() : FINGER, side * 14.5F, -1.4F, -6.5F, 4, 1, 2);
            pose.popPose();
        }
    }
}
