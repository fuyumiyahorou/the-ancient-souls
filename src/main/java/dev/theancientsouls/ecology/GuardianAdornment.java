package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.theancientsouls.bosses.GuardianIdentity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.BlazeModel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.PhantomModel;
import net.minecraft.client.model.SkeletonModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Attach to the live vanilla models. AddLayers supplies fresh renderers on resource reload. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class GuardianAdornment {
    enum Part {
        HEAD, BODY, LEFT_ARM, RIGHT_ARM, LEFT_LEG, RIGHT_LEG, TAIL_BASE, TAIL_TIP,
        LEFT_WING_BASE, LEFT_WING_TIP, RIGHT_WING_BASE, RIGHT_WING_TIP
    }

    private GuardianAdornment() {}

    @SubscribeEvent
    public static void addLayers(EntityRenderersEvent.AddLayers event) {
        attach(event, EntityType.STRAY);
        attach(event, EntityType.BLAZE);
        attach(event, EntityType.PHANTOM);
    }

    private static <T extends Mob> void attach(EntityRenderersEvent.AddLayers event, EntityType<T> type) {
        EntityRenderer<T> renderer = event.getRenderer(type);
        if (renderer instanceof LivingEntityRenderer<T, ?> living) add(living);
    }

    private static <T extends Mob, M extends EntityModel<T>> void add(LivingEntityRenderer<T, M> renderer) {
        renderer.addLayer(new RenderLayer<T, M>(renderer) {
            @Override public void render(PoseStack pose, MultiBufferSource buffers, int light, T mob,
                                         float stride, float speed, float tick, float age, float yaw, float pitch) {
                if (mob.isInvisible() || !GuardianIdentity.isGuardian(mob)) return;
                var out = buffers.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
                drawParts(getParentModel(), pose, out, light, LivingEntityRenderer.getOverlayCoords(mob, 0),
                    age, modelScale(mob));
            }
        });
    }

    private static float modelScale(Mob mob) {
        // LivingEntityRenderer applies the attribute scale, then PhantomRenderer adds its size factor.
        return mob.getScale() * (mob instanceof Phantom phantom ? 1F + .15F * phantom.getPhantomSize() : 1F);
    }

    /**
     * Geometry-only entry for pixel checks on an identity pose and a detached specimen.
     * Eligibility belongs to the live layer. Bake a private model here so checking an animation
     * never changes the shared renderer, the entity, or another mob's pose.
     */
    public static void draw(Mob mob, PoseStack pose, VertexConsumer out, int light, int overlay, float age) {
        var models = Minecraft.getInstance().getEntityModels();
        EntityModel<?> model;
        if (mob instanceof Stray stray) {
            model = animate(new SkeletonModel<Stray>(models.bakeLayer(ModelLayers.STRAY)), stray, age);
        } else if (mob instanceof Blaze blaze) {
            model = animate(new BlazeModel<Blaze>(models.bakeLayer(ModelLayers.BLAZE)), blaze, age);
        } else if (mob instanceof Phantom phantom) {
            model = animate(new PhantomModel<Phantom>(models.bakeLayer(ModelLayers.PHANTOM)), phantom, age);
        } else return;
        float scale = modelScale(mob);
        pose.pushPose();
        pose.scale(-scale, -scale, scale);
        drawParts(model, pose, out, light, overlay, age, scale);
        pose.popPose();
    }

    private static <T extends Mob> EntityModel<T> animate(EntityModel<T> model, T mob, float age) {
        float tick = Mth.clamp(age - mob.tickCount, 0, 1);
        float stride = mob.walkAnimation.position(tick);
        float speed = mob.walkAnimation.speed(tick);
        model.attackTime = mob.getAttackAnim(tick);
        model.young = mob.isBaby();
        model.prepareMobModel(mob, stride, speed, tick);
        model.setupAnim(mob, stride, speed, age, Mth.wrapDegrees(mob.yHeadRot - mob.yBodyRot), mob.getXRot());
        return model;
    }

    @FunctionalInterface
    private interface Ornament {
        void draw(Part part, PoseStack pose, VertexConsumer out, int light, int overlay, float age);
    }

    private record Frame(PoseStack pose, VertexConsumer out, int light, int overlay, float age,
                         float inverseScale, Ornament ornament) {
        void part(Part part, ModelPart joint) {
            if (!joint.visible) return;
            pose.pushPose();
            joint.translateAndRotate(pose);
            // All ancestor offsets must retain their scaled distances. Cancel scale only at the mount.
            if (inverseScale != 1F) pose.scale(inverseScale, inverseScale, inverseScale);
            ornament.draw(part, pose, out, light, overlay, age);
            pose.popPose();
        }

        void segment(ModelPart base, Part basePart, String tipName, Part tipPart) {
            if (!base.visible) return;
            part(basePart, base);
            // Carry the vanilla parent transform, including its scale, to the moving hinge.
            pose.pushPose();
            base.translateAndRotate(pose);
            part(tipPart, base.getChild(tipName));
            pose.popPose();
        }
    }

    private static void drawParts(EntityModel<?> model, PoseStack pose, VertexConsumer out,
                                  int light, int overlay, float age, float scale) {
        if (model instanceof SkeletonModel<?> skeleton) {
            var frame = new Frame(pose, out, light, overlay, age, 1F / scale, IskarRenderer::draw);
            frame.part(Part.HEAD, skeleton.head);
            frame.part(Part.BODY, skeleton.body);
            frame.part(Part.LEFT_ARM, skeleton.leftArm);
            frame.part(Part.RIGHT_ARM, skeleton.rightArm);
            frame.part(Part.LEFT_LEG, skeleton.leftLeg);
            frame.part(Part.RIGHT_LEG, skeleton.rightLeg);
        } else if (model instanceof BlazeModel<?> blaze && blaze.root().visible) {
            var frame = new Frame(pose, out, light, overlay, age, 1F / scale, VolkarRenderer::draw);
            frame.part(Part.BODY, blaze.root());
            pose.pushPose();
            blaze.root().translateAndRotate(pose);
            frame.part(Part.HEAD, blaze.root().getChild("head"));
            pose.popPose();
        } else if (model instanceof PhantomModel<?> phantom && phantom.root().visible) {
            var body = phantom.root().getChild("body");
            if (!body.visible) return;
            var frame = new Frame(pose, out, light, overlay, age, 1F / scale, CelosRenderer::draw);
            pose.pushPose();
            phantom.root().translateAndRotate(pose);
            frame.part(Part.BODY, body);
            body.translateAndRotate(pose);
            frame.part(Part.HEAD, body.getChild("head"));
            frame.segment(body.getChild("left_wing_base"), Part.LEFT_WING_BASE, "left_wing_tip", Part.LEFT_WING_TIP);
            frame.segment(body.getChild("right_wing_base"), Part.RIGHT_WING_BASE, "right_wing_tip", Part.RIGHT_WING_TIP);
            frame.segment(body.getChild("tail_base"), Part.TAIL_BASE, "tail_tip", Part.TAIL_TIP);
            pose.popPose();
        }
    }
}
