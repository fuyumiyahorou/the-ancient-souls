package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.MobCuboid.skin;

/** Four stone paws carry a continuous copper vein over three separate ridges. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class RockBeastRenderer extends EntityRenderer<RockBeast> {
    private static final MobCuboid.Skin SHIN = skin("rock_beast/shin", "rock_beast/knee", "rock_beast/joint");
    private static final MobCuboid.Skin PAW = skin("rock_beast/toes", "rock_beast/heel", "rock_beast/instep", "rock_beast/sole");
    private static final MobCuboid.Skin BODY = skin("rock_beast/chest", "rock_beast/flank", "rock_beast/exposed", "rock_beast/belly");
    private static final MobCuboid.Skin HAUNCH = skin("rock_beast/haunch", "rock_beast/haunch_edge", "rock_beast/haunch_ore", "rock_beast/seam");
    private static final MobCuboid.Skin CREST = skin("rock_beast/crest", "rock_beast/crest_edge", "rock_beast/crest_ore", "rock_beast/keel");
    private static final MobCuboid.Skin MANTLE = skin("rock_beast/mantle", "rock_beast/mantle_edge", "rock_beast/mantle_ore", "rock_beast/seam");
    private static final MobCuboid.Skin FRACTURE = skin("rock_beast/fault", "rock_beast/fault_edge", "rock_beast/fault_top", "rock_beast/seam");
    private static final MobCuboid.Skin HEAD = skin("rock_beast/face", "rock_beast/cheek", "rock_beast/brow", "rock_beast/palate");
    private static final MobCuboid.Skin JAW = skin("rock_beast/fangs", "rock_beast/jowl", "rock_beast/bite", "rock_beast/chin");
    private static final MobCuboid.Skin EYE = skin("rock_beast/iris", "rock_beast/amber", "rock_beast/iris");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(RockBeast.TYPE.get(), RockBeastRenderer::new);
    }

    private RockBeastRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = .55F;
    }

    @Override public ResourceLocation getTextureLocation(RockBeast beast) { return TextureAtlas.LOCATION_BLOCKS; }

    @Override public void render(RockBeast beast, float yaw, float tick, PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(beast, yaw, tick, pose, buffers, light);
        if (beast.isInvisible()) return;
        int overlay = LivingEntityRenderer.getOverlayCoords(beast, 0);
        var model = new MobCuboid(pose, buffers, blocks, light, overlay);
        float body = Mth.rotLerp(tick, beast.yBodyRotO, beast.yBodyRot);
        float walk = Mth.cos(beast.walkAnimation.position(tick) * .85F) * beast.walkAnimation.speed(tick);
        float bite = Mth.sin(beast.getAttackAnim(tick) * Mth.PI);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        if (beast.deathTime > 0) {
            pose.mulPose(Axis.ZP.rotationDegrees(90 * Math.min((beast.deathTime + tick) / 12, 1)));
        }
        for (int side = -1; side <= 1; side += 2) {
            for (int end = -1; end <= 1; end += 2) {
                float step = walk * side * end;
                pose.pushPose();
                pose.translate(5.5 * side / 16, 8.5 / 16, 5.5 * end / 16);
                pose.mulPose(Axis.XP.rotation(step * .7F));
                model.part(side < 0 ? SHIN.mirrorX() : SHIN, 0, -4, 0, 5, 8, 5);
                model.part(side < 0 ? PAW.mirrorX() : PAW, 0, -7, .5F, 6, 3, 7);
                pose.popPose();
            }
        }
        pose.translate(0, Math.abs(walk) * .05, 0);
        model.part(BODY, 0, 10.5F, 0, 14, 11, 17);
        boolean cracked = beast.cracked();
        model.part(cracked ? FRACTURE : HAUNCH, 0, 15, -6, 15, 7, 6);
        if (!cracked) model.part(CREST, 0, 16.5F, 0, 16, 7, 6);
        model.part(cracked ? FRACTURE.mirrorX() : MANTLE, 0, 15, 6, 15, 7, 6);
        pose.translate(0, .715, .44 + bite * .14);
        pose.mulPose(Axis.YP.rotationDegrees(Mth.clamp(Mth.wrapDegrees(body - beast.getYHeadRot()), -45F, 45F)));
        pose.mulPose(Axis.XP.rotationDegrees(beast.getXRot() * .5F + bite * 15));
        model.part(HEAD, 0, 0, 2.5F, 9, 6, 8);
        model.part(JAW, 0, -2.25F - 1.25F * bite, 5.5F, 7, 2, 5);
        for (int side = -1; side <= 1; side += 2) {
            model.part(side < 0 ? EYE.mirrorX() : EYE, 2.42F * side, .5F, 6.75F, 2, 1, 1);
        }
        pose.popPose();
    }
}
