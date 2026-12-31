package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.infernal.command.BoneMarshal;
import dev.theancientsouls.infernal.command.MarshalWyrm;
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

/** Blackened lamellar cuirass and split standards hanging from the shoulder guards. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class BoneMarshalRenderer extends EntityRenderer<BoneMarshal> {
    private static final MobCuboid.Skin HELM=skin("bone_marshal/helm","bone_marshal/temple","bone_marshal/metal");
    private static final MobCuboid.Skin FIRE=skin("bone_marshal/ember");
    private static final MobCuboid.Skin RIM=skin("bone_marshal/brow");
    private static final MobCuboid.Skin CHEST=skin("bone_marshal/mantle","bone_marshal/metal","bone_marshal/plate");
    private static final MobCuboid.Skin PLATE=skin("bone_marshal/plate");
    private static final MobCuboid.Skin BELT=skin("bone_marshal/belt");
    private static final MobCuboid.Skin LEG=skin("bone_marshal/greave");
    private static final MobCuboid.Skin ARM=skin("bone_marshal/hand");
    private static final MobCuboid.Skin FLAG=skin("bone_marshal/banner");
    private static final MobCuboid.Skin BLADE=skin("bone_marshal/edge");
    private static final MobCuboid.Skin SHAFT=skin("bone_marshal/haft");
    private final BlockModelShaper blocks;

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(BoneMarshal.TYPE.get(),BoneMarshalRenderer::new);
    }

    private BoneMarshalRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks=ctx.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=.48f;
    }

    @Override public ResourceLocation getTextureLocation(BoneMarshal entity) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(BoneMarshal rider,float yaw,float tick,PoseStack pose,MultiBufferSource buffer,int light) {
        super.render(rider,yaw,tick,pose,buffer,light);
        if (rider.isInvisible()) return;
        int overlay=LivingEntityRenderer.getOverlayCoords(rider,0);
        var model=new MobCuboid(pose,buffer,blocks,light,overlay);
        var glow=new MobCuboid(pose,buffer,blocks,LightTexture.FULL_BRIGHT,overlay);
        boolean riding=rider.isPassenger();
        float age=rider.tickCount+tick;
        float swing=Mth.sin(rider.getAttackAnim(tick)*Mth.PI);
        float stride=Mth.sin(rider.walkAnimation.position(tick)*.64f)*rider.walkAnimation.speed(tick);
        float body=rider.getVehicle() instanceof MarshalWyrm mount
                ? Mth.rotLerp(tick,mount.yBodyRotO,mount.yBodyRot)
                : Mth.rotLerp(tick,rider.yBodyRotO,rider.yBodyRot);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        if (rider.deathTime>0) pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90,(rider.deathTime+tick)*7)));
        pose.translate(0,(riding ? 1 : 15)/16f,0);
        for (int side=-1;side<=1;side+=2) {
            pose.pushPose();
            pose.translate(side*(riding ? 6 : 3.6)/16,0,0);
            pose.mulPose(Axis.ZP.rotation(riding ? side*.85f : 0));
            pose.mulPose(Axis.XP.rotation(riding ? -.53f : side*.76f*stride));
            model.part(LEG,0,-6,0,6,13,5);
            model.part(PLATE,0,-13,.6f,7,4,7);
            pose.popPose();
        }
        pose.mulPose(Axis.YP.rotation(swing*.36f));
        model.part(CHEST,0,8,0,12,12,7);
        model.part(BELT,0,1,0,13,3,8);
        pose.pushPose();
        pose.translate(0,13/16f,-4.45f/16);
        pose.mulPose(Axis.XP.rotation((riding ? 1.0f : .19f)+.07f*Mth.sin(age*.14f)));
        model.part(FLAG,0,-8,0,10,16,1);
        for (int side=-1;side<=1;side+=2) model.part(FLAG,side*3,-18,.1f,4,4,1);
        pose.popPose();
        pose.pushPose();
        pose.translate(0,14/16f,0);
        if (!riding) pose.mulPose(Axis.YP.rotationDegrees(Mth.clamp(Mth.wrapDegrees(body-rider.getYHeadRot()),-48,48)));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.clamp(rider.getXRot(),-28,28)));
        model.part(HELM,0,4.5f,0,10,9,9);
        model.part(RIM,0,8,0,11,3,10);
        for (int side=-1;side<=1;side+=2) {
            glow.part(side>0 ? FIRE : FIRE.mirrorX(),side*2.5f,4.8f,4.65f,3,2,1);
            model.part(RIM,side*4,10.7f,-1,2,4,3);
        }
        pose.popPose();
        for (int side=-1;side<=1;side+=2) {
            pose.pushPose();
            pose.translate(side*8.4f/16,12/16f,0);
            pose.mulPose(Axis.XP.rotation(side>0 ? -.36f-swing*1.5f : riding ? -.84f : .4f*stride));
            model.part(ARM,0,-6,0,4,12,4);
            model.part(PLATE,0,.6f,0,7,6,8);
            if (side>0) {
                pose.translate(0,-10/16f,.08f);
                pose.mulPose(Axis.XP.rotation(1.16f));
                model.part(SHAFT,0,1,0,2,12,2);
                model.part(BELT,0,6,0,9,2,3);
                model.part(BLADE,0,15,0,5,16,2);
                model.part(BLADE,0,24.5f,0,3,3,2);
            }
            pose.popPose();
        }
        pose.popPose();
    }
}
