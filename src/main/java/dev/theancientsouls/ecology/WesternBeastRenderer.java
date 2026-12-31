package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.myth.west.beasts.WesternBeasts;
import dev.theancientsouls.myth.west.beasts.WesternBoss;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class WesternBeastRenderer extends EntityRenderer<WesternBoss> {
    private static final MobCuboid.Skin CHI_SHOULDER=MobCuboid.skin(
            "chimera/shoulder_front","chimera/shoulder_side","chimera/shoulder_top","chimera/shoulder_under");
    private static final MobCuboid.Skin CHI_FLANK=MobCuboid.skin(
            "chimera/flank_front","chimera/flank_side","chimera/flank_top","chimera/flank_under");
    private static final MobCuboid.Skin CHI_LEG=MobCuboid.skin(
            "chimera/leg_front","chimera/leg_side","chimera/leg_top","chimera/leg_under");
    private static final MobCuboid.Skin CHI_PAW=MobCuboid.skin(
            "chimera/paw_front","chimera/paw_side","chimera/paw_top","chimera/paw_under");
    private static final MobCuboid.Skin CHI_MANE=MobCuboid.skin(
            "chimera/mane_front","chimera/mane_side","chimera/mane_top","chimera/mane_under");
    private static final MobCuboid.Skin CHI_MUZZLE=MobCuboid.skin(
            "chimera/muzzle_front","chimera/muzzle_side","chimera/muzzle_top","chimera/muzzle_under");
    private static final MobCuboid.Skin CHI_JAW=MobCuboid.skin(
            "chimera/jaw_front","chimera/jaw_side","chimera/jaw_top","chimera/jaw_under");
    private static final MobCuboid.Skin CHI_GOAT=MobCuboid.skin(
            "chimera/goat_front","chimera/goat_side","chimera/goat_top","chimera/goat_under");
    private static final MobCuboid.Skin CHI_HORN=MobCuboid.skin(
            "chimera/horn_front","chimera/horn_side","chimera/horn_top","chimera/horn_under");
    private static final MobCuboid.Skin CHI_WING=MobCuboid.skin(
            "chimera/wing_front","chimera/wing_side","chimera/wing_top","chimera/wing_under");
    private static final MobCuboid.Skin CHI_FEATHER=MobCuboid.skin(
            "chimera/feather_front","chimera/feather_side","chimera/feather_top","chimera/feather_under");
    private static final MobCuboid.Skin CHI_TAIL=MobCuboid.skin(
            "chimera/tail_front","chimera/tail_side","chimera/tail_top","chimera/tail_under");
    private static final MobCuboid.Skin CHI_STING=MobCuboid.skin(
            "chimera/sting_front","chimera/sting_side","chimera/sting_top","chimera/sting_under");
    private static final MobCuboid.Skin HYD_BULK=MobCuboid.skin(
            "hydra/bulk_front","hydra/bulk_side","hydra/bulk_top","hydra/bulk_under");
    private static final MobCuboid.Skin HYD_RUMP=MobCuboid.skin(
            "hydra/rump_front","hydra/rump_side","hydra/rump_top","hydra/rump_under");
    private static final MobCuboid.Skin HYD_THIGH=MobCuboid.skin(
            "hydra/thigh_front","hydra/thigh_side","hydra/thigh_top","hydra/thigh_under");
    private static final MobCuboid.Skin HYD_CLAW=MobCuboid.skin(
            "hydra/claw_front","hydra/claw_side","hydra/claw_top","hydra/claw_under");
    private static final MobCuboid.Skin HYD_STEM=MobCuboid.skin(
            "hydra/stem_front","hydra/stem_side","hydra/stem_top","hydra/stem_under");
    private static final MobCuboid.Skin HYD_NECK=MobCuboid.skin(
            "hydra/neck_front","hydra/neck_side","hydra/neck_top","hydra/neck_under");
    private static final MobCuboid.Skin HYD_HEAD=MobCuboid.skin(
            "hydra/head_front","hydra/head_side","hydra/head_top","hydra/head_under");
    private static final MobCuboid.Skin HYD_JAW=MobCuboid.skin(
            "hydra/jaw_front","hydra/jaw_side","hydra/jaw_top","hydra/jaw_under");
    private static final MobCuboid.Skin HYD_SPIKE=MobCuboid.skin(
            "hydra/spike_front","hydra/spike_side","hydra/spike_top","hydra/spike_under");
    private static final MobCuboid.Skin HYD_TAIL=MobCuboid.skin(
            "hydra/tail_front","hydra/tail_side","hydra/tail_top","hydra/tail_under");
    private static final MobCuboid.Skin LEV_HULL=MobCuboid.skin(
            "leviathan/hull_front","leviathan/hull_side","leviathan/hull_top","leviathan/hull_under");
    private static final MobCuboid.Skin LEV_GILL=MobCuboid.skin(
            "leviathan/gill_front","leviathan/gill_side","leviathan/gill_top","leviathan/gill_under");
    private static final MobCuboid.Skin LEV_CREST=MobCuboid.skin(
            "leviathan/crest_front","leviathan/crest_side","leviathan/crest_top","leviathan/crest_under");
    private static final MobCuboid.Skin LEV_MASK=MobCuboid.skin(
            "leviathan/mask_front","leviathan/mask_side","leviathan/mask_top","leviathan/mask_under");
    private static final MobCuboid.Skin LEV_BEAK=MobCuboid.skin(
            "leviathan/beak_front","leviathan/beak_side","leviathan/beak_top","leviathan/beak_under");
    private static final MobCuboid.Skin LEV_JAW=MobCuboid.skin(
            "leviathan/jaw_front","leviathan/jaw_side","leviathan/jaw_top","leviathan/jaw_under");
    private static final MobCuboid.Skin LEV_FIN=MobCuboid.skin(
            "leviathan/fin_front","leviathan/fin_side","leviathan/fin_top","leviathan/fin_under");
    private static final MobCuboid.Skin LEV_OAR=MobCuboid.skin(
            "leviathan/oar_front","leviathan/oar_side","leviathan/oar_top","leviathan/oar_under");
    private static final MobCuboid.Skin LEV_SPINE=MobCuboid.skin(
            "leviathan/spine_front","leviathan/spine_side","leviathan/spine_top","leviathan/spine_under");
    private static final MobCuboid.Skin LEV_STALK=MobCuboid.skin(
            "leviathan/stalk_front","leviathan/stalk_side","leviathan/stalk_top","leviathan/stalk_under");
    private static final MobCuboid.Skin LEV_FLUKE=MobCuboid.skin(
            "leviathan/fluke_front","leviathan/fluke_side","leviathan/fluke_top","leviathan/fluke_under");
    private static final MobCuboid.Skin LEV_BARB=MobCuboid.skin(
            "leviathan/barb_front","leviathan/barb_side","leviathan/barb_top","leviathan/barb_under");
    private static final MobCuboid.Skin CYC_CHEST=MobCuboid.skin(
            "cyclops/chest_front","cyclops/chest_side","cyclops/chest_top","cyclops/chest_under");
    private static final MobCuboid.Skin CYC_BELT=MobCuboid.skin(
            "cyclops/belt_front","cyclops/belt_side","cyclops/belt_top","cyclops/belt_under");
    private static final MobCuboid.Skin CYC_BELLY=MobCuboid.skin(
            "cyclops/belly_front","cyclops/belly_side","cyclops/belly_top","cyclops/belly_under");
    private static final MobCuboid.Skin CYC_HEAD=MobCuboid.skin(
            "cyclops/head_front","cyclops/head_side","cyclops/head_top","cyclops/head_under");
    private static final MobCuboid.Skin CYC_BROW=MobCuboid.skin(
            "cyclops/brow_front","cyclops/brow_side","cyclops/brow_top","cyclops/brow_under");
    private static final MobCuboid.Skin CYC_IRIS=MobCuboid.skin(
            "cyclops/iris_front","cyclops/iris_side","cyclops/iris_top","cyclops/iris_under");
    private static final MobCuboid.Skin CYC_CHIN=MobCuboid.skin(
            "cyclops/chin_front","cyclops/chin_side","cyclops/chin_top","cyclops/chin_under");
    private static final MobCuboid.Skin CYC_ARM=MobCuboid.skin(
            "cyclops/arm_front","cyclops/arm_side","cyclops/arm_top","cyclops/arm_under");
    private static final MobCuboid.Skin CYC_FIST=MobCuboid.skin(
            "cyclops/fist_front","cyclops/fist_side","cyclops/fist_top","cyclops/fist_under");
    private static final MobCuboid.Skin CYC_LEG=MobCuboid.skin(
            "cyclops/leg_front","cyclops/leg_side","cyclops/leg_top","cyclops/leg_under");
    private static final MobCuboid.Skin CYC_BOOT=MobCuboid.skin(
            "cyclops/boot_front","cyclops/boot_side","cyclops/boot_top","cyclops/boot_under");
    private static final MobCuboid.Skin CYC_ROCK=MobCuboid.skin(
            "cyclops/rock_front","cyclops/rock_side","cyclops/rock_top","cyclops/rock_under");
    private static final MobCuboid.Skin MED_COIL=MobCuboid.skin(
            "medusa/coil_front","medusa/coil_side","medusa/coil_top","medusa/coil_under");
    private static final MobCuboid.Skin MED_RATTLE=MobCuboid.skin(
            "medusa/rattle_front","medusa/rattle_side","medusa/rattle_top","medusa/rattle_under");
    private static final MobCuboid.Skin MED_BUST=MobCuboid.skin(
            "medusa/bust_front","medusa/bust_side","medusa/bust_top","medusa/bust_under");
    private static final MobCuboid.Skin MED_SKIRT=MobCuboid.skin(
            "medusa/skirt_front","medusa/skirt_side","medusa/skirt_top","medusa/skirt_under");
    private static final MobCuboid.Skin MED_HEAD=MobCuboid.skin(
            "medusa/head_front","medusa/head_side","medusa/head_top","medusa/head_under");
    private static final MobCuboid.Skin MED_LOCK=MobCuboid.skin(
            "medusa/lock_front","medusa/lock_side","medusa/lock_top","medusa/lock_under");
    private static final MobCuboid.Skin MED_SNAKE=MobCuboid.skin(
            "medusa/snake_front","medusa/snake_side","medusa/snake_top","medusa/snake_under");
    private static final MobCuboid.Skin MED_TIARA=MobCuboid.skin(
            "medusa/tiara_front","medusa/tiara_side","medusa/tiara_top","medusa/tiara_under");
    private static final MobCuboid.Skin MED_ARM=MobCuboid.skin(
            "medusa/arm_front","medusa/arm_side","medusa/arm_top","medusa/arm_under");
    private static final MobCuboid.Skin MED_HAND=MobCuboid.skin(
            "medusa/hand_front","medusa/hand_side","medusa/hand_top","medusa/hand_under");
    private static final MobCuboid.Skin MED_FANG=MobCuboid.skin(
            "medusa/fang_front","medusa/fang_side","medusa/fang_top","medusa/fang_under");
    private static final MobCuboid.Skin MIN_BARREL=MobCuboid.skin(
            "minotaur/barrel_front","minotaur/barrel_side","minotaur/barrel_top","minotaur/barrel_under");
    private static final MobCuboid.Skin MIN_LOIN=MobCuboid.skin(
            "minotaur/loin_front","minotaur/loin_side","minotaur/loin_top","minotaur/loin_under");
    private static final MobCuboid.Skin MIN_HEAD=MobCuboid.skin(
            "minotaur/head_front","minotaur/head_side","minotaur/head_top","minotaur/head_under");
    private static final MobCuboid.Skin MIN_MUZZLE=MobCuboid.skin(
            "minotaur/muzzle_front","minotaur/muzzle_side","minotaur/muzzle_top","minotaur/muzzle_under");
    private static final MobCuboid.Skin MIN_HORN=MobCuboid.skin(
            "minotaur/horn_front","minotaur/horn_side","minotaur/horn_top","minotaur/horn_under");
    private static final MobCuboid.Skin MIN_POINT=MobCuboid.skin(
            "minotaur/point_front","minotaur/point_side","minotaur/point_top","minotaur/point_under");
    private static final MobCuboid.Skin MIN_ARM=MobCuboid.skin(
            "minotaur/arm_front","minotaur/arm_side","minotaur/arm_top","minotaur/arm_under");
    private static final MobCuboid.Skin MIN_HOOF=MobCuboid.skin(
            "minotaur/hoof_front","minotaur/hoof_side","minotaur/hoof_top","minotaur/hoof_under");
    private static final MobCuboid.Skin MIN_LEG=MobCuboid.skin(
            "minotaur/leg_front","minotaur/leg_side","minotaur/leg_top","minotaur/leg_under");
    private static final MobCuboid.Skin MIN_BOOT=MobCuboid.skin(
            "minotaur/boot_front","minotaur/boot_side","minotaur/boot_top","minotaur/boot_under");
    private static final MobCuboid.Skin MIN_SHAFT=MobCuboid.skin(
            "minotaur/shaft_front","minotaur/shaft_side","minotaur/shaft_top","minotaur/shaft_under");
    private static final MobCuboid.Skin MIN_AXE=MobCuboid.skin(
            "minotaur/axe_front","minotaur/axe_side","minotaur/axe_top","minotaur/axe_under");
    private static final MobCuboid.Skin KRA_MANTLE=MobCuboid.skin(
            "kraken/mantle_front","kraken/mantle_side","kraken/mantle_top","kraken/mantle_under");
    private static final MobCuboid.Skin KRA_CROWN=MobCuboid.skin(
            "kraken/crown_front","kraken/crown_side","kraken/crown_top","kraken/crown_under");
    private static final MobCuboid.Skin KRA_BELL=MobCuboid.skin(
            "kraken/bell_front","kraken/bell_side","kraken/bell_top","kraken/bell_under");
    private static final MobCuboid.Skin KRA_BROW=MobCuboid.skin(
            "kraken/brow_front","kraken/brow_side","kraken/brow_top","kraken/brow_under");
    private static final MobCuboid.Skin KRA_EYE=MobCuboid.skin(
            "kraken/eye_front","kraken/eye_side","kraken/eye_top","kraken/eye_under");
    private static final MobCuboid.Skin KRA_BEAK=MobCuboid.skin(
            "kraken/beak_front","kraken/beak_side","kraken/beak_top","kraken/beak_under");
    private static final MobCuboid.Skin KRA_ARM=MobCuboid.skin(
            "kraken/arm_front","kraken/arm_side","kraken/arm_top","kraken/arm_under");
    private static final MobCuboid.Skin KRA_CURL=MobCuboid.skin(
            "kraken/curl_front","kraken/curl_side","kraken/curl_top","kraken/curl_under");
    private static final MobCuboid.Skin KRA_LASH=MobCuboid.skin(
            "kraken/lash_front","kraken/lash_side","kraken/lash_top","kraken/lash_under");
    private static final MobCuboid.Skin KRA_CUP=MobCuboid.skin(
            "kraken/cup_front","kraken/cup_side","kraken/cup_top","kraken/cup_under");
    private static final MobCuboid.Skin KRA_WEB=MobCuboid.skin(
            "kraken/web_front","kraken/web_side","kraken/web_top","kraken/web_under");
    private static final MobCuboid.Skin CER_BREAST=MobCuboid.skin(
            "cerberus/breast_front","cerberus/breast_side","cerberus/breast_top","cerberus/breast_under");
    private static final MobCuboid.Skin CER_HAUNCH=MobCuboid.skin(
            "cerberus/haunch_front","cerberus/haunch_side","cerberus/haunch_top","cerberus/haunch_under");
    private static final MobCuboid.Skin CER_LIMB=MobCuboid.skin(
            "cerberus/limb_front","cerberus/limb_side","cerberus/limb_top","cerberus/limb_under");
    private static final MobCuboid.Skin CER_TALON=MobCuboid.skin(
            "cerberus/talon_front","cerberus/talon_side","cerberus/talon_top","cerberus/talon_under");
    private static final MobCuboid.Skin CER_THROAT=MobCuboid.skin(
            "cerberus/throat_front","cerberus/throat_side","cerberus/throat_top","cerberus/throat_under");
    private static final MobCuboid.Skin CER_SKULL=MobCuboid.skin(
            "cerberus/skull_front","cerberus/skull_side","cerberus/skull_top","cerberus/skull_under");
    private static final MobCuboid.Skin CER_EAR=MobCuboid.skin(
            "cerberus/ear_front","cerberus/ear_side","cerberus/ear_top","cerberus/ear_under");
    private static final MobCuboid.Skin CER_SNOUT=MobCuboid.skin(
            "cerberus/snout_front","cerberus/snout_side","cerberus/snout_top","cerberus/snout_under");
    private static final MobCuboid.Skin CER_FANG=MobCuboid.skin(
            "cerberus/fang_front","cerberus/fang_side","cerberus/fang_top","cerberus/fang_under");
    private static final MobCuboid.Skin CER_CHAIN=MobCuboid.skin(
            "cerberus/chain_front","cerberus/chain_side","cerberus/chain_top","cerberus/chain_under");
    private static final MobCuboid.Skin CER_LASH=MobCuboid.skin(
            "cerberus/lash_front","cerberus/lash_side","cerberus/lash_top","cerberus/lash_under");

    private final BlockModelShaper blocks;
    private PoseStack pose;
    private MobCuboid model;
    private float time,wave,cast,walk,nod;
    private Block iris;

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e) {
        for (var kind:WesternBeasts.Kind.values()) e.registerEntityRenderer(kind.type(),WesternBeastRenderer::new);
    }
    private WesternBeastRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks=ctx.getBlockRenderDispatcher().getBlockModelShaper();
    }
    @Override public ResourceLocation getTextureLocation(WesternBoss mob) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(WesternBoss mob,float yaw,float tick,PoseStack pose,MultiBufferSource buffers,int light) {
        super.render(mob,yaw,tick,pose,buffers,light);
        if (mob.isInvisible()) return;
        this.pose=pose;
        model=new MobCuboid(pose,buffers,blocks,light,LivingEntityRenderer.getOverlayCoords(mob,0));
        time=(mob.tickCount+tick)*.17f;
        wave=Mth.sin(time);
        cast=mob.windup()>0?.55f+.45f*(1-Math.min(1,mob.windup()/32f)):0;
        walk=Mth.sin(mob.walkAnimation.position(tick)*.63f)*mob.walkAnimation.speed(tick)*.62f;
        nod=.065f*wave-cast*.18f;
        iris=mob.enraged()?Blocks.REDSTONE_BLOCK:Blocks.SEA_LANTERN;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(tick,mob.yBodyRotO,mob.yBodyRot)));
        if(mob.deathTime>0) pose.mulPose(Axis.ZP.rotation(Math.min(1.45f,mob.deathTime*.1f)));
        switch(mob.kind()) {
            case CHIMERA -> chimera();
            case HYDRA -> hydra();
            case LEVIATHAN -> leviathan();
            case CYCLOPS -> cyclops();
            case MEDUSA -> medusa();
            case MINOTAUR -> minotaur();
            case KRAKEN -> kraken();
            case CERBERUS -> cerberus();
        }
        pose.popPose();
        this.pose=null;
        model=null;
    }
    private void p(MobCuboid.Skin skin,float x,float y,float z,int width,int height,int depth) {
        model.part(skin,x,y,z,width,height,depth);
    }
    private void joint(float x,float y,float z,float pitch,float yaw,float roll) {
        pose.pushPose();
        pose.translate(x/16f,y/16f,z/16f);
        if(yaw!=0)pose.mulPose(Axis.YP.rotation(yaw));
        if(pitch!=0)pose.mulPose(Axis.XP.rotation(pitch));
        if(roll!=0)pose.mulPose(Axis.ZP.rotation(roll));
    }
    private void end() { pose.popPose(); }
    private void pixel(float x,float y,float z,Block block) { model.part(block,x,y,z,1,1,1); }
    private void eyes(float x,float y,float z) {
        pixel(-x,y,z,iris);
        pixel(x,y,z,iris);
    }
    private void jaw(MobCuboid.Skin skin,float y,float z,float center,int w,int h,int d) {
        joint(0,y,z,.1f+.64f*cast,0,0);
        p(skin,0,0,center,w,h,d);
        for(int s=-1;s<=1;s+=2)pixel(s*(w*.5f-.75f),h*.5f+.36f,center+d*.5f-.7f,Blocks.BONE_BLOCK);
        end();
    }

    private void chimera() {
        p(CHI_SHOULDER,0,18,5,16,15,16);
        p(CHI_FLANK,0,17,-9,14,13,14);
        for(int s=-1;s<=1;s+=2) {
            for(int t=-1;t<=1;t+=2) {
                joint(5*s,13,9*t,walk*s*t,0,0);
                p(CHI_LEG,s*.35f,1,-.3f,7,11,8);
                p(CHI_LEG,0,-5,0,5,9,5);
                p(CHI_PAW,0,-11,1,6,4,7);
                for(int toe=-1;toe<=1;toe++)pixel(toe*2,-12,4.6f,Blocks.BONE_BLOCK);
                end();
            }
            joint(6*s,22,-4,-.26f,s*.32f,s*(.36f+.22f*wave+cast*.5f));
            p(CHI_WING,s*7,0,0,15,2,12);
            for(int i=0;i<4;i++) {
                joint(s*13,-i*.18f,4-i*2.7f,0,s*(.15f+.19f*i),0);
                p(CHI_FEATHER,s*(6-.6f*i),0,0,13-i,1,4);
                end();
            }
            end();
        }
        // Offset the lion from the tall, outward-looking ram to keep both profiles readable.
        joint(2,21,11,nod,.16f,0);
        p(CHI_MANE,0,-.5f,1.45f,12,12,7);
        p(CHI_SHOULDER,0,.75f,6,10,9,9);
        for(int s=-1;s<=1;s+=2) {
            joint(5*s,0,3.2f,-.26f,s*.3f,s*.32f);
            p(CHI_MANE,0,0,0,5,14,7);
            p(CHI_MANE,0,-6,-.3f,3,6,5);
            end();
            p(CHI_PAW,4*s,5.2f,5.3f,3,3,3);
            joint(s*3,3.05f,10,0,0,s*.25f);
            p(CHI_JAW,0,0,0,4,2,2);
            end();
            p(CHI_MUZZLE,s*2.01f,-.96f,12.5f,4,4,5);
            pixel(s*2.8f,-3.1f,14.5f,Blocks.BONE_BLOCK);
        }
        p(CHI_MANE,0,5,3.7f,9,5,6);
        p(CHI_PAW,0,.88f,14.7f,4,2,2);
        eyes(3.29f,1.85f,10.59f);
        jaw(CHI_JAW,-2.81f,9.35f,2.48f,6,2,5);
        end();
        joint(-4,21,3,.3f,-.48f,.31f);
        p(CHI_GOAT,0,5,0,6,14,7);
        joint(0,11,0,nod-.12f,0,-.28f);
        p(CHI_GOAT,0,1,2,7,8,8);
        p(CHI_GOAT,0,-1.3f,7,5,4,5);
        p(CHI_JAW,0,-4.4f,6.75f,3,5,3);
        eyes(2.4f,1.64f,6);
        for(int s=-1;s<=1;s+=2) {
            pixel(s,-1,9.48f,Blocks.BLACK_CONCRETE);
            joint(s*2.15f,4.5f,1,-.57f,0,-s*.28f);
            p(CHI_HORN,0,2.4f,0,3,6,3);
            joint(0,5,0,-1,0,0);
            p(CHI_HORN,0,2,0,2,6,2);
            joint(0,4.6f,0,-1.13f,0,0);
            p(CHI_HORN,0,1.5f,0,2,4,2);
            end();end();end();
        }
        end();end();
        joint(0,19,-15,.86f+cast*.24f,wave*.32f-.48f,0);
        p(CHI_TAIL,0,0,-5,4,4,12);
        joint(0,0,-10,.66f,wave*.22f,0);
        p(CHI_TAIL,0,0,-5,3,3,12);
        joint(0,0,-10,-1.31f,.32f,0);
        p(CHI_STING,0,0,-2,5,4,6);
        p(CHI_STING,0,-.62f,-6,4,3,4);
        eyes(1.5f,.9f,-5.1f);
        for(int s=-1;s<=1;s+=2)pixel(s,-2.29f,-7.24f,Blocks.BONE_BLOCK);
        end();end();end();
    }
    private void cerberus() {
        p(CER_BREAST,0,20,6,16,15,15);
        p(CER_HAUNCH,0,18,-8,14,12,14);
        for(int s=-1;s<=1;s+=2) for(int t=-1;t<=1;t+=2) {
            joint(s*5.24f,15,t*9,walk*s*t,0,0);
            p(CER_LIMB,0,-5.8f,0,6,12,6);
            p(CER_TALON,0,-11,0,7,3,7);
            p(CER_LIMB,0,-13.45f,1,7,3,8);
            for(int toe=-1;toe<=1;toe++)pixel(toe*2,-14.3f,5,Blocks.BONE_BLOCK);
            end();
        }
        for(int s=-1;s<=1;s++) {
            boolean center=s==0;
            joint(s*5.6f,center?25:20+1.8f*s,10-1.7f*s,center?-.57f+nod*.6f:nod,s*(.56f+cast*.21f),s*-.1f);
            p(CER_THROAT,s*1.65f,0,4.25f,7,8,11);
            p(CER_CHAIN,s*1.91f,0,4.78f,9,9,3);
            joint(s*2.5f,1.4f,11,nod+(center?.62f:0),-.18f*s,0);
            p(CER_SKULL,0,0,0,8,8,10);
            p(CER_SNOUT,0,-.6f,7,6,3,6);
            p(CER_EAR,0,.36f,10,4,2,2);
            for(int t=-1;t<=1;t+=2) {
                joint(t*2.72f,3,-1,-.38f,0,-.32f*t);
                p(CER_EAR,0,2,0,2,5,3);
                end();
                joint(t*2.5f,2.74f,4.79f,0,0,.32f*t);
                p(CER_EAR,0,0,0,4,2,2);
                end();
                pixel(t*2.4f,-2.37f,9.38f,Blocks.BONE_BLOCK);
            }
            eyes(2.5f,1.65f,5.12f);
            jaw(CER_FANG,-2.66f,4.22f,2.6f,5,2,6);
            end();end();
        }
        joint(0,22,-13,.58f,wave*.48f,0);
        p(CER_LASH,0,0,-6,3,3,13);
        end();
    }
    private void hydra() {
        p(HYD_BULK,0,13,4,16,14,16);
        p(HYD_RUMP,0,12,-10,14,12,15);
        for(int s=-1;s<=1;s+=2) for(int t=-1;t<=1;t+=2) {
            joint(s*6,10,t*8.45f,walk*s*t,0,0);
            p(HYD_THIGH,0,-3,0,7,7,8);
            p(HYD_THIGH,s*.65f,-7.65f,1,6,5,7);
            for(int toe=-1;toe<=1;toe++) {
                joint(2*toe,-8.6f,4,.18f,.2f*toe,0);
                p(HYD_CLAW,0,0,1,2,2,4);
                end();
            }
            end();
        }
        // Four low striking heads, three raised and a pair of tall sentinels.
        for(int row=0;row<3;row++) for(int i=0;i<4-row;i++) {
            float s=i-(3-row)*.5f;
            float slink=Mth.sin(time+row*1.9f+s)*.14f;
            float lean=.89f-row*.56f+cast*.18f;
            float fan=-s*(.46f-row*.07f);
            joint(s*3.8f,16,9-6*row,lean,0,fan);
            p(HYD_STEM,0,5,0,5,13,5);
            joint(0,10.2f,0,-.45f+slink,.09f+s*.07f,-fan*.45f);
            int rise=row==2?10:row*2;
            p(HYD_NECK,0,4+rise*.5f,0,4,10+rise,4);
            joint(0,8.3f+rise,0,.92f-slink,0,-fan*.5f);
            p(HYD_NECK,0,2,0,4,6,4);
            joint(0,4.6f,0,-lean-.45f+slink,s*.23f,-fan*.05f);
            p(HYD_HEAD,0,.2f,1,6,5,6);
            p(HYD_HEAD,0,-.36f,6,5,3,6);
            for(int sign=-1;sign<=1;sign+=2) {
                joint(sign*2,1.8f,.5f,-.96f,0,-sign*.44f);
                p(HYD_SPIKE,0,2,0,2,5,2);
                end();
                pixel(sign*1.8f,-2.14f,8.32f,Blocks.BONE_BLOCK);
            }
            eyes(1.99f,1.73f,4.1f);
            joint(0,-2.23f,1,.11f+.61f*cast,0,0);
            p(HYD_JAW,0,0,3.6f,4,2,8);
            end();end();end();end();end();
        }
        joint(0,12,-16,-.23f,wave*.25f,0);
        p(HYD_TAIL,0,0,-6,8,7,13);
        joint(0,0,-11,.08f,Mth.sin(time-.69f)*.39f,0);
        p(HYD_TAIL,0,0,-6,6,5,14);
        joint(0,0,-12,.17f,Mth.sin(time-1.3f)*.52f,0);
        p(HYD_TAIL,0,0,-5,3,3,11);
        end();end();end();
    }
    private void leviathan() {
        p(LEV_HULL,0,16,0,16,16,16);
        p(LEV_GILL,0,16,14,15,14,13);
        for(int s=-1;s<=1;s+=2) {
            joint(s*7,15,5,-.2f,s*.48f,s*(.15f*wave-.44f));
            p(LEV_FIN,s*6.8f,0,0,14,3,10);
            joint(s*13,0,-1,0,s*.32f,s*.11f);
            p(LEV_OAR,s*5.5f,0,0,12,2,7);
            end();end();
        }
        dorsal(23,8,9);
        joint(0,16,19,nod,wave*.08f,0);
        p(LEV_MASK,0,0,5,14,12,13);
        joint(0,1.86f,9,.13f,0,0);
        p(LEV_BEAK,0,0,5,11,6,12);
        p(LEV_BEAK,0,-1.4f,12,8,5,5);
        for(int s=-1;s<=1;s+=2) for(int k=0;k<4;k++)
            p(LEV_BARB,s*(k==3?3.15f:4.54f),-3.61f,3+3*k,2,k==3?5:3,2);
        end();
        eyes(6.2f,2.61f,11.62f);
        joint(0,-4.89f,6,.14f+.59f*cast,0,0);
        p(LEV_JAW,0,0,6,12,5,15);
        p(LEV_JAW,0,.65f,14,9,4,6);
        for(int s=-1;s<=1;s+=2) {
            for(int k=0;k<4;k++)p(LEV_BARB,s*(k==3?3.48f:5.16f),2.89f,4.6f+3*k,2,3,2);
        }
        end();
        for(int s=-1;s<=1;s+=2){
            joint(s*6,2,7,-.68f,s*.48f,0);
            p(LEV_CREST,0,0,-4,3,3,11);
            end();
            joint(s*6,-1,9,-.23f,s*(.56f+.14f*wave),0);
            p(LEV_BARB,0,0,6,2,2,13);
            end();
        }
        end();
        joint(0,16,-7,.14f,wave*.26f,0);
        p(LEV_SPINE,0,0,-7,13,13,16);
        dorsal(6,-3,7);
        joint(0,0,-14.5f,-.23f,Mth.sin(time-.7f)*.34f,0);
        p(LEV_STALK,0,0,-6.6f,9,8,14);
        dorsal(3,-3,5);
        joint(0,0,-13,.14f,Mth.sin(time-1.4f)*.41f,0);
        p(LEV_STALK,0,0,-4,6,5,10);
        for(int s=-1;s<=1;s+=2) {
            joint(0,0,-8,0,s*.47f,s*.12f);
            p(LEV_FLUKE,s*6,0,0,13,3,12);
            joint(s*11,0,0,0,s*.43f,0);
            p(LEV_FLUKE,s*4,0,-1,10,2,8);
            end();end();
        }
        end();end();end();
    }
    private void dorsal(float y,float z,int height) {
        joint(0,y,z,-.61f,0,0);
        p(LEV_CREST,0,height*.24f,0,4,height,10);
        p(LEV_CREST,0,height*.73f,1,3,height-1,6);
        p(LEV_CREST,0,height*1.12f,1.7f,2,height-2,3);
        end();
    }
    private void kraken() {
        // Continuous, swept mantle; arms straddle the beak at the front.
        p(KRA_BELL,0,12,0,14,9,14);
        joint(0,16,0,-.36f+wave*.08f,0,0);
        p(KRA_MANTLE,0,6,0,16,15,16);
        joint(0,11,0,-.38f,0,0);
        p(KRA_CROWN,0,3,0,13,10,14);
        p(KRA_CROWN,0,8,0,9,6,10);
        p(KRA_CROWN,0,11,0,5,4,6);
        for(int s=-1;s<=1;s+=2) {
            joint(s*6,4,0,0,0,-s*.51f);
            p(KRA_WEB,0,0,0,5,13,3);
            end();
        }
        end();end();
        p(KRA_BEAK,0,11,8,7,6,7);
        p(KRA_BEAK,0,8,11,4,4,3);
        for(int s=-1;s<=1;s+=2) {
            joint(s*5,17,7,0,s*.29f,s*.17f);
            p(KRA_BROW,0,0,-.65f,7,6,5);
            p(KRA_EYE,0,0,.76f,5,4,4);
            for(int j=-1;j<=1;j++)pixel(0,j,2.8f,Blocks.BLACK_CONCRETE);
            end();
        }
        for(int i=0;i<8;i++){
            float pulse=Mth.sin(time+i*1.1f);
            joint(0,11,0,.29f+.13f*pulse-cast*.3f,(i+.5f)*Mth.PI/4,0);
            p(KRA_WEB,0,0,7,6,2,7);
            p(KRA_ARM,0,0,12,5,5,15);
            joint(0,0,18,.06f-.22f*pulse-cast*.69f,.16f*pulse,0);
            p(KRA_CURL,0,0,7,4,4,16);
            for(int j=0;j<3;j++) p(KRA_CUP,0,-2.6f,2+j*4,3,2,3);
            joint(0,0,14,-.69f-.35f*pulse-cast*.2f,.29f*pulse,0);
            p(KRA_LASH,0,0,5.3f,3,3,12);
            joint(0,0,10,-.82f,.2f*pulse,0);
            p(KRA_LASH,0,0,3,2,2,7);
            end();end();end();end();
        }
    }
    private void cyclops() {
        p(CYC_BELLY,0,24,0,15,10,11);p(CYC_BELT,0,20,0,16,5,12);
        p(CYC_CHEST,0,36,0,16,16,12);
        joint(0,43,2,nod,0,0);
        p(CYC_HEAD,0,6,0,14,13,13);p(CYC_CHIN,0,1,6,9,4,5);
        p(CYC_BROW,0,10,6,13,3,3);
        p(CYC_IRIS,0,6,7,5,5,2);
        pixel(0,6,8,Blocks.BLACK_CONCRETE);
        end();
        for(int s=-1;s<=1;s+=2) {
            joint(s*4.15f,19,0,s*walk,0,0);
            p(CYC_LEG,0,-6.5f,0,7,14,8);p(CYC_BOOT,0,-16,1.5f,8,6,11);
            end();
            joint(10*s,40,0,s*(-walk*.5f)-cast*2.27f,0,s*.1f);
            p(CYC_ARM,0,-6,0,8,14,8);
            joint(0,-12,0,-.31f-cast*.25f,0,0);
            p(CYC_FIST,0,-4,0,9,10,9);
            if(s==1)p(CYC_ROCK,1,-10,3,13,11,12);
            end();end();
        }
    }
    private void medusa() {
        joint(0,5,-3,0,wave*.25f,0);
        p(MED_COIL,0,0,0,13,8,11);
        joint(0,-.7f,-3,-.06f,-.57f,0);
        p(MED_COIL,0,0,-4,9,7,11);
        joint(0,0,-8,0,-1.22f,0);
        p(MED_RATTLE,0,0,-4,7,6,10);
        joint(0,0,-8,0,-1.04f,.07f);
        p(MED_RATTLE,0,0,-4.3f,5,5,11);
        joint(0,0,-9,.28f+wave*.17f,-.64f,0);
        p(MED_RATTLE,0,0,-4,3,3,10);
        joint(0,0,-8,.83f,-.51f,0);
        p(MED_RATTLE,0,0,-2,2,2,6);
        end();end();end();end();end();end();
        joint(0,8,0,nod*.25f,0,wave*.06f);
        p(MED_SKIRT,0,3,0,11,7,8);
        p(MED_BUST,0,12,0,10,12,7);
        for(int s=-1;s<=1;s+=2) {
            joint(s*6,16,0,-.4f-cast*1.42f,0,s*(.2f+cast*.33f));
            p(MED_ARM,0,-4,0,3,10,4);p(MED_HAND,0,-8.6f,.2f,4,5,4);end();
        }
        p(MED_BUST,0,18.55f,0,5,4,5);
        joint(0,23,0,nod,0,0);
        p(MED_HEAD,0,0,0,7,8,7);p(MED_TIARA,0,2.5f,0,8,2,8);
        eyes(1.84f,.5f,3.6f);
        for(int s=-1;s<=1;s+=2)p(MED_FANG,s,-2.76f,3.7f,1,3,1);
        for(int i=-3;i<=3;i++) {
            float coil=Mth.sin(time+i)*.22f;
            joint(i*1.04f,2.95f,-1,coil,i*.19f,-i*.36f);
            p(MED_LOCK,0,3,0,2,8,2);
            joint(0,6.8f,0,coil+cast*.24f,coil,0);
            p(MED_SNAKE,0,0,1.5f,3,3,5);
            eyes(.85f,.45f,4);
            end();end();
        }
        end();end();
    }
    private void minotaur() {
        p(MIN_LOIN,0,18,0,13,7,10);
        p(MIN_BARREL,0,28,0,16,15,12);
        joint(0,33,-1,.46f,0,0);
        p(MIN_HOOF,0,1,1,13,10,11);
        end();
        joint(0,34,6,nod+cast*.55f,0,0);
        p(MIN_BARREL,0,1,-2.5f,11,9,8);
        p(MIN_HEAD,0,3,2,10,9,10);
        p(MIN_MUZZLE,0,.27f,9,8,5,6);
        p(MIN_HOOF,0,-1.98f,8.21f,7,3,6);
        p(MIN_HOOF,0,.94f,11.7f,6,3,2);
        eyes(3.35f,3.9f,7.1f);
        for(int s=-1;s<=1;s+=2) {
            pixel(s*2,.81f,12.73f,Blocks.BLACK_CONCRETE);
            pixel(s,-.52f,12.81f,Blocks.GOLD_BLOCK);
            pixel(s,-1.5f,12.81f,Blocks.GOLD_BLOCK);
            joint(s*3.2f,5.04f,6.83f,0,0,s*.29f);
            p(MIN_HOOF,0,0,0,4,2,2);
            end();
            joint(s*4.36f,3.65f,1.87f,0,s*.23f,-s*.32f);
            p(MIN_HEAD,s*2,0,0,5,3,2);
            end();
            joint(s*4.43f,5.74f,.73f,-.31f,s*.1f,s*.16f);
            p(MIN_HORN,s*3,0,0,7,4,4);
            joint(s*5.64f,0,0,.67f,0,-s*.38f);
            p(MIN_POINT,0,2.4f,0,3,6,3);
            joint(0,5,0,.27f,0,s*.71f);
            p(MIN_POINT,0,1.6f,0,2,4,2);
            end();end();end();
        }
        pixel(0,-1.96f,12.81f,Blocks.GOLD_BLOCK);
        end();
        for(int s=-1;s<=1;s+=2) {
            joint(s*3.8f,16,0,s*walk,0,0);
            joint(0,0,0,-.26f,0,0);
            p(MIN_LEG,0,-3,0,7,10,8);
            end();
            joint(0,-6,1.55f,.52f,0,0);
            p(MIN_LEG,0,-3,0,5,8,6);
            end();
            p(MIN_BOOT,0,-11,-1,6,4,6);
            for(int toe=-1;toe<=1;toe+=2) {
                joint(1.56f*toe,-14,.52f,0,.09f*toe,0);
                p(MIN_HOOF,0,0,0,3,4,8);
                end();
            }
            end();
            joint(s*10,32,0,-.3f-s*.65f*walk-cast*1.6f,0,s*.12f);
            p(MIN_BARREL,0,-.7f,0,9,9,10);
            p(MIN_ARM,0,-5,0,6,12,7);
            p(MIN_HOOF,0,-14,.5f,7,8,7);
            if(s==1){
                joint(0,-14,1,-.38f,.22f,0);
                p(MIN_SHAFT,0,0,2,3,3,16);
                p(MIN_SHAFT,0,0,13,2,2,10);
                p(MIN_BOOT,0,0,16,5,5,6);
                for(int blade=-1;blade<=1;blade+=2) {
                    p(MIN_AXE,0,blade*4,16,3,5,8);
                    p(MIN_AXE,0,blade*7,16,2,4,11);
                    p(MIN_AXE,0,blade*9.1f,16,1,2,13);
                }
                end();
            }
            end();
        }
    }
}
