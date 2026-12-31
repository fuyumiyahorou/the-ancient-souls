package dev.theancientsouls.ecology;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.WeakHashMap;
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

/** The shoulders, pelvis and neck share a moving spine. Planted feet join that rig in flight. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class RedcragDrakeRenderer extends EntityRenderer<RedcragDrake> {
    private static final MobCuboid.Skin CHEST = MobCuboid.skin("redcrag_drake/chest", "redcrag_drake/ribs",
        "redcrag_drake/mantle", "redcrag_drake/sternum");
    private static final MobCuboid.Skin HIP = MobCuboid.skin("redcrag_drake/rump", "redcrag_drake/flank",
        "redcrag_drake/saddle", "redcrag_drake/waist");
    private static final MobCuboid.Skin KEEL = MobCuboid.skin("redcrag_drake/gorget", "redcrag_drake/gorget_side",
        "redcrag_drake/gorget_rim");
    private static final MobCuboid.Skin BREAST = MobCuboid.skin("redcrag_drake/cuirass", "redcrag_drake/bronze_ribs",
        "redcrag_drake/breast");
    private static final MobCuboid.Skin VENT = MobCuboid.skin("redcrag_drake/vent_end", "redcrag_drake/vent_side",
        "redcrag_drake/vent");
    private static final MobCuboid.Skin SPINE = MobCuboid.skin("redcrag_drake/spine", "redcrag_drake/spine_side",
        "redcrag_drake/spine_cap");
    private static final MobCuboid.Skin TIP = MobCuboid.skin("redcrag_drake/basalt_tip", "redcrag_drake/basalt_tip",
        "redcrag_drake/basalt_cap");
    private static final MobCuboid.Skin DEEP_TIP = MobCuboid.skin("redcrag_drake/magma_tip", "redcrag_drake/magma_tip",
        "redcrag_drake/magma_cap");

    private final BlockModelShaper blocks;
    private final WeakHashMap<RedcragDrake, Animation> animations = new WeakHashMap<>();

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(RedcragDrake.TYPE.get(), RedcragDrakeRenderer::new);
    }

    private RedcragDrakeRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher().getBlockModelShaper();
        shadowRadius = 1.1F;
    }

    @Override public ResourceLocation getTextureLocation(RedcragDrake drake) { return InventoryMenu.BLOCK_ATLAS; }

    // A reversal starts at the interrupted pose. All times are entity ticks, including partial ticks.
    private static final class Blend {
        private float start, from, to, duration;

        float sample(boolean enabled, float age, int rise, int fall) {
            float target = enabled ? 1 : 0;
            if (duration == 0 || age < start) {
                from = to = target;
                duration = 1;
                start = age;
            } else if (target != to) {
                from = value(age);
                to = target;
                duration = enabled ? rise : fall;
                start = age;
            }
            return value(age);
        }

        private float value(float age) {
            float t = Mth.clamp((age - start) / duration, 0, 1);
            return Mth.lerp(t * t * (3 - 2 * t), from, to);
        }
    }

    record Flight(float amount, float dive, float turn, float beat) {}

    private static final class Animation {
        private static final Flight GROUNDED = new Flight(0, 0, 0, 0);
        final Blend breath = new Blend(), wings = new Blend(), tuck = new Blend();
        private int lastTick = -1;
        private float previousTurn, turn;

        Flight flight(RedcragDrake drake, float age, float tick) {
            boolean flying = drake.airborne() && drake.deathTime == 0;
            float amount = wings.sample(flying, age, 7, 5);
            float dive = tuck.sample(flying && drake.diving(), age, 5, 6);
            if (!flying && amount == 0) return GROUNDED;
            // Smooth the wrapped yaw rate once per tick, even with multiple render passes.
            if (lastTick != drake.tickCount) {
                float rate = Mth.wrapDegrees(drake.yBodyRot - drake.yBodyRotO);
                float target = flying ? Mth.clamp(rate / 10F, -1, 1) : 0;
                previousTurn = lastTick + 1 == drake.tickCount ? turn : 0;
                turn = Mth.lerp(.34F, previousTurn, target);
                lastTick = drake.tickCount;
            }
            // Keep a continuous stroke through the dive, with a quicker power stroke than recovery.
            float phase = age * .39F + (drake.getId() & 15) * .4F;
            float beat = phase + .2F * (1 - Mth.cos(phase));
            return new Flight(amount, dive, Mth.lerp(tick, previousTurn, turn), beat);
        }
    }

    @Override public void render(RedcragDrake drake, float yaw, float tick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        super.render(drake, yaw, tick, pose, buffers, light);
        if (drake.isInvisible()) return;
        if (!drake.isBaby()) {
            AdultDrakeRenderer.render(drake, yaw, tick, pose, buffers, light);
            return;
        }
        int overlay = LivingEntityRenderer.getOverlayCoords(drake, 0);
        var model = new MobCuboid(pose, buffers, blocks, light, overlay);
        var glow = new MobCuboid(pose, buffers, blocks, LightTexture.FULL_BRIGHT, overlay);
        float age = drake.tickCount + tick;
        float bodyYaw = Mth.rotLerp(tick, drake.yBodyRotO, drake.yBodyRot);
        float headYaw = Mth.rotLerp(tick, drake.yHeadRotO, drake.yHeadRot);
        // Body rotation lags behind quick turns in vanilla. Line up the open jaw with
        // the head, whose rotation was locked to the cone by the server.
        Animation animation = animations.computeIfAbsent(drake, ignored -> new Animation());
        float fire = animation.breath.sample(drake.breathing() && drake.deathTime == 0, age, 3, 6);
        Flight flight = animation.flight(drake, age, tick);
        float air = flight.amount();
        bodyYaw = Mth.rotLerp(fire, bodyYaw, headYaw);
        float look = Mth.clamp(Mth.wrapDegrees(bodyYaw - headYaw), -36, 36);
        float pitch = Mth.clamp(Mth.lerp(tick, drake.xRotO, drake.getXRot()), -18, 18);
        float phase = drake.walkAnimation.position(tick) * .62F;
        float stride = Mth.clamp(drake.walkAnimation.speed(tick) * 1.6F, 0, 1);
        float bite = Math.max(0, Mth.sin(drake.getAttackAnim(tick) * Mth.PI));
        float bob = (Mth.sin(age * .094F) * .18F + Mth.cos(phase * 2) * stride * .36F + fire * .1F) * (1 - air);
        boolean deep = drake.denWatcher();

        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-bodyYaw));
        float bank = flight.turn() * .26F * air;
        if (air > 0) {
            float lift = -Mth.cos(flight.beat() - .45F) * (1 - flight.dive());
            float tilt = air * Mth.lerp(flight.dive(), -.075F + lift * .035F, .46F);
            // +Z is forward. Rotate the entire skeleton about the rib cage, including the tucked feet.
            pose.translate(0, (15 + lift * air * 1.1F) / 16, 0);
            pose.mulPose(Axis.XP.rotation(tilt));
            pose.mulPose(Axis.ZP.rotation(bank));
            pose.translate(0, -15 / 16F, 0);
            pitch = Mth.lerp(air, pitch, pitch * .45F + 5);
        }
        RedcragLimbRenderer.render(pose, model, age, phase, stride, bob, deep, flight);
        pose.translate(0, bob / 16, 0);
        model.part(CHEST, 0, 15.375F, 5.5F, 16, 14, 15);
        model.part(HIP, 0, 14.75F, -7.5F, 14, 12, 14);
        model.part(BREAST, 0, 9, 5.5F, 12, 5, 14);
        model.part(VENT, 0, 8.75F, -7.25F, 10, 4, 13);
        model.part(KEEL, 0, 12.5F, 12.25F, 11, 7, 4);
        for (int i = 0; i < 5; i++) {
            pose.pushPose();
            // Sink the rear spines into the lower pelvis as the back narrows.
            float height = (i < 3 ? 22.5F : 20.75F) - i * .36F;
            pose.translate(0, height / 16, (9 - i * 4.8F) / 16);
            pose.mulPose(Axis.XP.rotation(-.43F - i * .06F));
            model.part(SPINE, 0, 1, 0, 3, 5, 4);
            (deep ? glow : model).part(deep ? DEEP_TIP : TIP, 0, 4, -.45F, 2, 3, 2);
            pose.popPose();
        }
        RedcragWingRenderer.render(pose, model, age, stride, Math.max(bite, fire), deep, flight);
        pose.translate(0, 17 / 16F, 11 / 16F);
        if (air > 0) pose.mulPose(Axis.ZP.rotation(-bank * .65F));
        RedcragHeadRenderer.render(pose, model, glow, age, look, pitch, bite, fire, deep);
        pose.popPose();
    }
}
