package dev.theancientsouls.ecology;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.myth.wild.WildMyth;
import dev.theancientsouls.myth.wild.WildMyths;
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
public final class WildMythRenderer extends EntityRenderer<WildMyth> {
    private final BlockModelShaper textures;
    private static final class Skin {
        final MobCuboid.Skin ribs,face,hair,limb,feet,tail,eye,crest,wing;
        Skin(String species) {
            String s=species+"/";
            ribs=MobCuboid.skin(s+"chest",s+"ribs",s+"spine",s+"belly");
            face=MobCuboid.skin(s+"mask",s+"cheek",s+"brow");
            limb=MobCuboid.skin(s+"joint",s+"shank",s+"belly");
            tail=MobCuboid.skin(s+"tip",s+"tail",s+"tail");
            hair=MobCuboid.skin(s+"mane"); feet=MobCuboid.skin(s+"claw");
            eye=MobCuboid.skin(s+"eye"); crest=MobCuboid.skin(s+"crest");
            wing=MobCuboid.skin(s+"quill",s+"wing",s+"wing");
        }
    }
    private static final Skin[] SKINS={new Skin("unicorn"),new Skin("cockatrice"),new Skin("wyvern")};

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (var type:java.util.List.of(WildMyths.UNICORN.get(),WildMyths.COCKATRICE.get(),WildMyths.WYVERN.get()))
            event.registerEntityRenderer(type,WildMythRenderer::new);
    }
    private WildMythRenderer(EntityRendererProvider.Context context) {
        super(context);
        textures=context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=.76f;
    }
    @Override public ResourceLocation getTextureLocation(WildMyth entity) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(WildMyth mob,float yaw,float tick,PoseStack pose,MultiBufferSource out,int light) {
        super.render(mob,yaw,tick,pose,out,light);
        if (mob.isInvisible()) return;
        int overlay=LivingEntityRenderer.getOverlayCoords(mob,0);
        var part=new MobCuboid(pose,out,textures,light,overlay);
        var shine=new MobCuboid(pose,out,textures,LightTexture.FULL_BRIGHT,overlay);
        var skin=SKINS[mob.kind()];
        boolean horse=mob.kind()==0,bird=mob.kind()==1,baby=mob.isBaby(),fly=mob.airborne();
        int y=horse?(baby?13:21):bird?(baby?7:11):(baby?11:17);
        int girth=horse?(baby?7:11):bird?(baby?6:9):(baby?11:17);
        int length=horse?(baby?15:27):bird?(baby?8:14):(baby?18:31);
        float age=mob.tickCount+tick;
        float body=Mth.rotLerp(tick,mob.yBodyRotO,mob.yBodyRot);
        float head=Mth.clamp(Mth.wrapDegrees(body-Mth.rotLerp(tick,mob.yHeadRotO,mob.yHeadRot)),-49,49);
        float stride=Mth.sin(mob.walkAnimation.position(tick)*.73f)*mob.walkAnimation.speed(tick);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-body));
        for (int side:new int[]{-1,1}) for (int end=-1;end<=(horse?1:-1);end+=2) {
            int leg=horse?(baby?6:9):bird?(baby?3:5):(baby?5:8);
            int width=horse?(baby?3:4):bird?(baby?2:3):(baby?4:6);
            pose.pushPose();
            pose.translate(side*girth*.023f,leg*.125f,end*length*(horse?.021f:.009f));
            pose.mulPose(Axis.XP.rotation(fly?1.04f:side*end*stride*.65f));
            part.part(skin.limb,0,-leg*.45f,0,width+1,leg+2,width+2);
            pose.translate(0,-leg/16f,0);
            pose.mulPose(Axis.XP.rotation(fly?-.55f:-side*end*stride*.26f));
            part.part(skin.limb,0,-leg*.5f,0,width,leg+1,width);
            part.part(skin.feet,0,-leg+1,1,width+1,2,width+2);
            if (!horse) for (int toe:new int[]{-1,1}) part.part(skin.crest,toe,1-leg,width*.5f+2,1,1,3);
            pose.popPose();
        }
        pose.translate(0,(y+Mth.sin(age*.12f)*.18f)/16,0);
        part.part(skin.ribs,0,0,0,girth,horse?girth+1:girth-1,length);
        if (horse) {
            part.part(skin.ribs,0,.35f,-length*.29f,girth+1,girth+1,girth+1);
            pose.pushPose();
            pose.translate(0,girth*.018f,-length/32f);
            pose.mulPose(Axis.XP.rotation(.37f));
            pose.mulPose(Axis.ZP.rotation(Mth.sin(age*.14f)*.23f));
            part.part(skin.tail,0,-y*.4f,0,4,y-2,5);
            part.part(skin.hair,0,-y*.78f,0,3,y/3,4);
            pose.popPose();
        } else {
            for (int side:new int[]{-1,1}) {
                int span=bird?(baby?4:6):(baby?16:25);
                pose.pushPose();
                pose.translate(side*(girth-2)/32f,girth*.018f,length*.013f);
                pose.mulPose(Axis.ZP.rotation(side*(fly?.18f+Mth.sin(age*.45f)*.63f:bird?-.94f:.8f)));
                pose.mulPose(Axis.YP.rotation(side*(fly?.14f:.85f)));
                part.part(skin.limb,side*span*.47f,0,0,span+1,3,3);
                if (!bird && !baby) {
                    // Wrist hinge and overlapping, finger-supported membrane panels.
                    for(int j=0;j<4;j++) {
                        float x=side*(3+6*j);
                        int chord=14+3*j;
                        part.part(skin.wing,x,-.2f*j,-chord*.5f,7,1,chord);
                        part.part(skin.limb,x-side*2.7f,.12f-.2f*j,-chord*.49f,2,2,chord+2);
                    }
                    pose.translate(side*span/16f,0,0);
                    pose.mulPose(Axis.ZP.rotation(side*(fly?-.47f+.25f*Mth.sin(age*.45f-1):-1.7f)));
                    part.part(skin.crest,side*span*.49f,0,0,span,3,3);
                    for(int j=0;j<5;j++) {
                        int chord=23-4*j;
                        float x=side*(2+5*j);
                        part.part(skin.wing,x,-.6f+.17f*j,-chord*.5f,6,1,chord);
                        part.part(skin.crest,x-side*2.4f,-.32f+.17f*j,-chord*.48f,2,2,chord+3);
                    }
                } else {
                    for (int j=0;j<4;j++)
                        part.part(skin.wing,side*span*.26f*j,-.22f*j,-girth*.43f,span/4+2,2,girth+j);
                    if (!bird) {
                        pose.translate(side*span/16f,0,0);
                        pose.mulPose(Axis.ZP.rotation(side*(fly?-.47f+.25f*Mth.sin(age*.45f-1):-1.7f)));
                        part.part(skin.crest,side*span*.51f,0,0,span,3,3);
                        for (int j=0;j<3;j++) part.part(skin.wing,side*span*.17f*(1+j*2),-.28f*j,
                                -girth*.48f,span/3+1,1,girth-j*2);
                    }
                }
                pose.popPose();
            }
            pose.pushPose();
            pose.translate(0,0,-length/32f);
            int section=bird?(baby?4:7):(baby?7:11);
            for (int j=0;j<5;j++) {
                pose.mulPose(Axis.YP.rotation(.16f*Mth.sin(age*.13f-j*.63f)));
                pose.mulPose(Axis.XP.rotation(j==0?-.33f:.12f));
                int size=Math.max(2,girth/2-j);
                part.part(skin.tail,0,0,-section*.44f,size,size,section+1);
                pose.translate(0,0,-section/16f);
            }
            part.part(skin.crest,0,0,0,3,4,6);
            pose.popPose();
        }
        // The crest, beak, eyes and horn follow a single neck joint.
        int neck=horse?(baby?7:13):bird?(baby?5:9):(baby?8:15);
        int width=horse?(baby?5:6):bird?(baby?4:5):(baby?7:9);
        pose.translate(0,girth*.014f,length*.024f);
        pose.mulPose(Axis.YP.rotationDegrees(head));
        float raise=baby?(horse?.43f:bird?.25f:.96f):(horse?.54f:bird?.37f:1.07f);
        pose.mulPose(Axis.XP.rotation(raise));
        part.part(skin.limb,0,neck*.43f,0,width-1,neck+2,width);
        if (horse) part.part(skin.hair,0,neck*.44f,-width*.62f,3,neck+3,4);
        pose.translate(0,neck*.058f,0);
        pose.mulPose(Axis.XP.rotation(-raise+.012f*Mth.lerp(tick,mob.xRotO,mob.getXRot())));
        if (!baby && horse) pose.mulPose(Axis.XP.rotation(.51f));
        int skullHeight=baby?width:horse?6:bird?4:7;
        part.part(skin.face,0,0,1,width,skullHeight,width+1);
        for (int side:new int[]{-1,1}) {
            (mob.charging()?shine:part).part(skin.eye,side*width*.5f,.65f,width*.32f,1,2,baby?3:2);
            if (!horse && !bird && !baby) {
                pose.pushPose();
                pose.translate(side*3/16f,2/16f,-1/16f);
                pose.mulPose(Axis.XP.rotation(-.98f));
                pose.mulPose(Axis.ZP.rotation(side*-.36f));
                part.part(skin.hair,0,3,0,3,8,3);
                part.part(skin.crest,0,8,0,2,4,2);
                pose.popPose();
            } else if (!bird) part.part(skin.hair,side*width*.36f,skullHeight*.61f,-1,2,4,2);
        }
        if (baby) part.part(bird?skin.crest:skin.face,0,-width*.24f,width*.88f,width-1,width-2,width);
        else if (horse) part.part(skin.face,0,-.92f,6.68f,5,4,6);
        else if (bird) {
            part.part(skin.crest,0,-.32f,5.49f,4,2,4);
            part.part(skin.crest,0,-1.21f,7.15f,2,2,2);
        } else {
            part.part(skin.face,0,-.61f,9.14f,7,4,8);
            part.part(skin.limb,0,-3.1f,8.54f,6,2,8);
        }
        if (horse) {
            pose.translate(0,width*.021f,width*.031f);
            pose.mulPose(Axis.XP.rotation(baby?.63f:.16f));
            int horn=baby?4:8;
            part.part(skin.crest,0,horn*.4f,0,baby?3:2,horn,baby?3:2);
            shine.part(skin.crest,0,horn,0,1,horn/2,1);
        } else if (bird) {
            for (int i=0;i<3;i++) part.part(skin.hair,0,width*.54f,(baby?3:2.5f)-i*2,2,i+3,2);
            part.part(skin.hair,0,-width*.62f,width*.59f,2,4,2);
        } else {
            for (int side:new int[]{-1,1}) part.part(skin.crest,side*width*.42f,skullHeight*.42f,-width*.48f,2,3,width+1);
        }
        pose.popPose();
    }
}
