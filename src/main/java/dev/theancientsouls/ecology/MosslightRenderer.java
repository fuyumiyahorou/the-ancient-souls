package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.LightTexture;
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

/** Flat, hinged wings and a mossy body assembled from atlas pixels at model scale. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class MosslightRenderer extends EntityRenderer<Mosslight> {
    private static final MobCuboid.Skin FORE = MobCuboid.skin(
        "mosslight/fore_rim", "mosslight/fore_edge", "mosslight/fore", "mosslight/fore_under");
    private static final MobCuboid.Skin FORE_TIP = MobCuboid.skin(
        "mosslight/fore_tip_rim", "mosslight/fore_tip_edge", "mosslight/fore_tip", "mosslight/fore_tip_under");
    private static final MobCuboid.Skin HIND = MobCuboid.skin(
        "mosslight/hind_rim", "mosslight/hind_edge", "mosslight/hind", "mosslight/hind_under");
    private static final MobCuboid.Skin HIND_TIP = MobCuboid.skin(
        "mosslight/hind_tip_rim", "mosslight/hind_tip_edge", "mosslight/hind_tip", "mosslight/hind_tip_under");
    private static final MobCuboid.Skin THORAX = MobCuboid.skin(
        "mosslight/chest", "mosslight/flank", "mosslight/collar", "mosslight/belly");
    private static final MobCuboid.Skin HEAD = MobCuboid.skin(
        "mosslight/face", "mosslight/cheek", "mosslight/crown", "mosslight/chin");
    private static final MobCuboid.Skin TAIL = MobCuboid.skin(
        "mosslight/tail_end", "mosslight/tail_side", "mosslight/tail", "mosslight/tail_under");
    private static final MobCuboid.Skin ANTENNA = MobCuboid.skin(
        "mosslight/antenna", "mosslight/antenna", "mosslight/pollen", "mosslight/socket");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Mosslight.TYPE.get(), MosslightRenderer::new);
    }

    private MosslightRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .24F;
    }

    @Override public ResourceLocation getTextureLocation(Mosslight moth) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(Mosslight moth, float yaw, float tick, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(moth, yaw, tick, pose, buffers, light);
        if (moth.isInvisible()) return;
        var model = new MobCuboid(pose, buffers, blocks, light, LivingEntityRenderer.getOverlayCoords(moth, 0));
        float age = moth.tickCount + tick;
        float flap = Mth.sin(age * .78F) * .46F + (moth.dustTicks() > 0 ? .25F : 0);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(tick, moth.yBodyRotO, moth.yBodyRot)));
        if (moth.deathTime > 0) pose.mulPose(Axis.ZP.rotationDegrees(90 * Math.min((moth.deathTime + tick) / 12, 1)));
        pose.translate(0, Mth.sin(age * .19F) * .025F, 0);

        // Hinges meet the thorax and keep every adjoining panel slightly inside its neighbor.
        for (int side = -1; side <= 1; side += 2) {
            pose.pushPose();
            pose.translate(side * 2.0 / 16, 9.0 / 16, 0);
            pose.mulPose(Axis.ZP.rotation(side * flap));
            model.part(side < 0 ? FORE.mirrorX() : FORE, side * 3, 0, 2, 6, 1, 6);
            model.part(side < 0 ? FORE_TIP.mirrorX() : FORE_TIP, side * 7, 1, 3, 5, 1, 4);
            model.part(side < 0 ? HIND.mirrorX() : HIND, side * 3, -1, -3, 6, 1, 5);
            model.part(side < 0 ? HIND_TIP.mirrorX() : HIND_TIP, side * 7, -2, -4, 5, 1, 3);
            pose.popPose();
        }

        model.part(THORAX, 0, 9, -1, 4, 5, 7);
        // Animal can load a negative Age even though this species has no breeding recipe.
        boolean young = moth.isBaby();
        float eyeX = young ? 1.5F : .99F;
        float eyeY = young ? 10 : 9.65F;
        float eyeZ = young ? 6 : 5.18F;
        var glow = new MobCuboid(pose, buffers, blocks, LightTexture.FULL_BRIGHT,
            LivingEntityRenderer.getOverlayCoords(moth, 0));
        if (young) glow.part(HEAD, 0, 9, 4, 3, 3, 3);
        else glow.part(HEAD, 0, 9, 3.75F, 2, 2, 3);
        model.part(TAIL, 0, 9, young ? -4 : -5, 3, 3, 4);
        for (int side = -1; side <= 1; side += 2) {
            model.part(Blocks.BLACK_CONCRETE, side * eyeX, eyeY, eyeZ, 1, 1, 1);
            pose.pushPose();
            pose.translate(side * eyeX / 16, (eyeY + .5F) / 16, eyeZ / 16);
            pose.mulPose(Axis.ZP.rotation((young ? side : -side) * (.20F + Mth.sin(age * .16F) * .07F)));
            model.part(ANTENNA, side * (young ? .5F : .16F), young ? 2 : 1.7F, 0, 1, 4, 1);
            pose.popPose();
        }
        pose.popPose();
    }
}
