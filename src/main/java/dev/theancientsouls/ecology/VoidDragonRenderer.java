package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.end.nest.VoidDragon;
import dev.theancientsouls.end.nest.VoidNests;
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
import static dev.theancientsouls.ecology.MobCuboid.Skin;
import static dev.theancientsouls.ecology.MobCuboid.skin;

/** A long-necked cliff wyvern. The forelimbs form the leading edges of its swept wings. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class VoidDragonRenderer extends EntityRenderer<VoidDragon> {
    private record Skins(Skin scales,Skin throat,Skin brow,Skin eye,Skin horn,Skin wing,Skin claw,Skin spark) {}
    private static final Skins YOUNG=new Skins(
            skin("void_dragon/scale","void_dragon/flank","void_dragon/back","void_dragon/belly"),
            skin("void_dragon/belly"),skin("void_dragon/brow","void_dragon/cheek","void_dragon/back"),
            skin("void_dragon/eye"),skin("void_dragon/horn"),skin("void_dragon/wing"),
            skin("void_dragon/claw"),skin("void_dragon/spark"));
    private static final Skins ELDER=new Skins(
            skin("ancient_void_dragon/scale","ancient_void_dragon/flank","ancient_void_dragon/back","ancient_void_dragon/belly"),
            skin("ancient_void_dragon/belly"),skin("ancient_void_dragon/brow","ancient_void_dragon/cheek","ancient_void_dragon/back"),
            skin("ancient_void_dragon/eye"),skin("ancient_void_dragon/horn"),skin("ancient_void_dragon/wing"),
            skin("ancient_void_dragon/claw"),skin("ancient_void_dragon/spark"));
    private final BlockModelShaper blocks;

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(VoidNests.DRAGON.get(),VoidDragonRenderer::new);
        event.registerEntityRenderer(VoidNests.ANCIENT.get(),VoidDragonRenderer::new);
    }

    private VoidDragonRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks=ctx.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=1.5f;
    }
    @Override public ResourceLocation getTextureLocation(VoidDragon entity) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(VoidDragon dragon,float yaw,float tick,PoseStack pose,MultiBufferSource buffer,int light) {
        super.render(dragon,yaw,tick,pose,buffer,light);
        if (dragon.isInvisible()) return;
        var overlay=LivingEntityRenderer.getOverlayCoords(dragon,0);
        var model=new MobCuboid(pose,buffer,blocks,light,overlay);
        var glow=new MobCuboid(pose,buffer,blocks,LightTexture.FULL_BRIGHT,overlay);
        var skins=dragon.ancient()?ELDER:YOUNG;
        int extra=dragon.ancient()?4:0;
        float age=dragon.tickCount+tick;
        float open=dragon.breathing()?1:Mth.sin(dragon.getAttackAnim(tick)*Mth.PI);
        float flight=dragon.flying()?1:0;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(tick,dragon.yBodyRotO,dragon.yBodyRot)));
        if (dragon.deathTime>0) pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90,(dragon.deathTime+tick)*6)));
        pose.translate(0,(21+extra)/16f,0);
        model.part(skins.scales,0,0,5,19+extra,17+extra,20+extra);
        model.part(skins.scales,0,-1,-10,15+extra,14+extra,14+extra);
        model.part(skins.throat,0,-6,9,12+extra,8+extra,13+extra);
        for (int side=-1;side<=1;side+=2) {
            leg(pose,model,skins,side,extra,flight);
            wing(pose,model,glow,skins,side,extra,flight,age);
        }
        tail(pose,model,glow,skins,extra,age,flight);
        neck(pose,model,glow,skins,extra,age,open);
        pose.popPose();
    }

    private static void leg(PoseStack pose,MobCuboid model,Skins s,int side,int extra,float flight) {
        pose.pushPose();
        pose.translate(side*(7+extra*.5f)/16,0,-.52f);
        pose.mulPose(Axis.XP.rotation(-.68f+flight*.86f));
        model.part(s.scales,0,-5,0,8+extra,15+extra/2,10+extra);
        pose.translate(0,-(11+extra/2)/16f,0);
        pose.mulPose(Axis.XP.rotation(1.46f));
        model.part(s.throat,0,-5,0,5+extra/2,13+extra/2,6+extra/2);
        pose.translate(0,-(11+extra/2)/16f,0);
        pose.mulPose(Axis.XP.rotation(-1.04f));
        model.part(s.scales,0,-1,0,5+extra/2,7+extra/2,6);
        pose.translate(0,-(3+extra/4)/16f,0);
        model.part(s.throat,0,0,2,8,4,7);
        for (int toe=-1;toe<=1;toe++) {
            pose.pushPose();
            pose.translate(toe*2.6f/16,0,.27f);
            pose.mulPose(Axis.YP.rotation(toe*.29f));
            model.part(s.claw,0,0,2,2,3,6);
            model.part(s.horn,0,-1.16f,5,1,2,2);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void wing(PoseStack pose,MobCuboid model,MobCuboid glow,Skins s,int side,int extra,float flight,float age) {
        pose.pushPose();
        pose.translate(side*(8+extra*.5f)/16,.26f,.53f);
        float wave=age*.36f;
        float root=Mth.lerp(flight,.91f+.05f*Mth.sin(age*.11f),.25f+.55f*Mth.sin(wave));
        float palm=Mth.lerp(flight,-.06f,.08f+.67f*Mth.sin(wave-.74f));
        pose.mulPose(Axis.ZP.rotation(side*root));
        model.part(s.scales,side*10,0,0,25+extra,7+extra/2,9);
        pose.translate(side*(21+extra)/16f,0,0);
        pose.mulPose(Axis.ZP.rotation(side*(palm-root)));
        model.part(s.throat,0,0,0,9,8,10);
        model.part(s.horn,0,6,1,3,10,3);
        pose.mulPose(Axis.YP.rotation(side*(.68f-flight*.41f)));
        pose.mulPose(Axis.XP.rotation(-.49f+flight*.36f));
        model.part(s.scales,side*18,0,0,40+extra*2,5,6);
        for (int i=0;i<7;i++) {
            int length=36+extra-Math.abs(i-2)*6;
            model.part(s.wing,side*(-12+8*i),0,-length*.5f-1,8,1,length);
            if ((i&1)==0) {
                model.part(s.throat,side*(-14+8*i),.11f,-length*.5f,2,2,length+2);
                glow.part(s.spark,side*(-14+8*i),.15f,-length-2,2,2,4);
            }
        }
        model.part(s.horn,side*(40+extra),0,0,10,3,4);
        pose.popPose();
    }

    private static void tail(PoseStack pose,MobCuboid model,MobCuboid glow,Skins s,int extra,float age,float flight) {
        pose.pushPose();
        pose.translate(0,-.07f,-.96f);
        pose.mulPose(Axis.XP.rotation(-.32f+.14f*flight));
        for (int i=0;i<7;i++) {
            int width=12+extra/2-i;
            pose.mulPose(Axis.YP.rotation(.145f*Mth.sin(age*.105f-i*.7f)));
            pose.mulPose(Axis.XP.rotation(.042f+.053f*Mth.sin(age*.12f-i*.37f)));
            model.part(s.scales,0,0,-4,width,width,11);
            model.part(s.horn,0,width*.5f,-3,3,5,6);
            pose.translate(0,0,-.54f);
        }
        for (int side=-1;side<=1;side+=2) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotation(side*.56f));
            model.part(s.wing,0,0,-5,7,2,13);
            glow.part(s.spark,0,.2f,-11,3,3,7);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void neck(PoseStack pose,MobCuboid model,MobCuboid glow,Skins s,int extra,float age,float open) {
        pose.pushPose();
        pose.translate(0,.19f,.77f);
        pose.mulPose(Axis.XP.rotation(-.85f+.25f*open+.042f*Mth.sin(age*.15f)));
        for (int i=0;i<3;i++) {
            int width=12-i*2+extra/2;
            model.part(s.scales,0,0,4,width,width,11+extra/2);
            model.part(s.horn,0,width*.5f,3,3,6+extra,5);
            pose.translate(0,0,(9+extra/2)/16f);
            pose.mulPose(Axis.XP.rotation(i==1?.51f:.36f));
        }
        model.part(s.brow,0,0,4,12+extra,9+extra/2,14);
        model.part(s.scales,0,-1,13,9+extra,5,10);
        model.part(s.throat,0,-2,19,7+extra,4,7);
        glow.part(s.spark,0,-4,11,6,2,9);
        for (int side=-1;side<=1;side+=2) {
            float eye=side*(4.5f+extra*.5f);
            glow.part(s.eye,eye,1.8f,11.2f,4,2,1);
            glow.part(s.eye,eye+side*1.53f,1.85f,9,1,2,5);
            for (int i=0;i<4;i++) model.part(s.claw,eye*.76f,-4.6f,10+3*i,2,i%2==0?5:3,2);
            pose.pushPose();
            pose.translate(eye/16,.165f,.13f);
            pose.mulPose(Axis.YP.rotation(-side*.61f));
            pose.mulPose(Axis.XP.rotation(.54f));
            model.part(s.horn,0,0,-5,4,5,15);
            glow.part(s.spark,0,0,-14,3,3,9);
            if (extra>0) {
                pose.mulPose(Axis.YP.rotation(-side*.58f));
                model.part(s.horn,0,-1,-9,3,3,19);
                glow.part(s.spark,0,-1,-20,2,2,7);
            }
            pose.popPose();
        }
        pose.translate(0,-.24f,.18f);
        pose.mulPose(Axis.XP.rotation(.16f+.48f*open));
        model.part(s.throat,0,-1.6f,7,8+extra,3,16);
        model.part(s.scales,0,-2,17,6+extra,3,7);
        pose.popPose();
    }
}
