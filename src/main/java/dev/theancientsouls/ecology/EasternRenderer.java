package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.ecology.DelveBossRenderer.Parts;
import dev.theancientsouls.myth.east.EasternBeast;
import dev.theancientsouls.myth.east.EasternMyths.Kind;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.ecology.MobCuboid.skin;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class EasternRenderer extends MobRenderer<EasternBeast,EasternRenderer.Model> {
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (var kind:Kind.values()) event.registerEntityRenderer(kind.type(),ctx->new EasternRenderer(ctx,kind));
    }

    private EasternRenderer(EntityRendererProvider.Context ctx,Kind kind) {
        super(ctx,new Model(kind),kind==Kind.XUANWU?1.1f:.8f);
    }

    @Override public ResourceLocation getTextureLocation(EasternBeast mob) { return InventoryMenu.BLOCK_ATLAS; }

    private static final class Bird {
        static final MobCuboid.Skin BREAST=skin("phoenix/breast","phoenix/breast_side","phoenix/breast_cap");
        static final MobCuboid.Skin NECK=skin("phoenix/neck","phoenix/neck_side","phoenix/neck_cap");
        static final MobCuboid.Skin HEAD=skin("phoenix/head","phoenix/head_side","phoenix/head_cap");
        static final MobCuboid.Skin BEAK=skin("phoenix/beak","phoenix/beak_side","phoenix/beak_cap");
        static final MobCuboid.Skin CREST=skin("phoenix/crest","phoenix/crest_side","phoenix/crest_cap");
        static final MobCuboid.Skin FAN=skin("phoenix/fan","phoenix/fan_side","phoenix/fan_cap");
        static final MobCuboid.Skin QUILL=skin("phoenix/quill","phoenix/quill_side","phoenix/quill_cap");
        static final MobCuboid.Skin PLUME=skin("phoenix/plume","phoenix/plume_side","phoenix/plume_cap");
        static final MobCuboid.Skin CROWN=skin("phoenix/crown","phoenix/crown_side","phoenix/crown_cap");
        static final MobCuboid.Skin CLAW=skin("phoenix/claw","phoenix/claw_side","phoenix/claw_cap");
        static final MobCuboid.Skin TOE=skin("phoenix/toe","phoenix/toe_side","phoenix/toe_cap");
        static final MobCuboid.Skin EYE=skin("phoenix/eye","phoenix/eye_side","phoenix/eye_cap");
        static final MobCuboid.Skin TIP=skin("phoenix/tip","phoenix/tip_side","phoenix/tip_cap");
        static final MobCuboid.Skin OCELLUS=skin("phoenix/ocellus","phoenix/ocellus_side","phoenix/ocellus_cap");
        static final MobCuboid.Skin SPARK=skin("phoenix/spark","phoenix/spark_side","phoenix/spark_cap");
    }

    private static final class Turtle {
        static final MobCuboid.Skin SHELL=skin("xuanwu/shell","xuanwu/shell_side","xuanwu/shell_cap");
        static final MobCuboid.Skin TILE=skin("xuanwu/tile","xuanwu/tile_side","xuanwu/tile_cap");
        static final MobCuboid.Skin RIM=skin("xuanwu/rim","xuanwu/rim_side","xuanwu/rim_cap");
        static final MobCuboid.Skin UNDER=skin("xuanwu/under","xuanwu/under_side","xuanwu/under_cap");
        static final MobCuboid.Skin NECK=skin("xuanwu/neck","xuanwu/neck_side","xuanwu/neck_cap");
        static final MobCuboid.Skin HEAD=skin("xuanwu/head","xuanwu/head_side","xuanwu/head_cap");
        static final MobCuboid.Skin JAW=skin("xuanwu/jaw","xuanwu/jaw_side","xuanwu/jaw_cap");
        static final MobCuboid.Skin LEG=skin("xuanwu/leg","xuanwu/leg_side","xuanwu/leg_cap");
        static final MobCuboid.Skin FLIPPER=skin("xuanwu/flipper","xuanwu/flipper_side","xuanwu/flipper_cap");
        static final MobCuboid.Skin COIL=skin("xuanwu/coil","xuanwu/coil_side","xuanwu/coil_cap");
        static final MobCuboid.Skin VIPER=skin("xuanwu/viper","xuanwu/viper_side","xuanwu/viper_cap");
        static final MobCuboid.Skin HORN=skin("xuanwu/horn","xuanwu/horn_side","xuanwu/horn_cap");
    }

    private static final class Cat {
        static final MobCuboid.Skin TRUNK=skin("white_tiger/trunk","white_tiger/trunk_side","white_tiger/trunk_cap");
        static final MobCuboid.Skin BREAST=skin("white_tiger/breast","white_tiger/breast_side","white_tiger/breast_cap");
        static final MobCuboid.Skin HIP=skin("white_tiger/hip","white_tiger/hip_side","white_tiger/hip_cap");
        static final MobCuboid.Skin HEAD=skin("white_tiger/head","white_tiger/head_side","white_tiger/head_cap");
        static final MobCuboid.Skin MUZZLE=skin("white_tiger/muzzle","white_tiger/muzzle_side","white_tiger/muzzle_cap");
        static final MobCuboid.Skin MOUTH=skin("white_tiger/mouth","white_tiger/mouth_side","white_tiger/mouth_cap");
        static final MobCuboid.Skin FANG=skin("white_tiger/fang","white_tiger/fang_side","white_tiger/fang_cap");
        static final MobCuboid.Skin EAR=skin("white_tiger/ear","white_tiger/ear_side","white_tiger/ear_cap");
        static final MobCuboid.Skin RUFF=skin("white_tiger/ruff","white_tiger/ruff_side","white_tiger/ruff_cap");
        static final MobCuboid.Skin LEG=skin("white_tiger/leg","white_tiger/leg_side","white_tiger/leg_cap");
        static final MobCuboid.Skin SHIN=skin("white_tiger/shin","white_tiger/shin_side","white_tiger/shin_cap");
        static final MobCuboid.Skin PAW=skin("white_tiger/paw","white_tiger/paw_side","white_tiger/paw_cap");
        static final MobCuboid.Skin TAIL=skin("white_tiger/tail","white_tiger/tail_side","white_tiger/tail_cap");
    }

    private static final class River {
        static final MobCuboid.Skin EYE=skin("jiaolong/eye","jiaolong/eye_side","jiaolong/eye_cap");
        static final MobCuboid.Skin HEAD=skin("jiaolong/head","jiaolong/head_side","jiaolong/head_cap");
        static final MobCuboid.Skin SNOUT=skin("jiaolong/snout","jiaolong/snout_side","jiaolong/snout_cap");
        static final MobCuboid.Skin JAW=skin("jiaolong/jaw","jiaolong/jaw_side","jiaolong/jaw_cap");
        static final MobCuboid.Skin HORN=skin("jiaolong/horn","jiaolong/horn_side","jiaolong/horn_cap");
        static final MobCuboid.Skin FIN=skin("jiaolong/fin","jiaolong/fin_side","jiaolong/fin_cap");
        static final MobCuboid.Skin WHISKER=skin("jiaolong/whisker","jiaolong/whisker_side","jiaolong/whisker_cap");
        static final MobCuboid.Skin SCALE=skin("jiaolong/scale","jiaolong/scale_side","jiaolong/scale_cap");
        static final MobCuboid.Skin BELLY=skin("jiaolong/belly","jiaolong/belly_side","jiaolong/belly_cap");
        static final MobCuboid.Skin RIDGE=skin("jiaolong/ridge","jiaolong/ridge_side","jiaolong/ridge_cap");
        static final MobCuboid.Skin TAIL=skin("jiaolong/tail","jiaolong/tail_side","jiaolong/tail_cap");
        static final MobCuboid.Skin FLUKE=skin("jiaolong/fluke","jiaolong/fluke_side","jiaolong/fluke_cap");
        static final MobCuboid.Skin LEG=skin("jiaolong/leg","jiaolong/leg_side","jiaolong/leg_cap");
        static final MobCuboid.Skin CLAW=skin("jiaolong/claw","jiaolong/claw_side","jiaolong/claw_cap");
    }

    private static final class Dawn {
        static final MobCuboid.Skin FLAME=skin("zhulong/flame","zhulong/flame_side","zhulong/flame_cap");
        static final MobCuboid.Skin HEAD=skin("zhulong/head","zhulong/head_side","zhulong/head_cap");
        static final MobCuboid.Skin SNOUT=skin("zhulong/snout","zhulong/snout_side","zhulong/snout_cap");
        static final MobCuboid.Skin JAW=skin("zhulong/jaw","zhulong/jaw_side","zhulong/jaw_cap");
        static final MobCuboid.Skin HORN=skin("zhulong/horn","zhulong/horn_side","zhulong/horn_cap");
        static final MobCuboid.Skin FIN=skin("zhulong/fin","zhulong/fin_side","zhulong/fin_cap");
        static final MobCuboid.Skin WHISKER=skin("zhulong/whisker","zhulong/whisker_side","zhulong/whisker_cap");
        static final MobCuboid.Skin SCALE=skin("zhulong/scale","zhulong/scale_side","zhulong/scale_cap");
        static final MobCuboid.Skin BELLY=skin("zhulong/belly","zhulong/belly_side","zhulong/belly_cap");
        static final MobCuboid.Skin RIDGE=skin("zhulong/ridge","zhulong/ridge_side","zhulong/ridge_cap");
        static final MobCuboid.Skin TAIL=skin("zhulong/tail","zhulong/tail_side","zhulong/tail_cap");
        static final MobCuboid.Skin FLUKE=skin("zhulong/fluke","zhulong/fluke_side","zhulong/fluke_cap");
        static final MobCuboid.Skin LEG=skin("zhulong/leg","zhulong/leg_side","zhulong/leg_cap");
        static final MobCuboid.Skin CLAW=skin("zhulong/claw","zhulong/claw_side","zhulong/claw_cap");
    }

    static final class Model extends EntityModel<EasternBeast> {
        private final Kind kind;
        private float breath,look,nod,step,phase,flap,age;
        private boolean reborn,burning,airborne;
        Model(Kind kind) { this.kind=kind; }

        @Override public void setupAnim(EasternBeast mob,float stride,float speed,float ticks,float yaw,float pitch) {
            age=ticks;
            breath=Mth.sin(age*.13f);
            look=Mth.clamp(yaw,-30,30)*Mth.DEG_TO_RAD;
            nod=Mth.clamp(pitch,-22,22)*Mth.DEG_TO_RAD;
            step=Mth.sin(stride*.63f)*Math.min(1,speed);
            reborn=mob.reborn();
            burning=mob.burning();
            airborne=!mob.onGround();
            float t=mob.beat()+Mth.clamp(age-mob.tickCount,0,1);
            phase=Mth.clamp(Math.min((t-13)/12,((kind==Kind.XUANWU?55:44)-t)/10),0,1);
            flap=Mth.sin(age*(reborn?.35f:.21f));
        }

        @Override public void renderToBuffer(PoseStack pose,VertexConsumer out,int light,int overlay,int color) {
            var p=new Parts(pose,out,light,overlay,color);
            switch(kind) {
                case PHOENIX -> bird(p);
                case XUANWU -> turtle(p);
                case TIGER -> cat(p);
                case JIAO,ZHU -> serpent(p,kind==Kind.ZHU);
            }
        }

        private void bird(Parts p) {
            p.joint(0,9+breath,0);
            if (burning) {
                for (int i=0;i<6;i++) {
                    p.joint(0,0,0);
                    p.yaw(age*.22f+i*Mth.PI/3);
                    p.roll(.38f*breath);
                    p.box(Bird.SPARK,4.3f,2*Mth.sin(age*.38f+i),0,5,6,5);
                    p.end();
                }
                p.end();
                return;
            }
            p.pitch(.18f*phase);
            // Overlapping, tapered breast and mantle, with a swept golden gorget.
            p.box(Bird.BREAST,0,0,-2,9,9,10);
            p.joint(0,-.42f,.5f);
            p.pitch(.18f);
            p.box(Bird.BREAST,0,0,3,7,7,10);
            p.end();
            p.joint(0,-.7f,-5);
            p.yaw(.38f*look);
            p.pitch(.73f+.1f*breath+.17f*phase);
            p.box(Bird.NECK,0,-2.7f,0,5,7,5);
            p.joint(0,-5.42f,0);
            p.pitch(-.91f-.1f*breath);
            p.box(Bird.NECK,0,-3.2f,0,4,8,4);
            p.joint(0,-6.6f,0);
            p.pitch(.79f+nod*.34f);
            p.box(Bird.NECK,0,-2.4f,0,3,6,4);
            p.joint(0,-4.5f,0);
            p.yaw(.62f*look);
            p.pitch(-.69f+nod*.66f-.24f*phase);
            p.box(Bird.HEAD,0,0,-.8f,5,5,7);
            p.joint(0,.71f,-3.8f);
            p.pitch(.17f);
            p.box(Bird.BEAK,0,0,-1.6f,3,2,4);
            p.joint(0,-.24f,-3);
            p.pitch(.96f);
            p.box(Bird.BEAK,0,0,-1,2,2,3);
            p.end();
            p.end();
            for (int s=-1;s<=1;s+=2) {
                p.joint(s*2.14f,-.12f,-2.5f);
                p.pitch(.26f);
                p.box(s>0?Bird.EYE.mirrorX():Bird.EYE,0,0,0,1,2,4);
                p.box(Bird.CREST,0,-1.26f,.9f,1,1,7);
                p.end();
            }
            for (int i=-2;i<=2;i++) {
                int n=Math.abs(i);
                p.joint(.9f*i,-1.82f+.26f*n,-1.96f+1.37f*n);
                p.yaw(.26f*i);
                p.pitch(.89f-.23f*n+.055f*breath);
                p.box(Bird.CREST,0,0,3,2,2,8);
                p.joint(0,0,6.4f);
                p.pitch(-.61f+.08f*flap);
                p.box(Bird.CREST,0,0,3-n,1,1,7-2*n);
                p.end();
                p.end();
            }
            p.end();
            p.end();
            p.end();
            p.end();
            for (int s=-1;s<=1;s+=2) {
                wing(p,s);
                p.joint(s*2,3.21f,.3f);
                p.pitch(airborne?1.42f:.43f);
                p.box(Bird.CLAW,0,2.15f,0,2,5,2);
                p.joint(0,4.35f,0);
                p.pitch(airborne?1.16f:-.43f);
                p.box(Bird.TOE,0,0,-.85f,3,2,4);
                p.end();
                p.end();
            }
            for (int i=-2;i<=2;i++) train(p,i);
            p.end();
        }

        private void wing(Parts p,int s) {
            p.joint(s*3.09f,-1.8f,-3.7f);
            p.roll(s*(-.66f+.29f*flap-.14f*phase));
            p.yaw(-s*.19f);
            p.box(Bird.FAN,s*4.63f,0,3,10,3,11);
            // Short secondaries fill the inner arc below the long flight feathers.
            for (int j=0;j<3;j++) {
                p.joint(s*(1.25f+3*j),.17f*j,6);
                p.yaw(s*(.08f+.19f*j));
                p.box(Bird.QUILL,0,0,4,4,2,10+j);
                p.end();
            }
            p.joint(s*9,-.14f,-1.14f);
            p.roll(s*(.24f+.24f*Mth.sin(age*.21f-.84f)));
            p.box(Bird.FAN,s*3.92f,0,3.22f,9,3,9);
            for (int j=0;j<6;j++) {
                int length=16-j;
                p.joint(s*(7.5f-.79f*j),.15f*j,1.8f*j);
                p.yaw(s*(1.69f-.186f*j));
                p.pitch(.14f-.06f*j);
                p.box(Bird.QUILL,0,0,length*.5f-1.4f,4,2,length);
                p.joint(0,.12f,length-2.1f);
                p.pitch(.19f);
                p.box(Bird.TIP,0,0,2,2,1,6);
                p.end();
                p.end();
            }
            p.end();
            p.end();
        }

        private void train(Parts p,int i) {
            int n=Math.abs(i);
            int length=14-3*n;
            float sway=Mth.sin(age*.16f-n*.72f);
            p.joint(i*1.25f,-1.72f+.48f*n,6.42f);
            p.yaw(i*(.44f+.026f*sway));
            p.pitch(.34f-.035f*n+.05f*sway);
            p.box(reborn?Bird.CROWN:Bird.PLUME,0,0,5,4,2,12);
            p.joint(0,0,10.4f);
            p.pitch(-.42f+.05f*sway);
            p.box(Bird.PLUME,0,0,length*.5f-.48f,3,2,length);
            p.joint(0,0,length-.97f);
            p.pitch(-.64f-.08f*n);
            p.roll(-i*.24f);
            p.box(Bird.OCELLUS,0,0,5,5,2,12);
            p.joint(0,0,10.6f);
            p.pitch(.87f+.07f*sway);
            p.box(Bird.TIP,0,0,2,2,1,6);
            p.end();
            p.end();
            p.end();
            p.end();
        }


        private void turtle(Parts p) {
            p.joint(0,11+.46f*breath,0);
            p.roll(.12f*phase*flap);
            p.box(Turtle.SHELL,0,-2,0,16,10,16);
            p.box(Turtle.UNDER,0,3.15f,0,14,6,14);
            for (int s=-1;s<=1;s+=2) for (int i=-1;i<=1;i+=2) {
                p.joint(5.2f*s,-6,5.13f*i);
                p.roll(s*.24f);
                p.pitch(-i*.18f);
                p.box(Turtle.TILE,0,-.26f,0,8,5,8);
                p.end();
                p.joint(8.3f*s,-.6f,4.14f*i);
                p.roll(s*.32f);
                p.box(Turtle.RIM,0,0,0,11,4,8);
                p.end();
                p.joint(6.35f*s,4,5.1f*i);
                p.roll(-s*(.83f+.26f*breath-.54f*phase));
                p.yaw(i*s*.39f*flap);
                p.box(Turtle.LEG,0,2.7f,0,6,6,7);
                p.box(Turtle.FLIPPER,.14f,6.2f,-1.4f,5,3,8);
                p.end();
            }
            p.joint(0,1.58f,-6.71f+5f*phase);
            p.yaw(look);
            p.pitch(nod);
            p.box(Turtle.NECK,0,0,-4.1f,6,5,10);
            p.box(Turtle.HEAD,0,-.62f,-11.7f,7,6,8);
            p.box(Turtle.JAW,0,1.54f,-17.2f,6,3,5);
            p.end();
            p.joint(0,-1.4f,7);
            p.pitch(.84f);
            for (int j=0;j<4;j++) {
                p.yaw(.13f*flap);
                p.box(Turtle.COIL,0,0,3.2f,4,4,7);
                p.pose().translate(0,0,6.25f/16);
                p.pitch(.61f);
            }
            p.yaw(-look);
            p.box(Turtle.VIPER,0,0,2.78f,5,4,7);
            for (int s=-1;s<=1;s+=2) p.box(Turtle.HORN,s*1.39f,3,2.23f,2,4,2);
            p.end();
            p.end();
        }

        private void cat(Parts p) {
            p.joint(0,8+.3f*breath,0);
            p.pitch(.18f*phase);
            p.box(Cat.TRUNK,0,0,0,11,10,16);
            p.box(Cat.BREAST,0,-.69f,-8,12,12,11);
            p.box(Cat.HIP,0,-.42f,10,10,10,10);
            p.box(Cat.BREAST,0,-2.42f,-13.5f,8,9,7);
            p.joint(0,-3.13f,-15.4f);
            p.yaw(look);
            p.pitch(nod-.15f*phase);
            p.box(Cat.HEAD,0,0,-3.08f,9,8,9);
            p.box(Cat.MUZZLE,0,1.3f,-8.72f,6,3,3);
            p.joint(0,2.89f,-7.02f);
            p.pitch(.09f+.65f*phase);
            p.box(Cat.MOUTH,0,.64f,-1.34f,5,2,3);
            p.end();
            for (int s=-1;s<=1;s+=2) {
                p.box(Cat.FANG,s*2.38f,3.8f,-9.92f,1,3,1);
                p.joint(s*3.18f,-3.62f,-2.58f);
                p.roll(s*(.18f+.74f*phase));
                p.box(Cat.EAR,0,-1.13f,0,3,3,2);
                p.end();
                p.joint(s*3.88f,.14f,-4.18f);
                p.roll(-s*.34f);
                p.box(Cat.RUFF,0,1.29f,0,3,5,5);
                p.end();
            }
            p.end();
            p.joint(0,-1,14.1f);
            for (int i=0;i<4;i++) {
                p.pitch(i==0?-.52f:.36f);
                p.yaw(.17f*breath+.09f);
                p.box(Cat.TAIL,0,0,3.24f,3,3,7);
                p.pose().translate(0,0,6.4f/16);
            }
            p.end();
            p.end();
            for (int s=-1;s<=1;s+=2) for (int i=-1;i<=1;i+=2) {
                p.joint(s*4.2f,8.1f,i*9.78f);
                float swing=.59f*s*i*step+i*.56f*phase;
                p.pitch(swing+.21f*i);
                p.box(Cat.LEG,0,3.13f,0,5,9,6);
                p.joint(0,7.26f,0);
                p.pitch(-.38f*i-swing*.22f);
                p.box(Cat.SHIN,0,3.2f,0,4,7,4);
                p.joint(0,6.31f,0);
                p.pitch(.17f*i-swing*.78f);
                p.box(Cat.PAW,0,1.09f,-1.05f,5,3,7);
                p.end();
                p.end();
                p.end();
            }
        }

        private void serpent(Parts p,boolean dawn) {
            p.joint(0,9+1.2f*breath,-9);
            // Lift the skull on a swimming neck, keeping the jaws free of the shoulder fins.
            p.joint(0,0,1);
            p.yaw(.32f*look);
            p.pitch(-.63f+.14f*flap-.19f*phase);
            p.box(dawn?Dawn.SCALE:River.SCALE,0,0,-4,dawn?9:7,dawn?9:7,11);
            p.joint(0,0,-8.5f);
            p.pitch(.63f-.14f*flap+nod-.05f*phase);
            p.yaw(.68f*look);
            var horn=dawn?Dawn.HORN:River.HORN;
            var fin=dawn?Dawn.FIN:River.FIN;
            var whisker=dawn?Dawn.WHISKER:River.WHISKER;
            if (dawn) {
                p.box(Dawn.HEAD,0,-1,-3.5f,10,9,11);
                p.box(Dawn.SNOUT,0,2.05f,-12.25f,8,3,8);
                p.joint(0,-4.73f,-3.6f);
                p.pitch(-.39f+.09f*flap);
                p.box(Dawn.FLAME,0,-4,0,3,10,4);
                p.joint(0,-8,0);
                p.pitch(-.67f);
                p.box(Dawn.FLAME,0,-2.8f,0,2,7,2);
                p.end();
                p.end();
            } else {
                p.box(River.HEAD,0,-1,-3.5f,9,7,10);
                p.box(River.SNOUT,0,1.08f,-11.85f,7,4,8);
            }
            p.joint(0,2.71f,-7.72f);
            p.pitch(.13f+.57f*phase);
            p.box(dawn?Dawn.JAW:River.JAW,0,.83f,-3.77f,dawn?7:6,2,8);
            p.end();
            for (int s=-1;s<=1;s+=2) {
                if (!dawn) {
                    p.joint(s*4.28f,-2.1f,-6.13f);
                    p.pitch(.21f);
                    p.box(s>0?River.EYE.mirrorX():River.EYE,0,0,0,1,3,4);
                    p.end();
                }
                p.joint(s*(dawn?3.51f:3.18f),-3.22f,-.84f);
                p.roll(s*(dawn?.49f:.32f));
                p.pitch(dawn?-1.12f:-.79f);
                p.box(horn,0,-3.26f,0,dawn?3:2,dawn?8:7,3);
                p.joint(0,-6.23f,0);
                p.pitch(dawn?.71f:.44f);
                p.box(horn,0,-2.37f,0,2,6,2);
                if (!dawn) {
                    p.joint(.13f*s,-.56f,0);
                    p.roll(s*.93f);
                    p.box(horn,0,-2.02f,0,1,5,2);
                    p.end();
                }
                p.end();
                p.end();
                // A split water fan for the river dragon; long swept cheek flames for the dawn dragon.
                p.joint(s*(dawn?4.53f:4.01f),-1.54f,-2.8f);
                p.yaw(s*(.63f+.12f*flap+.38f*phase));
                for (int j=-1;j<=1;j++) {
                    p.joint(s*j*.24f,j*1.13f,0);
                    p.pitch(-j*(dawn?.35f:.49f)+.14f);
                    p.box(dawn && j==0?Dawn.FLAME:fin,0,0,4-j,2,dawn?2:3,10-2*j);
                    p.end();
                }
                p.end();
                p.joint(s*(dawn?3.39f:3.09f),1.72f,-13.2f);
                p.yaw(s*(1.18f+.13f*breath));
                p.pitch(-.35f+.13f*flap);
                p.box(whisker,0,0,3.2f,1,1,7);
                p.joint(0,0,6.4f);
                p.yaw(-s*.42f);
                p.pitch(.29f);
                p.box(whisker,0,0,2.25f,1,1,5);
                p.joint(0,0,4.48f);
                p.yaw(-s*.52f);
                p.pitch(.34f+.16f*flap);
                p.box(whisker,0,0,4,1,1,9);
                p.joint(0,0,8.26f);
                p.pitch(.59f);
                p.yaw(-s*.14f);
                p.box(whisker,0,0,2.3f,1,1,5);
                p.end();
                p.end();
                p.end();
                p.end();
                p.joint(s*(dawn?3.27f:2.89f),2.52f,-12.5f);
                p.pitch(.24f);
                p.box(dawn?Dawn.CLAW:River.CLAW,0,1.23f,0,1,3,2);
                p.end();
            }
            p.end();
            p.end();
            int depth=dawn?10:9;
            for (int i=0;i<8;i++) {
                p.yaw(.39f*Mth.sin(age*.15f-i*.92f)+.13f*phase);
                p.pitch(.20f*Mth.cos(age*.11f-i*1.04f));
                if (i<5) {
                    int width=(dawn?10:8)-(i==4?1:0);
                    p.box(dawn?Dawn.SCALE:River.SCALE,0,0,depth*.42f,width,width,depth);
                    p.box(dawn?Dawn.BELLY:River.BELLY,0,width*.39f,3.11f,width-2,dawn?4:3,dawn?8:7);
                    p.joint(0,-width*.46f,4);
                    p.pitch(dawn?-.58f:-.91f);
                    p.box(dawn?(i<2?Dawn.FLAME:Dawn.RIDGE):River.RIDGE,0,-2.23f,0,dawn?3:2,dawn?9-i:6,5);
                    p.end();
                    if (i==0 || i==3) for (int s=-1;s<=1;s+=2) {
                        p.joint(s*width*.4f,1.55f,3);
                        p.roll(-s*.82f);
                        p.pitch(.44f+.19f*flap*s);
                        p.box(dawn?Dawn.LEG:River.LEG,0,2.54f,0,dawn?4:3,6,4);
                        p.joint(0,5,0);
                        p.roll(s*.57f);
                        p.pitch(-.88f);
                        p.box(dawn?Dawn.LEG:River.LEG,0,2.06f,0,3,5,3);
                        p.joint(0,4.59f,0);
                        p.yaw(-s*.55f);
                        p.box(dawn?Dawn.CLAW:River.CLAW,0,0,-.62f,dawn?5:4,2,4);
                        for (int toe=-1;toe<=1;toe++) {
                            p.joint(toe*1.5f,.15f,-1.96f);
                            p.yaw(-toe*.53f);
                            p.pitch(.26f);
                            p.box(dawn?Dawn.CLAW:River.CLAW,0,0,-1.67f,1,2,4);
                            p.joint(0,0,-3.24f);
                            p.pitch(.81f);
                            p.box(whisker,0,0,-.99f,1,1,3);
                            p.end();
                            p.end();
                        }
                        p.end();
                        p.end();
                        p.end();
                    }
                } else {
                    int width=(dawn?7:6)-(i-5);
                    p.box(dawn?Dawn.TAIL:River.TAIL,0,0,3.54f,width,width,8);
                }
                p.pose().translate(0,0,(i<5?depth-1.35f:7)/16);
            }
            for (int s=-1;s<=1;s+=2) {
                p.joint(s*1.31f,0,-.65f);
                p.yaw(s*(dawn?.32f:.59f));
                p.pitch(.13f*flap);
                p.box(dawn?Dawn.FLUKE:River.FLUKE,0,0,5.21f,3,3,12);
                p.joint(0,0,10.7f);
                p.yaw(-s*.37f);
                p.box(dawn?Dawn.FLAME:River.FIN,0,0,3,2,2,8);
                p.end();
                p.end();
            }
            p.end();
        }
    }
}
