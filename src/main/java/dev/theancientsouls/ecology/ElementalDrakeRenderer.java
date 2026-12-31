package dev.theancientsouls.ecology;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.myth.drakes.ElementalDrake;
import dev.theancientsouls.myth.drakes.ElementalDrakes;
import dev.theancientsouls.myth.mount.FlightMount;
import dev.theancientsouls.myth.mount.FlightMounts;
import java.util.List;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Wild and saddle-bound dragons share a skeleton. The three growth silhouettes use integral dimensions. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class ElementalDrakeRenderer<T extends Mob> extends EntityRenderer<T> {
    private final BlockModelShaper textures;
    private static final class Hide {
        private final String root;
        final MobCuboid.Skin chest,brow,snout,bone,wing,belly,crest,eye,hoof,tack;
        Hide(String species) {
            root=species+"/";
            chest=MobCuboid.skin(root+"chest",root+"scales",root+"spine",root+"belly");
            brow=MobCuboid.skin(root+"brow",root+"cheek",root+"spine");
            snout=MobCuboid.skin(root+"nose",root+"cheek",root+"belly");
            bone=tile("bone"); wing=MobCuboid.skin(root+"sail",root+"spar",root+"sail");
            belly=tile("belly"); crest=tile("crest"); eye=tile("eye"); hoof=tile("talon"); tack=tile("tack");
        }
        MobCuboid.Skin tile(String tile) { return MobCuboid.skin(root+tile); }
    }
    private static final List<Hide> SKINS=List.of(new Hide("hearth_drake"),new Hide("frostcrown_drake"),
            new Hide("thunderwing_drake"),new Hide("cataclysm_drake"),new Hide("permafrost_drake"),new Hide("tempest_drake"));

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (int i=0;i<3;i++) {
            if (i>0) event.registerEntityRenderer(ElementalDrakes.wild(i,false),ElementalDrakeRenderer::new);
            event.registerEntityRenderer(ElementalDrakes.wild(i,true),ElementalDrakeRenderer::new);
            event.registerEntityRenderer(FlightMounts.dragon(i),ElementalDrakeRenderer::new);
        }
    }
    public ElementalDrakeRenderer(EntityRendererProvider.Context context) {
        super(context);
        textures=context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=1.5f;
    }

    @Override public ResourceLocation getTextureLocation(T entity) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(T mob,float yaw,float tick,PoseStack pose,MultiBufferSource buffers,int light) {
        super.render(mob,yaw,tick,pose,buffers,light);
        if (mob.isInvisible()) return;
        boolean young=mob.isBaby(),elder=mob instanceof ElementalDrake d && d.elder();
        int element=mob instanceof ElementalDrake d?d.element():((FlightMount)mob).element();
        boolean air=mob instanceof ElementalDrake d?d.airborne():((FlightMount)mob).airborne();
        boolean primed=mob instanceof ElementalDrake d && d.primed();
        boolean saddle=mob instanceof FlightMount m && m.saddled();
        var skin=SKINS.get(element+(elder?3:0));
        int overlay=LivingEntityRenderer.getOverlayCoords(mob,0);
        var part=new MobCuboid(pose,buffers,textures,light,overlay);
        var glow=new MobCuboid(pose,buffers,textures,LightTexture.FULL_BRIGHT,overlay);
        float age=mob.tickCount+tick;
        float body=Mth.rotLerp(tick,mob.yBodyRotO,mob.yBodyRot);
        float head=Mth.clamp(Mth.wrapDegrees(body-Mth.rotLerp(tick,mob.yHeadRotO,mob.yHeadRot)),-40,40);
        float pitch=Mth.clamp(Mth.lerp(tick,mob.xRotO,mob.getXRot()),-24,26);
        float gait=Mth.sin(mob.walkAnimation.position(tick)*.64f)*mob.walkAnimation.speed(tick);
        int half=young?8:elder?16:13;
        int y=young?16:elder?37:31;
        float breath=Mth.sin(age*.11f)*.32f;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        for (int side:new int[]{-1,1}) for (int end:new int[]{-1,1}) {
            int leg=young?6:elder?15:12;
            pose.pushPose();
            pose.translate((side*(half-1))/16f,(2*leg+2)/16f,end*(young?half-3:half-1)/16f);
            pose.mulPose(Axis.XP.rotation(air?.9f:side*end*gait*.55f));
            part.part(skin.chest,0,-leg*.45f,0,young?leg:leg-2,leg+3,leg+1);
            pose.translate(0,-leg/16f,0);
            pose.mulPose(Axis.XP.rotation(air?-.48f:-side*end*gait*.25f));
            part.part(skin.bone,0,-leg*.5f,0,young?leg-1:leg-4,leg+1,young?leg-1:leg-3);
            part.part(skin.hoof,0,-leg+.25f,1,young?leg+1:leg-1,4,young?leg+3:leg+2);
            for (int toe=-1;toe<=1;toe++) part.part(skin.crest,toe*(leg/3f),-leg-.65f,leg*.5f+3,2,2,3);
            pose.popPose();
        }
        pose.translate(0,(y+breath)/16,0);
        part.part(skin.chest,0,0,half*.55f,half*2,half+8,half+(young?7:11));
        part.part(skin.chest,0,-1,-half*.66f,half*2-2,half+6,half+(young?6:10));
        part.part(skin.belly,0,-half*.55f,2,half+4,half-1,half*2);
        if (saddle) {
            part.part(skin.tack,0,10.25f,0,23,5,14);
            part.part(skin.tack,0,13,-6,20,6,3);
            for (int s:new int[]{-1,1}) part.part(skin.tack,12*s,1.5f,0,3,19,4);
        }
        for (int side:new int[]{-1,1}) {
            pose.pushPose();
            pose.translate(side*(half-3)/16f,half*.4f/16,half*.53f/16);
            pose.mulPose(Axis.ZP.rotation(side*(air?.22f+.66f*Mth.sin(age*.38f):.75f+.03f*breath)));
            pose.mulPose(Axis.YP.rotation(side*(air?.22f:.95f)));
            int span=young?13:elder?33:26;
            part.part(skin.bone,side*span*.5f,0,0,span+2,5,5);
            part.part(skin.wing,side*span*.5f,-.4f,-half,span,2,half*2);
            pose.translate(side*span/16f,0,0);
            pose.mulPose(Axis.ZP.rotation(side*(air?-.4f+.29f*Mth.sin(age*.38f-1.1f):-1.72f)));
            pose.mulPose(Axis.YP.rotation(side*.35f));
            for (int finger=0;finger<3;finger++) {
                int length=span-finger*(young?3:6);
                part.part(finger==0?skin.crest:skin.bone,side*length*.5f,0,-finger*half,length,3,3);
                part.part(skin.wing,side*length*.48f,-.25f,-(finger+.5f)*half,length,1,half);
            }
            pose.popPose();
        }
        pose.pushPose();
        pose.translate(0,0,-half/16f);
        for (int i=0;i<(elder?6:5);i++) {
            int thickness=Math.max(3,half+2-i*2);
            pose.mulPose(Axis.YP.rotation(Mth.sin(age*.09f-i*.48f)*.16f));
            pose.mulPose(Axis.XP.rotation(i==0?-.32f:.08f));
            part.part(skin.chest,0,0,-half*.5f,thickness,thickness,half+1);
            part.part(skin.crest,0,thickness*.55f,-half*.5f,thickness==3?2:3,elder?7:4,half-3);
            pose.translate(0,0,-half/16f);
        }
        pose.popPose();
        pose.translate(0,half*.2f/16,half/16f);
        pose.mulPose(Axis.YP.rotationDegrees(head));
        if (!young) {
            adultHead(pose,part,glow,skin,element,elder,primed,pitch,mob.getAttackAnim(tick));
            pose.popPose();
            return;
        }
        pose.mulPose(Axis.XP.rotation(primed?-.78f:-.61f));
        part.part(skin.chest,0,0,half*.65f,half+1,half+2,half+9);
        pose.translate(0,0,half*1.16f/16);
        pose.mulPose(Axis.XP.rotation(.61f+pitch*Mth.DEG_TO_RAD));
        part.part(skin.brow,0,2,half*.39f,half+5,half+2,half+3);
        part.part(skin.snout,0,.75f,half*1.13f,half+2,half-2,half+1);
        pose.pushPose();
        pose.mulPose(Axis.XP.rotation(primed?.45f:.04f+mob.getAttackAnim(tick)*.36f));
        part.part(primed?skin.crest:skin.belly,0,-half*.38f,half,half+1,4,half+5);
        pose.popPose();
        for (int side:new int[]{-1,1}) {
            glow.part(skin.eye,side*(half+5)*.5f,3,half*.66f,1,young?2:3,young?3:5);
            part.part(skin.hoof,side*(half-2)*.5f,1,half*1.63f,2,2,2);
            pose.pushPose();
            pose.translate(side*(half*.45f)/16,half*.48f/16,0);
            pose.mulPose(Axis.XP.rotation(element==2?-1.12f:element==1?-.3f:-.78f));
            pose.mulPose(Axis.ZP.rotation(-side*(element==1?.51f:.27f)));
            int height=young?7:elder?19:12;
            part.part(skin.bone,0,height*.43f,0,5,height,5);
            part.part(skin.crest,0,height,0,3,height/2,3);
            if (element==2) part.part(skin.crest,side*3,height*.58f,0,5,3,3);
            if (element==1 || elder) part.part(skin.crest,-side*4,height*.42f,1,3,height-1,3);
            pose.popPose();
        }
        if (elder) for (int s=-1;s<=1;s++) glow.part(skin.crest,s*4,half*.7f,half*.45f,3,10-3*Math.abs(s),4);
        pose.popPose();
    }

    private static void adultHead(PoseStack pose,MobCuboid part,MobCuboid glow,Hide skin,int element,
                                  boolean elder,boolean primed,float pitch,float attack) {
        // A high shoulder and a tapering throat keep the snout clear of the chest when looking down.
        int size=elder?3:0;
        pose.mulPose(Axis.XP.rotation(primed?-.95f:-.78f));
        part.part(skin.chest,0,0,6,14+size,14+size,17+size);
        part.part(skin.crest,0,7+size*.5f,6,4,6,8);
        pose.translate(0,0,(12+size)/16f);
        pose.mulPose(Axis.XP.rotation(.48f));
        part.part(skin.chest,0,0,5,10+size,10+size,15+size);
        part.part(skin.belly,0,-4.2f-size*.5f,5,7+size,3,13+size);
        pose.translate(0,0,(10+size)/16f);
        pose.mulPose(Axis.XP.rotation(.30f+pitch*Mth.DEG_TO_RAD));
        int skull=14+size, nose=10+size;
        float tip=22+size;
        part.part(skin.brow,0,1,4,skull,10+size,14);
        part.part(skin.snout,0,-.65f,15+size*.5f,nose,6+size,14+size);
        part.part(skin.bone,0,2.35f+size*.5f,13,6+size,3,11);
        pose.pushPose();
        pose.translate(0,-3/16f,2/16f);
        pose.mulPose(Axis.XP.rotation(primed?.45f:.04f+attack*.36f));
        part.part(primed?skin.crest:skin.belly,0,-2.1f-size*.5f,10+size*.5f,nose-1,3+size/3,20+size);
        pose.popPose();
        for (int side:new int[]{-1,1}) {
            float edge=side*skull*.5f;
            part.part(skin.hoof,edge-side*.8f,2.4f,9,3,4,6);
            glow.part(skin.eye,edge+side*.75f,2.25f,9.5f,1,2,5);
            glow.part(skin.crest,edge-side*.75f,2.33f,12.1f,3,2,1);
            part.part(skin.eye,edge-side*.75f,2.28f,12.28f,1,2,1);
            part.part(skin.brow,edge-side*1.3f,4.65f,8,5,2,10);
            part.part(skin.hoof,side*(nose*.5f-1.4f),1.75f+size*.5f,tip-.75f,2,2,2);
            part.part(skin.crest,side*(nose*.5f-.65f),-4.45f-size*.5f,tip-4,2,4,2);
            pose.pushPose();
            pose.translate(side*(skull*.5f-2)/16,(5+size*.5f)/16,0);
            pose.mulPose(Axis.XP.rotation(element==2?-1.12f:element==1?-.54f:-.86f));
            pose.mulPose(Axis.ZP.rotation(-side*(element==1?.51f:.27f)));
            int height=elder?16:11;
            part.part(skin.bone,0,height*.43f,0,4,height,4);
            part.part(skin.crest,0,height,0,3,height/2,3);
            if (element==2) part.part(skin.crest,side*3,height*.58f,0,5,3,3);
            if (element==1 || elder) part.part(skin.crest,-side*3,height*.42f,1,3,height-1,3);
            pose.popPose();
        }
        if (elder) for (int s=-1;s<=1;s++) glow.part(skin.crest,s*3.4f,8.1f,5,3,9-3*Math.abs(s),4);
    }
}
