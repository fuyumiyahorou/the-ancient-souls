package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Map;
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

/** Jade scales, a silver mane and a pair of branched amber antlers. Forward is positive Z. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class MistkirinRenderer extends EntityRenderer<Mistkirin> {
    private static final MobCuboid.Skin BODY = MobCuboid.skin(
            "mistkirin/chest", "mistkirin/flank", "mistkirin/back", "mistkirin/belly");
    private static final MobCuboid.Skin NECK = MobCuboid.skin(
            "mistkirin/throat", "mistkirin/neck", "mistkirin/nape");
    private static final MobCuboid.Skin MANE = MobCuboid.skin(
            "mistkirin/ruff", "mistkirin/locks", "mistkirin/crest");
    private static final MobCuboid.Skin HEAD = MobCuboid.skin(
            "mistkirin/face", "mistkirin/cheek", "mistkirin/brow", "mistkirin/chin");
    private static final MobCuboid.Skin SNOUT = MobCuboid.skin(
            "mistkirin/nose", "mistkirin/lip", "mistkirin/bridge", "mistkirin/jaw");
    private static final MobCuboid.Skin EYE = MobCuboid.skin(
            "mistkirin/iris", "mistkirin/eye", "mistkirin/lash");
    private static final MobCuboid.Skin EAR = MobCuboid.skin(
            "mistkirin/ear", "mistkirin/edge", "mistkirin/eartip");
    private static final MobCuboid.Skin BEARD = MobCuboid.skin(
            "mistkirin/beard", "mistkirin/tassel", "mistkirin/chin_tip");
    private static final MobCuboid.Skin HORN = MobCuboid.skin(
            "mistkirin/horn", "mistkirin/horn_ridge", "mistkirin/horn_cap");
    private static final MobCuboid.Skin ANTLER = MobCuboid.skin(
            "mistkirin/antler", "mistkirin/antler_edge", "mistkirin/sun");
    private static final MobCuboid.Skin FORK = MobCuboid.skin(
            "mistkirin/fork", "mistkirin/fork_edge", "mistkirin/sun");
    private static final MobCuboid.Skin JEWEL = MobCuboid.skin(
            "mistkirin/jewel", "mistkirin/jewel", "mistkirin/sun");
    private static final MobCuboid.Skin WHISKER = MobCuboid.skin(
            "mistkirin/pearl", "mistkirin/whisker", "mistkirin/whisker_top");
    private static final MobCuboid.Skin CURL = MobCuboid.skin(
            "mistkirin/pearl", "mistkirin/curl", "mistkirin/curl_top");
    private static final MobCuboid.Skin THIGH = MobCuboid.skin(
            "mistkirin/leg", "mistkirin/haunch", "mistkirin/shoulder");
    private static final MobCuboid.Skin SHIN = MobCuboid.skin(
            "mistkirin/shin", "mistkirin/hock", "mistkirin/ankle");
    private static final MobCuboid.Skin HOOF = MobCuboid.skin(
            "mistkirin/cloven", "mistkirin/hoof", "mistkirin/sole");
    private static final MobCuboid.Skin TAIL = MobCuboid.skin(
            "mistkirin/tail", "mistkirin/tail_side", "mistkirin/tail_top");
    private static final MobCuboid.Skin PLUME = MobCuboid.skin(
            "mistkirin/plume", "mistkirin/plume_side", "mistkirin/plume_top", "mistkirin/plume_under");
    private static final MobCuboid.Skin TIP = MobCuboid.skin(
            "mistkirin/tip", "mistkirin/tip_side", "mistkirin/tip_top");

    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Mistkirin.TYPE.get(), MistkirinRenderer::new);
    }

    private MistkirinRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .58F;
    }

    @Override public ResourceLocation getTextureLocation(Mistkirin kirin) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(Mistkirin kirin, float yaw, float tick, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(kirin, yaw, tick, pose, buffers, light);
        if (!kirin.isInvisible()) renderModel(kirin, tick, pose, buffers, blocks, light,
                LivingEntityRenderer.getOverlayCoords(kirin, 0));
    }

    // The entity synchronizes a flag. Ease the pose in game ticks, independently of frame rate.
    private static final Map<Mistkirin, Bow> BOWS = new WeakHashMap<>();

    private static final class Bow {
        float last, value;

        Bow(Mistkirin kirin) {
            last = kirin.tickCount;
            value = kirin.blessing() ? 1 : 0;
        }

        float sample(float age, boolean blessing) {
            float delta = Math.max(0, age - last);
            last = age;
            value = Mth.clamp(value + delta * (blessing ? .16F : -.1F), 0, 1);
            return value * value * (3 - 2 * value);
        }
    }

    public static void renderModel(Mistkirin kirin, float tick, PoseStack pose, MultiBufferSource buffers,
                                   BlockModelShaper blocks, int light, int overlay) {
        if (!kirin.isBaby()) {
            AdultMistkirinRenderer.renderModel(kirin, tick, pose, buffers, blocks, light, overlay);
            return;
        }
        var model = new MobCuboid(pose, buffers, blocks, light, overlay);
        float age = kirin.tickCount + tick;
        float bow = BOWS.computeIfAbsent(kirin, Bow::new).sample(age, kirin.blessing());
        float body = Mth.rotLerp(tick, kirin.yBodyRotO, kirin.yBodyRot);
        float head = Mth.rotLerp(tick, kirin.yHeadRotO, kirin.yHeadRot);
        float turn = Mth.clamp(Mth.wrapDegrees(body - head), -35, 35);
        float walk = kirin.walkAnimation.position(tick) * .76F;
        float stride = Math.min(1, kirin.walkAnimation.speed(tick) * 1.55F);
        float rise = .10F * Mth.sin(age * .11F) - .17F * stride * Mth.cos(2 * walk) - .25F * bow;

        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        if (kirin.deathTime > 0)
            pose.mulPose(Axis.ZP.rotationDegrees(90 * Math.min(1, (kirin.deathTime + tick) / 14)));
        move(pose, 0, rise, 0);
        model.part(BODY, 0, 14.2F, 0, 9, 8, 16);
        for (int side = -1; side <= 1; side += 2) {
            for (int end = -1; end <= 1; end += 2) {
                float phase = walk + (side * end > 0 ? Mth.PI : 0) + .13F * end;
                leg(model, pose, side, end, phase, stride, rise);
            }
        }

        pose.pushPose();
        move(pose, 0, 15.9F, -7.2F);
        pose.mulPose(Axis.YP.rotation(.21F * Mth.sin(age * .115F)));
        pose.mulPose(Axis.XP.rotation(-.32F + .13F * Mth.sin(age * .094F) + .35F * bow));
        model.part(TAIL, 0, 0, -2.55F, 3, 3, 6);
        move(pose, 0, 0, -5.12F);
        pose.mulPose(Axis.YP.rotation(.24F * Mth.sin(age * .115F - .85F)));
        pose.mulPose(Axis.XP.rotation(-.73F + .14F * Mth.sin(age * .094F - 1)));
        model.part(PLUME, 0, 0, -3.1F, 4, 4, 7);
        move(pose, 0, 0, -6.28F);
        pose.mulPose(Axis.XP.rotation(.76F + .19F * Mth.sin(age * .094F - 2)));
        model.part(TIP, 0, 0, -2.27F, 2, 2, 5);
        move(pose, 0, 0, -4.32F);
        pose.mulPose(Axis.XP.rotation(.65F));
        pose.mulPose(Axis.YP.rotation(.26F));
        model.part(CURL, 0, 0, -1.28F, 1, 1, 3);
        pose.popPose();

        float tilt = .43F + bow * (.30F + .04F * Mth.sin(age * .24F)) + .032F * Mth.sin(walk) * stride;
        move(pose, 0, 15.3F, 5.6F);
        pose.mulPose(Axis.YP.rotationDegrees(turn * .42F));
        pose.mulPose(Axis.XP.rotation(tilt));
        model.part(NECK, 0, 3.6F, 0, 6, 9, 6);
        for (int i = 0; i < 3; i++) {
            pose.pushPose();
            move(pose, 0, 1.25F + i * 2.68F, -2.85F + i * .74F);
            pose.mulPose(Axis.XP.rotation(-.04F + i * .22F + .08F * Mth.sin(age * .15F - i)));
            pose.mulPose(Axis.YP.rotation(.095F * Mth.sin(age * .11F - i * .8F)));
            model.part(MANE, 0, 0, -2.25F, 4, 4, 6);
            pose.popPose();
        }

        move(pose, 0, 7.2F, 0);
        pose.mulPose(Axis.XP.rotation(-tilt));
        pose.mulPose(Axis.YP.rotationDegrees(turn * .58F));
        pose.mulPose(Axis.XP.rotation(.08F + .48F * bow + .025F * Mth.sin(age * .1F)
                + Mth.clamp(kirin.getXRot() * .005F, -.15F, .15F)));
        var gleam = bow > .3F ? new MobCuboid(pose, buffers, blocks, LightTexture.FULL_BRIGHT, overlay) : model;
        model.part(HEAD, 0, .85F, 2, 7, 6, 7);
        model.part(SNOUT, 0, -.94F, 6.8F, 5, 3, 4);
        gleam.part(JEWEL, 0, 2.17F, 5.29F, 1, 2, 1);
        pose.pushPose();
        move(pose, 0, -2, 5.1F);
        pose.mulPose(Axis.XP.rotation(-.48F * bow + .28F + .09F * Mth.sin(age * .16F)));
        model.part(BEARD, 0, -1.68F, 0, 2, 4, 2);
        pose.popPose();
        for (int side = -1; side <= 1; side += 2) {
            model.part(side < 0 ? EYE.mirrorX() : EYE, side * 2.69F, 1.19F, 4.69F, 2, 2, 2);
            pose.pushPose();
            move(pose, side * 3, 2.23F, .48F);
            pose.mulPose(Axis.ZP.rotation(-side * (.98F - bow * .28F + .08F * Mth.sin(age * .21F + side))));
            pose.mulPose(Axis.XP.rotation(-.35F));
            model.part(side < 0 ? EAR.mirrorX() : EAR, 0, 1.68F, 0, 2, 4, 1);
            pose.popPose();
            crown(model, gleam, pose, side);
            whisker(model, pose, side, age, bow);
        }
        pose.popPose();
    }

    // Two rigid links meet at the knee or hock. Hooves stay level and meet the ground during stance.
    private static void leg(MobCuboid model, PoseStack pose, int side, int end, float phase, float stride, float rise) {
        float forward = 2.6F * stride * Mth.sin(phase);
        float down = 11.45F + rise - 1.52F * stride * Math.max(0, Mth.cos(phase));
        float reach = Mth.sqrt(down * down + forward * forward);
        float line = (float) Math.atan2(-forward, down);
        float hip = line - end * (float) Math.acos(Mth.clamp((reach * reach - 24) / (10 * reach), -1, 1));
        float shin = line + end * (float) Math.acos(Mth.clamp((reach * reach + 24) / (14 * reach), -1, 1));
        pose.pushPose();
        move(pose, side * 3.54F, 12.45F, end * 5.48F);
        pose.mulPose(Axis.XP.rotation(hip));
        model.part(side < 0 ? THIGH.mirrorX() : THIGH, 0, -1.91F, 0, 3, 7, 4);
        move(pose, 0, -5, 0);
        pose.mulPose(Axis.XP.rotation(shin - hip));
        model.part(side < 0 ? SHIN.mirrorX() : SHIN, 0, -3.39F, 0, 2, 7, 2);
        move(pose, 0, -7, 0);
        pose.mulPose(Axis.XP.rotation(-shin));
        model.part(side < 0 ? HOOF.mirrorX() : HOOF, 0, 0, .36F, 3, 2, 4);
        pose.popPose();
    }

    private static void crown(MobCuboid model, MobCuboid gleam, PoseStack pose, int side) {
        pose.pushPose();
        move(pose, side * 1.77F, 3.36F, 1.57F);
        pose.mulPose(Axis.ZP.rotation(-side * .36F));
        pose.mulPose(Axis.XP.rotation(-.62F));
        model.part(side < 0 ? HORN.mirrorX() : HORN, 0, 1.75F, 0, 2, 4, 2);
        move(pose, 0, 3.28F, 0);
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotation(-side * .63F));
        pose.mulPose(Axis.XP.rotation(.82F));
        gleam.part(FORK, 0, 1.24F, 0, 1, 3, 1);
        pose.popPose();
        pose.mulPose(Axis.XP.rotation(-.42F));
        pose.mulPose(Axis.ZP.rotation(side * .24F));
        gleam.part(ANTLER, 0, 2.18F, 0, 1, 5, 1);
        move(pose, 0, 3.77F, 0);
        pose.mulPose(Axis.YP.rotation(side * .24F));
        pose.mulPose(Axis.XP.rotation(.94F));
        gleam.part(FORK, 0, 1.22F, 0, 1, 3, 1);
        pose.popPose();
    }

    private static void whisker(MobCuboid model, PoseStack pose, int side, float age, float bow) {
        pose.pushPose();
        move(pose, side * 2.06F, -.78F, 7.85F);
        pose.mulPose(Axis.YP.rotation(side * (1.36F - .15F * bow)));
        pose.mulPose(Axis.XP.rotation(.38F + .08F * Mth.sin(age * .17F) - .62F * bow));
        model.part(WHISKER, 0, 0, 1.78F, 1, 1, 4);
        move(pose, 0, 0, 3.52F);
        pose.mulPose(Axis.YP.rotation(side * .86F));
        pose.mulPose(Axis.XP.rotation(.32F + .18F * Mth.sin(age * .17F - .91F)));
        model.part(WHISKER, 0, 0, 1.86F, 1, 1, 4);
        move(pose, 0, 0, 3.68F);
        pose.mulPose(Axis.YP.rotation(side * .27F));
        pose.mulPose(Axis.XP.rotation(-1.26F - .14F * Mth.sin(age * .17F - 1.64F)));
        model.part(CURL, 0, 0, 1.23F, 1, 1, 3);
        pose.popPose();
    }

    private static void move(PoseStack pose, float x, float y, float z) {
        pose.translate(x / 16, y / 16, z / 16);
    }
}
