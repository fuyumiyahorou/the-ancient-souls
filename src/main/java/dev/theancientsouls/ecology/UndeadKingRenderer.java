package dev.theancientsouls.ecology;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.MobCuboid.skin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.curse.king.Necromancy;
import dev.theancientsouls.curse.king.UndeadKing;
import dev.theancientsouls.curse.king.UndeadKing.Move;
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

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class UndeadKingRenderer extends EntityRenderer<UndeadKing> {
    private static final MobCuboid.Skin SKULL=skin("undead_king/skull","undead_king/temple","undead_king/bone");
    private static final MobCuboid.Skin JAW=skin("undead_king/jaw","undead_king/bone","undead_king/bone");
    private static final MobCuboid.Skin EYE=skin("undead_king/eye");
    private static final MobCuboid.Skin DIADEM=skin("undead_king/diadem","undead_king/rim","undead_king/metal");
    private static final MobCuboid.Skin SPIKE=skin("undead_king/spike","undead_king/spike","undead_king/rim");
    private static final MobCuboid.Skin RIBS=skin("undead_king/ribs","undead_king/rib_side","undead_king/metal");
    private static final MobCuboid.Skin SKIRT=skin("undead_king/robe","undead_king/robe_edge","undead_king/metal");
    private static final MobCuboid.Skin LEG=skin("undead_king/leg","undead_king/leg","undead_king/bone");
    private static final MobCuboid.Skin SASH=skin("undead_king/sash","undead_king/rim","undead_king/metal");
    private static final MobCuboid.Skin SLEEVE=skin("undead_king/sleeve","undead_king/sleeve","undead_king/metal");
    private static final MobCuboid.Skin HAND=skin("undead_king/hand","undead_king/bone","undead_king/bone");
    private static final MobCuboid.Skin FINGER=skin("undead_king/claw");
    private static final MobCuboid.Skin SHAFT=skin("undead_king/shaft","undead_king/shaft","undead_king/rim");
    private static final MobCuboid.Skin GEM=skin("undead_king/gem");
    private static final MobCuboid.Skin FLAME=skin("undead_king/fire");
    private final BlockModelShaper blocks;

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(UndeadKing.TYPE.get(),UndeadKingRenderer::new);
    }

    private UndeadKingRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks=ctx.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=.62f;
    }

    @Override public ResourceLocation getTextureLocation(UndeadKing king) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(UndeadKing king,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light) {
        super.render(king,yaw,partial,pose,buffers,light);
        if (king.isInvisible()) return;
        int overlay=LivingEntityRenderer.getOverlayCoords(king,0);
        var model=new MobCuboid(pose,buffers,blocks,light,overlay);
        var glow=new MobCuboid(pose,buffers,blocks,LightTexture.FULL_BRIGHT,overlay);
        float body=Mth.rotLerp(partial,king.yBodyRotO,king.yBodyRot);
        float age=king.tickCount+partial;
        float stride=Mth.sin(king.walkAnimation.position(partial)*.63f)*king.walkAnimation.speed(partial);
        var move=king.move();
        float spell=king.moveAge()+partial;
        float raise=move==Move.IDLE ? 0 : Mth.clamp(spell/12,0,1);
        float release=move==Move.WAVE ? Mth.clamp((spell-13)/3,0,1) : 0;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        if (move==Move.WAVE) wave(glow,Necromancy.radius(spell));
        if (king.deathTime>0) pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90,(king.deathTime+partial)*7)));
        pose.translate(0,16/16f,0);
        for (int side=-1;side<=1;side+=2) {
            pose.pushPose();
            pose.translate(side*2.8/16,0,0);
            pose.mulPose(Axis.XP.rotation(side*stride*.45f));
            model.part(LEG,0,-8,0,4,16,4);
            pose.popPose();
        }
        pose.mulPose(Axis.XP.rotation(.06f+.03f*Mth.sin(age*.09f)-.12f*raise+.32f*release));
        model.part(RIBS,0,8,0,12,16,7);
        model.part(SASH,0,.5f,0,13,3,9);
        for (int side=-1;side<=1;side+=2) {
            pose.pushPose();
            pose.translate(0,-.4/16,side*3.8/16);
            pose.mulPose(Axis.XP.rotation(-side*(.18f+.07f*Math.abs(stride)+.04f*Mth.sin(age*.14f))));
            model.part(SKIRT,0,-7.5f,0,14,15,2);
            pose.popPose();
        }
        pose.pushPose();
        pose.translate(0,16/16f,0);
        pose.mulPose(Axis.YP.rotationDegrees(Mth.clamp(Mth.wrapDegrees(body-king.getYHeadRot()),-45,45)));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.clamp(king.getXRot(),-20,20)-10*raise+7*release));
        model.part(SKULL,0,6,0,10,10,9);
        for (int side=-1;side<=1;side+=2) glow.part(EYE,2.5f*side,5.6f,4.35f,2,1,1);
        pose.pushPose();
        pose.translate(0,2.7/16,.5/16);
        pose.mulPose(Axis.XP.rotation(.12f+raise*(.38f+.12f*Mth.sin(age*.52f))));
        model.part(JAW,0,-1,1.35f,8,3,6);
        pose.popPose();
        model.part(DIADEM,0,10.5f,0,12,3,11);
        for (int side=-1;side<=1;side+=2) {
            pose.pushPose();
            pose.translate(side*4.65/16,11.65/16,2/16f);
            pose.mulPose(Axis.ZP.rotation(-side*.27f));
            model.part(SPIKE,0,3,0,2,7,2);
            pose.popPose();
        }
        glow.part(GEM,0,12.1f,4.4f,3,4,3);
        pose.popPose();
        for (int side=-1;side<=1;side+=2) {
            pose.pushPose();
            pose.translate(side*8.4/16,14/16f,0);
            float pitch=side==1 ? -.45f-.72f*raise+.68f*release :
                    -.15f-(move==Move.DRAIN ? 1.28f:2.03f)*raise+1.45f*release-.34f*stride;
            pose.mulPose(Axis.ZP.rotation(side*(.18f+.14f*raise)));
            pose.mulPose(Axis.XP.rotation(pitch));
            model.part(SLEEVE,0,-4,0,6,13,6);
            model.part(SPIKE,0,4.7f,0,2,6,2);
            pose.translate(0,-10/16f,0);
            pose.mulPose(Axis.XP.rotation(-.18f-.16f*raise));
            model.part(HAND,0,-1,0,4,4,3);
            for (int digit=-1;digit<=1;digit++) {
                pose.pushPose();
                pose.translate(digit*1.4/16,-2.8/16,.3/16);
                pose.mulPose(Axis.XP.rotation(side>0 ? -.94f : -.22f-.35f*raise));
                model.part(FINGER,0,-1.5f,0,1,4,1);
                pose.popPose();
            }
            if (side==1) {
                pose.translate(0,-2.5/16,1.6/16);
                pose.mulPose(Axis.XP.rotation(-pitch+.46f));
                model.part(SHAFT,0,-5,0,2,16,2);
                model.part(SHAFT,0,11,0,2,16,2);
                for (int i=-1;i<=1;i+=2) {
                    pose.pushPose();
                    pose.translate(i/16f,17.7/16,0);
                    pose.mulPose(Axis.ZP.rotation(-i*.51f));
                    model.part(SPIKE,0,2.35f,0,2,5,2);
                    pose.popPose();
                }
                glow.part(GEM,0,21.8f+.42f*Mth.sin(age*.21f),0,3,4,3);
            }
            pose.popPose();
        }
        pose.popPose();
    }

    // Render the actual moving wave only. No floor decal at the final radius.
    private static void wave(MobCuboid glow,float radius) {
        if (radius<=0) return;
        int count=Math.max(16,(int)(radius*12));
        for (int i=0;i<count;i++) {
            double angle=i*Math.PI*2/count;
            if (!Necromancy.gap(angle)) glow.part(FLAME,(float)Math.sin(angle)*radius*16,5,
                    (float)Math.cos(angle)*radius*16,2,6,2);
        }
    }
}
