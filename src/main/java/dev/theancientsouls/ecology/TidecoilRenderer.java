package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.MobCuboid.skin;

/** The first pivot is behind the eyes. Every scute and fin inherits its own joint's motion. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class TidecoilRenderer extends EntityRenderer<Tidecoil> {
    private static final MobCuboid.Skin HEAD = skin("tidecoil/mask", "tidecoil/cheek",
            "tidecoil/crown", "tidecoil/throat");
    private static final MobCuboid.Skin SNOUT = skin("tidecoil/nostrils", "tidecoil/muzzle",
            "tidecoil/bridge", "tidecoil/palate");
    private static final MobCuboid.Skin JAW = skin("tidecoil/lip", "tidecoil/jaw",
            "tidecoil/tongue", "tidecoil/chin");
    private static final MobCuboid.Skin BROW = skin("tidecoil/brow", "tidecoil/temple", "tidecoil/visor");
    private static final MobCuboid.Skin EYE = skin("tidecoil/iris", "tidecoil/iris", "tidecoil/lid");
    private static final MobCuboid.Skin FANG = skin("tidecoil/fang", "tidecoil/fang", "tidecoil/ivory");
    private static final MobCuboid.Skin HORN = skin("tidecoil/horn", "tidecoil/horn", "tidecoil/horn_cap");
    private static final MobCuboid.Skin PRONG = skin("tidecoil/prong", "tidecoil/prong", "tidecoil/ivory");
    private static final MobCuboid.Skin GILL = skin("tidecoil/gill_edge", "tidecoil/gill", "tidecoil/gill_rim");
    private static final MobCuboid.Skin SAIL = skin("tidecoil/sail_edge", "tidecoil/sail", "tidecoil/sail_rim");
    private static final MobCuboid.Skin CREST = skin("tidecoil/crest_edge", "tidecoil/crest", "tidecoil/crest_rim");
    private static final MobCuboid.Skin UPPER = skin("tidecoil/crest_edge", "tidecoil/upper", "tidecoil/upper_rim");
    private static final MobCuboid.Skin LOWER = skin("tidecoil/lower_edge", "tidecoil/lower", "tidecoil/lower_rim");
    private static final MobCuboid.Skin[] SPINE = {
            skin("tidecoil/collar", "tidecoil/collar_side", "tidecoil/collar_top", "tidecoil/collar_belly"),
            skin("tidecoil/mantle", "tidecoil/mantle_side", "tidecoil/mantle_top", "tidecoil/mantle_belly"),
            skin("tidecoil/ribs", "tidecoil/ribs_side", "tidecoil/ribs_top", "tidecoil/ribs_belly"),
            skin("tidecoil/waist", "tidecoil/waist_side", "tidecoil/waist_top", "tidecoil/waist_belly"),
            skin("tidecoil/stem", "tidecoil/stem_side", "tidecoil/stem_top", "tidecoil/stem_belly"),
            skin("tidecoil/knot", "tidecoil/knot_side", "tidecoil/knot_top", "tidecoil/knot_belly"),
            skin("tidecoil/fork", "tidecoil/fork_side", "tidecoil/fork_top", "tidecoil/fork_belly")
    };

    private final BlockModelShaper blocks;
    private static final WeakHashMap<Tidecoil, Motion> MOTIONS = new WeakHashMap<>();

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Tidecoil.TYPE.get(), TidecoilRenderer::new);
    }

    private TidecoilRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .48F;
    }

    @Override public ResourceLocation getTextureLocation(Tidecoil serpent) { return InventoryMenu.BLOCK_ATLAS; }

    // Blend the lunge by entity time so a second render pass cannot advance the pose.
    private record Motion(float start, float fromRush, float rush) {
        float rush(float age) {
            float t = Mth.clamp((age - start) / (rush > 0 ? 2 : 4), 0, 1);
            return Mth.lerp(t * t * (3 - 2 * t), fromRush, rush);
        }
    }

    private static Motion motion(Tidecoil serpent, float age) {
        float rush = serpent.surging() && serpent.deathTime == 0 ? 1 : 0;
        var last = MOTIONS.get(serpent);
        if (last == null || age < last.start || last.rush != rush) {
            last = new Motion(age, last == null ? rush : last.rush(age), rush);
            MOTIONS.put(serpent, last);
        }
        return last;
    }

    @Override public void render(Tidecoil serpent, float yaw, float tick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        super.render(serpent, yaw, tick, pose, buffers, light);
        if (!serpent.isInvisible()) renderModel(serpent, tick, pose, buffers, blocks, light,
                LivingEntityRenderer.getOverlayCoords(serpent, 0));
    }

    public static void renderModel(Tidecoil serpent, float tick, PoseStack pose, MultiBufferSource buffers,
                                   BlockModelShaper blocks, int light, int overlay) {
        if (!serpent.isBaby()) {
            AdultTidecoilRenderer.renderModel(serpent, tick, pose, buffers, blocks, light, overlay);
            return;
        }
        float age = serpent.tickCount + tick;
        float rush = motion(serpent, age).rush(age);
        float phase = age * .235F + serpent.walkAnimation.position(tick) * .48F + (serpent.getId() & 15);
        float swim = serpent.isInWater() ? 1 : .35F;
        var hide = new MobCuboid(pose, buffers, blocks, light, overlay);
        int finLight = LightTexture.pack(Math.max(8, LightTexture.block(light)), LightTexture.sky(light));
        var fins = new MobCuboid(pose, buffers, blocks, finLight, overlay);
        var eyes = new MobCuboid(pose, buffers, blocks, LightTexture.FULL_BRIGHT, overlay);
        float body = Mth.rotLerp(tick, serpent.yBodyRotO, serpent.yBodyRot);
        float head = Mth.rotLerp(tick, serpent.yHeadRotO, serpent.yHeadRot);
        body = Mth.rotLerp(rush, body, head);
        float look = Mth.clamp(Mth.wrapDegrees(body - head), -28, 28);
        float pitch = Mth.clamp(Mth.lerp(tick, serpent.xRotO, serpent.getXRot()), -22, 22);
        float bite = Math.max(0, Mth.sin(serpent.getAttackAnim(tick) * Mth.PI));
        // The gills fan out as the jaws close after contact.
        float flare = .5F * bite * (1 - rush);
        pose.pushPose();
        pose.translate(0, (6.8F + swim * .42F * Mth.sin(phase * .5F) + flare * 1.1F) / 16, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        pose.mulPose(Axis.XP.rotationDegrees(pitch * .32F * swim - flare * 4));
        pose.mulPose(Axis.ZP.rotation(.075F * swim * Mth.cos(phase) * (1 - rush)
                + Mth.HALF_PI * Math.min(1, serpent.deathTime / 12F)));
        face(pose, hide, fins, eyes, look, pitch, phase, flare, rush, bite);
        spine(pose, hide, fins, phase, swim, flare, rush);
        pose.popPose();
    }

    private static void face(PoseStack pose, MobCuboid hide, MobCuboid fins, MobCuboid eyes,
                             float look, float pitch, float phase, float flare, float rush, float bite) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(look));
        pose.mulPose(Axis.XP.rotationDegrees(pitch * .55F - flare * 13 - bite * 5));
        hide.part(HEAD, 0, .65F, 3, 10, 7, 8);
        hide.part(SNOUT, 0, .3F, 8.9F, 7, 3, 5);
        for (int s = -1; s <= 1; s += 2) {
            eyes.part(s < 0 ? EYE.mirrorX() : EYE, s * 4.25F, 1.45F, 6.6F, 2, 2, 2);
            hide.part(FANG, s * 2.8F, -1.95F, 10, 1, 2, 1);
            pose.pushPose();
            pose.translate(s * 3.6F / 16, 3.1F / 16, 5.75F / 16);
            pose.mulPose(Axis.ZP.rotation(s * .24F));
            hide.part(s < 0 ? BROW.mirrorX() : BROW, 0, 0, 0, 3, 2, 4);
            pose.popPose();

            // Forked ivory crown, with the upper tine bending back towards the midline.
            pose.pushPose();
            pose.translate(s * 3.25F / 16, 3.75F / 16, 2F / 16);
            pose.mulPose(Axis.XP.rotation(-.72F));
            pose.mulPose(Axis.ZP.rotation(-s * .47F));
            hide.part(s < 0 ? HORN.mirrorX() : HORN, 0, 1.85F, 0, 2, 5, 2);
            pose.translate(0, 3.8F / 16, 0);
            pose.mulPose(Axis.ZP.rotation(s * .70F));
            hide.part(PRONG, 0, 1.25F, 0, 1, 3, 1);
            pose.popPose();

            pose.pushPose();
            pose.translate(s * 4.65F / 16, .4F / 16, 2.5F / 16);
            pose.mulPose(Axis.YP.rotation(-s * (.44F + .77F * flare - .24F * rush + .075F * Mth.cos(phase))));
            pose.mulPose(Axis.XP.rotation(.14F + flare * .18F));
            fins.part(s < 0 ? GILL.mirrorX() : GILL, 0, 0, -2.55F, 1, 4, 6);
            pose.popPose();
        }
        pose.translate(0, -1.35F / 16, 3.1F / 16);
        pose.mulPose(Axis.XP.rotation(.04F + .48F * flare + .13F * rush + .30F * bite));
        hide.part(JAW, 0, -.95F, 4, 6, 2, 8);
        pose.popPose();
    }

    private static void spine(PoseStack pose, MobCuboid hide, MobCuboid fins,
                              float phase, float swim, float flare, float rush) {
        // Use differences of successive tangents. The tail sweeps wider without
        // accumulating the same rotation at every joint during a change of direction.
        float previousYaw = 0, previousPitch = 0;
        for (int i = 0; i < SPINE.length; i++) {
            float wave = phase - .83F * i;
            float yaw = (.22F + .061F * i) * Mth.sin(wave) * (.62F + .38F * swim) * (1 - .55F * rush)
                    + flare * .025F * i * i;
            float pitch = .12F * swim * Mth.cos(wave * .8F) + .13F * flare * Mth.sin(i * .8F);
            pose.mulPose(Axis.YP.rotation(yaw - previousYaw));
            pose.mulPose(Axis.XP.rotation(pitch - previousPitch));
            previousYaw = yaw;
            previousPitch = pitch;
            int height = 8 - i;
            // Eight-pixel plates overlap by 2.5 pixels. Successive cross sections
            // narrow by one pixel, keeping neighboring side faces on distinct planes.
            hide.part(SPINE[i], 0, 0, -2.75F, 9 - i, height, 8);
            if (i < 6) {
                pose.pushPose();
                pose.translate(0, (height * .5F - .35F) / 16, -2.5F / 16);
                pose.mulPose(Axis.XP.rotation(-.55F + .38F * flare - .35F * rush + .08F * Mth.sin(wave)));
                if (i < 3) fins.part(SAIL, 0, 1.4F, 0, 1, 4, 4);
                else fins.part(CREST, 0, 1.05F, 0, 1, 3, 3);
                pose.popPose();
            }
            pose.translate(0, 0, -5.5F / 16);
        }
        pose.mulPose(Axis.YP.rotation(.27F * Mth.sin(phase - 5.8F)));
        float spread = .41F + .27F * flare - .18F * rush;
        pose.pushPose();
        pose.mulPose(Axis.XP.rotation(spread));
        fins.part(UPPER, 0, 1.25F, -3.35F, 1, 3, 8);
        pose.popPose();
        pose.mulPose(Axis.XP.rotation(-spread));
        pose.mulPose(Axis.YP.rotation(.05F));
        fins.part(LOWER, 0, -.9F, -2.4F, 1, 2, 6);
    }
}
