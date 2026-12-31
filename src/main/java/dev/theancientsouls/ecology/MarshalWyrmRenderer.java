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

/** Articulated hollow rib cage, bony wing fingers, ragged remnants of membranes and a molten heart. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class MarshalWyrmRenderer extends EntityRenderer<MarshalWyrm> {
    private static final MobCuboid.Skin SKULL=skin("marshal_wyrm/skull","marshal_wyrm/bone","marshal_wyrm/scale");
    private static final MobCuboid.Skin EYE=skin("marshal_wyrm/eye");
    private static final MobCuboid.Skin FANG=skin("marshal_wyrm/tooth");
    private static final MobCuboid.Skin SPINE=skin("marshal_wyrm/vertebra","marshal_wyrm/bone","marshal_wyrm/scale");
    private static final MobCuboid.Skin SADDLE=skin("marshal_wyrm/saddle");
    private static final MobCuboid.Skin HEART=skin("marshal_wyrm/heart");
    private static final MobCuboid.Skin WING=skin("marshal_wyrm/wing");
    private static final MobCuboid.Skin JOINT=skin("marshal_wyrm/joint");
    private static final MobCuboid.Skin CLAW=skin("marshal_wyrm/claw");
    private static final MobCuboid.Skin RIB=skin("marshal_wyrm/rib");
    private static final MobCuboid.Skin SOCKET=skin("marshal_wyrm/socket");
    private static final MobCuboid.Skin SPAR=skin("marshal_wyrm/spar","marshal_wyrm/joint","marshal_wyrm/spar");
    private static final MobCuboid.Skin HORN=skin("marshal_wyrm/horn");
    private final BlockModelShaper blocks;

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(BoneMarshal.WYRM.get(),MarshalWyrmRenderer::new);
    }
    private MarshalWyrmRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks=ctx.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=1.85f;
    }
    @Override public ResourceLocation getTextureLocation(MarshalWyrm entity) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(MarshalWyrm wyrm,float yaw,float tick,PoseStack pose,MultiBufferSource buffer,int light) {
        super.render(wyrm,yaw,tick,pose,buffer,light);
        if (wyrm.isInvisible()) return;
        int overlay=LivingEntityRenderer.getOverlayCoords(wyrm,0);
        var model=new MobCuboid(pose,buffer,blocks,light,overlay);
        var glow=new MobCuboid(pose,buffer,blocks,LightTexture.FULL_BRIGHT,overlay);
        float age=wyrm.tickCount+tick;
        float strike=Mth.sin(wyrm.getAttackAnim(tick)*Mth.PI);
        float flight=Mth.clamp((float)Math.sqrt(wyrm.distanceToSqr(wyrm.xo,wyrm.yo,wyrm.zo))*3,0,1);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(tick,wyrm.yBodyRotO,wyrm.yBodyRot)));
        if (wyrm.deathTime>0) pose.mulPose(Axis.ZP.rotationDegrees(Math.min(90,(wyrm.deathTime+tick)*6)));
        trunk(pose,model,glow,age);
        for (int side=-1;side<=1;side+=2) {
            wing(pose,model,side,age,flight);
            leg(pose,model,side,true,flight);
            leg(pose,model,side,false,flight);
        }
        tail(pose,model,age,flight);
        neck(pose,model,glow,age,flight,strike);
        pose.popPose();
    }

    private static void trunk(PoseStack pose,MobCuboid model,MobCuboid glow,float age) {
        model.part(SPINE,0,28,12,10,10,16);
        model.part(SPINE,0,28,0,9,9,11);
        model.part(SPINE,0,26,-13,10,10,16);
        model.part(SPINE,0,24,-19,15,9,9);
        model.part(SADDLE,0,33.5f,0,15,6,13);
        model.part(SADDLE,0,36.2f,-6,16,5,3);
        model.part(SADDLE,0,36.5f,6,14,3,3);
        model.part(RIB,0,10,9,5,5,15);
        glow.part(HEART,0,19.2f+.35f*Mth.sin(age*.34f),10,11,12,14);
        glow.part(HEART,0,18.4f,17,7,8,3);
        for (int side=-1;side<=1;side+=2) {
            model.part(JOINT,side*7,25,-15,10,10,13);
            model.part(SADDLE,side*9.2f,27.5f,0,2,13,3);
            // Each rib has a different span. Leave gaps between them to expose the burning core.
            for (int i=0;i<6;i++) {
                int reach=i==0 || i==5 ? 10 : i==1 || i==4 ? 12 : 13;
                float z=18-i*5;
                pose.pushPose();
                pose.translate(0,28/16f,z/16f);
                pose.mulPose(Axis.XP.rotation(.1f+i*.045f));
                pose.mulPose(Axis.ZP.rotation(-side*.2f));
                model.part(RIB,side*(reach*.5f+2),0,0,reach,4,3);
                pose.translate(side*(reach+1)/16f,0,0);
                pose.mulPose(Axis.ZP.rotation(side*.16f));
                model.part(RIB,0,-5.3f,.16f,3,13,3);
                pose.translate(0,-10.5f/16f,0);
                pose.mulPose(Axis.ZP.rotation(-side*.94f));
                model.part(RIB,0,-5,-.07f,3,12,3);
                pose.popPose();
            }
        }
    }

    private static void neck(PoseStack pose,MobCuboid model,MobCuboid glow,float age,float flight,float strike) {
        pose.pushPose();
        pose.translate(0,28/16f,17/16f);
        pose.mulPose(Axis.YP.rotation(-.22f+.04f*Mth.sin(age*.085f)));
        float raise=-.84f+.26f*flight+.42f*strike+.035f*Mth.sin(age*.11f);
        pose.mulPose(Axis.XP.rotation(raise));
        for (int i=0;i<3;i++) {
            int width=10-i;
            model.part(SPINE,0,0,5,width,width,13);
            model.part(JOINT,0,0,10.3f,width+2,width+2,4);
            pose.pushPose();
            pose.translate(0,(width*.5f+1)/16,7/16f);
            pose.mulPose(Axis.XP.rotation(-.67f));
            model.part(RIB,0,3,0,3,9,4);
            model.part(CLAW,0,8,0,2,4,2);
            pose.popPose();
            pose.translate(0,0,11/16f);
            pose.mulPose(Axis.XP.rotation(i==0 ? .34f : i==1 ? .53f : -.53f-raise+.18f*strike));
        }
        skull(pose,model,glow,age,strike);
        pose.popPose();
    }

    private static void skull(PoseStack pose,MobCuboid model,MobCuboid glow,float age,float strike) {
        // Three overlapping wedges, a dark socket, two long antlers and a separate hinged lower jaw.
        model.part(SKULL,0,.7f,5,13,9,13);
        model.part(SPINE,0,-.7f,14,9,5,10);
        model.part(SKULL,0,-1,22,8,4,9);
        model.part(RIB,0,-1.25f,26,7,3,3);
        model.part(RIB,0,2.7f,13,4,3,9);
        glow.part(HEART,0,-4.8f,8,7,3,6);
        for (int side=-1;side<=1;side+=2) {
            model.part(SOCKET,side*2.4f,.97f,24,2,1,3);
            model.part(SOCKET,side*5.25f,1.6f,10,4,5,9);
            glow.part(EYE,side*5.4f,1.6f,14.75f,4,2,1);
            glow.part(EYE,side*7.26f,1.64f,10.56f,1,2,6);
            pose.pushPose();
            pose.translate(side*5.25f/16,4.7f/16,8.55f/16);
            pose.mulPose(Axis.ZP.rotation(side*.23f));
            pose.mulPose(Axis.XP.rotation(.13f));
            model.part(RIB,0,0,0,5,3,13);
            pose.popPose();

            pose.pushPose();
            pose.translate(side*4.5f/16f,4/16f,3/16f);
            pose.mulPose(Axis.YP.rotation(-side*.36f));
            pose.mulPose(Axis.XP.rotation(.45f));
            model.part(JOINT,0,0,-4,5,5,12);
            pose.translate(0,0,-9/16f);
            pose.mulPose(Axis.XP.rotation(-.27f));
            model.part(HORN,0,0,-5,4,4,12);
            pose.translate(0,0,-10/16f);
            pose.mulPose(Axis.YP.rotation(side*.34f));
            pose.mulPose(Axis.XP.rotation(.19f));
            model.part(HORN,0,0,-4,2,2,10);
            pose.popPose();
            pose.pushPose();
            pose.translate(side*5.5f/16f,-.8f/16,5/16f);
            pose.mulPose(Axis.YP.rotation(-side*.58f));
            pose.mulPose(Axis.XP.rotation(-.21f));
            model.part(RIB,0,0,-4,4,4,12);
            model.part(HORN,0,0,-12,2,2,7);
            pose.popPose();
            for (int i=0;i<5;i++) {
                boolean longFang=i==1 || i==4;
                float x=side*(i<3 ? 4.2f : 3.35f),z=11+i*3.65f;
                model.part(FANG,x,longFang ? -5.45f : -4.42f,z,2,longFang ? 7 : 5,2);
                if (longFang) model.part(FANG,x,-10.01f,z-.26f,1,3,1);
            }
        }
        pose.pushPose();
        pose.translate(0,-3/16f,3/16f);
        pose.mulPose(Axis.XP.rotation(.38f+.04f*Mth.sin(age*.17f)+.35f*strike));
        for (int side=-1;side<=1;side+=2) {
            model.part(RIB,side*3.85f,-2,6,3,4,14);
            model.part(RIB,side*2.9f,-2.9f,17,3,3,12);
            for (int i=0;i<4;i++) model.part(FANG,side*2.5f,-.3f,9+i*4,1,3,1);
        }
        model.part(SKULL,0,-2.8f,22,7,4,4);
        model.part(RIB,0,-2.4f,9,6,2,16);
        pose.popPose();
    }

    private static void leg(PoseStack pose,MobCuboid model,int side,boolean rear,float flight) {
        pose.pushPose();
        pose.translate(side*(rear ? .66f : .77f),25/16f,(rear ? -16 : 14)/16f);
        pose.mulPose(Axis.ZP.rotation(side*.075f));
        float thigh=rear ? -.78f : .56f;
        float shin=rear ? .9f : -.35f;
        int upper=rear ? 14 : 12, lower=rear ? 13 : 14;
        pose.mulPose(Axis.XP.rotation(thigh+flight*.83f));
        model.part(JOINT,0,-1,0,rear ? 10 : 8,9,rear ? 12 : 9);
        model.part(SPINE,0,-upper*.5f,0,rear ? 8 : 6,upper+1,rear ? 9 : 6);
        pose.translate(0,-upper/16f,0);
        pose.mulPose(Axis.XP.rotation(shin-thigh));
        model.part(JOINT,0,0,0,rear ? 8 : 7,7,8);
        model.part(RIB,0,-lower*.5f,0,rear ? 5 : 4,lower+1,rear ? 6 : 5);
        pose.translate(0,-lower/16f,0);
        pose.mulPose(Axis.XP.rotation(-shin+.29f*flight));
        if (rear) {
            model.part(JOINT,0,0,0,6,5,7);
            model.part(RIB,0,-2.5f,0,5,6,4);
            pose.translate(0,-4.6f/16f,0);
        }
        model.part(JOINT,0,.25f,.9f,8,4,8);
        for (int toe=-1;toe<=1;toe++) {
            pose.pushPose();
            pose.translate(toe*2.6f/16,.4f/16,3/16f);
            pose.mulPose(Axis.YP.rotation(toe*.25f));
            model.part(RIB,0,0,2,2,3,5);
            pose.translate(0,0,4/16f);
            pose.mulPose(Axis.XP.rotation(.43f));
            model.part(HORN,0,.05f,1.55f,2,2,4);
            model.part(CLAW,0,-.43f,4,1,2,2);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void tail(PoseStack pose,MobCuboid model,float age,float flight) {
        pose.pushPose();
        pose.translate(0,24/16f,-19/16f);
        pose.mulPose(Axis.XP.rotation(-.36f+.19f*flight));
        for (int i=0;i<8;i++) {
            pose.mulPose(Axis.YP.rotation(.105f*Mth.sin(age*.095f-i*.57f)));
            pose.mulPose(Axis.XP.rotation(i<3 ? .035f : .1f+.028f*Mth.cos(age*.1f-i*.43f)));
            int size=10-i;
            model.part(SPINE,0,0,-5,size,size,12);
            model.part(JOINT,0,0,-8.7f,size+2,size+2,3);
            pose.pushPose();
            pose.translate(0,size*.5f/16,-5/16f);
            pose.mulPose(Axis.XP.rotation(-.68f));
            model.part(HORN,0,2,0,2,i<5 ? 8 : 5,3);
            pose.popPose();
            pose.translate(0,0,-10/16f);
        }
        model.part(HORN,0,0,-5,3,4,12);
        for (int side=-1;side<=1;side+=2) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotation(-side*.42f));
            model.part(RIB,0,0,-4,2,7,9);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void wing(PoseStack pose,MobCuboid model,int side,float age,float flight) {
        pose.pushPose();
        pose.translate(side*11/16f,28/16f,7/16f);
        float beat=age*.32f;
        float shoulder=Mth.lerp(flight,.79f+.038f*Mth.sin(age*.095f),.14f+.56f*Mth.sin(beat));
        float elbow=Mth.lerp(flight,.47f,.03f+.5f*Mth.sin(beat-.63f));
        pose.mulPose(Axis.ZP.rotation(side*shoulder));
        model.part(JOINT,0,0,0,9,9,9);
        model.part(SPAR,side*11,0,0,24,6,6);
        pose.translate(side*22/16f,0,0);
        pose.mulPose(Axis.ZP.rotation(side*(elbow-shoulder)));
        model.part(JOINT,0,0,0,8,8,8);
        model.part(SPAR,side*12,0,0,25,5,5);
        pose.translate(side*24/16f,0,0);
        model.part(JOINT,0,0,0,7,7,7);
        model.part(HORN,0,5,0,3,9,3);
        model.part(CLAW,0,10,0,2,4,2);
        pose.mulPose(Axis.ZP.rotation(side*(-elbow+flight*.39f*Mth.sin(beat-1))));
        pose.mulPose(Axis.XP.rotation(Mth.lerp(flight,-.79f,-.15f)));
        // Torn sails slope down and back from the wrist. Exposed phalanges extend past the trailing edge.
        for (int i=0;i<9;i++) {
            int length=switch(i) { case 0->15; case 1->23; case 2->31; case 3->37; case 4->43;
                case 5->31; case 6->32; case 7->25; default->12; };
            int start=i<3 ? (3-i)*7 : (i-3)*2;
            model.part(WING,side*(-24+i*7),0,-start-length*.5f,7,1,length);
        }
        finger(pose,model,side,.23f,43);
        finger(pose,model,side,.85f,50);
        finger(pose,model,side,1.42f,52);
        finger(pose,model,side,1.89f,49);
        finger(pose,model,side,2.21f,46);
        pose.popPose();
    }

    private static void finger(PoseStack pose,MobCuboid model,int side,float angle,int length) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotation(side*angle));
        model.part(SPAR,side*9,.1f,0,18,3,3);
        pose.translate(side*18/16f,0,0);
        pose.mulPose(Axis.YP.rotation(side*(1.56f-angle)*.47f));
        model.part(JOINT,0,0,0,4,4,4);
        model.part(SPAR,side*(length-19)*.5f,.16f,0,length-17,2,2);
        pose.translate(side*(length-18)/16f,0,0);
        pose.mulPose(Axis.YP.rotation(side*.29f));
        model.part(HORN,side*3.3f,0,0,8,2,2);
        pose.popPose();
    }
}
