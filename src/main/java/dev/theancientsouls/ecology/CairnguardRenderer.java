package dev.theancientsouls.ecology;

import net.minecraft.client.model.SkeletonModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.SkeletonRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class CairnguardRenderer {
    private CairnguardRenderer() {}

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Cairnguard.TYPE.get(), context -> new SkeletonRenderer<Cairnguard>(context,
            ModelLayers.SKELETON_INNER_ARMOR, ModelLayers.SKELETON_OUTER_ARMOR,
            new SkeletonModel<Cairnguard>(context.bakeLayer(ModelLayers.SKELETON)) {
                @Override public void setupAnim(Cairnguard guard, float stride, float speed, float age, float yaw, float pitch) {
                    super.setupAnim(guard, stride, speed, age, yaw, pitch);
                    // SkeletonModel normally swings both hands at once. Keep the off hand over the ribs.
                    boolean left = guard.getMainArm() == HumanoidArm.RIGHT;
                    var arm = left ? leftArm : rightArm;
                    if (!guard.isUsingItem() || guard.getUsedItemHand() != InteractionHand.OFF_HAND) {
                        if (!guard.getOffhandItem().isEmpty()) arm.xRot = -.70F + arm.xRot * .2F;
                        return;
                    }
                    arm.xRot = -1.18F;
                    arm.yRot = (left ? .48F : -.48F) + head.yRot;
                    arm.zRot = 0;
                }
            }));
    }
}
