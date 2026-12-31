package dev.theancientsouls.ecology;

import com.mojang.math.Axis;
import net.minecraft.util.Mth;

import static dev.theancientsouls.ecology.AdultDrakeRenderer.*;
import static dev.theancientsouls.ecology.MobCuboid.skin;

final class AdultDrakeLimbRenderer {
    private static final MobCuboid.Skin FORE = skin("redcrag_drake/limb_fore_front",
            "redcrag_drake/limb_fore_side", "redcrag_drake/limb_fore_top", "redcrag_drake/limb_fore_under");
    private static final MobCuboid.Skin HAUNCH = skin("redcrag_drake/limb_haunch_front",
            "redcrag_drake/limb_haunch_side", "redcrag_drake/limb_haunch_top", "redcrag_drake/limb_haunch_under");
    private static final MobCuboid.Skin KNEE = skin("redcrag_drake/limb_knee_front",
            "redcrag_drake/limb_knee_side", "redcrag_drake/limb_knee_top");
    private static final MobCuboid.Skin SHIN = skin("redcrag_drake/limb_shin_front",
            "redcrag_drake/limb_shin_side", "redcrag_drake/limb_shin_top", "redcrag_drake/limb_shin_under");
    private static final MobCuboid.Skin FOOT = skin("redcrag_drake/limb_foot_front",
            "redcrag_drake/limb_foot_side", "redcrag_drake/limb_foot_top", "redcrag_drake/waist");
    private static final MobCuboid.Skin TAIL = skin("redcrag_drake/limb_tail_heavy_front",
            "redcrag_drake/limb_tail_heavy_side", "redcrag_drake/limb_tail_heavy_top", "redcrag_drake/waist");
    private static final MobCuboid.Skin TIP = skin("redcrag_drake/limb_tail_tip_front",
            "redcrag_drake/limb_tail_tip_side", "redcrag_drake/limb_tail_tip_top", "redcrag_drake/limb_tail_tip_under");
    private static final int[] WIDTH = {21, 18, 15, 12, 10, 8, 6, 4};
    private static final int[] HEIGHT = {16, 14, 12, 10, 8, 7, 5, 4};

    private AdultDrakeLimbRenderer() {}

    static void legs(AdultDrakeRenderer r) {
        for (int side = -1; side <= 1; side += 2) {
            leg(r, side, true);
            leg(r, side, false);
        }
    }

    private static void leg(AdultDrakeRenderer r, int side, boolean front) {
        float phase = r.walk + ((side < 0) == front ? Mth.PI : 0);
        float swing = Mth.sin(phase) * r.stride;
        float lift = Math.max(0, Mth.cos(phase)) * r.stride;
        float thigh = front ? 13 : 12;
        float shin = front ? 12 : 11;
        float upper = (front ? .16F : -.24F) + swing * .38F;
        float lower = (front ? -.19F : .29F) + swing * .33F - lift * .15F;
        // The ankle cancels both joint rotations on land, planting all three claws at the sole.
        float hip = thigh * Mth.cos(upper) + shin * Mth.cos(lower) + 3 + lift * 2.8F;
        float trail = Mth.sin(r.beat - (front ? .6F : 1.3F)) * .065F * (1 - r.dive);
        float tuck = Math.max(0, -side * r.turn) * .13F;
        hip = Mth.lerp(r.air, hip, front ? 28 : 26);
        upper = Mth.lerp(r.air, upper, (front ? .48F : .96F) + trail + tuck + .13F * r.dive);
        lower = Mth.lerp(r.air, lower, (front ? 1.26F : 1.52F) + trail * .5F + tuck + .15F * r.dive);
        r.pose.pushPose();
        r.move(side * (front ? 14 : 12), hip, front ? 13 : -14);
        r.pose.mulPose(Axis.XP.rotation(upper));
        r.body.part(mirror(front ? FORE : HAUNCH, side), side * 3, -4, 0,
                front ? 12 : 14, 21, front ? 13 : 16);
        r.body.part(mirror(SCALE, side), side * 5, 2, -.25F, 11, 11, front ? 14 : 15);
        r.move(side * 5, -thigh, 0);
        r.pose.mulPose(Axis.XP.rotation(lower - upper));
        r.body.part(mirror(KNEE, side), .5F * side, 0, .5F, 10, 8, 11);
        r.body.part(mirror(GOLD, side), side * 4.7F, 0, 0, 4, 6, 7);
        r.body.part(mirror(SHIN, side), side, -shin * .5F, 0, 8, 14, 8);
        r.move(side, -shin, 0);
        r.pose.mulPose(Axis.XP.rotation(-lower + r.air * (front ? .24F : 2.65F)));
        r.body.part(mirror(FOOT, side), 0, 0, 2, 12, 6, 13);
        for (int toe = -1; toe <= 1; ++toe) {
            float z = toe == 0 ? 9 : 8;
            r.body.part(mirror(KNEE, side), toe * 4, -.35F, z - 1, 4, 5, 6);
            r.body.part(mirror(FANG, side), toe * 4, -1, z + 2, 3, 4, 5);
            r.body.part(mirror(FANG, side), toe * 4, -2, z + 5, 2, 2, 3);
        }
        r.pose.popPose();
    }

    static void tail(AdultDrakeRenderer r) {
        r.pose.pushPose();
        r.move(0, 26, -22);
        for (int i = 0; i < WIDTH.length; ++i) {
            float wave = Mth.sin(r.age * .098F - i * .6F);
            float yaw = wave * (.035F + r.stride * .047F) + r.turn * (.04F + r.air * .04F);
            float pitch = (i == 0 ? -.23F : i < 4 ? -.044F : .085F) + .018F * wave;
            float flutter = Mth.sin(r.beat - .8F - i * .56F) * (1 - r.dive);
            r.pose.mulPose(Axis.YP.rotation(yaw * (1 - r.dive * .65F)));
            r.pose.mulPose(Axis.XP.rotation(Mth.lerp(r.air, pitch, -.014F + flutter * .044F)));
            r.body.part(i < 2 ? SCALE : i < 6 ? TAIL : TIP, 0, 0, -5, WIDTH[i], HEIGHT[i], 13);
            if (i < 6) r.crest(0, HEIGHT[i] * .5F, -4, -.78F, 7 - i, i < 3 ? 4 : 3);
            r.move(0, 0, -10.25F);
        }
        // A paired, swept blade brackets the terminal ember.
        for (int side = -1; side <= 1; side += 2) {
            r.pose.pushPose();
            r.pose.mulPose(Axis.YP.rotation(-side * .52F));
            r.body.part(mirror(SPINE, side), 0, 0, -3, 4, 4, 10);
            r.body.part(mirror(GOLD, side), 0, 0, -8, 3, 3, 5);
            r.pose.popPose();
        }
        r.glow.part(CINDER, 0, 0, -4, 4, 5, 8);
        r.body.part(OBSIDIAN, 0, 0, -9, 2, 3, 5);
        r.pose.popPose();
    }
}
