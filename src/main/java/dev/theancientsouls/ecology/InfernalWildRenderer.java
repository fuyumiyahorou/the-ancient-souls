package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.ecology.DelveBossRenderer.Parts;
import dev.theancientsouls.infernal.wild.InfernalWilds.Kind;
import dev.theancientsouls.infernal.wild.WildGuardian;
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

/** The wild skeleton has an open rib cage and bare wing bones. It never has a saddle. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class InfernalWildRenderer extends MobRenderer<WildGuardian,InfernalWildRenderer.Model> {
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (var kind:Kind.values())
            event.registerEntityRenderer(kind.type(),context->new InfernalWildRenderer(context,kind));
    }

    private InfernalWildRenderer(EntityRendererProvider.Context context,Kind kind) {
        super(context,new Model(kind),kind==Kind.BASIN?1.23f:.92f);
    }

    @Override public ResourceLocation getTextureLocation(WildGuardian mob) { return InventoryMenu.BLOCK_ATLAS; }

    private static final class Bone {
        static final MobCuboid.Skin SKULL=skin("wild_bone_dragon/skull","wild_bone_dragon/skull_side","wild_bone_dragon/skull_cap");
        static final MobCuboid.Skin SNOUT=skin("wild_bone_dragon/snout","wild_bone_dragon/snout_side","wild_bone_dragon/snout_cap");
        static final MobCuboid.Skin FANG=skin("wild_bone_dragon/fang","wild_bone_dragon/fang_side","wild_bone_dragon/fang_cap");
        static final MobCuboid.Skin HORN=skin("wild_bone_dragon/horn","wild_bone_dragon/horn_side","wild_bone_dragon/horn_cap");
        static final MobCuboid.Skin SPINE=skin("wild_bone_dragon/spine","wild_bone_dragon/spine_side","wild_bone_dragon/spine_cap");
        static final MobCuboid.Skin HEART=skin("wild_bone_dragon/heart","wild_bone_dragon/heart_side","wild_bone_dragon/heart_cap");
        static final MobCuboid.Skin RIB=skin("wild_bone_dragon/rib","wild_bone_dragon/rib_side","wild_bone_dragon/rib_cap");
        static final MobCuboid.Skin COLLAR=skin("wild_bone_dragon/collar","wild_bone_dragon/collar_side","wild_bone_dragon/collar_cap");
        static final MobCuboid.Skin SPAR=skin("wild_bone_dragon/spar","wild_bone_dragon/spar_side","wild_bone_dragon/spar_cap");
        static final MobCuboid.Skin FINGER=skin("wild_bone_dragon/finger","wild_bone_dragon/finger_side","wild_bone_dragon/finger_cap");
        static final MobCuboid.Skin JOINT=skin("wild_bone_dragon/joint","wild_bone_dragon/joint_side","wild_bone_dragon/joint_cap");
        static final MobCuboid.Skin TAIL=skin("wild_bone_dragon/tail","wild_bone_dragon/tail_side","wild_bone_dragon/tail_cap");
        static final MobCuboid.Skin CLAW=skin("wild_bone_dragon/claw","wild_bone_dragon/claw_side","wild_bone_dragon/claw_cap");
    }

    private static final class Lava {
        static final MobCuboid.Skin SKULL=skin("lava_dragon/skull","lava_dragon/skull_side","lava_dragon/skull_cap");
        static final MobCuboid.Skin SNOUT=skin("lava_dragon/snout","lava_dragon/snout_side","lava_dragon/snout_cap");
        static final MobCuboid.Skin FANG=skin("lava_dragon/fang","lava_dragon/fang_side","lava_dragon/fang_cap");
        static final MobCuboid.Skin HORN=skin("lava_dragon/horn","lava_dragon/horn_side","lava_dragon/horn_cap");
        static final MobCuboid.Skin BODY=skin("lava_dragon/body","lava_dragon/body_side","lava_dragon/body_cap");
        static final MobCuboid.Skin KEEL=skin("lava_dragon/keel","lava_dragon/keel_side","lava_dragon/keel_cap");
        static final MobCuboid.Skin WING=skin("lava_dragon/wing","lava_dragon/wing_side","lava_dragon/wing_cap");
        static final MobCuboid.Skin SPAR=skin("lava_dragon/spar","lava_dragon/spar_side","lava_dragon/spar_cap");
        static final MobCuboid.Skin TIP=skin("lava_dragon/tip","lava_dragon/tip_side","lava_dragon/tip_cap");
        static final MobCuboid.Skin NECK=skin("lava_dragon/neck","lava_dragon/neck_side","lava_dragon/neck_cap");
        static final MobCuboid.Skin THIGH=skin("lava_dragon/thigh","lava_dragon/thigh_side","lava_dragon/thigh_cap");
        static final MobCuboid.Skin SHIN=skin("lava_dragon/shin","lava_dragon/shin_side","lava_dragon/shin_cap");
        static final MobCuboid.Skin CLAW=skin("lava_dragon/claw","lava_dragon/claw_side","lava_dragon/claw_cap");
        static final MobCuboid.Skin TAIL=skin("lava_dragon/tail","lava_dragon/tail_side","lava_dragon/tail_cap");
        static final MobCuboid.Skin END=skin("lava_dragon/end","lava_dragon/end_side","lava_dragon/end_cap");
    }

    private static final class Basin {
        static final MobCuboid.Skin HELM=skin("magma_behemoth/helm","magma_behemoth/helm_side","magma_behemoth/helm_cap");
        static final MobCuboid.Skin TUSK=skin("magma_behemoth/tusk","magma_behemoth/tusk_side","magma_behemoth/tusk_cap");
        static final MobCuboid.Skin MUZZLE=skin("magma_behemoth/muzzle","magma_behemoth/muzzle_side","magma_behemoth/muzzle_cap");
        static final MobCuboid.Skin BODY=skin("magma_behemoth/body","magma_behemoth/body_side","magma_behemoth/body_cap");
        static final MobCuboid.Skin BELLY=skin("magma_behemoth/belly","magma_behemoth/belly_side","magma_behemoth/belly_cap");
        static final MobCuboid.Skin SHIELD=skin("magma_behemoth/shield","magma_behemoth/shield_side","magma_behemoth/shield_cap");
        static final MobCuboid.Skin ARM=skin("magma_behemoth/arm","magma_behemoth/arm_side","magma_behemoth/arm_cap");
        static final MobCuboid.Skin FIST=skin("magma_behemoth/fist","magma_behemoth/fist_side","magma_behemoth/fist_cap");
        static final MobCuboid.Skin THIGH=skin("magma_behemoth/thigh","magma_behemoth/thigh_side","magma_behemoth/thigh_cap");
        static final MobCuboid.Skin FOOT=skin("magma_behemoth/foot","magma_behemoth/foot_side","magma_behemoth/foot_cap");
        static final MobCuboid.Skin SPIKE=skin("magma_behemoth/spike","magma_behemoth/spike_side","magma_behemoth/spike_cap");
        static final MobCuboid.Skin VENT=skin("magma_behemoth/vent","magma_behemoth/vent_side","magma_behemoth/vent_cap");
    }

    static final class Model extends EntityModel<WildGuardian> {
        private final Kind kind;
        private float breath,look,nod,step,flap,dive,fire,lift,slam;

        Model(Kind kind) { this.kind=kind; }

        private static float pulse(float t,float start,float peak,float finish,float end) {
            return Mth.clamp(Math.min((t-start)/(peak-start),(end-t)/(end-finish)),0f,1f);
        }

        @Override public void setupAnim(WildGuardian mob,float stride,float speed,float age,float yaw,float pitch) {
            float t=mob.beat()+Mth.clamp(age-mob.tickCount,0,1);
            breath=Mth.sin(age*.13f);
            look=Mth.clamp(yaw,-32,32)*Mth.DEG_TO_RAD;
            nod=Mth.clamp(pitch,-22,22)*Mth.DEG_TO_RAD;
            step=Mth.sin(stride*.56f)*Math.min(1,speed);
            flap=Mth.sin(age*(mob.beat()==0?.15f:.43f));
            dive=pulse(t,35,41,53,60);
            fire=pulse(t,20,29,49,56);
            lift=pulse(t,32,41,44,47);
            slam=pulse(t,44,47,54,64);
        }

        @Override public void renderToBuffer(PoseStack pose,VertexConsumer out,int light,int overlay,int color) {
            var p=new Parts(pose,out,light,overlay,color);
            switch(kind) {
                case BONE -> bone(p);
                case LAVA -> lava(p);
                case BASIN -> basin(p);
            }
        }

        private void bone(Parts p) {
            p.joint(0,8+.48f*breath,0);
            p.pitch(.43f*dive);
            p.box(Bone.SPINE,0,-2,0,4,5,14);
            p.box(Bone.HEART,0,2,-.75f,6,6,8);
            p.box(Bone.COLLAR,0,4.85f,-.7f,4,2,10);
            for (int side=-1;side<=1;side+=2) {
                for (int i=-1;i<=1;i++) {
                    p.joint(side*1.7f,-3.2f,-1+i*3.6f);
                    p.roll(-side*1.11f);
                    p.box(Bone.RIB,0,2.85f,0,2,6,2);
                    p.joint(0,5.4f,0);
                    p.roll(side*(1.48f+.055f*breath));
                    p.box(Bone.RIB,0,2.55f,0,2,6,2);
                    p.joint(0,5.1f,0);
                    p.roll(side*.79f);
                    p.box(Bone.RIB,0,1.55f,0,2,4,2);
                    p.end();
                    p.end();
                    p.end();
                }
                // The three exposed fingers fan backwards from one carpal joint.
                p.joint(side*1.4f,-3.5f,-3.2f);
                p.roll(side*(-.95f+flap*.41f+.38f*dive));
                p.yaw(side*(.14f-.22f*dive));
                p.box(Bone.SPAR,side*5.3f,0,0,11,2,2);
                p.joint(side*10.5f,0,0);
                p.box(Bone.JOINT,0,0,0,3,3,3);
                p.roll(side*(.96f-.23f*flap-.12f*dive));
                p.yaw(-side*(.16f+.25f*dive));
                p.joint(0,0,0);
                p.pitch(.31f);
                p.box(Bone.CLAW,0,-1.9f,0,2,4,2);
                p.end();
                for (int digit=0;digit<3;digit++) {
                    p.joint(0,.1f*digit,0);
                    p.yaw(-side*(.10f+digit*.53f));
                    p.roll(side*(.18f+digit*.36f));
                    p.box(Bone.SPAR,side*6.75f,0,0,14,2,2);
                    p.joint(side*13.35f,0,0);
                    p.yaw(-side*.31f);
                    p.roll(side*.31f);
                    int length=11-digit;
                    p.box(Bone.FINGER,side*(length*.5f-.2f),0,0,length,2,2);
                    p.joint(side*(length-.54f),0,0);
                    p.roll(-side*.52f);
                    p.box(Bone.FANG,0,1.28f,0,1,3,1);
                    p.end();
                    p.end();
                    p.end();
                }
                p.end();
                p.end();
                p.joint(side*1.6f,-.5f,5.1f);
                p.roll(-side*.32f);
                p.pitch(.54f+.58f*dive);
                p.box(Bone.JOINT,0,2.25f,0,3,5,3);
                p.joint(0,4.45f,0);
                p.pitch(-.94f);
                p.box(Bone.RIB,0,2.6f,0,2,6,2);
                p.joint(0,5.4f,0);
                p.pitch(.28f);
                p.box(Bone.JOINT,0,.7f,-.5f,3,3,4);
                for (int toe=-1;toe<=1;toe++) {
                    p.joint(toe*1.18f,1.37f,-1.88f);
                    p.yaw(-toe*.39f);
                    p.pitch(.28f+Math.abs(toe)*.12f);
                    p.box(Bone.CLAW,0,0,-1.54f,1,2,4);
                    p.joint(0,.48f,-3.09f);
                    p.pitch(.42f);
                    p.box(Bone.FANG,0,1.06f,0,1,3,1);
                    p.end();
                    p.end();
                }
                p.end();
                p.end();
                p.end();
            }
            p.joint(0,-2,-6.4f);
            p.yaw(look*.52f);
            p.pitch(-.61f+.43f*dive);
            p.box(Bone.COLLAR,.05f,0,-2.96f,4,4,7);
            p.joint(0,0,-5.96f);
            p.yaw(look*.48f);
            p.pitch(.39f-.36f*dive);
            p.box(Bone.SPINE,0,0,-2.1f,3,3,5);
            p.joint(0,0,-3.77f);
            p.pitch(.24f+nod*.7f-.14f*dive);
            p.box(Bone.SKULL,0,0,-2.4f,7,5,6);
            p.box(Bone.SNOUT,0,1.84f,-8.75f,5,3,8);
            p.joint(0,.85f,-11.25f);
            p.pitch(-.37f);
            p.box(Bone.HORN,0,-1.12f,0,2,3,2);
            p.box(Bone.FANG,0,-3.25f,0,1,3,1);
            p.end();
            for (int side=-1;side<=1;side+=2) {
                p.joint(side*2.07f,3.02f,-11.79f);
                p.pitch(.19f);
                p.box(Bone.FANG,0,1.26f,0,1,3,1);
                p.end();
                p.box(Bone.FANG,side*2.11f,4.1f,-9.27f,1,3,1);
                p.box(Bone.FANG,side*2.13f,3.8f,-7.16f,1,3,1);
                // Crown and cheek spikes sweep back along the sides, clear of the sockets.
                p.joint(side*3.07f,-1.43f,-1.69f);
                p.yaw(side*.52f);
                p.pitch(-1.31f);
                p.box(Bone.HORN,0,-2.56f,0,2,6,2);
                p.joint(0,-5.29f,0);
                p.pitch(.18f);
                p.roll(-side*.29f);
                p.box(Bone.HORN,0,-1.67f,0,2,4,2);
                p.box(Bone.FANG,0,-4.72f,0,1,3,1);
                p.end();
                p.end();
                p.joint(side*3.24f,1.29f,-2.11f);
                p.yaw(side*.69f);
                p.pitch(-1.68f);
                p.box(Bone.HORN,0,-1.92f,0,2,5,2);
                p.box(Bone.FANG,0,-5.27f,0,1,3,1);
                p.end();
                p.joint(side*2.87f,-2.27f,-3.84f);
                p.roll(-side*.21f);
                p.box(Bone.RIB,0,0,0,2,2,4);
                p.end();
            }
            p.joint(0,1.98f,-3.05f);
            p.pitch(.39f+.30f*dive+.017f*breath);
            p.box(Bone.COLLAR,0,1.5f,-4.24f,3,2,10);
            for (int side=-1;side<=1;side+=2) {
                p.box(Bone.FANG,side*1.14f,-.18f,-8.61f,1,3,1);
            }
            p.end();
            p.end();
            p.end();
            p.end();
            tail(p,Bone.TAIL,6.5f,6);
            p.end();
        }

        private void tail(Parts p,MobCuboid.Skin skin,float z,int depth) {
            p.joint(0,-1,z);
            for (int i=0;i<4;i++) {
                p.yaw(.19f*breath+.03f*step);
                p.pitch(i==0?-.3f:.17f);
                int width=i<2?4:i==2?3:2;
                p.box(skin,0,0,depth*.5f-.2f,width,width,depth);
                if (i<3) {
                    p.joint(0,1-width*.5f,depth*.6f);
                    p.pitch(-.67f);
                    if (kind==Kind.BONE) p.box(Bone.HORN,0,-1.65f,0,2,4,2);
                    else p.box(Lava.KEEL,0,-1.65f,0,2,4,3);
                    p.end();
                }
                p.pose().translate(0,0,(depth-.55f)/16f);
            }
            p.end();
        }

        private void lava(Parts p) {
            p.joint(0,10,0);
            p.pitch(-.08f*fire);
            p.box(Lava.BODY,0,0,0,12,10,16);
            for (int i=-1;i<=1;i++) {
                p.joint(0,-4.65f,i*4.5f);
                p.pitch(-.44f);
                p.box(Lava.KEEL,0,-1.8f,0,3,5,4);
                p.end();
            }
            for (int side=-1;side<=1;side+=2) {
                p.joint(side*5.1f,-3.5f,-4);
                p.roll(side*(-.72f+.26f*flap-.23f*fire));
                p.yaw(side*(.19f+.15f*flap));
                p.box(Lava.SPAR,side*6,0,0,13,3,3);
                p.box(side<0?Lava.WING.mirrorX():Lava.WING,side*6.2f,.35f,7,12,2,13);
                p.box(Lava.SPAR,side*6.5f,-.1f,7.5f,2,3,16);
                p.joint(side*12.1f,0,0);
                p.roll(side*(1.09f+.23f*flap-.35f*fire));
                p.yaw(-side*.42f);
                p.box(Lava.SPAR,side*6.42f,0,0,14,3,3);
                p.box(Lava.HORN,0,-2,0,2,5,2);
                for (int digit=0;digit<3;digit++) {
                    int length=15-digit*4;
                    p.box(side<0?Lava.TIP.mirrorX():Lava.TIP,side*(2+4*digit),.15f,length*.5f,4,2,length);
                    p.box(Lava.SPAR,side*(.12f+4*digit),-.16f,length*.5f+.85f,2,3,length+1);
                }
                p.end();
                p.end();
                p.joint(side*5.3f,1.3f,4.5f);
                p.pitch(.35f+side*step*.36f);
                p.box(Lava.THIGH,0,3,0,6,7,6);
                p.joint(0,6,0);
                p.pitch(-.81f);
                p.box(Lava.SHIN,0,2.8f,0,4,6,4);
                p.joint(0,5.6f,0);
                p.pitch(.46f);
                p.box(Lava.CLAW,0,.3f,-1.35f,5,3,6);
                for (int toe=-1;toe<=1;toe++) {
                    p.joint(1.65f*toe,.74f,-3.42f);
                    p.yaw(-toe*.31f);
                    p.pitch(.21f);
                    p.box(Lava.HORN,0,0,-1.47f,2,2,4);
                    p.end();
                }
                p.end();
                p.end();
                p.end();
            }
            p.joint(0,-.9f,-6.9f);
            p.yaw(look*.45f);
            p.pitch(-.79f+.42f*fire+.04f*breath);
            p.box(Lava.NECK,0,0,-3.4f,7,7,8);
            p.box(Lava.KEEL,0,-4,-3.7f,3,4,3);
            p.joint(0,0,-6.32f);
            p.yaw(look*.55f);
            p.pitch(.47f-.22f*fire);
            p.box(Lava.NECK,0,0,-2.3f,6,5,6);
            p.box(Lava.KEEL,0,2.15f,-2.62f,4,2,6);
            p.joint(0,0,-4.66f);
            p.pitch(.39f-.21f*fire+nod*.53f);
            p.box(Lava.SKULL,0,0,-2.87f,8,6,7);
            p.box(Lava.SNOUT,0,1.35f,-9.5f,6,3,8);
            p.box(Lava.NECK,0,-.08f,-7.97f,3,2,6);
            for (int side=-1;side<=1;side+=2) {
                p.joint(side*2.84f,-2.55f,-1.83f);
                p.pitch(-1.13f);
                p.roll(side*.37f);
                p.box(Lava.HORN,0,-2,0,3,5,3);
                p.joint(0,-4.1f,0);
                p.pitch(.54f);
                p.box(Lava.HORN,0,-1.8f,0,2,4,2);
                p.end();
                p.end();
                p.joint(side*2.74f,-2.13f,-5.15f);
                p.roll(-side*.34f);
                p.box(Lava.SPAR,0,0,0,3,2,4);
                p.end();
                p.box(Lava.FANG,side*2.49f,3.87f,-12.59f,1,3,1);
                p.box(Lava.FANG,side*2.49f,3.53f,-8.64f,1,3,1);
            }
            p.joint(0,1.77f,-3.51f);
            p.pitch(.11f+.42f*fire+.017f*breath);
            p.box(Lava.CLAW,0,1.65f,-4.51f,5,2,10);
            p.box(Lava.KEEL,0,.52f,-4.71f,3,2,8);
            p.end();
            p.end();
            p.end();
            p.end();
            p.box(Lava.TAIL,0,.68f,12,6,5,9);
            tail(p,Lava.END,16,6);
            p.end();
        }

        private void basin(Parts p) {
            for (int side=-1;side<=1;side+=2) {
                p.joint(side*4.5f,12.4f,0);
                p.pitch(side*step*.49f);
                p.box(Basin.THIGH,0,3.4f,0,7,8,8);
                p.box(Basin.FOOT,0,9.1f,-1.5f,8,5,11);
                p.end();
            }
            p.joint(0,12.5f,0);
            p.pitch(.15f-.35f*lift+.52f*slam);
            p.box(Basin.BELLY,0,-2,0,14,9,12);
            p.box(Basin.BODY,0,-11.5f,0,16,15,14);
            p.joint(0,-13.4f,-6);
            p.yaw(look*.68f);
            p.pitch(nod-.25f*slam);
            p.box(Basin.HELM,0,0,-2.89f,9,7,7);
            p.box(Basin.MUZZLE,0,1.76f,-7.91f,7,3,4);
            for (int side=-1;side<=1;side+=2) {
                p.joint(side*3.79f,2.36f,-8.13f);
                p.pitch(.61f);
                p.roll(side*.26f);
                p.box(Basin.TUSK,0,-1.78f,0,2,5,2);
                p.end();
            }
            p.end();
            for (int side=-1;side<=1;side+=2) {
                p.joint(side*4.4f,-18,3.1f);
                p.roll(side*.17f);
                p.box(Basin.VENT,0,-2.25f,0,5,8,6);
                p.end();
                p.joint(side*11.3f,-12,0);
                p.roll(-side*(.12f+.12f*lift));
                p.pitch(-.31f-1.97f*lift+.2f*slam-.21f*step*side+.035f*breath);
                p.box(Basin.SHIELD,0,.2f,0,8,8,12);
                p.box(Basin.ARM,side*.22f,7.8f,-.2f,8,12,8);
                p.joint(0,13.2f,-.1f);
                p.pitch(-.3f-.44f*lift-.12f*slam);
                p.box(Basin.FIST,0,3,0,10,8,9);
                p.end();
                p.joint(0,-3.2f,0);
                p.roll(side*.53f);
                p.box(Basin.SPIKE,0,-2,0,3,6,4);
                p.end();
                p.end();
            }
            p.end();
        }
    }
}
