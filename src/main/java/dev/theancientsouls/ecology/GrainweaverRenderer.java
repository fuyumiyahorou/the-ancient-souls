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

/** A grain-shaped abdomen between four pairs of jointed legs. The knees fold in while lying in wait. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class GrainweaverRenderer extends EntityRenderer<Grainweaver> {
    private static final MobCuboid.Skin THORAX = MobCuboid.skin(
            "grainweaver/thorax",
            "grainweaver/thorax_side",
            "grainweaver/thorax_top",
            "grainweaver/thorax_base");
    private static final MobCuboid.Skin NECK = MobCuboid.skin(
            "grainweaver/neck",
            "grainweaver/neck_side",
            "grainweaver/neck_top");
    private static final MobCuboid.Skin KERNEL = MobCuboid.skin(
            "grainweaver/kernel",
            "grainweaver/kernel_side",
            "grainweaver/kernel_top",
            "grainweaver/kernel_base");
    private static final MobCuboid.Skin TIP = MobCuboid.skin(
            "grainweaver/tip",
            "grainweaver/tip_side",
            "grainweaver/tip_top");
    private static final MobCuboid.Skin AWN = MobCuboid.skin(
            "grainweaver/awn",
            "grainweaver/awn_side",
            "grainweaver/awn_top");
    private static final MobCuboid.Skin THIGH = MobCuboid.skin(
            "grainweaver/thigh",
            "grainweaver/joint",
            "grainweaver/thigh_top",
            "grainweaver/thigh_under");
    private static final MobCuboid.Skin SHIN = MobCuboid.skin(
            "grainweaver/shin",
            "grainweaver/joint",
            "grainweaver/shin_top",
            "grainweaver/shin_under");
    private static final MobCuboid.Skin MASK = MobCuboid.skin(
            "grainweaver/mask",
            "grainweaver/mask_side",
            "grainweaver/mask_top",
            "grainweaver/mask_base");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Grainweaver.TYPE.get(), GrainweaverRenderer::new);
    }

    private GrainweaverRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .32F;
    }

    @Override public ResourceLocation getTextureLocation(Grainweaver spider) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(Grainweaver spider, float yaw, float tick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        super.render(spider, yaw, tick, pose, buffers, light);
        if (spider.isInvisible()) return;
        int overlay = LivingEntityRenderer.getOverlayCoords(spider, 0);
        var model = new MobCuboid(pose, buffers, blocks, light, overlay);
        float body = Mth.rotLerp(tick, spider.yBodyRotO, spider.yBodyRot);
        float walk = Mth.cos(spider.walkAnimation.position(tick) * 1.5F) * spider.walkAnimation.speed(tick);
        float bite = Mth.sin(spider.getAttackAnim(tick) * Mth.PI);
        boolean tucked = spider.hidden();
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        pose.translate(0, (tucked ? 2.0 : 3.5) / 16, 0);
        if (spider.deathTime > 0) {
            pose.mulPose(Axis.ZP.rotationDegrees(180 * Math.min((spider.deathTime + tick) / 10, 1)));
        } else if (!spider.onGround()) {
            pose.mulPose(Axis.XP.rotation(Mth.clamp((float)-spider.getDeltaMovement().y, -.4F, .4F)));
        }

        model.part(THORAX, 0, 0, .5F, 4, 3, 5);
        model.part(NECK, 0, 0, 3.4F, 2, 2, 3);
        pose.pushPose();
        pose.translate(0, 0, -2.5 / 16);
        pose.mulPose(Axis.XP.rotation(tucked ? .09F : .26F));
        model.part(KERNEL, 0, 0, -.5F, 5, 4, 5);
        model.part(TIP, 0, 0, -3.5F, 3, 2, 2);
        model.part(AWN, 0, 2, -.5F, 1, 1, 5);
        pose.popPose();

        for (int side = -1; side <= 1; side += 2) {
            for (int pair = 0; pair < 4; pair++) {
                float step = walk * side * (pair % 2 == 0 ? 1 : -1);
                pose.pushPose();
                pose.translate(.085 * side, 0, (pair - 1.5) * .076);
                pose.mulPose(Axis.YP.rotation((1.5F - pair) * side * .58F + step * .32F));
                pose.mulPose(Axis.ZP.rotation(side * ((tucked ? .28F : .56F) + Math.max(0, step) * .44F)));
                model.part(side < 0 ? THIGH.mirrorX() : THIGH, side * 2, 0, 0, 4, 1, 1);
                pose.translate(4.0 * side / 16, 0, 0);
                // Splay the lower segments so the joint sides never occupy the same plane.
                pose.mulPose(Axis.YP.rotation((1.5F - pair) * side * .14F));
                // Fold at the knee when hiding. Both segments keep the same length in every pose.
                pose.mulPose(Axis.ZP.rotation(-side * (tucked ? .78F : 1.80F)));
                model.part(side < 0 ? SHIN.mirrorX() : SHIN, side * 3, 0, 0, 6, 1, 1);
                pose.popPose();
            }
        }

        pose.translate(0, 0, (4.5 + bite * .75) / 16);
        pose.mulPose(Axis.YP.rotationDegrees(Mth.clamp(Mth.wrapDegrees(body - spider.getYHeadRot()), -35F, 35F)));
        pose.mulPose(Axis.XP.rotationDegrees(spider.getXRot() * .6F));
        model.part(MASK, 0, .12F, 0, 3, 2, 3);
        for (int side = -1; side <= 1; side += 2) {
            model.part(Blocks.BLACK_CONCRETE, side * .89F, .52F, 1.6F, 1, 1, 1);
            model.part(Blocks.BONE_BLOCK, side * (.75F + .34F * bite), -.65F, 1.75F, 1, 1, 1);
        }
        pose.popPose();
    }
}
