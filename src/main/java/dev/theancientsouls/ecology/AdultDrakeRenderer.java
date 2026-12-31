package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.util.Mth;

import static dev.theancientsouls.ecology.MobCuboid.skin;

/** Adult skeleton in model pixels. +Z is forward. The origin is between the planted feet. */
final class AdultDrakeRenderer {
    private static final MobCuboid.Skin CHEST = skin("redcrag_drake/chest", "redcrag_drake/ribs",
            "redcrag_drake/mantle", "redcrag_drake/sternum");
    private static final MobCuboid.Skin HAUNCH = skin("redcrag_drake/rump", "redcrag_drake/flank",
            "redcrag_drake/saddle", "redcrag_drake/waist");
    private static final MobCuboid.Skin BREAST = skin("redcrag_drake/cuirass", "redcrag_drake/bronze_ribs",
            "redcrag_drake/breast");
    private static final MobCuboid.Skin KEEL = skin("redcrag_drake/gorget", "redcrag_drake/gorget_side",
            "redcrag_drake/gorget_rim");
    static final MobCuboid.Skin SCALE = skin("redcrag_drake/limb_tail_root_front",
            "redcrag_drake/limb_tail_root_side", "redcrag_drake/limb_tail_root_top", "redcrag_drake/waist");
    static final MobCuboid.Skin SPINE = skin("redcrag_drake/spine", "redcrag_drake/spine_side",
            "redcrag_drake/spine_cap");
    static final MobCuboid.Skin GOLD = skin("redcrag_drake/adult_gold");
    static final MobCuboid.Skin FANG = skin("redcrag_drake/adult_fang");
    static final MobCuboid.Skin CINDER = skin("redcrag_drake/adult_cinder");
    static final MobCuboid.Skin OBSIDIAN = skin("redcrag_drake/basalt_tip", "redcrag_drake/basalt_tip",
            "redcrag_drake/basalt_cap");

    // One clock per animal. No textures or references to the animal survive through these values.
    private static final WeakHashMap<RedcragDrake, Motion> MOTION = new WeakHashMap<>();

    private static final class Blend {
        private float start, duration, from, to;

        float sample(float age, boolean enabled, int rise, int fall) {
            float target = enabled ? 1 : 0;
            if (duration == 0 || age < start) {
                from = to = target;
                start = age;
                duration = 1;
            } else if (target != to) {
                from = value(age);
                start = age;
                duration = enabled ? rise : fall;
                to = target;
            }
            return value(age);
        }

        private float value(float age) {
            float t = Mth.clamp((age - start) / duration, 0, 1);
            return Mth.lerp(t * t * (3 - 2 * t), from, to);
        }
    }

    private static final class Motion {
        final Blend breath = new Blend(), flight = new Blend(), fold = new Blend();
        private int lastTick = -1;
        private float previous, bank;

        float turn(RedcragDrake drake, float tick) {
            if (lastTick != drake.tickCount) {
                previous = drake.tickCount == lastTick + 1 ? bank : 0;
                float rate = Mth.wrapDegrees(drake.yBodyRot - drake.yBodyRotO);
                bank = Mth.lerp(.29F, previous, Mth.clamp(rate / 8, -1, 1));
                lastTick = drake.tickCount;
            }
            return Mth.lerp(tick, previous, bank);
        }
    }

    final PoseStack pose;
    final MobCuboid body, glow;
    final float age, fire, bite, air, dive, beat, turn, walk, stride, bob;
    final boolean deep;

    static void render(RedcragDrake drake, float yaw, float tick, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        if (!drake.isInvisible()) new AdultDrakeRenderer(drake, tick, pose, buffers, light);
    }

    private AdultDrakeRenderer(RedcragDrake drake, float tick, PoseStack pose, MultiBufferSource buffers, int light) {
        this.pose = pose;
        var blocks = Minecraft.getInstance().getBlockRenderer().getBlockModelShaper();
        int overlay = LivingEntityRenderer.getOverlayCoords(drake, 0);
        body = new MobCuboid(pose, buffers, blocks, light, overlay);
        glow = new MobCuboid(pose, buffers, blocks, LightTexture.FULL_BRIGHT, overlay);
        deep = drake.denWatcher();
        age = drake.tickCount + tick;
        Motion motion = MOTION.computeIfAbsent(drake, ignored -> new Motion());
        boolean flying = drake.airborne() && drake.deathTime == 0;
        fire = motion.breath.sample(age, drake.breathing() && drake.deathTime == 0, 3, 6);
        air = motion.flight.sample(age, flying, 8, 7);
        dive = motion.fold.sample(age, flying && drake.diving(), 5, 7);
        turn = motion.turn(drake, tick);
        float cycle = age * .285F + (drake.getId() & 15) * .4F;
        beat = cycle + .22F * (1 - Mth.cos(cycle));
        bite = Math.max(0, Mth.sin(drake.getAttackAnim(tick) * Mth.PI));
        walk = drake.walkAnimation.position(tick) * .39F;
        stride = Mth.clamp(drake.walkAnimation.speed(tick) * 1.55F, 0, 1) * (1 - air);
        bob = (Mth.sin(age * .082F) * .36F + fire * .45F) * (1 - air) + Mth.cos(walk * 2) * stride * .6F;

        float headYaw = Mth.rotLerp(tick, drake.yHeadRotO, drake.yHeadRot);
        float bodyYaw = Mth.rotLerp(fire, Mth.rotLerp(tick, drake.yBodyRotO, drake.yBodyRot), headYaw);
        float look = Mth.clamp(Mth.wrapDegrees(bodyYaw - headYaw), -43, 43);
        float pitch = Mth.clamp(Mth.lerp(tick, drake.xRotO, drake.getXRot()), -17, 19);
        float lift = -Mth.cos(beat - .55F) * air * (1 - dive);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        if (air > 0) {
            move(0, 29 + lift * 2, 0);
            pose.mulPose(Axis.XP.rotation(air * Mth.lerp(dive, -.065F, .39F) + lift * .038F));
            pose.mulPose(Axis.ZP.rotation(turn * air * .27F));
            move(0, -29, 0);
        }
        AdultDrakeLimbRenderer.legs(this);
        move(0, bob, 0);
        trunk();
        AdultDrakeLimbRenderer.tail(this);
        AdultDrakeWingRenderer.render(this);
        AdultDrakeHeadRenderer.render(this, look, pitch);
        pose.popPose();
    }

    void move(float x, float y, float z) {
        pose.translate(x / 16, y / 16, z / 16);
    }

    static MobCuboid.Skin mirror(MobCuboid.Skin skin, int side) {
        return side < 0 ? skin.mirrorX() : skin;
    }

    void crest(float x, float y, float z, float rake, int height, int width) {
        pose.pushPose();
        move(x, y, z);
        pose.mulPose(Axis.XP.rotation(rake));
        body.part(SPINE, 0, height * .5F - 1, 0, width, height + 2, width + 2);
        (deep ? glow : body).part(deep ? CINDER : GOLD, 0, height + .6F, -.5F, width - 1, 3, width);
        body.part(OBSIDIAN, 0, height + 2.7F, -1, width - 2, 2, width - 1);
        pose.popPose();
    }

    private void trunk() {
        body.part(CHEST, 0, 29.5F, 10, 30, 26, 27);
        body.part(HAUNCH, 0, 27, -12, 26, 22, 26);
        body.part(SCALE, 0, 31.4F, -2, 28, 18, 21);
        body.part(BREAST, 0, 17, 10, 23, 8, 25);
        body.part(KEEL, 0, 24, 22, 20, 16, 8);
        for (int i = 0; i < 4; ++i) {
            body.part(BREAST, 0, 16.5F + .52F * i, -4 - i * 5, 21 - i * 2, 5, 6);
        }
        for (int side = -1; side <= 1; side += 2) {
            pose.pushPose();
            move(side * 12.5F, 29, 18);
            pose.mulPose(Axis.ZP.rotation(side * -.35F));
            body.part(mirror(SCALE, side), 0, 0, 0, 9, 19, 13);
            body.part(mirror(GOLD, side), 0, .3F, 6, 8, 15, 3);
            body.part(mirror(SPINE, side), 0, .7F, 7.5F, 6, 11, 3);
            pose.popPose();
        }
        for (int i = 0; i < 7; ++i) {
            float height = i < 3 ? 42 : i < 5 ? 40 : 37.5F;
            crest(0, height, 15 - i * 6, -.52F - i * .037F, 10 - i, i < 4 ? 5 : 4);
        }
    }
}
