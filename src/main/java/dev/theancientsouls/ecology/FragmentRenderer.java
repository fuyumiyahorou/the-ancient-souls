package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.abyss.fragment.SoulFragment;
import dev.theancientsouls.ecology.DelveBossRenderer.Parts;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.LightTexture;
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
import static dev.theancientsouls.abyss.fragment.SoulFragment.*;
import static dev.theancientsouls.ecology.MobCuboid.skin;

/** The exposed eye and the suspended heart share a pulse. Each hand has its own sweep arc. */
@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class FragmentRenderer extends MobRenderer<SoulFragment,FragmentRenderer.Model> {
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(SoulFragment.TYPE.get(),FragmentRenderer::new);
    }
    private FragmentRenderer(EntityRendererProvider.Context ctx) { super(ctx,new Model(),2.25f); }
    @Override public ResourceLocation getTextureLocation(SoulFragment mob) { return InventoryMenu.BLOCK_ATLAS; }

    static final class Model extends EntityModel<SoulFragment> {
        private static final MobCuboid.Skin SPINE=skin("soul_fragment/spine","soul_fragment/spine_side","soul_fragment/spine_cap");
        private static final MobCuboid.Skin MANTLE=skin("soul_fragment/mantle","soul_fragment/mantle_side","soul_fragment/mantle_cap");
        private static final MobCuboid.Skin RIDGE=skin("soul_fragment/ridge","soul_fragment/ridge_side","soul_fragment/ridge_cap");
        private static final MobCuboid.Skin TWINE=skin("soul_fragment/twine","soul_fragment/twine_side","soul_fragment/twine_cap");
        private static final MobCuboid.Skin CREST=skin("soul_fragment/crest","soul_fragment/crest_side","soul_fragment/crest_cap");
        private static final MobCuboid.Skin TEMPLE=skin("soul_fragment/temple","soul_fragment/temple_side","soul_fragment/temple_cap");
        private static final MobCuboid.Skin BROW=skin("soul_fragment/brow","soul_fragment/brow_side","soul_fragment/brow_cap");
        private static final MobCuboid.Skin JAW=skin("soul_fragment/jaw","soul_fragment/jaw_side","soul_fragment/jaw_cap");
        private static final MobCuboid.Skin TUSK=skin("soul_fragment/tusk","soul_fragment/tusk_side","soul_fragment/tusk_cap");
        private static final MobCuboid.Skin HORN=skin("soul_fragment/horn","soul_fragment/horn_side","soul_fragment/horn_cap");
        private static final MobCuboid.Skin SPIKE=skin("soul_fragment/spike","soul_fragment/spike_side","soul_fragment/spike_cap");
        private static final MobCuboid.Skin HALO=skin("soul_fragment/halo","soul_fragment/halo_side","soul_fragment/halo_cap");
        private static final MobCuboid.Skin SEAL=skin("soul_fragment/seal","soul_fragment/seal_side","soul_fragment/seal_cap");
        private static final MobCuboid.Skin RIB=skin("soul_fragment/rib","soul_fragment/rib_side","soul_fragment/rib_cap");
        private static final MobCuboid.Skin KEEL=skin("soul_fragment/keel","soul_fragment/keel_side","soul_fragment/keel_cap");
        private static final MobCuboid.Skin HEEL=skin("soul_fragment/heel","soul_fragment/heel_side","soul_fragment/heel_cap");
        private static final MobCuboid.Skin PALM=skin("soul_fragment/palm","soul_fragment/palm_side","soul_fragment/palm_cap");
        private static final MobCuboid.Skin WRIST=skin("soul_fragment/wrist","soul_fragment/wrist_side","soul_fragment/wrist_cap");
        private static final MobCuboid.Skin INDEX=skin("soul_fragment/index","soul_fragment/index_side","soul_fragment/index_cap");
        private static final MobCuboid.Skin CLAW=skin("soul_fragment/claw","soul_fragment/claw_side","soul_fragment/claw_cap");
        private static final MobCuboid.Skin SIGIL=skin("soul_fragment/sigil","soul_fragment/sigil_side","soul_fragment/sigil_cap");
        private static final MobCuboid.Skin EYE=skin("soul_fragment/eye","soul_fragment/eye_side","soul_fragment/eye_cap");
        private static final MobCuboid.Skin ECHO=skin("soul_fragment/echo","soul_fragment/echo_side","soul_fragment/echo_cap");
        private static final MobCuboid.Skin RIFT=skin("soul_fragment/rift","soul_fragment/rift_side","soul_fragment/rift_cap");
        private static final MobCuboid.Skin SEED=skin("soul_fragment/seed","soul_fragment/seed_side","soul_fragment/seed_cap");
        private static final MobCuboid.Skin EMBER=skin("soul_fragment/ember","soul_fragment/ember_side","soul_fragment/ember_cap");
        private static final MobCuboid.Skin INFERNO=skin("soul_fragment/inferno","soul_fragment/inferno_side","soul_fragment/inferno_cap");
        private static final MobCuboid.Skin STONE=skin("soul_fragment/stone","soul_fragment/stone_side","soul_fragment/stone_cap");
        private int phase,move;
        private float clock,age,bob,open,beat,shot;

        private static float peak(float t,float at,float rise,float fall) {
            return Mth.clamp(1-(t<at?(at-t)/rise:(t-at)/fall),0,1);
        }

        @Override public void setupAnim(SoulFragment mob,float stride,float speed,float ticks,float yaw,float pitch) {
            phase=mob.phase();
            move=mob.action();
            clock=mob.age()+Mth.clamp(ticks-mob.tickCount,0,1);
            age=ticks;
            bob=Mth.sin(age*.087f);
            beat=move==PULSE?peak(clock,22,14,7)+(phase==3?peak(clock,46,13,6):0):0;
            shot=move==VOLLEY?peak(clock,17,11,4)+(phase>=2?peak(clock,32,10,4):0)
                    +(phase==3?peak(clock,47,10,4):0):move==PULSE && phase>=2?peak(clock,59,10,5):0;
            open=.14f*(phase-1)+.38f*beat+.12f*shot+.035f*bob;
        }

        @Override public void renderToBuffer(PoseStack stack,VertexConsumer out,int light,int overlay,int color) {
            var p=new Parts(stack,out,light,overlay,color);
            var glow=new Parts(stack,out,LightTexture.FULL_BRIGHT,overlay,color);
            p.joint(0,-39.5f+1.2f*bob+2*beat,0);
            orbit(p,glow);
            for (int i=0;i<5;i++) {
                p.joint(0,-23+i*14,11.5f+2*Mth.sin(i*.75f));
                p.roll(.07f*Mth.sin(age*.09f+i));
                p.yaw(i%2==0?.085f:-.085f);
                p.box(SPINE,0,0,0,14,16,13);
                p.end();
            }
            // Bridge the crown hinge to the first vertebra throughout the shot and recoil.
            p.box(SPINE,0,-24,4,10,10,9);
            head(p,glow);
            for (int s=-1;s<=1;s+=2) {
                p.joint(12*s,-12,6);
                p.roll(-s*(.14f+open*.21f));
                p.box(MANTLE,2*s,0,0,16,11,15);
                p.joint(14*s,0,0);
                p.roll(s*.41f);
                p.box(RIDGE,0,-3,0,10,16,11);
                p.end();
                p.end();
                for (int i=0;i<3;i++) rib(p,s,i);
                hand(p,glow,s);
            }
            p.joint(0,6+1.4f*bob+6*beat,-9-5*shot);
            p.roll(Mth.PI/4+age*.009f);
            p.yaw(age*.05f);
            glow.box(phase==1?SEED:phase==2?EMBER:INFERNO,0,0,0,16,16,16);
            p.end();
            for (int i=-1;i<=1;i++) {
                p.joint(i*8,31,8);
                p.roll(i*-.58f+.17f*Mth.sin(age*.12f+i));
                p.pitch(-.44f+.14f*i);
                p.box(TWINE,0,6,0,8,15,9);
                p.joint(0,12,0);
                p.roll(.39f*Mth.sin(age*.14f+i));
                p.pitch(i*.13f+.19f);
                p.box(TUSK,0,6,0,5,13,6);
                p.end();
                p.end();
            }
            p.end();
        }

        private void orbit(Parts p,Parts glow) {
            p.joint(0,-14,23);
            p.pitch(.1f);
            for (int i=0;i<12;i++) {
                p.joint(0,0,0);
                p.roll(i*Mth.PI/6+age*(.004f*phase));
                p.joint(0,-39-open*4,0);
                p.yaw(.1f*Mth.sin(age*.08f+i));
                p.box(HALO,0,0,0,15,7,7);
                glow.box(SEAL,0,1,-4.5f,6,8,5);
                p.end();
                p.end();
            }
            p.end();
            for (int i=0;i<6;i++) {
                p.joint(0,5,0);
                p.yaw(i*Mth.PI/3-age*.023f);
                p.joint(35+open*8,9*Mth.sin(age*.09f+i),0);
                p.roll(.4f+age*.014f);
                p.pitch(i*.47f);
                p.box(STONE,0,0,0,8,10,8);
                p.end();
                p.end();
            }
        }

        private void head(Parts p,Parts glow) {
            p.joint(0,-25,-5);
            p.pitch(.13f-.33f*shot+.05f*bob);
            p.box(CREST,0,-1.5f,0,14,11,13);
            glow.box(phase==1?EYE:phase==2?ECHO:RIFT,0,0,-8.18f,14,11,4);
            for (int s=-1;s<=1;s+=2) {
                p.joint(10.3f*s,0,1);
                p.yaw(.32f*s);
                p.box(TEMPLE,0,0,0,10,13,12);
                p.joint(-2.5f*s,-5.6f,-6);
                p.roll(-s*(.17f+.2f*open));
                p.box(BROW,0,0,0,12,4,5);
                p.end();
                p.joint(-2.5f*s,4.8f,-4);
                p.roll(s*(.49f-open));
                p.box(JAW,0,5,0,6,12,7);
                p.end();
                p.joint(1.7f*s,3.8f,-5.25f);
                p.roll(s*.07f);
                p.pitch(-.28f);
                p.box(TUSK,0,6,0,5,13,6);
                p.end();
                p.joint(1*s,-4,0);
                p.roll(s*(.6f+.24f*open));
                p.box(HORN,0,-7,0,6,16,8);
                p.joint(0,-14,0);
                p.roll(-s*.43f);
                p.box(SPIKE,0,-5.4f,0,5,13,6);
                p.end();
                p.end();
                p.end();
            }
            p.end();
        }

        private void rib(Parts p,int s,int i) {
            p.joint(4*s,-3+i*12,7);
            p.roll(s*(.02f+i*.12f-open*.34f));
            p.yaw(s*(.55f-open*.3f));
            p.box(RIB,6.8f*s,0,0,15,8,8);
            p.joint(13*s,0,0);
            p.yaw(-s*(.84f+open*.15f));
            p.box(KEEL,0,0,-6,7,9,15);
            p.joint(0,0,-12);
            p.yaw(-s*(.25f+open*.75f));
            p.box(HEEL,-4.7f*s,0,-1,12,7,8);
            p.end();
            p.end();
            p.end();
        }

        private void hand(Parts p,Parts glow,int s) {
            float hit=s<0?18:34;
            float wind=0,strike=0;
            if (move==SWEEP && (s<0 || phase>=2)) {
                wind=peak(clock,hit-7,10,7);
                strike=peak(clock,hit+2,9,12);
            }
            p.joint(0,8+2*Mth.sin(age*.107f+s)+6*strike-13*wind-11*shot,0);
            p.yaw(s*(1.75f*strike-.4f*wind+.2f*shot));
            p.joint(s*(52+21*strike+4*beat),0,-15);
            p.roll(s*(.13f-.62f*wind+.16f*strike+.23f*beat));
            p.pitch(-.23f-.38f*strike+.49f*shot);
            p.yaw(.31f*s);
            p.box(WRIST,0,-11,1,16,12,16);
            for (int j=-1;j<=1;j+=2) p.box(PALM,j*6.86f,j*.16f,j*.24f,14,16,15);
            glow.box(SIGIL,0,0,-9,10,10,4);
            for (int j=-1;j<=1;j++) {
                p.joint(8*j,6,0);
                p.roll(-j*(.11f+.09f*wind));
                p.pitch(.07f*j-.44f*strike);
                p.box(INDEX,0,6,0,6,15,8);
                p.joint(0,12,0);
                p.pitch(-.55f-.46f*strike+.21f*beat);
                p.box(CLAW,0,4.5f,0,4,10,6);
                p.end();
                p.end();
            }
            p.joint(-11*s,0,0);
            p.roll(s*.87f);
            p.pitch(-.56f);
            p.box(INDEX,0,6,0,6,15,8);
            p.end();
            p.end();
            p.end();
        }
    }
}
