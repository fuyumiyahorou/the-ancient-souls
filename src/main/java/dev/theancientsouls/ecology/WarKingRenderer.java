package dev.theancientsouls.ecology;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.MobCuboid.skin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.illager.king.KingMirage;
import dev.theancientsouls.illager.king.WarKing;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** One articulated rig for both the ruler and his independent, earlier duplicate swings. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class WarKingRenderer<T extends Entity> extends EntityRenderer<T> {
    private static final MobCuboid.Skin HEAD=skin("war_king/face","war_king/temple","war_king/skin");
    private static final MobCuboid.Skin NOSE=skin("war_king/nose","war_king/nose_side","war_king/skin");
    private static final MobCuboid.Skin CROWN=skin("war_king/circlet","war_king/gold","war_king/crown_cap");
    private static final MobCuboid.Skin FIN=skin("war_king/fin","war_king/gold","war_king/gold");
    private static final MobCuboid.Skin JEWEL=skin("war_king/opal","war_king/gold","war_king/gold");
    private static final MobCuboid.Skin MAIL=skin("war_king/mail","war_king/scale","war_king/plate");
    private static final MobCuboid.Skin ROBE=skin("war_king/mantle","war_king/braid","war_king/braid");
    private static final MobCuboid.Skin BELT=skin("war_king/belt","war_king/gold","war_king/plate");
    private static final MobCuboid.Skin ARM=skin("war_king/arm","war_king/arm","war_king/plate");
    private static final MobCuboid.Skin SHOULDER=skin("war_king/shoulder","war_king/shoulder","war_king/plate");
    private static final MobCuboid.Skin LEG=skin("war_king/leg","war_king/leg","war_king/plate");
    private static final MobCuboid.Skin BOOT=skin("war_king/boot","war_king/boot","war_king/plate");
    private static final MobCuboid.Skin HAFT=skin("war_king/haft","war_king/haft","war_king/gold");
    private static final MobCuboid.Skin AXE=skin("war_king/spine","war_king/axe","war_king/edge");
    private static final MobCuboid.Skin EDGE=skin("war_king/edge","war_king/bevel","war_king/edge");
    private final BlockModelShaper blocks;

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(WarKing.TYPE.get(),WarKingRenderer::new);
        event.registerEntityRenderer(WarKing.MIRAGE.get(),WarKingRenderer::new);
    }

    private WarKingRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks=ctx.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=.65f;
    }

    @Override public ResourceLocation getTextureLocation(T entity) { return InventoryMenu.BLOCK_ATLAS; }

    private static float ease(float t) {
        t=Mth.clamp(t,0,1);
        return t*t*(3-2*t);
    }

    @Override public void render(T entity,float yaw,float partial,PoseStack poses,MultiBufferSource buffers,int light) {
        super.render(entity,yaw,partial,poses,buffers,light);
        if (entity.isInvisible()) return;
        var king=entity instanceof WarKing real ? real : null;
        var move=king==null ? WarKing.Move.CLEAVE : king.move();
        float time=(king==null ? ((KingMirage)entity).age()+5 : king.moveAge())+partial;
        float impact=time-move.windup;
        float lift=move==WarKing.Move.IDLE ? 0 : ease(time/13)*(1-ease((impact+5)/5));
        float chop=move==WarKing.Move.IDLE || move==WarKing.Move.SUMMON ? 0 : ease((impact+5)/5)*(1-ease((impact-5)/15));
        float stride=king==null ? 0 : Mth.sin(king.walkAnimation.position(partial)*.6f)*king.walkAnimation.speed(partial);
        float body=king==null ? entity.getYRot() : Mth.rotLerp(partial,king.yBodyRotO,king.yBodyRot);
        var model=new MobCuboid(poses,buffers,blocks,light,king==null ? OverlayTexture.NO_OVERLAY :
                LivingEntityRenderer.getOverlayCoords(king,0));
        poses.pushPose();
        poses.mulPose(Axis.YP.rotationDegrees(-body));
        if (king!=null && king.deathTime>0) poses.mulPose(Axis.ZP.rotationDegrees(Math.min(90,(king.deathTime+partial)*7)));
        poses.translate(0,14/16f,0);
        for (int side=-1;side<=1;side+=2) {
            poses.pushPose();
            poses.translate(side*3.15/16,0,0);
            poses.mulPose(Axis.XP.rotation(side*stride*.64f));
            model.part(LEG,0,-5,0,6,11,6);
            model.part(BOOT,0,-11.5f,.5f,6,5,7);
            poses.popPose();
        }
        poses.mulPose(Axis.XP.rotation(.47f*chop-.1f*lift));
        poses.mulPose(Axis.YP.rotation(.14f*lift-.21f*chop));
        model.part(MAIL,0,8,0,14,16,9);
        model.part(BELT,0,1.5f,0,15,4,10);
        model.part(JEWEL,0,1.6f,5.5f,3,3,2);
        poses.pushPose();
        poses.translate(0,14.8/16,-5.1/16);
        poses.mulPose(Axis.XP.rotation(.14f+.15f*Math.abs(stride)+.04f*Mth.sin((entity.tickCount+partial)*.1f)));
        model.part(ROBE,0,-8,0,14,16,2);
        poses.translate(0,-15.9/16,0);
        poses.mulPose(Axis.XP.rotation(.19f+.15f*chop));
        model.part(ROBE,0,-4,0,14,8,2);
        poses.popPose();
        poses.pushPose();
        poses.translate(0,15.9/16,0);
        if (king!=null && move==WarKing.Move.IDLE) {
            poses.mulPose(Axis.YP.rotationDegrees(Mth.clamp(Mth.wrapDegrees(body-king.getYHeadRot()),-50,50)));
            poses.mulPose(Axis.XP.rotationDegrees(Mth.clamp(king.getXRot(),-25,25)));
        }
        model.part(HEAD,0,5.2f,0,10,11,8);
        model.part(NOSE,0,2.7f,5.1f,2,5,3);
        model.part(CROWN,0,10,0,12,3,10);
        for (int side=-1;side<=1;side+=2) {
            poses.pushPose();
            poses.translate(side*4.5/16,11/16f,3.55/16);
            poses.mulPose(Axis.ZP.rotation(-side*.21f));
            model.part(FIN,0,2,0,2,5,2);
            poses.popPose();
            model.part(FIN,side*4.43f,12.8f,-3.7f,2,4,2);
        }
        model.part(FIN,0,12.7f,3.9f,2,5,2);
        model.part(JEWEL,0,10.5f,5.4f,3,3,2);
        poses.popPose();
        for (int side=-1;side<=1;side+=2) {
            poses.pushPose();
            poses.translate(side*9.5/16,13/16f,0);
            float reach=move==WarKing.Move.SUMMON ? 2.1f*lift :
                    side>0 ? .5f+2.28f*lift-.38f*chop : .14f+.6f*lift+chop;
            poses.mulPose(Axis.XP.rotation(-reach+side*stride*.4f));
            poses.mulPose(Axis.ZP.rotation(side*(.12f+(move==WarKing.Move.SUMMON?.52f:0)*lift)));
            model.part(ARM,0,-6,0,5,15,5);
            model.part(SHOULDER,0,.5f,0,7,6,8);
            if (side>0) {
                poses.translate(0,-11/16f,0);
                poses.mulPose(Axis.XP.rotation(1.15f+1.15f*chop+1.52f*lift));
                model.part(HAFT,0,3,0,2,16,2);
                model.part(AXE,0,12,0,4,7,10);
                model.part(JEWEL,2.2f,12,0,2,3,3);
                model.part(EDGE,0,12,5.85f,2,11,3);
                model.part(EDGE,0,12,-5.85f,2,11,3);
            }
            poses.popPose();
        }
        poses.popPose();
    }
}
