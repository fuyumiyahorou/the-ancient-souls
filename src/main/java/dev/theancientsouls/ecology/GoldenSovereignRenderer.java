package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.ecology.DelveBossRenderer.Parts;
import dev.theancientsouls.golden.GoldenSovereign;
import dev.theancientsouls.golden.GoldenSovereign.Move;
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

/** Native sixteen-pixel rig. Both hands, knees, the jaw and the lower mantle have independent pivots. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class GoldenSovereignRenderer extends MobRenderer<GoldenSovereign,GoldenSovereignRenderer.Model> {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(GoldenSovereign.TYPE.get(),GoldenSovereignRenderer::new);
    }

    private GoldenSovereignRenderer(EntityRendererProvider.Context context) {
        super(context,new Model(),.96f);
    }

    @Override public ResourceLocation getTextureLocation(GoldenSovereign boss) { return InventoryMenu.BLOCK_ATLAS; }

    static final class Model extends EntityModel<GoldenSovereign> {
        private static final MobCuboid.Skin BREAST=skin("golden_sovereign/breast","golden_sovereign/breast_side","golden_sovereign/breast_cap");
        private static final MobCuboid.Skin BELT=skin("golden_sovereign/belt","golden_sovereign/belt_side","golden_sovereign/belt_cap");
        private static final MobCuboid.Skin CAPE=skin("golden_sovereign/cape","golden_sovereign/cape_side","golden_sovereign/cape_cap");
        private static final MobCuboid.Skin HEM=skin("golden_sovereign/hem","golden_sovereign/hem_side","golden_sovereign/hem_cap");
        private static final MobCuboid.Skin TABARD=skin("golden_sovereign/tabard","golden_sovereign/tabard_side","golden_sovereign/tabard_cap");
        private static final MobCuboid.Skin FACE=skin("golden_sovereign/face","golden_sovereign/face_side","golden_sovereign/face_cap");
        private static final MobCuboid.Skin SNOUT=skin("golden_sovereign/snout","golden_sovereign/snout_side","golden_sovereign/snout_cap");
        private static final MobCuboid.Skin TUSK=skin("golden_sovereign/tusk","golden_sovereign/tusk_side","golden_sovereign/tusk_cap");
        private static final MobCuboid.Skin EAR=skin("golden_sovereign/ear","golden_sovereign/ear_side","golden_sovereign/ear_cap");
        private static final MobCuboid.Skin HELM=skin("golden_sovereign/helm","golden_sovereign/helm_side","golden_sovereign/helm_cap");
        private static final MobCuboid.Skin PRONG=skin("golden_sovereign/prong","golden_sovereign/prong_side","golden_sovereign/prong_cap");
        private static final MobCuboid.Skin GUARD=skin("golden_sovereign/guard","golden_sovereign/guard_side","golden_sovereign/guard_cap");
        private static final MobCuboid.Skin JEWEL=skin("golden_sovereign/jewel","golden_sovereign/jewel_side","golden_sovereign/jewel_cap");
        private static final MobCuboid.Skin HAUNCH=skin("golden_sovereign/haunch","golden_sovereign/haunch_side","golden_sovereign/haunch_cap");
        private static final MobCuboid.Skin BOOT=skin("golden_sovereign/boot","golden_sovereign/boot_side","golden_sovereign/boot_cap");
        private static final MobCuboid.Skin TOE=skin("golden_sovereign/toe","golden_sovereign/toe_side","golden_sovereign/toe_cap");
        private static final MobCuboid.Skin SKIRT=skin("golden_sovereign/skirt","golden_sovereign/skirt_side","golden_sovereign/skirt_cap");
        private static final MobCuboid.Skin SHOULDER=skin("golden_sovereign/shoulder","golden_sovereign/shoulder_side","golden_sovereign/shoulder_cap");
        private static final MobCuboid.Skin ARM=skin("golden_sovereign/arm","golden_sovereign/arm_side","golden_sovereign/arm_cap");
        private static final MobCuboid.Skin VAMBRACE=skin("golden_sovereign/vambrace","golden_sovereign/vambrace_side","golden_sovereign/vambrace_cap");
        private static final MobCuboid.Skin FIST=skin("golden_sovereign/fist","golden_sovereign/fist_side","golden_sovereign/fist_cap");
        private static final MobCuboid.Skin THUMB=skin("golden_sovereign/thumb","golden_sovereign/thumb_side","golden_sovereign/thumb_cap");
        private static final MobCuboid.Skin HAFT=skin("golden_sovereign/haft","golden_sovereign/haft_side","golden_sovereign/haft_cap");
        private static final MobCuboid.Skin GRIP=skin("golden_sovereign/grip","golden_sovereign/grip_side","golden_sovereign/grip_cap");
        private static final MobCuboid.Skin BUTT=skin("golden_sovereign/butt","golden_sovereign/butt_side","golden_sovereign/butt_cap");
        private static final MobCuboid.Skin SOCKET=skin("golden_sovereign/socket","golden_sovereign/socket_side","golden_sovereign/socket_cap");
        private static final MobCuboid.Skin BLADE=skin("golden_sovereign/blade","golden_sovereign/blade_side","golden_sovereign/blade_cap");
        private static final MobCuboid.Skin EDGE=skin("golden_sovereign/edge","golden_sovereign/edge_side","golden_sovereign/edge_cap");
        private static final MobCuboid.Skin TIP=skin("golden_sovereign/tip","golden_sovereign/tip_side","golden_sovereign/tip_cap");
        private float gait,breath,look,nod,rush,raise,chop,lift,stamp,reach,pull;

        private static float ease(float progress) {
            float t=Mth.clamp(progress,0,1);
            return t*t*(3-2*t);
        }

        @Override public void setupAnim(GoldenSovereign boss,float stride,float speed,float age,float yaw,float pitch) {
            var move=boss.move();
            float t=boss.moveAge()+Mth.clamp(age-boss.tickCount,0,1);
            float impact=t-move.windup;
            float wind=ease(t/Math.max(1,move.windup-7))*(1-ease((impact+4)/4));
            float release=ease((impact+4)/4)*(1-ease((impact-4)/13));
            rush=move==Move.CHARGE?ease(t/13)*(1-ease((impact-16)/14)):0;
            raise=move==Move.CLEAVE?wind:0;
            chop=move==Move.CLEAVE?release:0;
            lift=move==Move.STOMP?wind:0;
            stamp=move==Move.STOMP?release:0;
            reach=move==Move.GRAB?ease(t/13)*(1-ease(impact/6)):0;
            pull=move==Move.GRAB?ease(impact/6)*(1-ease((impact-7)/10)):0;
            gait=Mth.sin(stride*.53f)*Math.min(1,speed)*(1-lift);
            breath=Mth.sin(age*.095f);
            look=Mth.clamp(yaw,-34,34)*Mth.DEG_TO_RAD;
            nod=Mth.clamp(pitch,-19,19)*Mth.DEG_TO_RAD;
        }

        @Override public void renderToBuffer(PoseStack pose,VertexConsumer out,int light,int overlay,int color) {
            Parts p=new Parts(pose,out,light,overlay,color);
            for (int side=-1;side<=1;side+=2) leg(p,side);
            p.joint(0,2,0);
            p.pitch(.06f+.48f*rush+.23f*chop+.14f*stamp-.12f*raise+.14f*reach);
            p.roll(.08f*lift-.10f*raise+.14f*rush);
            p.yaw(.055f*gait+.35f*raise-.42f*chop+.28f*reach-.15f*pull);
            p.box(BREAST,0,-10.5f,0,16,15,11);
            p.box(BELT,0,-1,0,16,4,12);
            p.box(JEWEL,0,-1,-6.55f,3,4,2);
            p.joint(0,.5f,-5.6f);
            p.pitch(-.16f-.18f*Math.abs(gait)-.35f*lift);
            p.box(TABARD,0,5,0,6,11,2);
            p.end();
            p.joint(0,-16,5.6f);
            p.pitch(.12f+.03f*breath+.16f*rush);
            p.box(CAPE,0,7.3f,0,14,15,2);
            p.joint(0,14.6f,0);
            p.pitch(.18f+.09f*breath+.25f*Math.abs(gait)+.2f*rush);
            p.box(HEM,0,4.3f,.1f,15,9,2);
            p.end();
            p.end();
            head(p);
            arm(p,-1);
            arm(p,1);
            p.end();
        }

        private void head(Parts p) {
            p.joint(0,-17.1f,-2);
            p.yaw(look);
            p.pitch(nod-.34f*rush+.05f*breath-.1f*raise);
            p.box(FACE,0,-4.65f,0,12,10,10);
            p.box(HELM,0,-9.8f,.25f,14,4,12);
            p.box(JEWEL,0,-9.7f,-5.9f,3,4,2);
            p.box(PRONG,0,-14,-4.1f,3,5,3);
            for (int side=-1;side<=1;side+=2) {
                p.joint(side*5,-11,-3.8f);
                p.roll(side*.29f);
                p.box(PRONG,0,-2,0,3,5,3);
                p.end();
                p.box(PRONG,side*5.2f,-12.5f,3.9f,3,5,3);
                p.box(GUARD,side*6.25f,-4.9f,-2.8f,2,7,4);
                p.joint(side*6,-6.5f,1);
                p.roll(-side*(.74f+.07f*breath+.14f*rush));
                p.box(side<0?EAR.mirrorX():EAR,side*1.5f,2,0,4,6,2);
                p.end();
            }
            p.joint(0,-2,-4.6f);
            p.pitch(.11f*rush+.09f*chop);
            p.box(SNOUT,0,0,-2,7,4,4);
            for (int side=-1;side<=1;side+=2) {
                p.joint(side*4,.8f,-1.8f);
                p.roll(side*.15f);
                p.pitch(.23f);
                p.box(TUSK,0,-1,0,2,5,2);
                p.end();
            }
            p.end();
            p.end();
        }

        private void leg(Parts p,int side) {
            float step=gait*side, knee=side==1?lift:0;
            p.joint(side*4.3f,3,0);
            p.pitch(.50f*step-1.12f*knee);
            p.box(HAUNCH,0,4.6f,0,7,10,7);
            p.box(side<0?SKIRT.mirrorX():SKIRT,0,2.9f,-4,8,7,3);
            p.joint(0,9,0);
            p.pitch(.34f*Math.max(0,-step)+.88f*knee);
            p.box(BOOT,0,4.4f,0,8,9,8);
            p.joint(0,8.4f,0);
            p.pitch(-.22f*step+.24f*knee);
            p.box(TOE,0,1.6f,-1.25f,9,4,10);
            p.end();
            p.end();
            p.end();
        }

        private void arm(Parts p,int side) {
            boolean armed=side<0;
            p.joint(side*11.9f,-14.1f,0);
            p.roll(-side*(.08f+.14f*lift+(armed?-.28f*raise:.25f*rush)));
            p.pitch(-.16f-.33f*side*gait+(armed?-1.96f*raise+.20f*chop+.55f*rush:
                    -.48f*rush-.88f*reach-.27f*pull+.35f*raise));
            p.box(ARM,0,3.7f,0,7,10,7);
            p.box(armed?SHOULDER.mirrorX():SHOULDER,0,.1f,0,10,7,11);
            p.joint(0,8.3f,0);
            p.pitch(-.34f+(armed?-.32f*raise-.32f*chop:-.34f*reach-1.38f*pull-.45f*rush));
            p.box(VAMBRACE,0,3.3f,0,8,7,8);
            p.joint(0,8.4f,-.2f);
            p.box(FIST,0,0,0,7,5,7);
            p.joint(-side*3.4f,0,-1.8f);
            p.roll(armed?-.24f:.35f+.62f*reach-.25f*pull);
            p.box(THUMB,0,0,0,3,4,3);
            p.end();
            if (armed) axe(p);
            p.end();
            p.end();
            p.end();
        }

        private void axe(Parts p) {
            p.joint(0,0,-.6f);
            p.pitch(1.18f+.65f*raise+.76f*chop-.22f*rush);
            p.roll(-.43f+.31f*raise+.53f*chop);
            p.yaw(-.26f+.75f*chop);
            p.box(GRIP,0,0,0,3,10,3);
            p.box(BUTT,0,6.5f,0,4,4,4);
            p.box(HAFT,0,-10.8f,0,2,16,2);
            p.box(SOCKET,0,-16.2f,0,5,7,5);
            for (int side=-1;side<=1;side+=2) {
                p.box(side<0?BLADE.mirrorX():BLADE,side*5.25f,-16,0,6,8,3);
                p.box(side<0?EDGE.mirrorX():EDGE,side*9.55f,-16,0,3,12,2);
                for (int end=-1;end<=1;end+=2) {
                    p.joint(side*9.8f,-16+end*5.5f,0);
                    p.roll(side*end*.57f);
                    p.box(TIP,0,end*1.6f,.15f,2,4,2);
                    p.end();
                }
            }
            p.end();
        }
    }
}
