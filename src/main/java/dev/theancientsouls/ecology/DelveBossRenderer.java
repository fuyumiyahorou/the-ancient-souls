package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.theancientsouls.delve.DelveBoss;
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

/** The three skeletons share the block atlas, not a stretched base model. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class DelveBossRenderer extends MobRenderer<DelveBoss, DelveBossRenderer.Model> {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        for (int i=1; i<=3; i++) {
            int rank = i;
            event.registerEntityRenderer(DelveBoss.type(rank), ctx -> new DelveBossRenderer(ctx,rank));
        }
    }

    private DelveBossRenderer(EntityRendererProvider.Context ctx, int rank) {
        super(ctx, switch (rank) {
            case 1 -> new Gaoler();
            case 2 -> new Priest();
            default -> new Weaver();
        }, rank==2 ? .58F : .87F);
    }

    @Override public ResourceLocation getTextureLocation(DelveBoss boss) { return InventoryMenu.BLOCK_ATLAS; }

    abstract static class Model extends EntityModel<DelveBoss> {
        float gait, breath, look, pitch, stroke, cast, time;
        boolean phase;
        @Override public void setupAnim(DelveBoss boss, float stride, float speed, float age, float yaw, float nod) {
            phase = boss.secondPhase();
            time = age;
            gait = Mth.sin(stride*.63F) * Math.min(1,speed);
            breath = Mth.sin(age*.095F);
            look = Mth.clamp(yaw,-42,42) * Mth.DEG_TO_RAD;
            pitch = Mth.clamp(nod,-30,25) * Mth.DEG_TO_RAD;
            stroke = Mth.sin(Mth.sqrt(attackTime)*Mth.PI);
            cast = boss.windup() == 0 ? 0 : Mth.sin(Mth.PI * Math.min(1,boss.windup() / (phase ? 30F : 36F)));
        }
        @Override public final void renderToBuffer(PoseStack pose, VertexConsumer out, int light, int overlay, int color) {
            draw(new Parts(pose,out,light,overlay,color));
        }
        abstract void draw(Parts p);
    }

    record Parts(PoseStack pose, VertexConsumer out, int light, int overlay, int color) {
        void joint(float x, float y, float z) {
            pose.pushPose();
            pose.translate(x/16F,y/16F,z/16F);
        }
        void pitch(float radians) { pose.mulPose(Axis.XP.rotation(radians)); }
        void yaw(float radians) { pose.mulPose(Axis.YP.rotation(radians)); }
        void roll(float radians) { pose.mulPose(Axis.ZP.rotation(radians)); }
        void end() { pose.popPose(); }
        void box(MobCuboid.Skin map, float x,float y,float z,int w,int h,int d) {
            MobCuboid.draw(pose,out,map,light,overlay,color,x,y,z,w,h,d);
        }
    }

    /** A basalt giant with a bronze lock on the breast and paired stone mallets. */
    private static final class Gaoler extends Model {
        private static final MobCuboid.Skin BODY = skin("stone_gaoler/vault","stone_gaoler/masonry","stone_gaoler/paver");
        private static final MobCuboid.Skin LOCK = skin("stone_gaoler/lock","stone_gaoler/bronze","stone_gaoler/bronze");
        private static final MobCuboid.Skin SPLIT = skin("stone_gaoler/open_lock","stone_gaoler/bronze","stone_gaoler/bronze");
        private static final MobCuboid.Skin VISOR = skin("stone_gaoler/visor","stone_gaoler/temple","stone_gaoler/paver");
        private static final MobCuboid.Skin BRONZE = skin("stone_gaoler/bronze");
        private static final MobCuboid.Skin STONE = skin("stone_gaoler/ashlar","stone_gaoler/rind","stone_gaoler/paver");
        private static final MobCuboid.Skin FIST = skin("stone_gaoler/knuckle","stone_gaoler/rind","stone_gaoler/sole");
        private static final MobCuboid.Skin EYE = skin("stone_gaoler/eye");

        @Override void draw(Parts p) {
            p.box(BODY,0,5,0,16,16,10);
            p.box(phase ? SPLIT : LOCK,0,4,-5.5F,10,10,1);
            p.joint(0,-2.4F,-.5F);
            p.yaw(look*.78F);
            p.pitch(pitch*.68F);
            p.box(VISOR,0,-5,0,12,10,10);
            for (int side=-1; side<=1; side+=2) {
                p.box(EYE,side*2.5F,-5.5F,-5.5F,1,1,1);
                p.box(BRONZE,side*4,-12,0,3,4,7);
            }
            p.end();
            for (int side=-1; side<=1; side+=2) {
                p.joint(side*4.5F,12,0);
                p.pitch(side*gait*.48F);
                p.box(STONE,0,3.5F,0,7,7,7);
                p.box(FIST,0,9.5F,-.8F,8,5,10);
                p.end();
                p.joint(side*11.7F,0,0);
                p.roll(-side*(.08F+.21F*cast));
                p.pitch(-gait*side*.36F - (side==1 ? stroke*1.9F : stroke*.28F) - cast*1.6F);
                p.box(STONE,0,0,0,8,9,9);
                p.box(BRONZE,0,6,0,6,3,7);
                p.joint(0,7.4F,0);
                p.pitch(-.13F-cast*.57F);
                p.box(FIST,0,5.5F,0,9,11,10);
                p.box(BRONZE,0,1.4F,0,10,2,11);
                p.end();
                p.end();
            }
        }
    }

    /** A fluted furnace mask, robe bell and two hinged censers. */
    private static final class Priest extends Model {
        private static final MobCuboid.Skin HEM = skin("furnace_priest/hem","furnace_priest/fold","furnace_priest/weave");
        private static final MobCuboid.Skin ROBE = skin("furnace_priest/stole","furnace_priest/fold","furnace_priest/weave");
        private static final MobCuboid.Skin HEAD = skin("furnace_priest/grate","furnace_priest/hood","furnace_priest/weave");
        private static final MobCuboid.Skin RIM = skin("furnace_priest/gilt");
        private static final MobCuboid.Skin COAL = skin("furnace_priest/coal");
        private static final MobCuboid.Skin FLAME = skin("furnace_priest/flame");
        private static final MobCuboid.Skin ARM = skin("furnace_priest/sleeve");
        private static final MobCuboid.Skin EYE = skin("furnace_priest/eye");

        @Override void draw(Parts p) {
            p.box(HEM,0,19.5F,0,14,9,12);
            p.box(ROBE,0,10.5F,0,12,9,10);
            p.box(ROBE,0,.5F,0,10,11,8);
            p.box(RIM,0,6,0,13,2,11);
            p.box(RIM,0,-4.4F,0,14,3,11);
            p.joint(0,-5.4F,0);
            p.yaw(look);
            p.pitch(pitch*.7F - cast*.24F);
            p.box(HEAD,0,-5,0,10,10,9);
            p.box(RIM,0,-11,0,3,2,5);
            for (int side=-1; side<=1; side+=2) {
                p.box(EYE,side*2.5F,-5.5F,-5,1,1,1);
                p.box(RIM,side*3.7F,-11.8F,0,2,4,6);
            }
            p.end();
            for (int side=-1; side<=1; side+=2) {
                // Keep the sleeve under either the stole or the collar through the whole lift.
                p.joint(side*6.4F,-1,0);
                p.roll(-side*(.29F+cast*.87F));
                p.pitch(gait*.24F*side-.1F);
                p.box(ARM,0,4,0,5,8,6);
                p.joint(0,7.5F,0);
                p.pitch(-1.1F - stroke*.9F - breath*.06F);
                p.box(ARM,0,3.5F,0,4,7,4);
                p.joint(0,7,0);
                p.pitch(1.1F + stroke*.9F + breath*.06F - gait*.24F*side+.1F);
                p.box(RIM,0,0,0,6,2,6);
                // Inset the coals on X to clear the outer face of the four-pixel forearm.
                p.box(phase ? FLAME : COAL,0,-2.5F,-.35F,3,3,4);
                p.end();
                p.end();
                p.end();
            }
        }
    }

    /** A silk-spinning arthropod with paired jaws and eight independently planted legs. */
    private static final class Weaver extends Model {
        private static final MobCuboid.Skin SAC = skin("star_weaver/eclipse","star_weaver/nebula","star_weaver/web","star_weaver/constellation");
        private static final MobCuboid.Skin CARAPACE = skin("star_weaver/ribs","star_weaver/chevron","star_weaver/web");
        private static final MobCuboid.Skin FACE = skin("star_weaver/mask","star_weaver/chevron","star_weaver/web");
        private static final MobCuboid.Skin FEMUR = skin("star_weaver/femur");
        private static final MobCuboid.Skin KNEE = skin("star_weaver/jewel");
        private static final MobCuboid.Skin CLAW = skin("star_weaver/sickle");
        private static final MobCuboid.Skin EYE = skin("star_weaver/eye");
        private static final MobCuboid.Skin IRIS = skin("star_weaver/iris");

        @Override void draw(Parts p) {
            p.box(CARAPACE,0,11,-3,12,9,10);
            p.joint(0,10,1);
            p.pitch(.18F + breath*.035F+cast*.31F);
            p.box(SAC,0,0,7,16,12,14);
            p.end();
            p.joint(0,10,-7);
            p.yaw(look*.66F);
            p.pitch(pitch*.63F + stroke*.31F);
            p.box(FACE,0,0,-2.5F,9,6,6);
            for (int side=-1; side<=1; side+=2) {
                for (int i=0; i<3; i++) p.box(phase ? IRIS : EYE,side*(.86F+i*1.38F),-i*.86F,-5.85F,1,1,1);
                p.joint(side*2.9F,2.45F,-4.1F);
                p.roll(side*(.24F-stroke*.53F));
                p.pitch(-.45F+cast*.35F);
                p.box(CLAW,0,3,0,2,6,2);
                p.end();
            }
            p.end();
            for (int side=-1; side<=1; side+=2) for (int leg=0; leg<4; leg++) {
                float step = gait * side * ((leg & 1)==0 ? 1 : -1);
                float reach = leg==0 ? cast*.55F : 0;
                p.joint(side*4.8F,11,-6+leg*3.35F);
                p.yaw(side*(.72F-leg*.48F+step*.19F));
                float lift = Math.max(0,step)*.2F + reach;
                float angle = 1.95F+lift;
                p.roll(-side*angle);
                p.box(FEMUR,0,6,0,3,12,3);
                p.joint(0,12,0);
                p.roll(side*(angle-.28F-reach));
                p.box(KNEE,0,0,0,4,4,4);
                p.box(FEMUR,0,7,0,3,10,3);
                p.box(CLAW,0,15,0,2,6,2);
                p.end();
                p.end();
            }
        }
    }
}
