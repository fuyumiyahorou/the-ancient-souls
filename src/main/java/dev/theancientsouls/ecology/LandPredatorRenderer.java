package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.ecology.DelveBossRenderer.Parts;
import dev.theancientsouls.ecology.land.LandPredator;
import dev.theancientsouls.ecology.land.LandPredators.Kind;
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
public final class LandPredatorRenderer extends MobRenderer<LandPredator,LandPredatorRenderer.Model> {
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (var kind:Kind.values()) event.registerEntityRenderer(kind.type(),context->new LandPredatorRenderer(context,kind));
    }

    private LandPredatorRenderer(EntityRendererProvider.Context context,Kind kind) {
        super(context,new Model(kind),kind==Kind.SCORPION?.37f:.48f);
    }

    @Override public ResourceLocation getTextureLocation(LandPredator mob) { return InventoryMenu.BLOCK_ATLAS; }

    private static final class Hound {
        static final MobCuboid.Skin COAT=skin("sunmane/coat","sunmane/coat_side","sunmane/coat_cap");
        static final MobCuboid.Skin CHEST=skin("sunmane/chest","sunmane/chest_side","sunmane/chest_cap");
        static final MobCuboid.Skin NECK=skin("sunmane/neck","sunmane/neck_side","sunmane/neck_cap");
        static final MobCuboid.Skin LOCK=skin("sunmane/lock","sunmane/lock_side","sunmane/lock_cap");
        static final MobCuboid.Skin ASH_LOCK=skin("sunmane/ash_lock","sunmane/ash_lock_side","sunmane/ash_lock_cap");
        static final MobCuboid.Skin NOSE=skin("sunmane/nose","sunmane/nostril","sunmane/nose");
        static final MobCuboid.Skin MANE=skin("sunmane/mane","sunmane/mane_side","sunmane/mane_cap");
        static final MobCuboid.Skin ASH=skin("sunmane/ash","sunmane/ash_side","sunmane/ash_cap");
        static final MobCuboid.Skin SKULL=skin("sunmane/skull","sunmane/skull_side","sunmane/skull_cap");
        static final MobCuboid.Skin MUZZLE=skin("sunmane/muzzle","sunmane/muzzle_side","sunmane/muzzle_cap");
        static final MobCuboid.Skin JAW=skin("sunmane/jaw","sunmane/jaw_side","sunmane/jaw_cap");
        static final MobCuboid.Skin EAR=skin("sunmane/ear","sunmane/ear_side","sunmane/ear_cap");
        static final MobCuboid.Skin THIGH=skin("sunmane/thigh","sunmane/thigh_side","sunmane/thigh_cap");
        static final MobCuboid.Skin SHIN=skin("sunmane/shin","sunmane/shin_side","sunmane/shin_cap");
        static final MobCuboid.Skin PAW=skin("sunmane/paw","sunmane/paw_side","sunmane/paw_cap");
        static final MobCuboid.Skin TAIL=skin("sunmane/tail","sunmane/tail_side","sunmane/tail_cap");
        static final MobCuboid.Skin BRUSH=skin("sunmane/brush","sunmane/brush_side","sunmane/brush_cap");
    }

    private static final class Scorpion {
        static final MobCuboid.Skin BACK=skin("reedstinger/back","reedstinger/back_side","reedstinger/back_cap");
        static final MobCuboid.Skin PLATE=skin("reedstinger/plate","reedstinger/plate_side","reedstinger/plate_cap");
        static final MobCuboid.Skin BLOOD=skin("reedstinger/blood","reedstinger/blood_side","reedstinger/blood_cap");
        static final MobCuboid.Skin HEAD=skin("reedstinger/head","reedstinger/head_side","reedstinger/head_cap");
        static final MobCuboid.Skin ELBOW=skin("reedstinger/elbow","reedstinger/elbow_side","reedstinger/elbow_cap");
        static final MobCuboid.Skin CLAW=skin("reedstinger/claw","reedstinger/claw_side","reedstinger/claw_cap");
        static final MobCuboid.Skin FANG=skin("reedstinger/fang","reedstinger/fang_side","reedstinger/fang_cap");
        static final MobCuboid.Skin LEG=skin("reedstinger/leg","reedstinger/leg_side","reedstinger/leg_cap");
        static final MobCuboid.Skin FOOT=skin("reedstinger/foot","reedstinger/foot_side","reedstinger/foot_cap");
        static final MobCuboid.Skin TAIL=skin("reedstinger/tail","reedstinger/tail_side","reedstinger/tail_cap");
        static final MobCuboid.Skin VENOM=skin("reedstinger/venom","reedstinger/venom_side","reedstinger/venom_cap");
        static final MobCuboid.Skin STING=skin("reedstinger/sting","reedstinger/sting_side","reedstinger/sting_cap");
    }

    private static final class Bloom {
        static final MobCuboid.Skin BULB=skin("snarebloom/bulb","snarebloom/bulb_side","snarebloom/bulb_cap");
        static final MobCuboid.Skin LEAF=skin("snarebloom/leaf","snarebloom/leaf_side","snarebloom/leaf_cap");
        static final MobCuboid.Skin STEM=skin("snarebloom/stem","snarebloom/stem_side","snarebloom/stem_cap");
        static final MobCuboid.Skin NECK=skin("snarebloom/neck","snarebloom/neck_side","snarebloom/neck_cap");
        static final MobCuboid.Skin LID=skin("snarebloom/lid","snarebloom/lid_side","snarebloom/lid_cap");
        static final MobCuboid.Skin JAW=skin("snarebloom/jaw","snarebloom/jaw_side","snarebloom/jaw_cap");
        static final MobCuboid.Skin TOOTH=skin("snarebloom/tooth","snarebloom/tooth_side","snarebloom/tooth_cap");
        static final MobCuboid.Skin TINE=skin("snarebloom/tine","snarebloom/tine_side","snarebloom/tine_cap");
        static final MobCuboid.Skin PETAL=skin("snarebloom/petal","snarebloom/petal_side","snarebloom/petal_cap");
        static final MobCuboid.Skin ICE=skin("snarebloom/ice","snarebloom/ice_side","snarebloom/ice_cap");
        static final MobCuboid.Skin SEED=skin("snarebloom/seed","snarebloom/seed_side","snarebloom/seed_cap");
    }

    private static final class Boar {
        static final MobCuboid.Skin BARREL=skin("bristleboar/barrel","bristleboar/barrel_side","bristleboar/barrel_cap");
        static final MobCuboid.Skin RUFF=skin("bristleboar/ruff","bristleboar/ruff_side","bristleboar/ruff_cap");
        static final MobCuboid.Skin RIDGE=skin("bristleboar/ridge","bristleboar/ridge_side","bristleboar/ridge_cap");
        static final MobCuboid.Skin BLAZE=skin("bristleboar/blaze","bristleboar/blaze_side","bristleboar/blaze_cap");
        static final MobCuboid.Skin SKULL=skin("bristleboar/skull","bristleboar/skull_side","bristleboar/skull_cap");
        static final MobCuboid.Skin MASK=skin("bristleboar/mask","bristleboar/mask_side","bristleboar/mask_cap");
        static final MobCuboid.Skin SNOUT=skin("bristleboar/snout","bristleboar/snout_side","bristleboar/snout_cap");
        static final MobCuboid.Skin DISC=skin("bristleboar/disc","bristleboar/disc_side","bristleboar/disc_cap");
        static final MobCuboid.Skin EAR=skin("bristleboar/ear","bristleboar/ear_side","bristleboar/ear_cap");
        static final MobCuboid.Skin ROOT=skin("bristleboar/root","bristleboar/root_side","bristleboar/root_cap");
        static final MobCuboid.Skin TUSK=skin("bristleboar/tusk","bristleboar/tusk_side","bristleboar/tusk_cap");
        static final MobCuboid.Skin TIP=skin("bristleboar/tip","bristleboar/tip_side","bristleboar/tip_cap");
        static final MobCuboid.Skin LEG=skin("bristleboar/leg","bristleboar/leg_side","bristleboar/leg_cap");
        static final MobCuboid.Skin SHIN=skin("bristleboar/shin","bristleboar/shin_side","bristleboar/shin_cap");
        static final MobCuboid.Skin HOOF=skin("bristleboar/hoof","bristleboar/hoof_side","bristleboar/hoof_cap");
        static final MobCuboid.Skin TAIL=skin("bristleboar/tail","bristleboar/tail_side","bristleboar/tail_cap");
    }

    private static final class Beetle {
        static final MobCuboid.Skin BELLY=skin("barkbeetle/belly","barkbeetle/belly_side","barkbeetle/belly_cap");
        static final MobCuboid.Skin WING=skin("barkbeetle/wing","barkbeetle/wing_side","barkbeetle/wing_cap");
        static final MobCuboid.Skin JADE=skin("barkbeetle/jade","barkbeetle/jade_side","barkbeetle/jade_cap");
        static final MobCuboid.Skin SHIELD=skin("barkbeetle/shield","barkbeetle/shield_side","barkbeetle/shield_cap");
        static final MobCuboid.Skin HELM=skin("barkbeetle/helm","barkbeetle/helm_side","barkbeetle/helm_cap");
        static final MobCuboid.Skin FACE=skin("barkbeetle/face","barkbeetle/face_side","barkbeetle/face_cap");
        static final MobCuboid.Skin WRATH=skin("barkbeetle/wrath","barkbeetle/wrath_side","barkbeetle/wrath_cap");
        static final MobCuboid.Skin HORN=skin("barkbeetle/horn","barkbeetle/horn_side","barkbeetle/horn_cap");
        static final MobCuboid.Skin FORK=skin("barkbeetle/fork","barkbeetle/fork_side","barkbeetle/fork_cap");
        static final MobCuboid.Skin JAW=skin("barkbeetle/jaw","barkbeetle/jaw_side","barkbeetle/jaw_cap");
        static final MobCuboid.Skin LEG=skin("barkbeetle/leg","barkbeetle/leg_side","barkbeetle/leg_cap");
        static final MobCuboid.Skin FOOT=skin("barkbeetle/foot","barkbeetle/foot_side","barkbeetle/foot_cap");
    }

    private static final class Frill {
        static final MobCuboid.Skin BODY=skin("sunfrill/body","sunfrill/body_side","sunfrill/body_cap");
        static final MobCuboid.Skin NECK=skin("sunfrill/neck","sunfrill/neck_side","sunfrill/neck_cap");
        static final MobCuboid.Skin SKULL=skin("sunfrill/skull","sunfrill/skull_side","sunfrill/skull_cap");
        static final MobCuboid.Skin RAGE=skin("sunfrill/rage","sunfrill/rage_side","sunfrill/rage_cap");
        static final MobCuboid.Skin NOSE=skin("sunfrill/nose","sunfrill/nose_side","sunfrill/nose_cap");
        static final MobCuboid.Skin JAW=skin("sunfrill/jaw","sunfrill/jaw_side","sunfrill/jaw_cap");
        static final MobCuboid.Skin VENOM=skin("sunfrill/venom","sunfrill/venom_side","sunfrill/venom_cap");
        static final MobCuboid.Skin FAN=skin("sunfrill/fan","sunfrill/fan_side","sunfrill/fan_cap");
        static final MobCuboid.Skin RUBY=skin("sunfrill/ruby","sunfrill/ruby_side","sunfrill/ruby_cap");
        static final MobCuboid.Skin ARM=skin("sunfrill/arm","sunfrill/arm_side","sunfrill/arm_cap");
        static final MobCuboid.Skin SHIN=skin("sunfrill/shin","sunfrill/shin_side","sunfrill/shin_cap");
        static final MobCuboid.Skin TOE=skin("sunfrill/toe","sunfrill/toe_side","sunfrill/toe_cap");
        static final MobCuboid.Skin BASE=skin("sunfrill/base","sunfrill/base_side","sunfrill/base_cap");
        static final MobCuboid.Skin TAIL=skin("sunfrill/tail","sunfrill/tail_side","sunfrill/tail_cap");
        static final MobCuboid.Skin TIP=skin("sunfrill/tip","sunfrill/tip_side","sunfrill/tip_cap");
    }

    static final class Model extends EntityModel<LandPredator> {
        private final Kind kind;
        private float breath,look,nod,step,action;
        private boolean prime,fierce,rush,tired,followUp;

        Model(Kind kind) { this.kind=kind; }

        @Override public void setupAnim(LandPredator mob,float stride,float speed,float age,float yaw,float pitch) {
            breath=Mth.sin(age*.14f);
            look=Mth.clamp(yaw,-35,35)*Mth.DEG_TO_RAD;
            nod=Mth.clamp(pitch,-25,25)*Mth.DEG_TO_RAD;
            step=Mth.sin(stride*.73f)*Math.min(1,speed);
            prime=mob.prime();
            fierce=mob.relentless();
            followUp=mob.combo();
            tired=mob.recovering();
            rush=mob.pose()>=kind.windup;
            action=mob.pose()==0?0:Mth.clamp((mob.pose()+age-mob.tickCount)/kind.windup,0,1);
        }

        @Override public void renderToBuffer(PoseStack pose,VertexConsumer out,int light,int overlay,int color) {
            var parts=new Parts(pose,out,light,overlay,color);
            switch (kind) {
                case HOUND -> hound(parts);
                case SCORPION -> scorpion(parts);
                case PLANT -> bloom(parts);
                case BOAR -> boar(parts);
                case BEETLE -> beetle(parts);
                case LIZARD -> lizard(parts);
            }
        }

        private void boar(Parts p) {
            // The rigid shoulder sinks before a rush. The upward sweep exposes the tusks on release.
            float brace=action*(rush?.35f:1);
            p.box(Boar.BARREL,0,14.15f,1.63f,9,8,13);
            p.joint(0,13.6f+.67f*brace,-3.34f);
            p.pitch(.04f+.10f*brace+.02f*breath);
            p.box(Boar.RUFF,0,0,0,11,9,7);
            p.joint(0,-4.23f,.17f);
            p.pitch(-.11f-.15f*brace);
            p.box(prime?Boar.BLAZE:Boar.RIDGE,0,-.53f,0,3,3,9);
            p.end();
            p.joint(0,.2f,-2.92f);
            p.yaw(look*(.63f-.53f*action));
            p.pitch(.13f+nod*.35f+.32f*brace+(tired?.25f:0)-(rush?.39f:0));
            p.box(fierce?Boar.MASK:Boar.SKULL,0,0,-2.32f,7,6,6);
            p.box(Boar.SNOUT,0,1.06f,-6.77f,5,3,4);
            p.box(Boar.DISC,.02f,.95f,-8.8f,5,3,1);
            for (int s=-1;s<=1;s+=2) {
                p.joint(s*2.38f,-2.6f,-1.83f);
                p.roll(s*(.59f+.65f*brace+(followUp?.25f:0)));
                p.pitch(.24f);
                p.box(s<0?Boar.EAR.mirrorX():Boar.EAR,0,-1,0,3,3,1);
                p.end();
                p.joint(s*2.8f,1.92f,-6.41f);
                p.roll(s*.56f);
                p.box(Boar.ROOT,0,0,0,2,2,2);
                p.pitch(.4f);
                p.box(Boar.TUSK,0,-1.8f,-.24f,1,3,1);
                if (prime) {
                    p.joint(0,-3.01f,-.24f);
                    p.roll(-s*.97f);
                    p.pitch(-.63f);
                    p.box(Boar.TIP,0,-.8f,.06f,1,2,1);
                    p.end();
                }
                p.end();
            }
            p.end();
            p.end();
            p.joint(0,11.55f,7.74f);
            p.yaw(.33f*breath);
            p.pitch(-.74f+.58f*action);
            p.box(Boar.TAIL,0,0,1.14f,1,1,3);
            p.joint(0,0,2.32f);
            p.pitch(-.63f);
            p.box(Boar.TAIL,.07f,0,1.23f,1,1,3);
            p.end();
            p.end();
            for (int s=-1;s<=1;s+=2) for (int pair=-1;pair<=1;pair+=2) {
                float swing=.57f*s*pair*step;
                p.joint(s*(pair<0?3.71f:3.23f),15.82f,pair*4.9f);
                p.pitch(swing-.17f*pair);
                p.box(Boar.LEG,0,1.85f,0,3,4,4);
                p.joint(0,3.61f,0);
                p.pitch(.34f*pair-.38f*swing);
                p.box(Boar.SHIN,0,1.29f,0,2,3,2);
                p.joint(0,2.68f,0);
                p.pitch(-.17f*pair-.62f*swing);
                p.box(Boar.HOOF,0,.97f,-.34f,3,2,3);
                p.end();
                p.end();
                p.end();
            }
        }

        private void beetle(Parts p) {
            // Point the armour along the attack axis. The exposed amber seam marks the soft flanks.
            float lift=Mth.clamp((action-.67f)*3,0,1);
            p.box(Beetle.BELLY,0,18.82f,.84f,9,4,11);
            for (int s=-1;s<=1;s+=2) {
                p.joint(.06f*s,16.77f,1.95f);
                p.roll(s*(.14f-.37f*action-(followUp?.22f:0)+.02f*breath));
                var wing=prime?Beetle.JADE:Beetle.WING;
                p.box(s<0?wing.mirrorX():wing,s*2.5f,-.42f,0,5,4,9);
                p.end();
                for (int i=-1;i<=1;i++) {
                    float gait=(i==0?-1:1)*step*s;
                    p.joint(3.81f*s,19.96f,1+i*2.67f);
                    p.yaw(-s*i*.56f+.32f*gait);
                    p.roll(-.26f*s);
                    p.box(s<0?Beetle.LEG.mirrorX():Beetle.LEG,s*1.83f,0,0,4,1,1);
                    p.joint(s*3.56f,0,0);
                    p.roll(.11f*s);
                    p.pitch(.39f*gait);
                    p.box(Beetle.FOOT,.04f,2.39f,.04f,1,5,1);
                    p.end();
                    p.end();
                }
            }
            p.joint(0,17.3f+(tired?.72f:0),-2.43f);
            p.yaw(look*.19f);
            p.pitch(nod*.17f+.33f*action-.66f*lift+(tired?.18f:0));
            p.box(prime?Beetle.HELM:Beetle.SHIELD,0,0,-1.49f,11,6,5);
            p.box(fierce?Beetle.WRATH:Beetle.FACE,0,.85f,-4.95f,7,3,3);
            p.joint(0,-1.21f,-3.58f);
            p.pitch(-.26f-.39f*lift);
            p.box(Beetle.HORN,0,0,-1.83f,2,2,4);
            for (int s=-1;s<=1;s+=2) {
                p.joint(.54f*s,0,-3.36f);
                p.roll(.38f*s);
                p.box(Beetle.FORK,0,-1.1f,0,1,3,1);
                p.end();
            }
            p.end();
            for (int s=-1;s<=1;s+=2) {
                p.joint(2.4f*s,2.22f,-5.83f);
                p.yaw(s*(.48f-.76f*action+.12f*breath));
                p.box(Beetle.JAW,0,0,-1.23f,2,1,3);
                p.end();
                if (prime) {
                    p.joint(3.67f*s,-2.48f,-2.89f);
                    p.roll(s*.41f);
                    p.pitch(-1.18f);
                    p.box(Beetle.HORN,0,0,-1.69f,2,2,4);
                    p.end();
                }
            }
            p.end();
        }

        private void lizard(Parts p) {
            p.box(Frill.BODY,0,19.9f,0,6,5,10);
            for (int s=-1;s<=1;s+=2) for (int pair=-1;pair<=1;pair+=2) {
                float gait=pair*s*step;
                p.joint(2.63f*s,20.71f,3.24f*pair);
                p.yaw(s*pair*.44f+gait*.42f);
                p.roll(-s*(.13f+.12f*action));
                p.box(Frill.ARM,1.28f*s,0,0,3,2,2);
                p.joint(2.49f*s,0,0);
                p.roll(.09f*s);
                p.pitch(.39f*gait+.18f*pair);
                p.box(Frill.SHIN,0,1.36f,0,1,3,1);
                p.joint(0,2.73f,0);
                p.pitch(-.39f*gait-.18f*pair);
                p.box(Frill.TOE,0,.38f,-.82f,2,1,3);
                p.end();
                p.end();
                p.end();
            }
            p.joint(0,20.36f,4.54f);
            p.yaw(.27f*step+.1f*breath);
            p.pitch(-.23f+.2f*action);
            p.box(Frill.BASE,0,0,2.55f,4,3,6);
            p.joint(0,0,5.16f);
            p.yaw(.18f+.19f*step);
            p.pitch(.12f);
            p.box(Frill.TAIL,0,0,2.68f,2,2,6);
            p.joint(0,0,5.42f);
            p.yaw(.37f+.17f*breath);
            p.pitch(.24f);
            p.box(Frill.TIP,0,0,2.15f,1,1,5);
            p.end();
            p.end();
            p.end();

            p.joint(0,19.4f,-3.57f);
            p.yaw(.68f*look);
            float incline=-.57f-.51f*action+.04f*breath+(tired?.32f:0);
            p.pitch(incline);
            p.box(Frill.NECK,0,-.24f,-1.6f,4,4,4);
            p.joint(0,-.54f,-3.22f);
            p.pitch(-incline+.44f*nod+.09f-.17f*action);
            // Nine independent ribs sweep back when folded. Leave a gap under the throat.
            for (int i=-4;i<=4;i++) {
                p.joint(0,0,-.34f+.06f*Math.abs(i));
                p.roll(i*(followUp?.63f:.55f));
                p.pitch(-1.03f+.93f*action+.035f*breath);
                p.box(prime?Frill.RUBY:Frill.FAN,0,-4.26f,0,3,6,1);
                p.end();
            }
            p.box(fierce?Frill.RAGE:Frill.SKULL,0,0,-2.22f,5,4,4);
            p.box(Frill.NOSE,0,.36f,-5.36f,4,2,3);
            p.joint(0,1.55f,-3.1f);
            p.pitch(.04f+.6f*action);
            p.box(Frill.JAW,0,.32f,-1.64f,4,1,4);
            if (action>.22f) p.box(Frill.VENOM,0,-.54f,-2.34f,2,1,3);
            p.end();
            p.end();
            p.end();
        }

        private void hound(Parts p) {
            // Negative Z is forward. The withers stay above the rump through the wind-up.
            p.joint(0,13.3f,0);
            p.pitch(-.20f+.10f*action);
            p.box(Hound.COAT,0,-.18f,.46f,6,6,13);
            p.box(Hound.CHEST,0,-.45f,-4.58f,8,9,7);
            p.box(Hound.NECK,0,-1.8f,-7.46f,5,6,5);
            var mane=prime?Hound.ASH:Hound.MANE;
            p.joint(0,-5.12f,-4.78f);
            p.pitch(-.15f-.08f*action);
            p.box(mane,0,0,0,4,4,8);
            p.end();
            p.box(prime?Hound.ASH_LOCK:Hound.LOCK,0,-3.45f,.8f,3,2,5);
            p.joint(0,-2.16f,-8.5f);
            p.yaw(look);
            p.pitch(.28f+nod-.19f*action+.03f*breath);
            p.box(Hound.SKULL,0,0,-2.08f,6,5,5);
            p.box(Hound.MUZZLE,0,.57f,-5.71f,4,2,3);
            p.box(Hound.NOSE,0,.21f,-7.23f,3,1,1);
            p.joint(0,1.42f,-3.32f);
            p.pitch(.06f+.55f*action);
            p.box(Hound.JAW,.04f,.87f,-1.91f,4,2,4);
            p.end();
            for (int side=-1;side<=1;side+=2) {
                p.joint(1.94f*side,-2.04f,-1.44f);
                p.roll(side*(.33f+.48f*action));
                p.box(side<0?Hound.EAR.mirrorX():Hound.EAR,0,-1.04f,0,2,3,1);
                p.end();
            }
            p.end();
            p.joint(0,-.47f,6.56f);
            p.yaw(.23f*breath+.14f*step);
            p.pitch(-.70f+.38f*action);
            p.box(Hound.TAIL,0,0,1.76f,2,2,4);
            p.joint(0,0,3.55f);
            p.pitch(-.33f+.24f*breath);
            p.box(Hound.BRUSH,0,.12f,1.27f,3,3,3);
            p.end();
            p.end();
            p.end();

            for (int side=-1;side<=1;side+=2) for (int pair=-1;pair<=1;pair+=2) {
                boolean fore=pair<0;
                p.joint((fore?2.92f:2.22f)*side,fore?13.15f:15.36f,pair*4.56f);
                float swing=.65f*side*pair*step;
                float elbow=fore?.14f:-.45f;
                float hock=fore?-.12f:.33f;
                p.pitch(swing+elbow);
                p.box(Hound.THIGH,0,fore?2.15f:1.5f,0,3,5,4);
                p.joint(0,fore?4.62f:3.84f,0);
                p.pitch(hock-elbow-.25f*swing);
                p.box(Hound.SHIN,0,fore?2.35f:2,0,2,fore?5:4,2);
                p.joint(0,fore?4.75f:4,0);
                p.pitch(-hock-.75f*swing);
                p.box(Hound.PAW,0,.36f,-.67f,3,2,4);
                p.end();
                p.end();
                p.end();
            }
        }

        private void scorpion(Parts p) {
            p.joint(0,19.6f+.18f*breath,0);
            p.box(Scorpion.BACK,0,0,.4f,7,4,9);
            p.box(prime?Scorpion.BLOOD:Scorpion.PLATE,0,-1.3f,-2.82f,8,3,5);
            p.box(Scorpion.HEAD,0,.26f,-5.42f,5,2,3);
            for (int side=-1;side<=1;side+=2) {
                for (int i=0;i<4;i++) {
                    p.joint(side*2.94f,.32f,3.43f-i*2);
                    p.yaw(side*(i-.9f)*.35f+(i%2==0?1:-1)*.49f*step);
                    p.roll(side*.07f);
                    p.box(Scorpion.LEG,side*1.87f,0,0,4,1,1);
                    p.joint(side*3.63f,0,0);
                    p.roll(side*.06f);
                    // Roll leaves the two one-texel knee faces parallel through the entire gait.
                    p.box(Scorpion.FOOT,0,1.82f,.07f,1,4,1);
                    p.end();
                    p.end();
                }
                p.joint(side*2.9f,-.3f,-4);
                p.yaw(-side*.68f);
                p.pitch(.17f-.37f*action);
                p.box(Scorpion.ELBOW,0,0,-1.75f,2,2,4);
                p.joint(0,0,-3.5f);
                p.yaw(side*(.93f+.43f*action));
                p.box(Scorpion.CLAW,0,.14f,-1.87f,3,2,4);
                p.box(Scorpion.FANG,side*.89f,.18f,-4.6f,1,1,3);
                p.end();
                p.end();
            }
            p.joint(0,-.5f,4.16f);
            p.yaw(.09f*breath);
            p.pitch(1.13f+.82f*action);
            for (int i=0;i<3;i++) {
                if (i>0) p.pitch(.79f+.05f*breath);
                p.box(Scorpion.TAIL,(i-1)*.07f,0,1.79f,2,2,4);
                p.pose().translate(0,0,3.5f/16);
            }
            p.pitch(.7f);
            p.box(Scorpion.VENOM,0,0,1.18f,3,3,3);
            p.joint(0,0,2.22f);
            p.pitch(.86f);
            p.box(Scorpion.STING,0,0,.84f,1,2,2);
            p.end();
            p.end();
            p.end();
        }

        private void bloom(Parts p) {
            p.box(Bloom.BULB,0,21.5f,0,7,5,7);
            for (int i=0;i<6;i++) {
                p.joint(0,21,0);
                p.yaw(i*Mth.PI/3);
                p.pitch(.14f-.37f*action-.03f*breath);
                p.box(Bloom.LEAF,0,0,5.58f,4,2,7);
                p.end();
            }
            p.joint(0,20,0);
            p.yaw(look*.74f);
            p.pitch(-.53f+.92f*action+.06f*breath);
            p.box(Bloom.STEM,0,-3.3f,0,3,7,3);
            p.joint(0,-6.4f,0);
            p.pitch(1.62f-.92f*action);
            p.box(Bloom.NECK,-.07f,-1.74f,0,3,4,3);
            p.joint(0,-3.42f,0);
            p.pitch(-.99f+nod*.6f);
            p.box(Bloom.SEED,.07f,.08f,-1.31f,3,3,3);
            for (int i=0;i<8;i++) {
                p.joint(0,0,.18f);
                p.roll(i*Mth.PI/4);
                p.pitch(-1.16f-.38f*action-.04f*breath);
                p.box(prime?Bloom.ICE:Bloom.PETAL,0,0,-4.22f,3,1,6);
                p.end();
            }
            for (int side=-1;side<=1;side+=2) {
                p.joint(0,side*.38f,-.2f);
                p.pitch(side*(.08f+.72f*action));
                p.box(side<0?Bloom.LID:Bloom.JAW,0,side*1.12f,-2.37f,6,2,5);
                for (int tooth=-1;tooth<=1;tooth++) {
                    float x=tooth*2.08f+side*.52f;
                    p.box(prime?Bloom.TINE:Bloom.TOOTH,x,-side*.42f,-4.18f,1,prime?3:2,1);
                }
                p.end();
            }
            p.end();
            p.end();
            p.end();
        }
    }
}
