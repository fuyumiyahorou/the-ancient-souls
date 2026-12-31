package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.myth.mount.FlightMount;
import dev.theancientsouls.myth.mount.FlightMounts;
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

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class MountRenderer extends EntityRenderer<FlightMount> {
    private static final MobCuboid.Skin[] CHEST={
        MobCuboid.skin("griffin/chest_front","griffin/chest_side",
                "griffin/chest_top","griffin/chest_under"),
        MobCuboid.skin("pegasus/chest_front","pegasus/chest_side",
                "pegasus/chest_top","pegasus/chest_under")};
    private static final MobCuboid.Skin[] HAUNCH={
        MobCuboid.skin("griffin/haunch_front","griffin/haunch_side",
                "griffin/haunch_top","griffin/haunch_under"),
        MobCuboid.skin("pegasus/haunch_front","pegasus/haunch_side",
                "pegasus/haunch_top","pegasus/haunch_under")};
    private static final MobCuboid.Skin[] NECK={
        MobCuboid.skin("griffin/neck_front","griffin/neck_side",
                "griffin/neck_top","griffin/neck_under"),
        MobCuboid.skin("pegasus/neck_front","pegasus/neck_side",
                "pegasus/neck_top","pegasus/neck_under")};
    private static final MobCuboid.Skin[] MANE={
        MobCuboid.skin("griffin/mane_front","griffin/mane_side",
                "griffin/mane_top","griffin/mane_under"),
        MobCuboid.skin("pegasus/mane_front","pegasus/mane_side",
                "pegasus/mane_top","pegasus/mane_under")};
    private static final MobCuboid.Skin[] HEAD={
        MobCuboid.skin("griffin/head_front","griffin/head_side",
                "griffin/head_top","griffin/head_under"),
        MobCuboid.skin("pegasus/head_front","pegasus/head_side",
                "pegasus/head_top","pegasus/head_under")};
    private static final MobCuboid.Skin[] MUZZLE={
        MobCuboid.skin("griffin/muzzle_front","griffin/muzzle_side",
                "griffin/muzzle_top","griffin/muzzle_under"),
        MobCuboid.skin("pegasus/muzzle_front","pegasus/muzzle_side",
                "pegasus/muzzle_top","pegasus/muzzle_under")};
    private static final MobCuboid.Skin[] LIP={
        MobCuboid.skin("griffin/lip_front","griffin/lip_side",
                "griffin/lip_top","griffin/lip_under"),
        MobCuboid.skin("pegasus/lip_front","pegasus/lip_side",
                "pegasus/lip_top","pegasus/lip_under")};
    private static final MobCuboid.Skin[] EAR={
        MobCuboid.skin("griffin/ear_front","griffin/ear_side",
                "griffin/ear_top","griffin/ear_under"),
        MobCuboid.skin("pegasus/ear_front","pegasus/ear_side",
                "pegasus/ear_top","pegasus/ear_under")};
    private static final MobCuboid.Skin[] EYE={
        MobCuboid.skin("griffin/eye_front","griffin/eye_side",
                "griffin/eye_top","griffin/eye_under"),
        MobCuboid.skin("pegasus/eye_front","pegasus/eye_side",
                "pegasus/eye_top","pegasus/eye_under")};
    private static final MobCuboid.Skin[] ARM={
        MobCuboid.skin("griffin/arm_front","griffin/arm_side",
                "griffin/arm_top","griffin/arm_under"),
        MobCuboid.skin("pegasus/arm_front","pegasus/arm_side",
                "pegasus/arm_top","pegasus/arm_under")};
    private static final MobCuboid.Skin[] SHIN={
        MobCuboid.skin("griffin/shin_front","griffin/shin_side",
                "griffin/shin_top","griffin/shin_under"),
        MobCuboid.skin("pegasus/shin_front","pegasus/shin_side",
                "pegasus/shin_top","pegasus/shin_under")};
    private static final MobCuboid.Skin[] FOOT={
        MobCuboid.skin("griffin/foot_front","griffin/foot_side",
                "griffin/foot_top","griffin/foot_under"),
        MobCuboid.skin("pegasus/foot_front","pegasus/foot_side",
                "pegasus/foot_top","pegasus/foot_under")};
    private static final MobCuboid.Skin[] THIGH={
        MobCuboid.skin("griffin/thigh_front","griffin/thigh_side",
                "griffin/thigh_top","griffin/thigh_under"),
        MobCuboid.skin("pegasus/thigh_front","pegasus/thigh_side",
                "pegasus/thigh_top","pegasus/thigh_under")};
    private static final MobCuboid.Skin[] ANKLE={
        MobCuboid.skin("griffin/ankle_front","griffin/ankle_side",
                "griffin/ankle_top","griffin/ankle_under"),
        MobCuboid.skin("pegasus/ankle_front","pegasus/ankle_side",
                "pegasus/ankle_top","pegasus/ankle_under")};
    private static final MobCuboid.Skin[] HOOF={
        MobCuboid.skin("griffin/hoof_front","griffin/hoof_side",
                "griffin/hoof_top","griffin/hoof_under"),
        MobCuboid.skin("pegasus/hoof_front","pegasus/hoof_side",
                "pegasus/hoof_top","pegasus/hoof_under")};
    private static final MobCuboid.Skin[] TAIL={
        MobCuboid.skin("griffin/tail_front","griffin/tail_side",
                "griffin/tail_top","griffin/tail_under"),
        MobCuboid.skin("pegasus/tail_front","pegasus/tail_side",
                "pegasus/tail_top","pegasus/tail_under")};
    private static final MobCuboid.Skin[] TUFT={
        MobCuboid.skin("griffin/tuft_front","griffin/tuft_side",
                "griffin/tuft_top","griffin/tuft_under"),
        MobCuboid.skin("pegasus/tuft_front","pegasus/tuft_side",
                "pegasus/tuft_top","pegasus/tuft_under")};
    private static final MobCuboid.Skin[] WING={
        MobCuboid.skin("griffin/wing_front","griffin/wing_side",
                "griffin/wing_top","griffin/wing_under"),
        MobCuboid.skin("pegasus/wing_front","pegasus/wing_side",
                "pegasus/wing_top","pegasus/wing_under")};
    private static final MobCuboid.Skin[] TIP={
        MobCuboid.skin("griffin/tip_front","griffin/tip_side",
                "griffin/tip_top","griffin/tip_under"),
        MobCuboid.skin("pegasus/tip_front","pegasus/tip_side",
                "pegasus/tip_top","pegasus/tip_under")};
    private static final MobCuboid.Skin[] QUILL={
        MobCuboid.skin("griffin/quill_front","griffin/quill_side",
                "griffin/quill_top","griffin/quill_under"),
        MobCuboid.skin("pegasus/quill_front","pegasus/quill_side",
                "pegasus/quill_top","pegasus/quill_under")};
    private static final MobCuboid.Skin[] PAD={
        MobCuboid.skin("griffin/pad_front","griffin/pad_side",
                "griffin/pad_top","griffin/pad_under"),
        MobCuboid.skin("pegasus/pad_front","pegasus/pad_side",
                "pegasus/pad_top","pegasus/pad_under")};
    private static final MobCuboid.Skin[] STRAP={
        MobCuboid.skin("griffin/strap_front","griffin/strap_side",
                "griffin/strap_top","griffin/strap_under"),
        MobCuboid.skin("pegasus/strap_front","pegasus/strap_side",
                "pegasus/strap_top","pegasus/strap_under")};
    private static final MobCuboid.Skin TALON=MobCuboid.skin("griffin/talon","griffin/talon_side","griffin/talon_top");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(FlightMounts.GRIFFIN.get(),MountRenderer::new);
        e.registerEntityRenderer(FlightMounts.PEGASUS.get(),MountRenderer::new);
    }

    private MountRenderer(EntityRendererProvider.Context c) {
        super(c);
        blocks=c.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=.8f;
    }

    @Override public ResourceLocation getTextureLocation(FlightMount mob) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(FlightMount mob,float yaw,float tick,PoseStack pose,MultiBufferSource out,int light) {
        super.render(mob,yaw,tick,pose,out,light);
        if (mob.isInvisible()) return;
        int index=mob.getType()==FlightMounts.GRIFFIN.get()?0:1;
        float body=Mth.rotLerp(tick,mob.yBodyRotO,mob.yBodyRot);
        float look=Mth.clamp(Mth.wrapDegrees(Mth.rotLerp(tick,mob.yHeadRotO,mob.yHeadRot)-body),-40,40);
        float stride=mob.walkAnimation.position(tick)*.65f,amount=mob.walkAnimation.speed(tick);
        float age=mob.tickCount+tick;
        float open=mob.airborne()?1:0;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        if (mob.deathTime>0) pose.mulPose(Axis.ZP.rotationDegrees(90*Math.min(1,(mob.deathTime+tick)/12)));
        var rig=new Rig(pose,new MobCuboid(pose,out,blocks,light,LivingEntityRenderer.getOverlayCoords(mob,0)),
                index,mob.isBaby()?.62f:1f);
        rig.draw(mob,age,stride,amount,look,open);
        pose.popPose();
    }

    /** Juveniles use shorter bones and smaller centred UV crops, never a scaled adult texture. */
    private record Rig(PoseStack pose,MobCuboid skin,int species,float ratio) {
        private int size(int units) { return Math.max(1,Math.round(units*ratio)); }

        private void part(MobCuboid.Skin[] images,float x,float y,float z,int w,int h,int d) {
            var tile=images[species];
            skin.part(x<0?tile.mirrorX():tile,x*ratio,y*ratio,z*ratio,size(w),size(h),size(d));
        }

        private void joint(float x,float y,float z) {
            pose.translate(x*ratio/16,y*ratio/16,z*ratio/16);
        }

        void draw(FlightMount mob,float age,float stride,float amount,float look,float open) {
            boolean young=mob.isBaby();
            if (young) {
                part(CHEST,0,16.5f,4,11,9,12);
                part(HAUNCH,0,16.5f,-7,10,9,10);
            } else {
                // Keep the back at y=21 beneath the fixed saddle, add depth below the withers.
                part(CHEST,0,16,4.25f,11,10,13);
                part(HAUNCH,0,16.3f,-7.6f,10,9,12);
            }
            if (mob.saddled()) {
                part(PAD,0,21.7f,0,10,2,9);
                for (int s=-1;s<=1;s+=2) part(STRAP,s*6,17.6f,.5f,1,7,3);
            }
            pose.pushPose();
            joint(0,18.8f,young?7:8.5f);
            pose.mulPose(Axis.YP.rotationDegrees(-look));
            float pitch=Mth.clamp(mob.getXRot(),-28,28);
            float breath=.04f*Mth.sin(age*.1f);
            if (young) {
                pose.mulPose(Axis.XP.rotation((species==0?.43f:.30f)+breath));
                part(NECK,0,4.5f,0,6,9,6);
                part(MANE,0,5,-3.5f,3,10,3);
                joint(0,8,1.5f);
                pose.mulPose(Axis.XP.rotationDegrees(pitch-16));
                part(HEAD,0,1,1,8,7,8);
                part(MUZZLE,0,-.25f,7.5f,6,4,5);
                if (species==0) part(LIP,0,-1.9f,10,4,2,2);
                for (int s=-1;s<=1;s+=2) {
                    part(EYE,s*4.25f,1.5f,3,1,2,2);
                    if (species==0) eagle(s,true);
                    else part(EAR,s*2.4f,6,-1,2,4,2);
                }
            } else if (species==0) {
                // Sloping ruff, low brow and a stepped, hooked upper bill.
                pose.mulPose(Axis.XP.rotation(.58f+breath));
                part(NECK,0,4,0,6,10,6);
                part(MANE,0,4.4f,-3,4,9,3);
                joint(0,8,1.9f);
                pose.mulPose(Axis.XP.rotationDegrees(pitch-31));
                part(HEAD,0,1,.9f,7,6,7);
                part(MUZZLE,0,.55f,6.35f,5,3,5);
                pose.pushPose();
                joint(0,1,8.16f);
                pose.mulPose(Axis.XP.rotation(.76f));
                part(LIP,0,0,1,3,2,3);
                part(LIP,0,-.44f,2.72f,2,2,2);
                pose.popPose();
                for (int s=-1;s<=1;s+=2) {
                    part(EYE,s*3.53f,1.68f,2.9f,1,2,2);
                    eagle(s,false);
                }
            } else {
                // A longer poll and a downward-sloping face distinguish the horse in profile.
                pose.mulPose(Axis.XP.rotation(.49f+breath));
                part(NECK,0,5,0,5,12,6);
                part(MANE,0,5.55f,-3.24f,3,12,3);
                joint(0,10.3f,1.5f);
                pose.mulPose(Axis.XP.rotationDegrees(pitch+2));
                part(HEAD,0,.7f,1,6,6,8);
                part(MUZZLE,0,-.42f,7.28f,5,4,6);
                for (int s=-1;s<=1;s+=2) {
                    part(EYE,s*3.08f,1.1f,2.78f,1,2,2);
                    part(EAR,s*1.94f,5.1f,-1.5f,2,4,2);
                }
            }
            pose.popPose();
            for (int s=-1;s<=1;s+=2) {
                float gait=amount*Mth.cos(stride)*s;
                leg(s,true,gait,open);
                leg(s,false,-gait,open);
                wing(s,age,open);
            }
            pose.pushPose();
            joint(0,17.5f,young?-11.5f:-13);
            pose.mulPose(Axis.YP.rotation(Mth.sin(age*.14f)*.29f));
            pose.mulPose(Axis.XP.rotation((species==0?-.48f:-1.1f)*(1-.85f*open)));
            part(TAIL,0,0,-4.5f,3,3,9);
            joint(0,0,-9);
            pose.mulPose(Axis.XP.rotation(-.12f+Mth.cos(age*.24f)*.2f));
            // Both juvenile tail widths round to two pixels. Separate their side faces at the bend.
            float seam=young ? .05f : 0;
            if (species==0) {
                pose.mulPose(Axis.XP.rotation(.21f));
                part(TAIL,seam,seam,-2.1f,2,2,5);
                joint(0,0,-4.08f);
                pose.mulPose(Axis.XP.rotation(.56f));
                part(TUFT,0,0,-2.13f,5,5,6);
                part(TUFT,.13f,.27f,-5.96f,3,3,4);
            } else part(TUFT,seam,seam,-3,4,4,6);
            pose.popPose();
        }

        private void leg(int s,boolean front,float gait,float open) {
            pose.pushPose();
            joint(s*(front?3.3f:3.25f),15,ratio<1?(front?6:-7):(front?7.25f:-8.7f));
            pose.mulPose(Axis.XP.rotation(gait*.6f*(1-open)+open*(front?.84f:1.26f)));
            if (species==0 && !front) {
                hindPaw(s,gait,open);
                pose.popPose();
                return;
            }
            if (front) part(ARM,0,-3,0,4,6,5);
            else part(THIGH,0,-3.5f,0,5,7,6);
            joint(ratio<1?s*.07f:0,front?-6:-7,0);
            pose.mulPose(Axis.XP.rotation((front?1:-1)*Math.max(0,gait)*.5f+open*(front?-.78f:.4f)));
            if (front) part(SHIN,0,-3,0,3,6,3);
            else part(ANKLE,0,-2.5f,0,3,5,3);
            float offset=ratio<1?.06f:0;
            part(front?FOOT:HOOF,s*offset,front?-7.5f:-6.5f,.6f,4,3,front?5:4);
            if (species==0 && front) for (int i=-1;i<=1;i++) {
                pose.pushPose();
                joint(i*1.37f,-7.73f,2.34f);
                pose.mulPose(Axis.YP.rotation(i*.32f));
                pose.mulPose(Axis.XP.rotation(.19f));
                skin.part(TALON,0,0,1.16f*ratio,1,1,size(3));
                pose.popPose();
            }
            pose.popPose();
        }

        private void hindPaw(int s,float gait,float open) {
            float bend=.51f+.18f*open;
            pose.mulPose(Axis.XP.rotation(-bend));
            part(THIGH,0,-3.23f,0,5,8,7);
            joint(0,-6.1f,0);
            pose.mulPose(Axis.XP.rotation(bend+.68f+.5f*Math.max(0,-gait)-.45f*open));
            part(ANKLE,0,-2.79f,0,4,7,4);
            joint(s*.06f,-5.6f,0);
            pose.mulPose(Axis.XP.rotation(-.89f+.28f*open));
            part(SHIN,0,-2.11f,0,3,5,3);
            joint(.07f*s,-4.1f,0);
            pose.mulPose(Axis.XP.rotation(.21f));
            part(HOOF,0,0,.57f,5,3,4);
            for (int i=-1;i<=1;i++) {
                pose.pushPose();
                joint(i*1.66f,-.19f-.11f*Math.abs(i),2.02f);
                pose.mulPose(Axis.YP.rotation(i*.17f));
                part(HOOF,0,0,.94f,2,2,3);
                skin.part(TALON,0,-.46f*ratio,2.62f*ratio,1,1,size(2));
                pose.popPose();
            }
        }

        private void eagle(int s,boolean young) {
            pose.pushPose();
            joint(s*(young?3.41f:3.02f),young?2.5f:2.62f,young?2.61f:2.25f);
            pose.mulPose(Axis.ZP.rotation(s*.21f));
            part(EAR,0,0,0,2,1,5);
            pose.popPose();
            pose.pushPose();
            joint(s*2.14f,young?3.6f:3.4f,-.8f);
            pose.mulPose(Axis.XP.rotation(-.83f));
            pose.mulPose(Axis.ZP.rotation(-s*.38f));
            part(EAR,0,1.5f,0,2,young?4:5,2);
            pose.popPose();
            for (int n=0;n<3;n++) {
                pose.pushPose();
                joint(s*(young?3.2f:2.61f),.83f-1.24f*n,-1.14f);
                pose.mulPose(Axis.YP.rotation(-s*(.41f-.08f*n)));
                pose.mulPose(Axis.XP.rotation(-.38f-.23f*n));
                part(NECK,0,0,-2,2,2,6);
                pose.popPose();
            }
        }

        private void wing(int side,float age,float open) {
            float beat=age*.27f;
            pose.pushPose();
            joint(side*5.2f,19.5f,6);
            pose.mulPose(Axis.YP.rotation(side*(1.29f-1.11f*open)));
            pose.mulPose(Axis.ZP.rotation(side*(.17f+open*Mth.sin(beat)*.52f)));
            pose.mulPose(Axis.XP.rotation((open-1)*1.44f));
            part(WING,side*5,0,0,10,3,10);
            for (int n=0;n<4;n++) {
                pose.pushPose();
                joint(side*(1.47f+n*2.26f),.11f*n,-4);
                pose.mulPose(Axis.YP.rotation(-side*(.38f+n*.08f)));
                part(QUILL,0,0,-2.5f,3,1,7);
                pose.popPose();
            }
            joint(side*9.51f,-.17f,0);
            pose.mulPose(Axis.ZP.rotation(side*(-.34f+open*Mth.sin(beat-1)*.54f)));
            part(TIP,side*4,0,-.48f,9,2,9);
            for (int n=0;n<6;n++) {
                pose.pushPose();
                joint(side*(7.17f-.86f*n),-.45f+.18f*n,2.88f-1.46f*n);
                pose.mulPose(Axis.YP.rotation(-side*(1.51f-.204f*n)));
                pose.mulPose(Axis.XP.rotation(.07f-.05f*n));
                int length=14-n;
                part(QUILL,0,0,.87f-length*.5f,3,1,length);
                pose.popPose();
            }
            pose.popPose();
        }
    }
}
