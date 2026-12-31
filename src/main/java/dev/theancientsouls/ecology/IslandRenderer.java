package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.end.islands.StarSkate;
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
public final class IslandRenderer extends EntityRenderer<StarSkate> {
    private static final MobCuboid.Skin MANTLE=MobCuboid.skin("star_skate/mantle_front","star_skate/mantle_side",
            "star_skate/mantle_top","star_skate/mantle_belly");
    private static final MobCuboid.Skin SNOUT=MobCuboid.skin("star_skate/snout_front","star_skate/snout_side",
            "star_skate/snout_top","star_skate/snout_belly");
    private static final MobCuboid.Skin DISC=MobCuboid.skin("star_skate/disc_front","star_skate/disc_side",
            "star_skate/disc_top","star_skate/disc_belly");
    private static final MobCuboid.Skin TIP=MobCuboid.skin("star_skate/tip_front","star_skate/tip_side",
            "star_skate/tip_top","star_skate/tip_belly");
    private static final MobCuboid.Skin FIN=MobCuboid.skin("star_skate/fin_front","star_skate/fin_side",
            "star_skate/fin_top","star_skate/fin_belly");
    private static final MobCuboid.Skin SAIL=MobCuboid.skin("star_skate/sail_front","star_skate/sail_side",
            "star_skate/sail_top","star_skate/sail_belly");
    private static final MobCuboid.Skin HORN=MobCuboid.skin("star_skate/horn_front","star_skate/horn_side",
            "star_skate/horn_top","star_skate/horn_belly");
    private static final MobCuboid.Skin TAIL=MobCuboid.skin("star_skate/tail_front","star_skate/tail_side",
            "star_skate/tail_top","star_skate/tail_belly");
    private static final MobCuboid.Skin RIBBON=MobCuboid.skin("star_skate/ribbon_front","star_skate/ribbon_side",
            "star_skate/ribbon_top","star_skate/ribbon_belly");
    private static final MobCuboid.Skin FLARE=MobCuboid.skin("star_skate/flare_front","star_skate/flare_side",
            "star_skate/flare_top","star_skate/flare_belly");
    private static final MobCuboid.Skin CREST=MobCuboid.skin("star_skate/crest_front","star_skate/crest_side",
            "star_skate/crest_top","star_skate/crest_belly");

    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(StarSkate.TYPE.get(),IslandRenderer::new);
    }

    private IslandRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks=context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=.45f;
    }

    @Override public ResourceLocation getTextureLocation(StarSkate skate) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(StarSkate skate,float yaw,float tick,PoseStack pose,
                                 MultiBufferSource buffers,int light) {
        super.render(skate,yaw,tick,pose,buffers,light);
        if (skate.isInvisible()) return;
        var skin=new MobCuboid(pose,buffers,blocks,light,LivingEntityRenderer.getOverlayCoords(skate,0));
        float age=(skate.tickCount+tick)*.20f;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(tick,skate.yBodyRotO,skate.yBodyRot)));
        pose.translate(0,4.5/16,0);
        pose.mulPose(Axis.XP.rotation((float)Mth.clamp(-skate.getDeltaMovement().y*1.8,-.36,.36)));
        if (skate.deathTime>0) pose.mulPose(Axis.ZP.rotationDegrees(90*Math.min(1,(skate.deathTime+tick)/12)));
        skin.part(MANTLE,0,0,0,10,5,11);
        skin.part(CREST,0,3,-.5f,2,1,7);
        skin.part(SNOUT,0,-.25f,6.65f,7,3,3);
        for (int s=-1;s<=1;s+=2) {
            skin.part(Blocks.YELLOW_CONCRETE,s*2.5f,.8f,8.4f,1,1,1);
            skin.part(s<0?HORN.mirrorX():HORN,s*2.45f,-.75f,9.4f,2,1,3);
            pose.pushPose();
            pose.translate(s*4.75f/16,0,.25f/16);
            pose.mulPose(Axis.ZP.rotation(s*Mth.sin(age)*.16f));
            skin.part(s<0?DISC.mirrorX():DISC,s*2f,0,0,4,3,11);
            pose.translate(s*3.75f/16,0,-.5f/16);
            pose.mulPose(Axis.ZP.rotation(s*Mth.sin(age-.5f)*.24f));
            skin.part(s<0?FIN.mirrorX():FIN,s*2f,0,0,4,2,9);
            pose.translate(s*3.75f/16,0,-.75f/16);
            pose.mulPose(Axis.ZP.rotation(s*Mth.sin(age-1)*.35f));
            skin.part(s<0?SAIL.mirrorX():SAIL,s*1.5f,0,0,3,1,6);
            pose.translate(s*3f/16,0,-.75f/16);
            pose.mulPose(Axis.ZP.rotation(s*Mth.sin(age-1.5f)*.22f));
            skin.part(s<0?TIP.mirrorX():TIP,s,0,0,2,1,3);
            pose.popPose();
        }
        pose.translate(0,0,-5.5f/16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(age*.7f)*.2f));
        skin.part(TAIL,0,0,-2.5f,3,3,5);
        pose.translate(0,0,-5f/16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(age*.7f-1)*.36f));
        pose.mulPose(Axis.XP.rotation(Mth.cos(age)*.19f));
        skin.part(RIBBON,0,0,-3,2,2,6);
        pose.translate(0,0,-5.75f/16);
        pose.mulPose(Axis.YP.rotation(Mth.sin(age*.7f-2)*.42f));
        skin.part(FLARE,0,0,-3,1,1,6);
        pose.popPose();
    }
}
