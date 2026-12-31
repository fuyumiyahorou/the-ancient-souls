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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Forked leaf clusters, knotted bark and amber eyes set into the brow. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class GnarledTreantRenderer extends EntityRenderer<GnarledTreant> {
    private static final MobCuboid.Skin LEG = MobCuboid.skin(
            "gnarled_treant/leg",
            "gnarled_treant/leg_side",
            "gnarled_treant/forearm_end");
    private static final MobCuboid.Skin HEEL = MobCuboid.skin(
            "gnarled_treant/heel",
            "gnarled_treant/heel_side",
            "gnarled_treant/heel_top",
            "gnarled_treant/sole");
    private static final MobCuboid.Skin TOE = MobCuboid.skin(
            "gnarled_treant/toe",
            "gnarled_treant/toe_side",
            "gnarled_treant/toe_top");
    private static final MobCuboid.Skin TRUNK = MobCuboid.skin(
            "gnarled_treant/trunk",
            "gnarled_treant/trunk_side",
            "gnarled_treant/trunk_end");
    private static final MobCuboid.Skin CHEST = MobCuboid.skin(
            "gnarled_treant/chest",
            "gnarled_treant/flank",
            "gnarled_treant/shoulder",
            "gnarled_treant/chest_base");
    private static final MobCuboid.Skin SAP = MobCuboid.skin(
            "gnarled_treant/sap",
            "gnarled_treant/sap_side",
            "gnarled_treant/sap_end");
    private static final MobCuboid.Skin UPPER_ARM = MobCuboid.skin(
            "gnarled_treant/upper_arm",
            "gnarled_treant/upper_arm",
            "gnarled_treant/upper_end");
    private static final MobCuboid.Skin FOREARM = MobCuboid.skin(
            "gnarled_treant/forearm",
            "gnarled_treant/forearm_side",
            "gnarled_treant/forearm_end");
    private static final MobCuboid.Skin FINGER = MobCuboid.skin(
            "gnarled_treant/finger",
            "gnarled_treant/finger",
            "gnarled_treant/finger_end");
    private static final MobCuboid.Skin HEAD = MobCuboid.skin(
            "gnarled_treant/head",
            "gnarled_treant/temple",
            "gnarled_treant/poll",
            "gnarled_treant/jaw");
    private static final MobCuboid.Skin BROW = MobCuboid.skin(
            "gnarled_treant/brow",
            "gnarled_treant/brow_edge",
            "gnarled_treant/brow_ridge");
    private static final MobCuboid.Skin IRIS = MobCuboid.skin(
            "gnarled_treant/iris",
            "gnarled_treant/iris_edge",
            "gnarled_treant/iris_top",
            "gnarled_treant/iris_base");
    private static final MobCuboid.Skin FORK = MobCuboid.skin(
            "gnarled_treant/fork",
            "gnarled_treant/fork",
            "gnarled_treant/fork_end");
    private static final MobCuboid.Skin LEAVES = MobCuboid.skin(
            "gnarled_treant/leaves",
            "gnarled_treant/leaves_side",
            "gnarled_treant/leaves_top",
            "gnarled_treant/leaves_under");
    private static final MobCuboid.Skin CREST = MobCuboid.skin(
            "gnarled_treant/crest",
            "gnarled_treant/crest_side",
            "gnarled_treant/crest_top",
            "gnarled_treant/leaves_under");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(GnarledTreant.TYPE.get(), GnarledTreantRenderer::new);
    }

    private GnarledTreantRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .56F;
    }

    @Override public ResourceLocation getTextureLocation(GnarledTreant treant) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(GnarledTreant treant, float yaw, float tick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        super.render(treant, yaw, tick, pose, buffers, light);
        if (treant.isInvisible()) return;
        int overlay = LivingEntityRenderer.getOverlayCoords(treant, 0);
        var model = new MobCuboid(pose, buffers, blocks, light, overlay);
        float body = Mth.rotLerp(tick, treant.yBodyRotO, treant.yBodyRot);
        float walk = Mth.cos(treant.walkAnimation.position(tick) * .68F) * treant.walkAnimation.speed(tick);
        float swing = Mth.sin(treant.getAttackAnim(tick) * Mth.PI);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        if (treant.deathTime > 0) {
            pose.mulPose(Axis.ZP.rotationDegrees(90 * Math.min((treant.deathTime + tick) / 16, 1)));
        }

        for (int side = -1; side <= 1; side += 2) {
            pose.pushPose();
            pose.translate(3.0 * side / 16, 11.0 / 16, 0);
            pose.mulPose(Axis.XP.rotation(walk * side * .68F));
            model.part(side < 0 ? LEG.mirrorX() : LEG, 0, -4, 0, 5, 10, 5);
            model.part(side < 0 ? HEEL.mirrorX() : HEEL, side * .5F, -9, .5F, 6, 4, 7);
            model.part(side < 0 ? TOE.mirrorX() : TOE, side * 1.5F, -10, 4, 2, 2, 4);
            pose.popPose();
        }

        pose.translate(0, .67 + Math.abs(walk) * .045, 0);
        pose.mulPose(Axis.XP.rotation(swing * .22F));
        pose.mulPose(Axis.ZP.rotation(.095F + walk * .06F));
        model.part(TRUNK, 0, 3.5F, 0, 9, 11, 8);
        pose.translate(0, .44, 0);
        pose.mulPose(Axis.ZP.rotation(-.17F));
        model.part(CHEST, 0, 3.5F, 0, 12, 9, 9);
        model.part(SAP, 0, 3, 4.5F, 4, 8, 2);

        for (int side = -1; side <= 1; side += 2) {
            pose.pushPose();
            pose.translate(6.5 * side / 16, 6.0 / 16, 0);
            // The long bough sweeps forward on contact. The opposite branch swings back for balance.
            float reach = swing * (side == -1 ? 1F : -.24F);
            pose.mulPose(Axis.XP.rotation(-.52F * walk * side - reach * 1.55F));
            pose.mulPose(Axis.ZP.rotation(.23F * side));
            model.part(side < 0 ? UPPER_ARM.mirrorX() : UPPER_ARM, 0, -3, 0, 4, 10, 4);
            pose.translate(0, -7.0 / 16, 0);
            pose.mulPose(Axis.ZP.rotation(-.33F * side));
            pose.mulPose(Axis.XP.rotation(-.3F - .15F * reach));
            model.part(side < 0 ? FOREARM.mirrorX() : FOREARM, 0, -3.5F, 0, 5, 9, 5);
            model.part(side < 0 ? FINGER.mirrorX() : FINGER, 0, -8, 1.5F, 3, 4, 3);
            pose.popPose();
        }

        pose.translate(0, .67, .095);
        pose.mulPose(Axis.YP.rotationDegrees(Mth.clamp(Mth.wrapDegrees(body - treant.getYHeadRot()), -50F, 50F)));
        pose.mulPose(Axis.XP.rotationDegrees(treant.getXRot() * .6F));
        model.part(HEAD, 0, 0, 0, 8, 7, 7);
        model.part(BROW, 0, .15F, 3.52F, 6, 2, 1);
        for (int side = -1; side <= 1; side += 2) {
            model.part(side < 0 ? IRIS.mirrorX() : IRIS, 1.68F * side, -.15F, 4.1F, 2, 1, 1);
            pose.pushPose();
            pose.translate(.155 * side, .1, -.06);
            pose.mulPose(Axis.ZP.rotation(-.52F * side));
            model.part(side < 0 ? FORK.mirrorX() : FORK, 0, 3, 0, 2, 8, 2);
            pose.translate(0, .34, 0);
            pose.mulPose(Axis.ZP.rotation(.52F * side));
            model.part(side < 0 ? LEAVES.mirrorX() : LEAVES, 0, side * .5F, 0, 8, 5, 8);
            pose.popPose();
        }
        model.part(CREST, 1, 4.67F, -2, 7, 4, 8);
        pose.popPose();
    }
}
