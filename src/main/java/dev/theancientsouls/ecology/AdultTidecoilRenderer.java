package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Arrays;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.util.Mth;

import static dev.theancientsouls.ecology.MobCuboid.skin;

/** A fork-crowned adult. Positive Z faces the target, with the neck pivot inside the hitbox. */
public final class AdultTidecoilRenderer {
    private static final MobCuboid.Skin SKULL = skin("tidecoil/adult_mask", "tidecoil/adult_cheek",
            "tidecoil/adult_crown", "tidecoil/adult_throat");
    private static final MobCuboid.Skin NOSE = skin("tidecoil/adult_nose", "tidecoil/adult_muzzle",
            "tidecoil/adult_bridge", "tidecoil/adult_palate");
    private static final MobCuboid.Skin RIDGE = skin("tidecoil/adult_ridge", "tidecoil/adult_ridge_side",
            "tidecoil/adult_ridge_top");
    private static final MobCuboid.Skin JAW = skin("tidecoil/adult_lip", "tidecoil/adult_jaw",
            "tidecoil/adult_tongue", "tidecoil/adult_chin");
    private static final MobCuboid.Skin BROW = skin("tidecoil/adult_brow", "tidecoil/adult_temple",
            "tidecoil/adult_visor");
    private static final MobCuboid.Skin EYE = skin("tidecoil/adult_eye", "tidecoil/adult_eye", "tidecoil/adult_lid");
    private static final MobCuboid.Skin FANG = skin("tidecoil/adult_fang", "tidecoil/adult_fang", "tidecoil/adult_bone");
    private static final MobCuboid.Skin TOOTH = skin("tidecoil/adult_tooth", "tidecoil/adult_tooth", "tidecoil/horn_cap");
    private static final MobCuboid.Skin ROOT = skin("tidecoil/adult_root", "tidecoil/adult_root_side", "tidecoil/adult_ring");
    private static final MobCuboid.Skin HORN = skin("tidecoil/adult_horn", "tidecoil/adult_horn", "tidecoil/adult_horn_cap");
    private static final MobCuboid.Skin TINE = skin("tidecoil/adult_tine", "tidecoil/adult_tine", "tidecoil/adult_bone");
    private static final MobCuboid.Skin GILL = skin("tidecoil/adult_gill", "tidecoil/adult_gill_side", "tidecoil/adult_gill_rim");
    private static final MobCuboid.Skin FAN = skin("tidecoil/adult_fan_edge", "tidecoil/adult_fan", "tidecoil/adult_fan_rim");
    private static final MobCuboid.Skin BARB = skin("tidecoil/adult_lid", "tidecoil/adult_barb", "tidecoil/adult_barb_top");
    private static final MobCuboid.Skin RAY = skin("tidecoil/lower_edge", "tidecoil/adult_ray", "tidecoil/upper_rim");
    private static final MobCuboid.Skin BODY = skin("tidecoil/adult_scales", "tidecoil/adult_flank",
            "tidecoil/adult_mantle", "tidecoil/adult_throat");
    private static final MobCuboid.Skin ARMOR = skin("tidecoil/adult_shield_edge", "tidecoil/adult_shield",
            "tidecoil/adult_shield_rim");
    private static final MobCuboid.Skin PLATE = skin("tidecoil/adult_plate_edge", "tidecoil/adult_plate",
            "tidecoil/adult_plate_rim");
    private static final MobCuboid.Skin BELLY = skin("tidecoil/adult_vent", "tidecoil/adult_ribs", "tidecoil/adult_belly");
    private static final MobCuboid.Skin SADDLE = skin("tidecoil/adult_saddle", "tidecoil/adult_keel", "tidecoil/adult_back");
    private static final MobCuboid.Skin SAIL = skin("tidecoil/adult_sail_edge", "tidecoil/adult_sail", "tidecoil/adult_sail_cap");
    private static final MobCuboid.Skin BANNER = skin("tidecoil/adult_banner_edge", "tidecoil/adult_banner",
            "tidecoil/adult_banner_cap");
    private static final MobCuboid.Skin WEB = skin("tidecoil/adult_web_edge", "tidecoil/adult_web", "tidecoil/adult_web_cap");
    private static final MobCuboid.Skin BLADE = skin("tidecoil/adult_blade_edge", "tidecoil/adult_blade",
            "tidecoil/adult_blade_cap");
    private static final MobCuboid.Skin STREAMER = skin("tidecoil/adult_stream_edge", "tidecoil/adult_stream",
            "tidecoil/adult_stream_cap");
    private static final int[] WIDTH = {17,18,19,18,17,16,15,14,13,12,11,10,9,7,5};
    private static final int[] HEIGHT = {15,16,17,16,15,14,13,12,11,10,9,8,7,6,4};
    private static final float STEP = 9.5F;
    private static final WeakHashMap<Tidecoil, Wake> WAKES = new WeakHashMap<>();

    private AdultTidecoilRenderer() {}

    // Retain one heading per entity tick, independent of how many render passes run.
    private static final class Wake {
        private final float[] headings = new float[32];
        private int last;
        private float rush, oldRush;

        Wake(Tidecoil serpent) {
            last = serpent.tickCount;
            Arrays.fill(headings, serpent.yBodyRot);
            oldRush = rush = serpent.surging() ? 1 : 0;
        }

        void advance(Tidecoil serpent) {
            int now = serpent.tickCount;
            if (now == last) return;
            if (now < last || now - last >= headings.length) {
                Arrays.fill(headings, serpent.yBodyRot);
                last = now - 1;
                rush = serpent.surging() ? 1 : 0;
            }
            float before = headings[last & 31];
            int span = now - last;
            for (int i = 1; i <= span; ++i) {
                headings[(last + i) & 31] = Mth.rotLerp((float)i / span, before, serpent.yBodyRot);
                oldRush = rush;
                rush = Mth.clamp(rush + (serpent.surging() ? .5F : -.18F), 0, 1);
            }
            last = now;
        }

        float heading(int section, float tick) {
            int at = last - 2 * section;
            return Mth.rotLerp(tick, headings[(at - 1) & 31], headings[at & 31]);
        }
    }

    public static void renderModel(Tidecoil serpent, float tick, PoseStack pose, MultiBufferSource buffers,
                                   BlockModelShaper blocks, int light, int overlay) {
        var wake = WAKES.computeIfAbsent(serpent, Wake::new);
        wake.advance(serpent);
        float rush = Mth.lerp(tick, wake.oldRush, wake.rush);
        float age = serpent.tickCount + tick;
        float phase = age * .157F + serpent.walkAnimation.position(tick) * .34F + (serpent.getId() & 15);
        float body = Mth.rotLerp(tick, serpent.yBodyRotO, serpent.yBodyRot);
        float head = Mth.rotLerp(tick, serpent.yHeadRotO, serpent.yHeadRot);
        body = Mth.rotLerp(rush, body, head);
        float look = Mth.clamp(Mth.wrapDegrees(body - head), -25, 25);
        float pitch = Mth.clamp(Mth.lerp(tick, serpent.xRotO, serpent.getXRot()), -24, 24);
        float bite = Math.max(0, Mth.sin(serpent.getAttackAnim(tick) * Mth.PI));
        float flare = .5F * bite * (1 - rush);
        float swim = serpent.isInWater() ? 1 : .36F;
        var hide = new MobCuboid(pose, buffers, blocks, light, overlay);
        int rim = LightTexture.pack(Math.max(7, LightTexture.block(light)), LightTexture.sky(light));
        var fins = new MobCuboid(pose, buffers, blocks, rim, overlay);
        var eyes = new MobCuboid(pose, buffers, blocks, LightTexture.FULL_BRIGHT, overlay);

        pose.pushPose();
        move(pose, 0, 18.4F + swim * .8F * Mth.sin(phase * .5F) + 3 * flare - 2 * rush, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        pose.mulPose(Axis.ZP.rotation(.05F * swim * Mth.cos(phase) * (1 - rush)
                + Mth.HALF_PI * Math.min(1, serpent.deathTime / 12F)));
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(look));
        pose.mulPose(Axis.XP.rotationDegrees(-10 + pitch * .6F - flare * 13 + rush * 10 - bite * 4));
        face(pose, hide, fins, eyes, phase, flare, rush, bite);
        pose.popPose();
        spine(pose, hide, fins, wake, tick, body, phase, swim, flare, rush);
        pose.popPose();
    }

    private static void move(PoseStack pose, float x, float y, float z) {
        pose.translate(x / 16, y / 16, z / 16);
    }

    private static void face(PoseStack pose, MobCuboid hide, MobCuboid fins, MobCuboid eyes,
                             float phase, float flare, float rush, float bite) {
        hide.part(SKULL, 0, 0, 3.25F, 20, 14, 16);
        hide.part(NOSE, 0, -.35F, 17.75F, 13, 7, 16);
        hide.part(RIDGE, 0, 3.75F, 17, 6, 2, 14);
        for (int s = -1; s <= 1; s += 2) {
            eyes.part(s < 0 ? EYE.mirrorX() : EYE, s * 9.1F, 2.35F, 10.35F, 3, 3, 3);
            pose.pushPose();
            move(pose, s * 7.4F, 4.95F, 8.35F);
            pose.mulPose(Axis.ZP.rotation(s * .32F));
            pose.mulPose(Axis.YP.rotation(-s * .18F));
            hide.part(s < 0 ? BROW.mirrorX() : BROW, 0, 0, 0, 7, 3, 9);
            pose.popPose();
            crown(pose, hide, s);
            whiskers(pose, hide, fins, s, phase, flare, rush);
            // The long outer fang clears the lower lip even with the mouth shut.
            pose.pushPose();
            move(pose, s * 6.45F, -3.1F, 22);
            pose.mulPose(Axis.XP.rotation(.2F));
            pose.mulPose(Axis.ZP.rotation(s * .15F));
            hide.part(FANG, 0, -2.35F, 0, 3, 6, 3);
            hide.part(TOOTH, 0, -6.75F, -.3F, 2, 5, 2);
            pose.popPose();
            hide.part(TOOTH, s * 6.15F, -5.55F, 16.9F, 2, 5, 2);
            hide.part(TOOTH, s * 6.15F, -4.85F, 13.2F, 2, 5, 2);
        }
        pose.pushPose();
        move(pose, 0, 6.2F, 6);
        pose.mulPose(Axis.XP.rotation(-.44F));
        hide.part(HORN, 0, 3.6F, 0, 4, 10, 4);
        hide.part(TOOTH, 0, 10.1F, 0, 2, 5, 2);
        pose.popPose();
        move(pose, 0, -4.25F, 6);
        pose.mulPose(Axis.XP.rotation(.095F + .58F * flare + .18F * rush + .32F * bite));
        hide.part(JAW, 0, -1.4F, 8.75F, 11, 4, 20);
        for (int s = -1; s <= 1; s += 2) {
            hide.part(TOOTH, s * 4.7F, 1.8F, 13.25F, 2, 5, 2);
            hide.part(TOOTH, s * 4.45F, 1.2F, 17.25F, 2, 5, 2);
        }
    }

    private static void crown(PoseStack pose, MobCuboid hide, int s) {
        pose.pushPose();
        move(pose, s * 6.2F, 5.95F, 1.3F);
        pose.mulPose(Axis.XP.rotation(-.76F));
        pose.mulPose(Axis.ZP.rotation(-s * .55F));
        hide.part(s < 0 ? ROOT.mirrorX() : ROOT, 0, 3, 0, 6, 9, 7);
        move(pose, 0, 6.3F, 0);
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotation(-s * .58F));
        pose.mulPose(Axis.XP.rotation(-.2F));
        hide.part(TINE, 0, 3.75F, 0, 3, 9, 3);
        pose.popPose();
        pose.mulPose(Axis.ZP.rotation(s * .41F));
        pose.mulPose(Axis.XP.rotation(.35F));
        hide.part(HORN, 0, 4.35F, 0, 4, 10, 4);
        move(pose, 0, 8.5F, 0);
        pose.mulPose(Axis.XP.rotation(.62F));
        hide.part(TOOTH, 0, 1.95F, 0, 2, 5, 2);
        pose.popPose();
    }

    private static void whiskers(PoseStack pose, MobCuboid hide, MobCuboid fins, int s,
                                 float phase, float flare, float rush) {
        pose.pushPose();
        move(pose, s * 9.2F, -.8F, 3.1F);
        pose.mulPose(Axis.ZP.rotation(-s * .17F));
        hide.part(s < 0 ? GILL.mirrorX() : GILL, 0, 0, 0, 5, 9, 12);
        move(pose, s * 2.1F, .6F, -.75F);
        pose.mulPose(Axis.YP.rotation(-s * (.39F + .68F * flare - .25F * rush + .07F * Mth.sin(phase))));
        pose.mulPose(Axis.XP.rotation(.14F + flare * .28F));
        fins.part(s < 0 ? FAN.mirrorX() : FAN, 0, 0, -5.7F, 2, 10, 14);
        pose.popPose();
        // A flexible pair of chin barbels moves with the upper jaw, clear of the teeth.
        pose.pushPose();
        move(pose, s * 6.2F, -.75F, 24);
        pose.mulPose(Axis.YP.rotation(-s * (.78F + .28F * flare - .42F * rush)));
        pose.mulPose(Axis.XP.rotation(-.34F));
        hide.part(BARB, 0, 0, -3, 2, 2, 8);
        move(pose, 0, 0, -6);
        pose.mulPose(Axis.YP.rotation(s * (.44F + .23F * Mth.sin(phase))));
        pose.mulPose(Axis.XP.rotation(.18F * Mth.cos(phase)));
        fins.part(RAY, 0, 0, -3.3F, 1, 2, 8);
        pose.popPose();
    }

    private static void spine(PoseStack pose, MobCuboid hide, MobCuboid fins, Wake wake, float tick,
                              float body, float phase, float swim, float flare, float rush) {
        float yaw = 0, pitch = 0;
        for (int i = 0; i < WIDTH.length; i++) {
            float wave = phase - i * .64F;
            float trail = Mth.clamp(Mth.wrapDegrees(body - wake.heading(i, tick)), -72, 72) * Mth.DEG_TO_RAD;
            float bend = (.14F + i * .044F) * Mth.sin(wave) * (.45F + .55F * swim);
            float wanted = (bend + trail + flare * .005F * i * i) * (1 - .78F * rush);
            // A sharp turn travels down the spine. Limit each bend where the neck is thickest.
            float limit = .32F + i * .018F;
            yaw += Mth.clamp(wanted - yaw, -limit, limit);
            pitch = .103F * swim * Mth.cos(wave) - Math.max(0, 3-i) * (.049F + .054F * flare);
            pitch *= 1 - .73F * rush;
            pose.pushPose();
            pose.mulPose(Axis.YP.rotation(yaw));
            pose.mulPose(Axis.XP.rotation(pitch));
            move(pose, 0, 0, -STEP * .5F);
            armor(pose, hide, fins, i, wave, flare, rush);
            pose.popPose();
            // Transform the exact joint-to-joint vector. No cumulative roll or scale.
            float reach = STEP * Mth.cos(pitch);
            move(pose, -reach * Mth.sin(yaw), STEP * Mth.sin(pitch), -reach * Mth.cos(yaw));
        }
        pose.mulPose(Axis.YP.rotation(yaw + .30F * Mth.sin(phase - 9.6F)));
        pose.mulPose(Axis.XP.rotation(pitch));
        tail(pose, fins, phase, flare, rush);
    }

    private static void armor(PoseStack pose, MobCuboid hide, MobCuboid fins, int i,
                              float wave, float flare, float rush) {
        int width = WIDTH[i], height = HEIGHT[i];
        hide.part(BODY, 0, 0, 0, width, height, 16);
        if (i < 12) {
            hide.part(BELLY, 0, -height * .5F, 0, width - 3, 3, 11);
            for (int s = -1; s <= 1; s += 2) {
                pose.pushPose();
                move(pose, s * (width * .5F - .4F), .35F, 0);
                pose.mulPose(Axis.ZP.rotation(s * .17F));
                pose.mulPose(Axis.YP.rotation(-s * .12F));
                if (i < 7) hide.part(s < 0 ? ARMOR.mirrorX() : ARMOR, 0, 0, 0, 5, 12, 12);
                else hide.part(s < 0 ? PLATE.mirrorX() : PLATE, 0, 0, 0, 3, 8, 10);
                pose.popPose();
            }
        }
        if (i == 14) return;
        move(pose, 0, height * .5F, 0);
        hide.part(SADDLE, 0, 0, 0, width - 4, 3, 9);
        // Three crests separated by low scutes, tapering into the caudal stalk.
        if (i == 2 || i == 6 || i == 9 || i == 12) return;
        pose.mulPose(Axis.XP.rotation(-.62F + .43F * flare - .55F * rush + .07F * Mth.sin(wave)));
        if (i < 9) fins.part(SAIL, 0, 3.9F, 0, 3, 9, 8);
        if (i == 0 || i == 3 || i == 7 || i >= 10) {
            move(pose, 0, i >= 10 ? .2F : 7.5F, .35F);
            pose.mulPose(Axis.XP.rotation(-.27F));
            fins.part(BANNER, 0, 3, 0, 2, 7, 4);
        }
    }

    private static void tail(PoseStack pose, MobCuboid fins, float phase, float flare, float rush) {
        fins.part(WEB, 0, .45F, -4.5F, 2, 11, 13);
        float spread = .57F + flare * .24F - rush * .20F;
        for (int s = -1; s <= 1; s += 2) {
            pose.pushPose();
            move(pose, 0, s * 1.8F, 0);
            pose.mulPose(Axis.XP.rotation(s * spread));
            pose.mulPose(Axis.YP.rotation(s * .05F));
            fins.part(BLADE, 0, 0, -6, 3, 8, 14);
            move(pose, 0, 0, -11.5F);
            pose.mulPose(Axis.XP.rotation(-s * .23F));
            pose.mulPose(Axis.YP.rotation(.19F * Mth.sin(phase - 10.25F)));
            fins.part(STREAMER, 0, 0, -5, 2, 5, 12);
            if (s > 0) {
                move(pose, 0, 0, -10);
                pose.mulPose(Axis.YP.rotation(.22F * Mth.sin(phase - 10.9F)));
                fins.part(RAY, 0, 0, -3, 1, 2, 8);
            }
            pose.popPose();
        }
    }
}
