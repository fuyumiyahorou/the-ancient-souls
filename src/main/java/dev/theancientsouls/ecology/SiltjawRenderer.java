package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class SiltjawRenderer extends EntityRenderer<Siltjaw> {
    private static final MobCuboid.Skin HIDE = MobCuboid.skin(
            "siltjaw/chest", "siltjaw/flank", "siltjaw/back", "siltjaw/vent");
    private static final MobCuboid.Skin BELLY = MobCuboid.skin(
            "siltjaw/belly_end", "siltjaw/belly_side", "siltjaw/belly");
    private static final MobCuboid.Skin[] SCUTES = {
            MobCuboid.skin("siltjaw/scute_edge", "siltjaw/scute_edge", "siltjaw/hip_scute"),
            MobCuboid.skin("siltjaw/scute_edge", "siltjaw/scute_edge", "siltjaw/low_scute"),
            MobCuboid.skin("siltjaw/scute_edge", "siltjaw/scute_edge", "siltjaw/mid_scute"),
            MobCuboid.skin("siltjaw/scute_edge", "siltjaw/scute_edge", "siltjaw/high_scute"),
            MobCuboid.skin("siltjaw/scute_edge", "siltjaw/scute_edge", "siltjaw/neck_scute")
    };
    private static final MobCuboid.Skin ARM = MobCuboid.skin(
            "siltjaw/arm_front", "siltjaw/arm_end", "siltjaw/arm_top");
    private static final MobCuboid.Skin ELBOW = MobCuboid.skin(
            "siltjaw/elbow", "siltjaw/elbow", "siltjaw/knee");
    private static final MobCuboid.Skin FOOT = MobCuboid.skin(
            "siltjaw/claws", "siltjaw/foot_side", "siltjaw/foot_top", "siltjaw/sole");
    private static final MobCuboid.Skin[] TAIL = {
            MobCuboid.skin("siltjaw/tail_root", "siltjaw/root_side", "siltjaw/root_top", "siltjaw/root_belly"),
            MobCuboid.skin("siltjaw/tail_middle", "siltjaw/middle_side", "siltjaw/middle_top", "siltjaw/middle_belly"),
            MobCuboid.skin("siltjaw/tail_end", "siltjaw/end_side", "siltjaw/end_top", "siltjaw/end_belly"),
            MobCuboid.skin("siltjaw/tail_tip", "siltjaw/tip_side", "siltjaw/tip_top", "siltjaw/tip_belly")
    };
    private static final MobCuboid.Skin[] RIDGES = {
            MobCuboid.skin("siltjaw/root_edge", "siltjaw/scute_edge", "siltjaw/root_ridge"),
            MobCuboid.skin("siltjaw/middle_edge", "siltjaw/scute_edge", "siltjaw/middle_ridge"),
            MobCuboid.skin("siltjaw/end_edge", "siltjaw/scute_edge", "siltjaw/end_ridge"),
            MobCuboid.skin("siltjaw/tip_edge", "siltjaw/scute_edge", "siltjaw/tip_ridge")
    };
    private static final MobCuboid.Skin HEAD = MobCuboid.skin(
            "siltjaw/head", "siltjaw/cheek", "siltjaw/crown");
    private static final MobCuboid.Skin SNOUT = MobCuboid.skin(
            "siltjaw/snout", "siltjaw/muzzle", "siltjaw/bridge", "siltjaw/palate");
    private static final MobCuboid.Skin BROW = MobCuboid.skin(
            "siltjaw/brow_front", "siltjaw/brow_side", "siltjaw/brow_cap");
    private static final MobCuboid.Skin JAW = MobCuboid.skin(
            "siltjaw/jaw", "siltjaw/lower_lip", "siltjaw/tongue", "siltjaw/chin");
    private static final MobCuboid.Skin TOOTH = MobCuboid.skin(
            "siltjaw/fang", "siltjaw/fang", "siltjaw/fang_tip");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Siltjaw.TYPE.get(), SiltjawRenderer::new);
    }

    private SiltjawRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .55F;
    }

    @Override public ResourceLocation getTextureLocation(Siltjaw jaw) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(Siltjaw jaw, float yaw, float tick, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(jaw, yaw, tick, pose, buffers, light);
        if (jaw.isInvisible()) return;
        var model = new MobCuboid(pose, buffers, blocks, light, LivingEntityRenderer.getOverlayCoords(jaw, 0));
        float bodyYaw = Mth.rotLerp(tick, jaw.yBodyRotO, jaw.yBodyRot);
        float headYaw = Mth.rotLerp(tick, jaw.yHeadRotO, jaw.yHeadRot);
        float bite = Mth.sin(jaw.getAttackAnim(tick) * Mth.PI);
        float phase = jaw.walkAnimation.position(tick) * .9F;
        float speed = Math.min(jaw.walkAnimation.speed(tick) * 1.6F, 1);
        float age = jaw.tickCount + tick;
        boolean swimming = jaw.isInWater();

        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        if (jaw.deathTime > 0) pose.mulPose(Axis.ZP.rotationDegrees(90 * Math.min((jaw.deathTime + tick) / 12, 1)));
        if (swimming) pose.mulPose(Axis.YP.rotation(Mth.sin(age * .35F) * speed * .12F));
        model.part(HIDE, 0, 5, 0, 11, 6, 17);
        model.part(BELLY, 0, 2.5F, 0, 10, 2, 16);
        for (int side = -1; side <= 1; side += 2) {
            for (int row = -2; row <= 2; row++) {
                var scute = SCUTES[row + 2];
                model.part(side < 0 ? scute.mirrorX() : scute, side * 2, 8, row * 3.25F, 3, 1, 3);
            }
            for (int end = -1; end <= 1; end += 2) {
                float step = Mth.sin(phase) * speed * side * end;
                pose.pushPose();
                pose.translate(side * 4.0 / 16, 4.5 / 16, end * 5.5 / 16);
                if (swimming) {
                    pose.mulPose(Axis.YP.rotation(side * (.52F + .21F * Mth.sin(age * .36F + end) * speed)));
                    pose.mulPose(Axis.ZP.rotation(side * .40F));
                } else {
                    pose.mulPose(Axis.YP.rotation(side * step * .64F));
                    pose.translate(0, .07 * Math.max(0, Mth.cos(phase) * speed * side * end), 0);
                }
                model.part(side < 0 ? ARM.mirrorX() : ARM, side * 2, 0, 0, 5, 3, 3);
                model.part(side < 0 ? ELBOW.mirrorX() : ELBOW, side * 3.5F, -2, 0, 2, 4, 2);
                model.part(side < 0 ? FOOT.mirrorX() : FOOT, side * 3.5F, -3.5F, .5F, 3, 2, 4);
                pose.popPose();
            }
        }

        // Sweep from the hips to the tip, with each joint trailing the previous one.
        pose.pushPose();
        pose.translate(0, 4.5 / 16, -7.0 / 16);
        for (int i = 0; i < 4; i++) {
            float wave = Mth.sin(age * (swimming ? .35F : .16F) - i * .77F);
            pose.mulPose(Axis.YP.rotation(wave * (.045F + speed * (swimming ? .25F : .10F))));
            if (!swimming && i < 2) pose.mulPose(Axis.XP.rotation(-.13F));
            model.part(TAIL[i], 0, 0, -2, 8 - 2 * i, 5 - i, 5);
            model.part(RIDGES[i], 0, 2.5F - i * .5F, -2, 4 - i, 1, 3);
            pose.translate(0, 0, -.25);
        }
        pose.popPose();

        pose.translate(0, 5.0 / 16, (7.0 + bite) / 16);
        pose.mulPose(Axis.YP.rotationDegrees(Mth.clamp(Mth.wrapDegrees(bodyYaw - headYaw), -35, 35)));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.clamp(jaw.getXRot() * .27F, -12, 12) - bite * 8));
        model.part(HEAD, 0, .5F, 2.5F, 7, 3, 7);
        model.part(SNOUT, 0, .23F, 9.5F, 5, 3, 10);
        for (int side = -1; side <= 1; side += 2) {
            model.part(side < 0 ? BROW.mirrorX() : BROW, side * 2.51F, 2.78F, 4.5F, 2, 2, 3);
            model.part(Blocks.GOLD_BLOCK, side * 3.07F, 2.71F, 6.4F, 1, 1, 1);
            model.part(Blocks.BLACK_CONCRETE, side * 2.07F, 2.71F, 6.4F, 1, 1, 1);
            model.part(Blocks.BLACK_TERRACOTTA, side * 1.24F, 1.95F, 13, 1, 1, 1);
            for (int i = 0; i < 3; i++) {
                model.part(TOOTH, side * 2.46F, -1.5F, 7 + i * 3, 1, 2, 1);
            }
        }
        pose.mulPose(Axis.XP.rotationDegrees(2 + 25 * bite));
        model.part(JAW, 0, -1.75F, 7, 4, 2, 15);
        pose.popPose();
    }
}
