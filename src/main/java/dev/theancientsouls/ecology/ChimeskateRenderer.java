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
public final class ChimeskateRenderer extends EntityRenderer<Chimeskate> {
    private static final MobCuboid.Skin BODY = MobCuboid.skin("chimeskate/body_front", "chimeskate/body_side",
        "chimeskate/body_top", "chimeskate/body_belly");
    private static final MobCuboid.Skin RIDGE = MobCuboid.skin("chimeskate/ridge_front", "chimeskate/ridge_side",
        "chimeskate/ridge_top", "chimeskate/ridge_belly");
    private static final MobCuboid.Skin HEAD = MobCuboid.skin("chimeskate/head_front", "chimeskate/head_side",
        "chimeskate/head_top", "chimeskate/head_belly");
    private static final MobCuboid.Skin TAIL = MobCuboid.skin("chimeskate/tail_front", "chimeskate/tail_side",
        "chimeskate/tail_top", "chimeskate/tail_belly");
    private static final MobCuboid.Skin STEM = MobCuboid.skin("chimeskate/stem_edge", "chimeskate/stem_side",
        "chimeskate/stem_top", "chimeskate/stem_belly");
    private static final MobCuboid.Skin WHIP = MobCuboid.skin("chimeskate/whip_end", "chimeskate/whip_side",
        "chimeskate/whip_top");
    private static final MobCuboid.Skin DISC = MobCuboid.skin("chimeskate/disc_edge", "chimeskate/disc_side",
        "chimeskate/disc_top", "chimeskate/disc_belly");
    private static final MobCuboid.Skin WING = MobCuboid.skin("chimeskate/wing_edge", "chimeskate/wing_side",
        "chimeskate/wing_top", "chimeskate/wing_belly");
    private static final MobCuboid.Skin TIP = MobCuboid.skin("chimeskate/tip_edge", "chimeskate/tip_side",
        "chimeskate/tip_top", "chimeskate/tip_belly");
    private static final MobCuboid.Skin SPUR = MobCuboid.skin("chimeskate/spur_edge", "chimeskate/spur_side",
        "chimeskate/spur_top", "chimeskate/spur_belly");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Chimeskate.TYPE.get(), ChimeskateRenderer::new);
    }

    private ChimeskateRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .45F;
    }

    @Override public ResourceLocation getTextureLocation(Chimeskate skate) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(Chimeskate skate, float yaw, float tick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        super.render(skate, yaw, tick, pose, buffers, light);
        if (skate.isInvisible()) return;
        var model = new MobCuboid(pose, buffers, blocks, light, LivingEntityRenderer.getOverlayCoords(skate, 0));
        float age = skate.tickCount + tick;
        float bodyYaw = Mth.rotLerp(tick, skate.yBodyRotO, skate.yBodyRot);
        float pulse = Mth.sin(age * .24F);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        if (skate.deathTime > 0) pose.mulPose(Axis.ZP.rotationDegrees(80 * Math.min((skate.deathTime + tick) / 12, 1)));
        pose.mulPose(Axis.ZP.rotation(pulse * .055F));
        model.part(BODY, 0, 8, 0, 8, 3, 10);
        model.part(RIDGE, 0, 9.94F, 0, 4, 1, 6);
        model.part(HEAD, 0, 7.88F, 5.7F, 6, 2, 3);
        model.part(TAIL, 0, 8, -6.25F, 3, 2, 3);
        // The whip follows the roll with a lag. Both joints pivot inside the previous segment.
        pose.pushPose();
        pose.translate(0, 8F / 16, -7.45F / 16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(age * .24F - .7F) * .20F));
        pose.mulPose(Axis.XP.rotation(.14F));
        model.part(STEM, 0, 0, -2.5F, 2, 1, 5);
        pose.translate(0, 0, -4.75F / 16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(age * .24F - 1.4F) * .29F));
        pose.mulPose(Axis.XP.rotation(-.22F));
        model.part(WHIP, 0, 0, -3, 1, 1, 6);
        pose.popPose();
        for (int side = -1; side <= 1; side += 2) {
            model.part(Blocks.BLACK_CONCRETE, side * 2.42F, 9.08F, 6.24F, 1, 1, 1);
            pose.pushPose();
            pose.translate(side * 4F / 16, 8F / 16, 0);
            pose.mulPose(Axis.ZP.rotation(side * (.06F + pulse * .16F)));
            model.part(side < 0 ? DISC.mirrorX() : DISC, side * 1.6F, .19F, .52F, 4, 2, 10);
            model.part(side < 0 ? WING.mirrorX() : WING, side * 6.28F, .15F, .22F, 6, 1, 7);
            model.part(side < 0 ? TIP.mirrorX() : TIP, side * 11.02F, .02F, -.68F, 4, 1, 4);
            model.part(side < 0 ? SPUR.mirrorX() : SPUR, side * 5.3F, 1.06F, .6F, 2, 1, 2);
            pose.popPose();
        }
        pose.popPose();
    }
}
