package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.util.Mth;

import static dev.theancientsouls.ecology.MobCuboid.skin;

/** Full-grown mountain spirit. All joint offsets are measured in model pixels, positive Z faces forward. */
final class AdultMistkirinRenderer {
    private static final MobCuboid.Skin BARREL = skin(
            "mistkirin/adult_breast", "mistkirin/adult_scales", "mistkirin/adult_mantle", "mistkirin/adult_breast_down");
    private static final MobCuboid.Skin BELLY = skin(
            "mistkirin/adult_ribs", "mistkirin/adult_waves", "mistkirin/adult_spine", "mistkirin/adult_down");
    private static final MobCuboid.Skin NECK = skin(
            "mistkirin/adult_gorget", "mistkirin/adult_neck", "mistkirin/adult_collar");
    private static final MobCuboid.Skin MANE = skin(
            "mistkirin/adult_mane", "mistkirin/adult_mane_locks", "mistkirin/adult_mane_part");
    private static final MobCuboid.Skin FACE = skin(
            "mistkirin/adult_mask", "mistkirin/adult_cheek", "mistkirin/adult_poll", "mistkirin/adult_beard_root");
    private static final MobCuboid.Skin MUZZLE = skin(
            "mistkirin/adult_nose", "mistkirin/adult_lip", "mistkirin/adult_bridge");
    private static final MobCuboid.Skin JAW = skin(
            "mistkirin/adult_chin", "mistkirin/adult_jaw", "mistkirin/adult_palate");
    private static final MobCuboid.Skin BROW = skin(
            "mistkirin/adult_brow", "mistkirin/adult_temple", "mistkirin/adult_eyebrow");
    private static final MobCuboid.Skin EYE = skin(
            "mistkirin/adult_iris", "mistkirin/adult_eye", "mistkirin/adult_lash");
    private static final MobCuboid.Skin EAR = skin(
            "mistkirin/adult_ear", "mistkirin/adult_ear_edge", "mistkirin/adult_ear_tip");
    private static final MobCuboid.Skin SHAFT = skin(
            "mistkirin/adult_horn", "mistkirin/adult_horn_ridge", "mistkirin/adult_seal");
    private static final MobCuboid.Skin BRANCH = skin(
            "mistkirin/adult_antler", "mistkirin/adult_antler_edge", "mistkirin/adult_amber");
    private static final MobCuboid.Skin STONE = skin(
            "mistkirin/adult_stone", "mistkirin/adult_gem", "mistkirin/adult_crown");
    private static final MobCuboid.Skin THIGH = skin(
            "mistkirin/adult_leg", "mistkirin/adult_haunch", "mistkirin/adult_shoulder");
    private static final MobCuboid.Skin KNEE = skin(
            "mistkirin/adult_knee", "mistkirin/adult_knee_side", "mistkirin/adult_knee_top");
    private static final MobCuboid.Skin SHIN = skin(
            "mistkirin/adult_shin", "mistkirin/adult_hock", "mistkirin/adult_ankle");
    private static final MobCuboid.Skin HOOF = skin(
            "mistkirin/adult_hoof", "mistkirin/adult_hoof_side", "mistkirin/adult_sole");
    private static final MobCuboid.Skin ROOT = skin(
            "mistkirin/adult_root", "mistkirin/adult_root_strand", "mistkirin/adult_root_top");
    private static final MobCuboid.Skin FRINGE = skin(
            "mistkirin/adult_fringe", "mistkirin/adult_fringe_side", "mistkirin/adult_fringe_top");
    private static final MobCuboid.Skin RIBBON = skin(
            "mistkirin/adult_ribbon", "mistkirin/adult_ribbon_side", "mistkirin/adult_ribbon_top");
    private static final MobCuboid.Skin TENDRIL = skin(
            "mistkirin/adult_tip", "mistkirin/adult_silk", "mistkirin/adult_silk_top");
    private static final MobCuboid.Skin PRONG = skin(
            "mistkirin/antler", "mistkirin/antler_edge", "mistkirin/sun");
    private static final MobCuboid.Skin BEARD = skin(
            "mistkirin/beard", "mistkirin/tassel", "mistkirin/chin_tip");
    private static final MobCuboid.Skin LOCK = skin(
            "mistkirin/plume", "mistkirin/plume_side", "mistkirin/plume_top", "mistkirin/plume_under");
    private static final MobCuboid.Skin STREAM = skin(
            "mistkirin/tip", "mistkirin/tip_side", "mistkirin/tip_top");
    private static final MobCuboid.Skin CURL = skin(
            "mistkirin/pearl", "mistkirin/curl", "mistkirin/curl_top");
    private static final MobCuboid.Skin LEAF = skin(
            "mistkirin/ruff", "mistkirin/locks", "mistkirin/crest");
    private static final MobCuboid.Skin WHISKER = skin(
            "mistkirin/pearl", "mistkirin/whisker", "mistkirin/whisker_top");
    private static final MobCuboid.Skin FANG = skin(
            "mistkirin/adult_fang", "mistkirin/adult_fang", "mistkirin/pearl");
    private static final MobCuboid.Skin PLATE = skin(
            "mistkirin/adult_plate_edge", "mistkirin/adult_plate", "mistkirin/adult_plate_top");
    private static final MobCuboid.Skin CREST = skin(
            "mistkirin/adult_crest", "mistkirin/adult_fin", "mistkirin/adult_fin_top");

    private AdultMistkirinRenderer() {}

    private static final WeakHashMap<Mistkirin, Gesture> GESTURES = new WeakHashMap<>();

    private static final class Gesture {
        float last, depth;

        Gesture(Mistkirin spirit) {
            last = spirit.tickCount;
            depth = spirit.blessing() ? 1 : 0;
        }

        float sample(float age, boolean blessing) {
            float delta = Math.max(0, age - last);
            last = age;
            depth = Mth.clamp(depth + delta * (blessing ? .10F : -.075F), 0, 1);
            return depth * depth * (3 - 2 * depth);
        }
    }

    static void renderModel(Mistkirin spirit, float tick, PoseStack pose, MultiBufferSource buffers,
                            BlockModelShaper blocks, int light, int overlay) {
        var model = new MobCuboid(pose, buffers, blocks, light, overlay);
        float age = spirit.tickCount + tick;
        float bow = GESTURES.computeIfAbsent(spirit, Gesture::new).sample(age, spirit.blessing());
        float body = Mth.rotLerp(tick, spirit.yBodyRotO, spirit.yBodyRot);
        float head = Mth.rotLerp(tick, spirit.yHeadRotO, spirit.yHeadRot);
        float turn = Mth.clamp(Mth.wrapDegrees(body - head), -37, 37);
        float walk = spirit.walkAnimation.position(tick) * .53F;
        float stride = Math.min(1, spirit.walkAnimation.speed(tick) * 1.42F);
        float rise = .15F * Mth.sin(age * .105F) - .31F * stride * Mth.cos(2 * walk) - .65F * bow;
        var gleam = bow > .33F ? new MobCuboid(pose, buffers, blocks, LightTexture.FULL_BRIGHT, overlay) : model;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        if (spirit.deathTime > 0) pose.mulPose(Axis.ZP.rotationDegrees(90 * Math.min(1, (spirit.deathTime + tick) / 17)));
        move(pose, 0, rise, 0);
        model.part(BARREL, 0, 25.84F, 9.12F, 14, 13, 13);
        model.part(BELLY, 0, 25.47F, -.19F, 13, 11, 16);
        model.part(BARREL, 0, 25.16F, -9.34F, 14, 13, 13);
        for (int side = -1; side <= 1; side += 2) {
            for (int end = -1; end <= 1; end += 2) {
                float phase = walk + (side * end > 0 ? Mth.PI : 0) + .21F * end;
                leg(model, pose, side, end, phase, stride, rise);
                pose.pushPose();
                move(pose, side * 7.12F, 27.08F + end * .45F, end * 8.74F);
                pose.mulPose(Axis.XP.rotation(end * -.30F));
                pose.mulPose(Axis.ZP.rotation(side * .17F));
                model.part(side < 0 ? PLATE.mirrorX() : PLATE, 0, 0, 0, 2, 7, 8);
                pose.popPose();
            }
        }
        for (int i = 0; i < 4; i++) {
            pose.pushPose();
            move(pose, 0, 30.65F - i * .26F, -.47F - i * 3.52F);
            pose.mulPose(Axis.XP.rotation(-.58F - i * .14F));
            model.part(CREST, 0, 1.16F, 0, 2, 4, 3);
            pose.popPose();
        }
        tail(model, pose, age, bow, stride);
        // Turn partway at the shoulders. The second pivot preserves an upright crown during a glance.
        move(pose, 0, 26.98F, 9.15F);
        float tilt = .30F + bow * (.45F + .032F * Mth.sin(age * .22F)) + .026F * stride * Mth.sin(walk);
        pose.mulPose(Axis.YP.rotationDegrees(turn * .38F));
        pose.mulPose(Axis.XP.rotation(tilt));
        model.part(NECK, 0, 5.46F, 0, 8, 14, 9);
        mane(model, pose, age, bow);
        move(pose, 0, 11.98F, 0);
        pose.mulPose(Axis.XP.rotation(-tilt));
        pose.mulPose(Axis.YP.rotationDegrees(turn * .62F));
        pose.mulPose(Axis.XP.rotation(.073F + .56F * bow + .023F * Mth.sin(age * .112F)
                + Mth.clamp(spirit.getXRot() * .005F, -.14F, .14F)));
        dragonHead(model, gleam, pose, age, bow);
        pose.popPose();
    }

    // The foreknees and rear hocks fold in opposite directions. Solve the two rigid links
    // to a planted foot or a lifting swing, then counter-rotate both halves of the hoof.
    private static void leg(MobCuboid model, PoseStack pose, int side, int end, float phase, float stride, float rise) {
        float forward = 5.2F * stride * Mth.sin(phase);
        float down = 20.6F + rise - 2.55F * stride * Math.max(0, Mth.cos(phase));
        float reach = Mth.sqrt(down * down + forward * forward);
        float line = (float) Math.atan2(-forward, down);
        float hip = line - end * (float) Math.acos(Mth.clamp((reach * reach - 66) / (19 * reach), -1, 1));
        float shin = line + end * (float) Math.acos(Mth.clamp((reach * reach + 66) / (25 * reach), -1, 1));
        pose.pushPose();
        move(pose, side * 5.74F, 22.1F, end * 9.42F);
        pose.mulPose(Axis.XP.rotation(hip));
        model.part(side < 0 ? THIGH.mirrorX() : THIGH, 0, -2.87F, 0, 5, 14, 7);
        move(pose, 0, -9.5F, 0);
        pose.mulPose(Axis.XP.rotation(shin - hip));
        model.part(side < 0 ? KNEE.mirrorX() : KNEE, 0, -.38F, .16F * end, 4, 5, 5);
        model.part(side < 0 ? SHIN.mirrorX() : SHIN, 0, -6.27F, 0, 3, 12, 3);
        pose.pushPose();
        move(pose, 0, -8.24F, -.95F);
        pose.mulPose(Axis.XP.rotation(-.58F));
        model.part(STREAM, 0, 0, -1.84F, 2, 2, 5);
        pose.popPose();
        move(pose, 0, -12.5F, 0);
        pose.mulPose(Axis.XP.rotation(-shin));
        for (int toe = -1; toe <= 1; toe += 2) {
            pose.pushPose();
            move(pose, toe * 1.13F, 0, .61F);
            pose.mulPose(Axis.YP.rotation(toe * .036F));
            model.part(toe < 0 ? HOOF.mirrorX() : HOOF, 0, 0, 0, 2, 3, 6);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void mane(MobCuboid model, PoseStack pose, float age, float bow) {
        // A white central ridge and shorter blue-green locks that fan out at the collar.
        for (int i = 0; i < 4; i++) {
            pose.pushPose();
            move(pose, 0, 1.4F + i * 3.67F, -4.26F + i * .21F);
            pose.mulPose(Axis.XP.rotation(-.13F + .19F * i + .09F * Mth.sin(age * .14F - i)));
            pose.mulPose(Axis.YP.rotation(.073F * Mth.sin(age * .12F - i)));
            model.part(MANE, 0, 0, -3.96F, 6, 5, 10);
            move(pose, 0, 0, -8.34F);
            pose.mulPose(Axis.XP.rotation(.41F));
            model.part(STREAM, 0, 0, -1.93F, 2, 2, 5);
            pose.popPose();
        }
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 3; i++) {
                pose.pushPose();
                move(pose, side * 3.93F, 2.21F + i * 3.94F, -1.68F);
                pose.mulPose(Axis.YP.rotation(-side * (.67F + .19F * bow - .081F * i)));
                pose.mulPose(Axis.XP.rotation(-.52F + .23F * i + .07F * Mth.sin(age * .16F - i)));
                model.part(side < 0 ? LOCK.mirrorX() : LOCK, 0, 0, -2.84F, 4, 4, 7);
                move(pose, 0, 0, -5.81F);
                pose.mulPose(Axis.XP.rotation(.44F));
                model.part(STREAM, 0, 0, -2, 2, 2, 5);
                pose.popPose();
            }
        }
    }

    private static void dragonHead(MobCuboid model, MobCuboid gleam, PoseStack pose, float age, float bow) {
        model.part(FACE, 0, .31F, 3.13F, 9, 8, 11);
        model.part(MUZZLE, 0, -1.48F, 11.02F, 6, 4, 7);
        model.part(JAW, 0, -4.16F, 10.27F, 5, 2, 8);
        gleam.part(STONE, 0, 3.28F, 8.22F, 3, 3, 2);
        pose.pushPose();
        move(pose, 0, -4.73F, 9.33F);
        pose.mulPose(Axis.XP.rotation(-.55F * bow + .39F + .08F * Mth.sin(age * .16F)));
        model.part(LEAF, 0, -1.67F, 0, 4, 4, 6);
        move(pose, 0, -3.11F, 0);
        pose.mulPose(Axis.XP.rotation(-.28F));
        model.part(BEARD, 0, -1.62F, 0, 2, 4, 2);
        pose.popPose();
        for (int side = -1; side <= 1; side += 2) {
            gleam.part(side < 0 ? EYE.mirrorX() : EYE, side * 4.03F, .84F, 8.11F, 2, 2, 2);
            pose.pushPose();
            move(pose, side * 3.59F, 2.69F, 7.93F);
            pose.mulPose(Axis.ZP.rotation(side * .33F));
            pose.mulPose(Axis.YP.rotation(side * .20F));
            model.part(side < 0 ? BROW.mirrorX() : BROW, 0, 0, 0, 4, 2, 4);
            pose.popPose();
            pose.pushPose();
            move(pose, side * 3.62F, 2.21F, .87F);
            pose.mulPose(Axis.ZP.rotation(-side * (1.16F - .23F * bow + .051F * Mth.sin(age * .27F + side))));
            pose.mulPose(Axis.XP.rotation(-.59F));
            model.part(side < 0 ? EAR.mirrorX() : EAR, 0, 2.54F, 0, 3, 6, 2);
            pose.popPose();
            // Swept cheek fins frame the lower jaw, leaving the slanted eyes clear.
            pose.pushPose();
            move(pose, side * 3.91F, -.93F, 5.22F);
            pose.mulPose(Axis.YP.rotation(-side * .58F));
            pose.mulPose(Axis.XP.rotation(-.26F));
            model.part(side < 0 ? FRINGE.mirrorX() : FRINGE, 0, 0, -3.12F, 3, 3, 8);
            pose.popPose();
            pose.pushPose();
            move(pose, side * 2.75F, -3.17F, 12.08F);
            pose.mulPose(Axis.XP.rotation(.23F));
            pose.mulPose(Axis.ZP.rotation(side * .12F));
            model.part(FANG, 0, -1.08F, 0, 1, 3, 1);
            pose.popPose();
            crown(model, gleam, pose, side);
            whisker(model, pose, side, age, bow);
        }
    }

    private static void crown(MobCuboid model, MobCuboid gleam, PoseStack pose, int side) {
        pose.pushPose();
        move(pose, side * 2.55F, 3.86F, 2.23F);
        pose.mulPose(Axis.ZP.rotation(-side * .58F));
        pose.mulPose(Axis.XP.rotation(-.47F));
        model.part(side < 0 ? SHAFT.mirrorX() : SHAFT, 0, 2.93F, 0, 3, 7, 3);
        move(pose, 0, 5.88F, 0);
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotation(-side * .56F));
        pose.mulPose(Axis.XP.rotation(.92F));
        model.part(side < 0 ? BRANCH.mirrorX() : BRANCH, 0, 2.8F, 0, 2, 7, 2);
        move(pose, 0, 5.83F, 0);
        pose.mulPose(Axis.ZP.rotation(side * .75F));
        gleam.part(PRONG, 0, 2.06F, 0, 1, 5, 1);
        pose.popPose();

        pose.mulPose(Axis.XP.rotation(-.33F));
        pose.mulPose(Axis.ZP.rotation(side * .27F));
        model.part(side < 0 ? BRANCH.mirrorX() : BRANCH, 0, 2.93F, 0, 2, 7, 2);
        move(pose, 0, 5.83F, 0);
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotation(-side * .92F));
        gleam.part(PRONG, 0, 2.13F, 0, 1, 5, 1);
        pose.popPose();
        pose.mulPose(Axis.XP.rotation(.97F));
        pose.mulPose(Axis.ZP.rotation(side * .28F));
        gleam.part(BRANCH, 0, 2.91F, 0, 2, 7, 2);
        move(pose, 0, 5.94F, 0);
        pose.mulPose(Axis.XP.rotation(-.61F));
        gleam.part(PRONG, 0, 2.11F, 0, 1, 5, 1);
        pose.popPose();
    }

    private static void whisker(MobCuboid model, PoseStack pose, int side, float age, float bow) {
        pose.pushPose();
        move(pose, side * 2.8F, -1.65F, 12.79F);
        pose.mulPose(Axis.YP.rotation(side * (1.38F - .18F * bow)));
        pose.mulPose(Axis.XP.rotation(.29F + .08F * Mth.sin(age * .16F) - .50F * bow));
        model.part(TENDRIL, 0, 0, 3.27F, 1, 1, 7);
        move(pose, 0, 0, 6.48F);
        pose.mulPose(Axis.YP.rotation(side * 1.09F));
        pose.mulPose(Axis.XP.rotation(.27F + .16F * Mth.sin(age * .16F - 1)));
        model.part(TENDRIL, 0, 0, 3.18F, 1, 1, 7);
        move(pose, 0, 0, 6.49F);
        pose.mulPose(Axis.YP.rotation(side * .36F));
        pose.mulPose(Axis.XP.rotation(-.93F - .15F * Mth.sin(age * .16F - 2)));
        model.part(WHISKER, 0, 0, 1.77F, 1, 1, 4);
        move(pose, 0, 0, 3.5F);
        pose.mulPose(Axis.YP.rotation(side * .31F));
        pose.mulPose(Axis.XP.rotation(-.89F));
        model.part(CURL, 0, 0, 1.24F, 1, 1, 3);
        pose.popPose();
    }

    private static void tail(MobCuboid model, PoseStack pose, float age, float bow, float stride) {
        pose.pushPose();
        move(pose, 0, 28.37F, -12.18F);
        pose.mulPose(Axis.YP.rotation(.18F * Mth.sin(age * .101F)));
        pose.mulPose(Axis.XP.rotation(-.22F + .12F * Mth.sin(age * .11F) + .27F * bow));
        model.part(ROOT, 0, 0, -3.29F, 5, 5, 8);
        move(pose, 0, 0, -6.77F);
        for (int side = -1; side <= 1; side += 2) {
            pose.pushPose();
            move(pose, side * 1.42F, .46F, .55F);
            pose.mulPose(Axis.YP.rotation(-side * (.48F + bow * .18F)));
            pose.mulPose(Axis.ZP.rotation(side * .42F));
            for (int i = 0; i < 3; i++) {
                pose.mulPose(Axis.XP.rotation((i == 0 ? -.34F : .33F) + .29F * Mth.sin(age * .147F - 1.11F * i + side)));
                pose.mulPose(Axis.YP.rotation(.22F * side));
                model.part(side < 0 ? RIBBON.mirrorX() : RIBBON, 0, 0, -4.24F, 2, 1, 9);
                move(pose, 0, 0, -8.53F);
            }
            pose.popPose();
        }
        pose.mulPose(Axis.XP.rotation(-.74F + .18F * stride));
        pose.mulPose(Axis.YP.rotation(.22F * Mth.sin(age * .101F - 1)));
        model.part(LOCK, 0, 0, -3.06F, 4, 4, 7);
        move(pose, 0, 0, -6.15F);
        pose.mulPose(Axis.XP.rotation(.34F + .23F * Mth.sin(age * .12F - 1.37F)));
        model.part(MANE, 0, 0, -4.51F, 6, 5, 10);
        move(pose, 0, 0, -9.06F);
        pose.mulPose(Axis.XP.rotation(.67F + .16F * Mth.sin(age * .12F - 2.1F)));
        model.part(FRINGE, 0, 0, -3.45F, 3, 3, 8);
        move(pose, 0, 0, -6.88F);
        pose.mulPose(Axis.XP.rotation(.39F));
        model.part(STREAM, 0, 0, -1.9F, 2, 2, 5);
        pose.popPose();
    }

    private static void move(PoseStack pose, float x, float y, float z) {
        pose.translate(x / 16, y / 16, z / 16);
    }
}
