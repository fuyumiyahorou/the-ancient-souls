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
public final class CragplumeRenderer extends EntityRenderer<Cragplume> {
    private static final MobCuboid.Skin BODY = MobCuboid.skin("cragplume/body_front", "cragplume/body_side",
        "cragplume/body_top", "cragplume/body_under");
    private static final MobCuboid.Skin BREAST = MobCuboid.skin("cragplume/breast_front", "cragplume/breast_side",
        "cragplume/breast_top", "cragplume/breast_under");
    private static final MobCuboid.Skin MASK = MobCuboid.skin("cragplume/mask_front", "cragplume/mask_side",
        "cragplume/mask_top");
    private static final MobCuboid.Skin BEAK = MobCuboid.skin("cragplume/beak_front", "cragplume/beak_side",
        "cragplume/beak_top");
    private static final MobCuboid.Skin HOOK = MobCuboid.skin("cragplume/hook_edge", "cragplume/hook_side",
        "cragplume/hook_top");
    private static final MobCuboid.Skin TOE = MobCuboid.skin("cragplume/toe_edge", "cragplume/toe_side",
        "cragplume/toe_top");
    private static final MobCuboid.Skin LEG = MobCuboid.skin("cragplume/leg_front", "cragplume/leg_side",
        "cragplume/leg_top");
    private static final MobCuboid.Skin TALON = MobCuboid.skin("cragplume/talon_front", "cragplume/talon_side",
        "cragplume/talon_top");
    private static final MobCuboid.Skin INNER_WING = MobCuboid.skin("cragplume/wing_inner_edge", "cragplume/wing_inner_side",
        "cragplume/wing_inner_top", "cragplume/wing_inner_under");
    private static final MobCuboid.Skin OUTER_WING = MobCuboid.skin("cragplume/wing_outer_edge", "cragplume/wing_outer_side",
        "cragplume/wing_outer_top", "cragplume/wing_outer_under");
    private static final MobCuboid.Skin INNER_FEATHER = MobCuboid.skin("cragplume/feather_edge", "cragplume/feather_side",
        "cragplume/feather_top");
    private static final MobCuboid.Skin OUTER_FEATHER = MobCuboid.skin("cragplume/feather_tip_edge", "cragplume/feather_tip_side",
        "cragplume/feather_tip_top");
    private static final MobCuboid.Skin TAIL = MobCuboid.skin("cragplume/tail_edge", "cragplume/tail_side",
        "cragplume/tail_top");
    private static final MobCuboid.Skin TAIL_FAN = MobCuboid.skin("cragplume/tail_fan_edge", "cragplume/tail_fan_side",
        "cragplume/tail_fan_top");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Cragplume.TYPE.get(), CragplumeRenderer::new);
    }

    private CragplumeRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .65F;
    }

    @Override public ResourceLocation getTextureLocation(Cragplume bird) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(Cragplume bird, float yaw, float tick, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(bird, yaw, tick, pose, buffers, light);
        if (bird.isInvisible()) return;
        var model = new MobCuboid(pose, buffers, blocks, light, LivingEntityRenderer.getOverlayCoords(bird, 0));
        float bodyYaw = Mth.rotLerp(tick, bird.yBodyRotO, bird.yBodyRot);
        float flap = Mth.sin((bird.tickCount + tick) * .48F) * .38F;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        if (bird.deathTime > 0) pose.mulPose(Axis.ZP.rotationDegrees(90 * Math.min((bird.deathTime + tick) / 12, 1)));
        model.part(BODY, 0, 9, 0, 8, 6, 11);
        model.part(BREAST, 0, 7, 4, 6, 3, 5);
        model.part(MASK, 0, 10.8F, 6.4F, 4, 4, 5);
        model.part(BEAK, 0, 10.16F, 9.68F, 2, 2, 3);
        pose.pushPose();
        pose.translate(0, 10.02F / 16, 10.84F / 16);
        pose.mulPose(Axis.XP.rotation(.82F));
        model.part(HOOK, 0, 0, .76F, 1, 2, 2);
        pose.popPose();
        for (int side = -1; side <= 1; side += 2) {
            model.part(Blocks.BLACK_CONCRETE, side * 1.91F, 11.1F, 8.34F, 1, 1, 1);
            model.part(LEG, side * 2, 4, 2, 2, 5, 2);
            model.part(TALON, side * 2, 1.86F, 2.42F, 3, 2, 3);
            for (int toe = -1; toe <= 1; toe += 2) {
                pose.pushPose();
                pose.translate((side * 2 + toe * .78F) / 16, 1.68F / 16, 3.62F / 16);
                pose.mulPose(Axis.YP.rotation(toe * .17F));
                pose.mulPose(Axis.XP.rotation(.4F));
                model.part(TOE, 0, 0, 1, 1, 1, 2);
                pose.popPose();
            }
            pose.pushPose();
            pose.translate(side * 3 / 16F, 11 / 16F, -1 / 16F);
            pose.mulPose(Axis.ZP.rotation(side * (.12F + flap)));
            // Each rigid plate overlaps its neighbor slightly so the animated wing remains joined.
            model.part(side < 0 ? INNER_WING.mirrorX() : INNER_WING, side * 5, 0, 0, 9, 2, 6);
            model.part(side < 0 ? INNER_FEATHER.mirrorX() : INNER_FEATHER, side * 6, -2, -1, 6, 2, 4);
            pose.translate(side * 9 / 16F, 0, 0);
            pose.mulPose(Axis.ZP.rotation(side * (.12F + flap * .55F)));
            model.part(side < 0 ? OUTER_WING.mirrorX() : OUTER_WING, side * 4, 0, 0, 9, 2, 7);
            model.part(side < 0 ? OUTER_FEATHER.mirrorX() : OUTER_FEATHER, side * 6.5F, -2, -1, 4, 2, 5);
            pose.popPose();
            model.part(side < 0 ? TAIL_FAN.mirrorX() : TAIL_FAN, side * 2, 8, -7.55F, 3, 2, 7);
        }
        model.part(TAIL, 0, 8, -10.1F, 3, 1, 5);
        pose.popPose();
    }
}
