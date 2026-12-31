package dev.theancientsouls.combat;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;

/** Third-person shoulder and torso motion over the already posed vanilla model. */
final class MeleePose {
    private MeleePose() {}

    static void apply(HumanoidModel<?> model, HumanoidArm arm, Stroke stroke, float t, boolean slim) {
        if (model == null || arm == null || stroke == null || !Float.isFinite(t) || t < 0 || t >= 1) return;
        float power = CombatClient.power(t);
        float sweep = CombatClient.sweep(t);
        if (power < 0) power = 0;
        float side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float lateral = slim ? .94F : 1;
        ModelPart held = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;

        float twist, lean, drop, pitch, yaw, roll;
        switch (stroke) {
            case CUT, RETURN -> {
                float direction = stroke == Stroke.CUT ? 1 : -1;
                twist = side * direction * (.18F * sweep + .07F * power);
                lean = .06F * power;
                drop = .24F * power;
                pitch = -1.00F * power + .18F * sweep;
                yaw = side * direction * (.52F * sweep + .18F * power) * lateral;
                roll = side * direction * (.60F * power + .10F * sweep) * lateral;
            }
            case THRUST -> {
                twist = -side * .07F * power;
                lean = .12F * power;
                drop = .22F * power;
                pitch = -1.28F * power;
                yaw = -side * .15F * power;
                roll = side * .08F * power;
            }
            case JAB, LUNGE, DRIVE -> {
                // Bring the striking shoulder forward as the shaft levels.
                float extension = stroke == Stroke.DRIVE ? 1F : stroke == Stroke.LUNGE ? .66F : 0F;
                twist = -side * (.16F + .23F * extension) * power;
                lean = (.10F + .18F * extension) * power;
                drop = .16F * power;
                pitch = -(.99F + .36F * extension) * power;
                yaw = side * (.07F + .21F * extension) * power;
                roll = -side * .06F * power;
            }
            case SLICE -> {
                twist = side * .12F * sweep;
                lean = .07F * power;
                drop = .13F * power;
                pitch = -.89F * power;
                yaw = side * .40F * sweep * lateral;
                roll = side * .68F * power * lateral;
            }
            case RIPOSTE -> {
                twist = -side * .14F * power;
                lean = .09F * power;
                drop = .20F * power;
                pitch = -1.17F * power;
                yaw = -side * .16F * sweep * lateral;
                roll = -side * .38F * power * lateral;
            }
            case PLUNGE -> {
                twist = -side * .19F * power;
                lean = .19F * power;
                drop = .31F * power;
                pitch = -1.74F * power + .21F * sweep;
                yaw = side * .13F * power;
                roll = -side * .45F * power * lateral;
            }
            case CLEAVE -> {
                twist = side * (.16F * sweep + .07F * power);
                lean = .10F * power;
                drop = .34F * power;
                pitch = -1.40F * power + .22F * sweep;
                yaw = side * (.28F * sweep + .14F * power) * lateral;
                roll = side * (.42F * power + .19F * sweep) * lateral;
            }
            case CHOP -> {
                twist = side * .05F * sweep;
                lean = .15F * power;
                drop = .38F * power;
                pitch = -1.65F * power + .35F * sweep;
                yaw = side * .07F * power;
                roll = side * .08F * power;
            }
            case HEAVY -> {
                twist = side * (.08F * sweep + .03F * power);
                lean = .20F * power;
                drop = .48F * power;
                pitch = -1.88F * power + .28F * sweep;
                yaw = side * .10F * power;
                roll = side * .13F * power;
            }
            default -> throw new IllegalStateException("Unknown stroke: " + stroke);
        }

        model.body.yRot += twist;
        model.body.xRot += lean;
        // Rotate both shoulder pivots with the ribs, as vanilla's attack pose does.
        // Keeping their x/z pair on the same circle prevents a gap at either armpit.
        float torsoYaw = model.body.yRot;
        float cosine = Mth.cos(torsoYaw), sine = Mth.sin(torsoYaw);
        model.rightArm.x = -5 * cosine;
        model.rightArm.z = 5 * sine;
        model.leftArm.x = 5 * cosine;
        model.leftArm.z = -5 * sine;
        model.rightArm.yRot += torsoYaw;
        model.leftArm.yRot += torsoYaw;
        held.y += drop;
        held.xRot += pitch;
        held.yRot += yaw;
        held.zRot += roll;
    }
}
