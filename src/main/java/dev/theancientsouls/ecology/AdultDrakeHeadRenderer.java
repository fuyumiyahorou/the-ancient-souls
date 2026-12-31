package dev.theancientsouls.ecology;

import com.mojang.math.Axis;
import net.minecraft.util.Mth;

import static dev.theancientsouls.ecology.AdultDrakeRenderer.*;
import static dev.theancientsouls.ecology.MobCuboid.skin;

final class AdultDrakeHeadRenderer {
    private static final MobCuboid.Skin NECK = skin("redcrag_drake/limb_tail_root_front",
            "redcrag_drake/head_neck_side", "redcrag_drake/mantle", "redcrag_drake/breast");
    private static final MobCuboid.Skin SKULL = skin("redcrag_drake/adult_mask",
            "redcrag_drake/adult_cheek", "redcrag_drake/mantle", "redcrag_drake/sternum");
    private static final MobCuboid.Skin SNOUT = skin("redcrag_drake/adult_mask",
            "redcrag_drake/head_muzzle_side", "redcrag_drake/saddle", "redcrag_drake/waist");
    private static final MobCuboid.Skin BROW = skin("redcrag_drake/head_brow_front",
            "redcrag_drake/head_brow_side", "redcrag_drake/head_brow_top");
    private static final MobCuboid.Skin IRIS = skin("redcrag_drake/adult_iris");
    private static final MobCuboid.Skin DARK = skin("redcrag_drake/head_nostril");
    private static final MobCuboid.Skin PALATE = skin("redcrag_drake/head_mouth_front",
            "redcrag_drake/head_mouth_side", "redcrag_drake/adult_sail_under");
    private static final MobCuboid.Skin TONGUE = skin("redcrag_drake/head_tongue_front",
            "redcrag_drake/head_tongue_side", "redcrag_drake/adult_cinder");

    private AdultDrakeHeadRenderer() {}

    static void render(AdultDrakeRenderer r, float look, float pitch) {
        r.pose.pushPose();
        r.move(0, 31, 17);
        r.pose.mulPose(Axis.ZP.rotation(-r.turn * r.air * .19F));
        r.pose.mulPose(Axis.YP.rotationDegrees(look * .36F));
        // A raised S-curve at rest. Lower and extend the neck before the jaws close.
        float reach = Math.max(r.air, Math.max(r.fire * .58F, r.bite * .88F));
        float sway = Mth.sin(r.age * .082F - .6F) * 1.15F;
        float root = Mth.lerp(reach, -38, -13) + sway;
        float middle = Mth.lerp(reach, -22, -7) + pitch * .22F;
        float throat = Mth.lerp(reach, -2, 4) + pitch * .32F;
        r.pose.mulPose(Axis.XP.rotationDegrees(root));
        r.body.part(NECK, 0, 0, 6, 18, 16, 16);
        r.crest(0, 8, 8, -.64F, 6, 4);
        r.move(0, 0, 13);
        r.pose.mulPose(Axis.XP.rotationDegrees(middle - root));
        r.body.part(NECK, 0, 0, 5, 15, 14, 15);
        r.crest(0, 7, 5, -.77F, 5, 4);
        r.move(0, 0, 11.5F);
        r.pose.mulPose(Axis.XP.rotationDegrees(throat - middle));
        r.body.part(NECK, 0, 0, 4, 11, 10, 14);
        (r.fire > .18F ? r.glow : r.body).part(r.fire > .18F || r.deep ? CINDER : GOLD,
                0, -4.7F, 3.5F, 8, 3, 13);
        r.move(0, 0, 9);
        r.pose.mulPose(Axis.XP.rotationDegrees(-throat));
        r.pose.mulPose(Axis.YP.rotationDegrees(look * .64F));
        float nod = pitch * (1 - .54F * r.air) + r.bite * 11 + r.fire * 3 + 2 + sway;
        r.pose.mulPose(Axis.XP.rotationDegrees(nod));
        skull(r);
        r.pose.popPose();
    }

    private static void skull(AdultDrakeRenderer r) {
        r.body.part(SKULL, 0, 1, 5, 17, 10, 17);
        r.body.part(SNOUT, 0, -.7F, 18, 12, 6, 15);
        r.body.part(SCALE, 0, 2.3F, 15, 8, 4, 13);
        r.body.part(SPINE, 0, 4.3F, 19, 4, 3, 7);
        r.body.part(GOLD, 0, 6, 18, 2, 3, 4);
        r.body.part(PALATE, 0, -3.85F, 19, 11, 1, 12);
        r.crest(0, 6, 5, -.86F, 4, 4);
        for (int side = -1; side <= 1; side += 2) {
            crown(r, side);
            r.body.part(mirror(DARK, side), side * 4.55F, 1.75F, 24, 2, 2, 4);
            r.body.part(mirror(FANG, side), side * 5.2F, -5.3F, 22, 2, 5, 3);
            r.body.part(mirror(FANG, side), side * 4.9F, -4.8F, 17, 2, 4, 2);
        }
        float open = Math.max(r.bite, r.fire);
        r.pose.pushPose();
        r.move(0, -3, 7);
        r.pose.mulPose(Axis.XP.rotationDegrees(3 + open * 28));
        r.body.part(SKULL, 0, -1, 1, 13, 6, 12);
        r.body.part(SNOUT, 0, -3.1F, 11, 11, 4, 15);
        r.body.part(TONGUE, 0, -1.0F, 10, 7, 1, 12);
        for (int side = -1; side <= 1; side += 2) {
            r.body.part(mirror(FANG, side), side * 4, -.9F, 12.5F, 2, 3, 2);
            r.body.part(mirror(FANG, side), side * 4.2F, -.8F, 17.5F, 2, 3, 2);
        }
        if (r.fire > .16F) r.glow.part(CINDER, 0, -.5F, 8, 9, 3, 7);
        r.pose.popPose();
    }

    private static void crown(AdultDrakeRenderer r, int side) {
        // Wrap the socket around the corner, with a recessed vertical pupil on both faces.
        r.body.part(mirror(DARK, side), side * 7.25F, 2.6F, 11, 4, 4, 7);
        r.glow.part(mirror(IRIS, side), side * 9.18F, 2.6F, 11.7F, 1, 2, 5);
        r.glow.part(mirror(IRIS, side), side * 7.65F, 2.55F, 14.82F, 3, 2, 1);
        r.pose.pushPose();
        r.move(side * 7, 5.32F, 10.7F);
        r.pose.mulPose(Axis.ZP.rotation(side * .26F));
        r.pose.mulPose(Axis.XP.rotation(.18F));
        r.body.part(mirror(BROW, side), 0, .2F, 0, 7, 3, 11);
        r.body.part(mirror(GOLD, side), 0, 1.6F, -.5F, 5, 2, 9);
        r.pose.popPose();

        // Paired swept crown horns and a shorter outward-facing pair of cheek blades.
        r.pose.pushPose();
        r.move(side * 5.5F, 5, 3);
        r.pose.mulPose(Axis.YP.rotation(-side * .49F));
        r.pose.mulPose(Axis.XP.rotation(.55F));
        r.body.part(mirror(OBSIDIAN, side), 0, 0, -2, 6, 6, 10);
        r.body.part(mirror(GOLD, side), 0, 0, -6, 7, 7, 3);
        r.move(0, 0, -7);
        r.pose.mulPose(Axis.YP.rotation(side * .29F));
        r.pose.mulPose(Axis.XP.rotation(-.29F));
        r.body.part(mirror(GOLD, side), 0, 0, -4, 5, 5, 11);
        r.move(0, 0, -9);
        r.pose.mulPose(Axis.XP.rotation(.48F));
        r.body.part(mirror(FANG, side), 0, 0, -3, 4, 4, 8);
        r.body.part(mirror(FANG, side), 0, 0, -8, 2, 2, 5);
        r.pose.popPose();

        r.pose.pushPose();
        r.move(side * 7.3F, 0, 5);
        r.pose.mulPose(Axis.YP.rotation(-side * .66F));
        r.pose.mulPose(Axis.XP.rotation(-.17F));
        r.body.part(mirror(SKULL, side), 0, 0, -2, 5, 7, 12);
        r.body.part(mirror(GOLD, side), 0, 0, -9, 4, 5, 7);
        r.body.part(mirror(FANG, side), 0, 0, -14, 3, 3, 6);
        r.pose.popPose();
    }
}
