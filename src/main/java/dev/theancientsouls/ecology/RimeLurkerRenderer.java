package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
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
import static dev.theancientsouls.ecology.MobCuboid.draw;
import static dev.theancientsouls.ecology.MobCuboid.skin;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class RimeLurkerRenderer extends MobRenderer<RimeLurker, RimeLurkerRenderer.Model> {
    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(RimeLurker.TYPE.get(), RimeLurkerRenderer::new);
    }

    private RimeLurkerRenderer(EntityRendererProvider.Context context) {
        super(context, new Model(), .56F);
    }

    @Override public ResourceLocation getTextureLocation(RimeLurker animal) { return InventoryMenu.BLOCK_ATLAS; }

    /** Down is positive Y. Both diagonal pairs fold away from the ice during a slide. */
    static final class Model extends EntityModel<RimeLurker> {
        private static final MobCuboid.Skin BODY = skin("rime_lurker/chest","rime_lurker/flank","rime_lurker/belly","rime_lurker/mantle");
        private static final MobCuboid.Skin BROKEN = skin("rime_lurker/chest","rime_lurker/scar","rime_lurker/belly","rime_lurker/mantle");
        private static final MobCuboid.Skin HEAD = skin("rime_lurker/muzzle","rime_lurker/cheek","rime_lurker/palate","rime_lurker/crown");
        private static final MobCuboid.Skin EYE = skin("rime_lurker/eye");
        private static final MobCuboid.Skin JAW = skin("rime_lurker/lip","rime_lurker/jaw","rime_lurker/throat");
        private static final MobCuboid.Skin RIDGE = skin("rime_lurker/crest","rime_lurker/fin","rime_lurker/edge");
        private static final MobCuboid.Skin HAUNCH = skin("rime_lurker/hip","rime_lurker/knee","rime_lurker/thigh");
        private static final MobCuboid.Skin LEG = skin("rime_lurker/shin","rime_lurker/shin","rime_lurker/heel");
        private static final MobCuboid.Skin PAW = skin("rime_lurker/nail","rime_lurker/sole","rime_lurker/claw");
        private static final MobCuboid.Skin ROOT = skin("rime_lurker/rump","rime_lurker/haunch","rime_lurker/tail_root");
        private static final MobCuboid.Skin TIP = skin("rime_lurker/tip","rime_lurker/stripe","rime_lurker/keel");
        private static final MobCuboid.Skin END = skin("rime_lurker/heel","rime_lurker/fringe","rime_lurker/tuft");
        private static final MobCuboid.Skin TAPER = skin("rime_lurker/taper","rime_lurker/taper_side","rime_lurker/taper_cap");
        private static final MobCuboid.Skin POINT = skin("rime_lurker/point","rime_lurker/point_side","rime_lurker/point_cap");

        private boolean sliding, fractured, hot;
        private float gait, sway, bend, nod, bite;

        @Override public void setupAnim(RimeLurker animal, float stride, float speed, float age, float yaw, float pitch) {
            sliding = animal.sliding();
            hot = animal.retreating();
            fractured = animal.fractured();
            gait = sliding ? 0 : Mth.sin(stride * .95F) * Math.min(1, speed);
            sway = sliding ? 0 : Mth.sin(age * (hot ? .36F : .14F)) * .18F + gait * .16F;
            bend = Mth.clamp(yaw, -36, 36) * Mth.DEG_TO_RAD;
            nod = sliding ? 0 : Mth.clamp(pitch, -22, 13) * Mth.DEG_TO_RAD;
            bite = hot ? .38F : .40F * Mth.sin(attackTime * Mth.PI);
        }

        @Override public void renderToBuffer(PoseStack pose, VertexConsumer out, int light, int overlay, int color) {
            pose.pushPose();
            pose.translate(0, (sliding ? 20.1F : 18.9F) / 16F, 0);
            draw(pose,out,fractured ? BROKEN : BODY,light,overlay,color,0,0,0,10,6,12);
            for (int i=-1; i<=1; i++) {
                pose.pushPose();
                pose.translate(0,-2.6F/16,i*3.7F/16);
                pose.mulPose(Axis.XP.rotation(sliding || hot ? -.96F : -.22F));
                draw(pose,out,RIDGE,light,overlay,color,0,-1.5F,0,2,3,3);
                pose.popPose();
            }
            pose.pushPose();
            pose.translate(0,-.6F/16,-5.2F/16);
            pose.mulPose(Axis.YP.rotation(bend));
            pose.mulPose(Axis.XP.rotation(nod));
            draw(pose,out,HEAD,light,overlay,color,0,.25F,-3,6,3,6);
            for (int sign=-1; sign<=1; sign+=2)
                draw(pose,out,EYE,light,overlay,color,sign*3.42F,-.35F,-3.8F,1,1,1);
            pose.translate(0,1.52F/16,-1F/16);
            pose.mulPose(Axis.XP.rotation(bite));
            draw(pose,out,JAW,light,overlay,color,0,.5F,-2.5F,5,1,5);
            pose.popPose();

            for (int side=-1; side<=1; side+=2) for (int end=-1; end<=1; end+=2) {
                pose.pushPose();
                // Rest on outspread elbows, then sweep the lower legs back for the slide.
                pose.translate(side*5.6F/16,(sliding ? .4F : .92F)/16,end*3.7F/16);
                float swing = gait * side * end * .45F;
                pose.mulPose(Axis.XP.rotation(sliding ? -.68F : swing));
                draw(pose,out,side < 0 ? HAUNCH.mirrorX() : HAUNCH,light,overlay,color,0,0,0,3,3,4);
                pose.translate(side*1.23F/16,(sliding ? 1.4F : .22F)/16,0);
                pose.mulPose(Axis.XP.rotation(sliding ? -.58F : -.5F*swing));
                draw(pose,out,LEG,light,overlay,color,0,1.5F,0,2,3,2);
                pose.translate(0,3F/16,0);
                pose.mulPose(Axis.XP.rotation(sliding ? 1.26F : -.5F*swing));
                draw(pose,out,PAW,light,overlay,color,0,.5F,-.8F,3,1,4);
                pose.popPose();
            }

            // Offset each pivot slightly inside the joint to cover a turn without scaling UVs.
            pose.translate(0,0,5.5F/16);
            pose.mulPose(Axis.YP.rotation(sway));
            draw(pose,out,ROOT,light,overlay,color,0,0,2.5F,6,4,5);
            pose.translate(0,0,4.5F/16);
            pose.mulPose(Axis.YP.rotation(sway * 1.3F));
            draw(pose,out,TIP,light,overlay,color,0,0,2.5F,4,3,5);
            pose.translate(0,0,4.5F/16);
            pose.mulPose(Axis.YP.rotation(sway * 1.15F));
            draw(pose,out,TAPER,light,overlay,color,0,0,3,3,2,6);
            pose.translate(0,.14F/16,5.68F/16);
            pose.mulPose(Axis.YP.rotation(sway * .85F));
            draw(pose,out,END,light,overlay,color,0,0,2.5F,2,2,5);
            pose.translate(0,0,4.72F/16);
            pose.mulPose(Axis.YP.rotation(sway * .57F));
            draw(pose,out,POINT,light,overlay,color,0,0,2.5F,1,1,5);
            pose.popPose();
        }
    }
}
