package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.theancientsouls.end.devourer.AstralDevourer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID,value=Dist.CLIENT)
public final class DevourerRenderer extends EntityRenderer<AstralDevourer> {
    private static MobCuboid.Skin plates(String name) {
        String stem="astral_devourer/"+name+"_";
        return MobCuboid.skin(stem+"face",stem+"side",stem+"top",stem+"bottom");
    }

    private static final MobCuboid.Skin SHELL=plates("shell"), JOINT=plates("joint"), SKULL=plates("skull"),
            JAW=plates("jaw"), EYE=plates("eye"), FANG=plates("fang"), BLADE=plates("blade"),
            RIDGE=plates("ridge"), TAIL=plates("tail"), SPIKE=plates("spike"), CORE=plates("core");
    private final BlockModelShaper blocks;

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(AstralDevourer.TYPE.get(),DevourerRenderer::new);
    }

    private DevourerRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks=context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius=0;
    }

    @Override public ResourceLocation getTextureLocation(AstralDevourer mob) { return InventoryMenu.BLOCK_ATLAS; }

    @Override public void render(AstralDevourer mob,float yaw,float partial,PoseStack pose,
                                 MultiBufferSource buffers,int light) {
        super.render(mob,yaw,partial,pose,buffers,light);
        if (mob.isInvisible()) return;
        int overlay=LivingEntityRenderer.getOverlayCoords(mob,0);
        var body=new MobCuboid(pose,buffers,blocks,light,overlay);
        var glow=new MobCuboid(pose,buffers,blocks,LightTexture.FULL_BRIGHT,overlay);
        float time=mob.tickCount+partial;
        float pulse=Mth.sin(.20f*time+.51f*mob.getId());
        pose.pushPose();
        pose.translate(0,9/16f,0);
        pose.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial,mob.yRotO,mob.getYRot())));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.rotLerp(partial,mob.xRotO,mob.getXRot())));
        pose.mulPose(Axis.ZP.rotation(pulse*.06f));
        // Recessed collars overlap the neighbouring shell even during tight turns.
        if (!mob.head()) body.part(JOINT,0,0,6,11,10,7);
        if (mob.head()) {
            float gape=mob.cast()==0?.10f+pulse*.08f:.48f+.07f*Mth.sin(time*.53f);
            body.part(SKULL,0,1.6f,0,14,11,14);
            glow.part(CORE,0,-2,7.3f,6,5,2);
            for (int side=-1;side<=1;side+=2) {
                // Each jaw rotates from its hinge, carrying the hooked teeth with it.
                pose.pushPose();
                pose.translate(0,side*2/16f,4/16f);
                pose.mulPose(Axis.XP.rotation(-side*gape));
                body.part(JAW,0,side*1.75f,4.5f,11,4,10);
                for (int sign=-1;sign<=1;sign+=2) body.part(FANG,sign*3.45f,-side*.85f,side==1?7.8f:5,2,3,2);
                pose.popPose();
                pose.pushPose();
                pose.translate(side*5.15f/16,4.9f/16,6.85f/16);
                pose.mulPose(Axis.YP.rotation(side*.48f));
                pose.mulPose(Axis.ZP.rotation(side*.29f));
                glow.part(EYE,0,0,.38f,4,2,2);
                pose.popPose();
                pose.pushPose();
                pose.translate(side*5/16f,6/16f,0);
                pose.mulPose(Axis.ZP.rotation(-side*.36f));
                pose.mulPose(Axis.XP.rotation(-.57f));
                body.part(SPIKE,0,2,-2,3,7,4);
                pose.popPose();
            }
        } else if (mob.tail()) {
            body.part(TAIL,0,0,1,12,11,13);
            pose.pushPose();
            pose.translate(0,0,-4/16f);
            pose.mulPose(Axis.YP.rotation(.18f*pulse));
            pose.mulPose(Axis.XP.rotation(-1.36f));
            body.part(SPIKE,0,3,0,3,7,4);
            pose.popPose();
        } else {
            body.part(SHELL,0,0,0,15,14,13);
            body.part(RIDGE,0,7,0,5,3,11);
        }
        for (int side=-1;side<=1;side+=2) {
            pose.pushPose();
            pose.translate(side*(mob.tail()?5:7)/16f,1/16f,0);
            pose.mulPose(Axis.ZP.rotation(side*(pulse*.19f+.18f)));
            pose.mulPose(Axis.YP.rotation(side*(mob.tail()?.8f:.44f)));
            body.part(BLADE,side*(mob.head()?1.6f:2),0,-2,6,3,10);
            pose.popPose();
        }
        pose.popPose();
    }
}
