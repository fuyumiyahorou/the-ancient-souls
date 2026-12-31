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
public final class CinderbackRenderer extends EntityRenderer<Cinderback> {
    private static final MobCuboid.Skin BODY = MobCuboid.skin("cinderback/body_front", "cinderback/body_side", "cinderback/body_top");
    private static final MobCuboid.Skin BELLY = MobCuboid.skin("cinderback/belly_front", "cinderback/belly_side", "cinderback/belly_top", "cinderback/belly_bottom");
    private static final MobCuboid.Skin COOL_SHELL = MobCuboid.skin("cinderback/cool_rim", "cinderback/cool_side", "cinderback/cool_top");
    private static final MobCuboid.Skin HOT_SHELL = MobCuboid.skin("cinderback/hot_rim", "cinderback/hot_side", "cinderback/hot_top");
    private static final MobCuboid.Skin BROKEN_SHELL = MobCuboid.skin("cinderback/broken_rim", "cinderback/broken_side", "cinderback/broken_top");
    private static final MobCuboid.Skin RIDGE = MobCuboid.skin("cinderback/ridge_edge", "cinderback/ridge_edge", "cinderback/ridge_top");
    private static final MobCuboid.Skin LEG = MobCuboid.skin("cinderback/leg_front", "cinderback/leg_side", "cinderback/leg_top");
    private static final MobCuboid.Skin FOOT = MobCuboid.skin("cinderback/foot_front", "cinderback/foot_side", "cinderback/foot_top");
    private static final MobCuboid.Skin TAIL = MobCuboid.skin("cinderback/tail_front", "cinderback/tail_side", "cinderback/tail_top");
    private static final MobCuboid.Skin COOL_TAIL_SCUTE = MobCuboid.skin("cinderback/tail_scute_cool", "cinderback/tail_scute_cool", "cinderback/tail_scute_cool");
    private static final MobCuboid.Skin HOT_TAIL_SCUTE = MobCuboid.skin("cinderback/tail_scute_hot", "cinderback/tail_scute_hot", "cinderback/tail_scute_hot");
    private static final MobCuboid.Skin HEAD = MobCuboid.skin("cinderback/head_front", "cinderback/head_side", "cinderback/head_top");
    private static final MobCuboid.Skin JAW = MobCuboid.skin("cinderback/jaw_front", "cinderback/jaw_side", "cinderback/jaw_top", "cinderback/jaw_bottom");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Cinderback.TYPE.get(), CinderbackRenderer::new);
    }

    private CinderbackRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .44F;
    }

    @Override public ResourceLocation getTextureLocation(Cinderback lizard) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(Cinderback lizard, float yaw, float tick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        super.render(lizard, yaw, tick, pose, buffers, light);
        if (lizard.isInvisible()) return;
        var model = new MobCuboid(pose, buffers, blocks, light, LivingEntityRenderer.getOverlayCoords(lizard, 0));
        float bodyYaw = Mth.rotLerp(tick, lizard.yBodyRotO, lizard.yBodyRot);
        float headYaw = Mth.rotLerp(tick, lizard.yHeadRotO, lizard.yHeadRot);
        float phase = lizard.walkAnimation.position(tick) * 1.15F;
        float speed = Math.min(lizard.walkAnimation.speed(tick) * 1.6F, 1);
        float time = lizard.tickCount + tick;
        boolean shell = lizard.shelled();
        boolean hot = lizard.hot();

        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        if (lizard.deathTime > 0)
            pose.mulPose(Axis.ZP.rotationDegrees(90 * Math.min((lizard.deathTime + tick) / 12, 1)));

        model.part(BODY, 0, 7, 0, 12, 5, 15);
        model.part(BELLY, 0, 4, 0, 10, 3, 13);
        if (shell) {
            model.part(hot ? HOT_SHELL : COOL_SHELL, 0, 10, 0, 10, 2, 12);
            for (int row = -1; row <= 1; row++) {
                model.part(RIDGE, -3, 11.5F, row * 3.5F, 2, 1, 2);
                model.part(RIDGE, 3, 11.5F, row * 3.5F, 2, 1, 2);
            }
        } else {
            model.part(BROKEN_SHELL, 0, 10, 0, 9, 1, 11);
        }

        for (int side = -1; side <= 1; side += 2) {
            for (int end = -1; end <= 1; end += 2) {
                float stride = Mth.sin(phase + (side == end ? 0 : Mth.PI)) * speed;
                float pitch = stride * .42F;
                float roll = .12F + .08F * Math.abs(stride);
                // Support the lowest rotated foot corner on the ground, lifting the returning pair.
                float drop = Mth.cos(pitch) * (5 * Mth.cos(roll) - 2 * Mth.sin(roll))
                        + Mth.sin(pitch) * (pitch < 0 ? -1.5F : 3.5F);
                float lift = Math.max(0, -stride) * .65F;
                pose.pushPose();
                pose.translate(side * 5.5F / 16, (drop + lift) / 16, end * 5 / 16F);
                pose.mulPose(Axis.XP.rotation(pitch));
                pose.mulPose(Axis.ZP.rotation(side * roll));
                model.part(side < 0 ? LEG.mirrorX() : LEG, side * 2, -1, 0, 5, 3, 4);
                model.part(side < 0 ? FOOT.mirrorX() : FOOT, side * 3.5F, -4.5F, 1, 3, 5, 5);
                pose.popPose();
            }
        }

        pose.pushPose();
        pose.translate(0, 7.0 / 16, -7.0 / 16);
        for (int i = 0; i < 3; i++) {
            pose.mulPose(Axis.YP.rotation(Mth.sin(time * .17F - i * .65F) * (.04F + speed * .15F)));
            model.part(TAIL, 0, 0, -2, 7 - i * 2, 4 - i, 5);
            if (shell && i < 2) model.part(hot ? HOT_TAIL_SCUTE : COOL_TAIL_SCUTE,
                0, 2.5F - i * .5F, -2, 5 - i * 2, 1, 3);
            pose.translate(0, 0, -4.0 / 16);
        }
        pose.popPose();

        pose.translate(0, 7.0 / 16, 8.0 / 16);
        pose.mulPose(Axis.YP.rotationDegrees(Mth.clamp(Mth.wrapDegrees(bodyYaw - headYaw), -30, 30)));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.clamp(lizard.getXRot() * .25F, -10, 10)));
        model.part(HEAD, 0, 0, 1.4F, 6, 3, 8);
        model.part(JAW, 0, -1.9F, 3, 5, 2, 7);
        for (int side = -1; side <= 1; side += 2) {
            model.part(Blocks.ORANGE_TERRACOTTA, side * 3.4F, .5F, 2.8F, 1, 1, 1);
            model.part(Blocks.BLACK_CONCRETE, side * 3.4F, .5F, 3.8F, 1, 1, 1);
            model.part(Blocks.MAGMA_BLOCK, side * 2.2F, -1.5F, 6.9F, 1, 1, 1);
        }
        pose.popPose();
    }
}
