package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.ecology.water.Predator;
import dev.theancientsouls.ecology.water.WaterPredators;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class WaterPredatorRenderer extends EntityRenderer<Predator> {
    private static final MobCuboid.Skin S_BODY=MobCuboid.skin(
            "reef_shark/body_front","reef_shark/body_side","reef_shark/body_back","reef_shark/body_belly");
    private static final MobCuboid.Skin S_HEAD=MobCuboid.skin(
            "reef_shark/head_front","reef_shark/head_side","reef_shark/head_back","reef_shark/head_belly");
    private static final MobCuboid.Skin S_NOSE=MobCuboid.skin(
            "reef_shark/nose_front","reef_shark/nose_side","reef_shark/nose_back","reef_shark/nose_belly");
    private static final MobCuboid.Skin S_JAW=MobCuboid.skin(
            "reef_shark/jaw_front","reef_shark/jaw_side","reef_shark/jaw_back","reef_shark/jaw_belly");
    private static final MobCuboid.Skin S_TRUNK=MobCuboid.skin(
            "reef_shark/trunk_front","reef_shark/trunk_side","reef_shark/trunk_back","reef_shark/trunk_belly");
    private static final MobCuboid.Skin S_STALK=MobCuboid.skin(
            "reef_shark/stalk_front","reef_shark/stalk_side","reef_shark/stalk_back","reef_shark/stalk_belly");
    private static final MobCuboid.Skin S_FORK=MobCuboid.skin(
            "reef_shark/fork_front","reef_shark/fork_side","reef_shark/fork_back","reef_shark/fork_belly");
    private static final MobCuboid.Skin S_TIP=MobCuboid.skin(
            "reef_shark/tip_front","reef_shark/tip_side","reef_shark/tip_back","reef_shark/tip_belly");
    private static final MobCuboid.Skin S_LOW=MobCuboid.skin(
            "reef_shark/low_front","reef_shark/low_side","reef_shark/low_back","reef_shark/low_belly");
    private static final MobCuboid.Skin S_DORSAL=MobCuboid.skin(
            "reef_shark/dorsal_front","reef_shark/dorsal_side","reef_shark/dorsal_back","reef_shark/dorsal_belly");
    private static final MobCuboid.Skin S_PEAK=MobCuboid.skin(
            "reef_shark/peak_front","reef_shark/peak_side","reef_shark/peak_back","reef_shark/peak_belly");
    private static final MobCuboid.Skin S_WING=MobCuboid.skin(
            "reef_shark/wing_front","reef_shark/wing_side","reef_shark/wing_back","reef_shark/wing_belly");
    private static final MobCuboid.Skin S_BLADE=MobCuboid.skin(
            "reef_shark/blade_front","reef_shark/blade_side","reef_shark/blade_back","reef_shark/blade_belly");
    private static final MobCuboid.Skin P_BODY=MobCuboid.skin(
            "river_piranha/body_front","river_piranha/body_side","river_piranha/body_back","river_piranha/body_belly");
    private static final MobCuboid.Skin P_HEAD=MobCuboid.skin(
            "river_piranha/head_front","river_piranha/head_side","river_piranha/head_back","river_piranha/head_belly");
    private static final MobCuboid.Skin P_NOSE=MobCuboid.skin(
            "river_piranha/nose_front","river_piranha/nose_side","river_piranha/nose_back","river_piranha/nose_belly");
    private static final MobCuboid.Skin P_JAW=MobCuboid.skin(
            "river_piranha/jaw_front","river_piranha/jaw_side","river_piranha/jaw_back","river_piranha/jaw_belly");
    private static final MobCuboid.Skin P_STALK=MobCuboid.skin(
            "river_piranha/stalk_front","river_piranha/stalk_side","river_piranha/stalk_back","river_piranha/stalk_belly");
    private static final MobCuboid.Skin P_FORK=MobCuboid.skin(
            "river_piranha/fork_front","river_piranha/fork_side","river_piranha/fork_back","river_piranha/fork_belly");
    private static final MobCuboid.Skin P_DORSAL=MobCuboid.skin(
            "river_piranha/dorsal_front","river_piranha/dorsal_side","river_piranha/dorsal_back","river_piranha/dorsal_belly");
    private static final MobCuboid.Skin P_WING=MobCuboid.skin(
            "river_piranha/wing_front","river_piranha/wing_side","river_piranha/wing_back","river_piranha/wing_belly");
    private final BlockModelShaper blocks;

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(WaterPredators.PIRANHA.get(),WaterPredatorRenderer::new);
        e.registerEntityRenderer(WaterPredators.SHARK.get(),WaterPredatorRenderer::new);
    }
    private WaterPredatorRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        blocks=ctx.getBlockRenderDispatcher().getBlockModelShaper();
    }
    @Override public ResourceLocation getTextureLocation(Predator mob) { return InventoryMenu.BLOCK_ATLAS; }
    @Override public void render(Predator mob,float yaw,float tick,PoseStack pose,MultiBufferSource buffers,int light) {
        super.render(mob,yaw,tick,pose,buffers,light);
        if (mob.isInvisible()) return;
        var model=new MobCuboid(pose,buffers,blocks,light,LivingEntityRenderer.getOverlayCoords(mob,0));
        float phase=(mob.tickCount+tick)*(mob.shark()?.28f:.48f)+(mob.getId()%16)*.36f;
        pose.pushPose();
        pose.translate(0,(mob.shark()?7:4)/16f,0);
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(tick,mob.yBodyRotO,mob.yBodyRot)));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(tick,mob.xRotO,mob.getXRot())));
        pose.mulPose(Axis.ZP.rotation(mob.deathTime>0?1.5f:!mob.isInWater() && mob.onGround()?1.25f:Mth.sin(phase)*.035f));
        if (mob.shark()) shark(model,pose,phase,mob.lunging());
        else piranha(model,pose,phase,mob.lunging());
        pose.popPose();
    }

    private static void shark(MobCuboid m,PoseStack pose,float phase,boolean bite) {
        m.part(S_BODY,0,0,0,11,11,14);
        m.part(S_HEAD,0,.35f,10.11f,9,7,7);
        m.part(S_NOSE,0,1.25f,15.29f,7,3,4);
        pose.pushPose();
        pose.translate(0,-2.5f/16,10.86f/16);
        pose.mulPose(Axis.XP.rotation(bite?.57f:.045f));
        m.part(S_JAW,0,0,2.86f,7,2,6);
        if (bite) for (int x=-3;x<=3;x+=2) m.part(Blocks.BONE_BLOCK,x*.92f,1.41f,5.18f,1,1,1);
        pose.popPose();
        for (int s=-1;s<=1;s+=2) {
            m.part(Blocks.BLACK_CONCRETE,s*4.46f,.8f,11.72f,1,1,1);
            m.part(Blocks.SEA_LANTERN,s*4.49f,.86f,12.68f,1,1,1);
            pose.pushPose();
            pose.translate(s*5.2f/16,-1.8f/16,3/16f);
            pose.mulPose(Axis.ZP.rotation(s*(-.24f+Mth.sin(phase)*.07f)));
            pose.mulPose(Axis.YP.rotation(s*.37f));
            m.part(s<0?S_WING.mirrorX():S_WING,s*3,0,0,6,2,5);
            m.part(s<0?S_BLADE.mirrorX():S_BLADE,s*7.45f,0,-1,3,1,4);
            pose.popPose();
        }
        m.part(S_DORSAL,0,8,-1,2,5,6);
        m.part(S_PEAK,0,12,-2.5f,2,3,3);
        pose.pushPose();
        pose.translate(0,0,-6.5f/16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(phase)*(bite?.25f:.16f)));
        m.part(S_TRUNK,0,0,-4.5f,7,7,9);
        pose.translate(0,0,-8.6f/16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(phase-.85f)*.31f));
        m.part(S_STALK,0,0,-3,4,4,6);
        pose.translate(0,0,-5.5f/16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(phase-1.45f)*.32f));
        m.part(S_FORK,0,2.5f,-2,2,6,4);
        m.part(S_TIP,0,7.5f,-3.5f,2,4,3);
        m.part(S_LOW,0,-3,-1.5f,2,5,3);
        pose.popPose();
    }

    private static void piranha(MobCuboid m,PoseStack pose,float phase,boolean bite) {
        m.part(P_BODY,0,0,0,5,7,7);
        m.part(P_HEAD,0,.4f,4.79f,4,4,3);
        m.part(P_NOSE,0,.28f,7.15f,3,2,2);
        pose.pushPose();
        pose.translate(0,-1.68f/16,5.27f/16);
        pose.mulPose(Axis.XP.rotation(bite?.54f:.08f));
        m.part(P_JAW,0,0,1.43f,3,2,3);
        if (bite) for (int s=-1;s<=1;s+=2) m.part(Blocks.BONE_BLOCK,s*.92f,1.39f,2.32f,1,1,1);
        pose.popPose();
        m.part(P_DORSAL,0,5,-.5f,1,3,4);
        for (int s=-1;s<=1;s+=2) {
            m.part(Blocks.BLACK_CONCRETE,s*2.07f,1.24f,5.42f,1,1,1);
            m.part(Blocks.ORANGE_CONCRETE,s*2.04f,1.25f,4.44f,1,1,1);
            pose.pushPose();
            pose.translate(s*2.43f/16,-.5f/16,.08);
            pose.mulPose(Axis.ZP.rotation(s*(Mth.sin(phase)*.27f-.2f)));
            m.part(s<0?P_WING.mirrorX():P_WING,s,0,0,2,1,3);
            pose.popPose();
        }
        pose.pushPose();
        pose.translate(0,0,-3.15f/16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(phase)*.37f));
        m.part(P_STALK,0,0,-1,3,3,2);
        pose.translate(0,0,-1.8f/16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(phase-.6f)*.38f));
        m.part(P_FORK,0,1.5f,-1.5f,1,3,3);
        m.part(P_FORK,0,-1.5f,-1.5f,1,3,3);
        pose.popPose();
    }
}
