package dev.theancientsouls.check;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.theancientsouls.combat.CombatClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Vector3f;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Compare the actual item transform with the model's arm, including the half-pixel slim correction. */
final class MeleeGripCheck {
    static void verify(Minecraft mc, RemotePlayer actor, boolean slim, boolean offhand) {
        var model = new PlayerModel<RemotePlayer>(mc.getEntityModels().bakeLayer(
            slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim);
        model.rightArmPose = model.leftArmPose = HumanoidModel.ArmPose.ITEM;
        HumanoidArm arm = offhand ? actor.getMainArm().getOpposite() : actor.getMainArm();
        CombatClient.animate(actor, offhand ? 5 : 4); // THRUST at 1.75 of 7 ticks
        actor.tickCount++;
        float age = actor.tickCount + .75F;
        model.setupAnim(actor, 0, 0, age, 0, 0);
        var initial = new PoseStack();
        model.translateToHand(arm, initial);
        model.attackTime = .5F;
        model.setupAnim(actor, 0, 0, age, 0, 0);
        var repeated = new PoseStack();
        model.translateToHand(arm, repeated);
        expect(initial.last().pose().equals(repeated.last().pose(), .0001F), "vanilla swing applied twice");
        checkHand(model, arm, slim, 77);
        checkHand(model, arm.getOpposite(), slim, 0);
        var armor = new HumanoidModel<RemotePlayer>(mc.getEntityModels().bakeLayer(
            slim ? ModelLayers.PLAYER_SLIM_OUTER_ARMOR : ModelLayers.PLAYER_OUTER_ARMOR));
        model.copyPropertiesTo(armor);
        checkLayer(model.body, armor.body);
        checkLayer(model.body, model.jacket);
        checkLayer(model.rightArm, armor.rightArm);
        checkLayer(model.leftArm, armor.leftArm);

        // PlayerRenderer also uses this model to draw empty hands with an artificial age of zero.
        model.attackTime = 0;
        model.setupAnim(actor, 0, 0, 0, 0, 0);
        checkHand(model, arm, slim, 0);
        actor.tickCount += 6;
        model.setupAnim(actor, 0, 0, actor.tickCount, 0, 0);
        checkHand(model, arm, slim, 0);
    }

    private static void checkLayer(ModelPart joint, ModelPart layer) {
        var base = new PoseStack();
        var overlay = new PoseStack();
        joint.translateAndRotate(base);
        layer.translateAndRotate(overlay);
        expect(base.last().pose().equals(overlay.last().pose(), .0001F), "armor or jacket did not follow pose");
    }

    private static void checkHand(PlayerModel<?> model, HumanoidArm arm, boolean slim, float degrees) {
        boolean right = arm == HumanoidArm.RIGHT;
        var base = new PoseStack();
        if (slim) base.translate((right ? .5F : -.5F) / 16, 0, 0);
        (right ? model.rightArm : model.leftArm).translateAndRotate(base);
        var hand = new PoseStack();
        model.translateToHand(arm, hand);
        var grip = new Vector3f((right ? -1F : 1F) / 16, 10F / 16, -2F / 16);
        var expected = base.last().pose().transformPosition(new Vector3f(grip));
        expect(hand.last().pose().transformPosition(grip).distance(expected) < .0001F, "weapon slipped from hand");
        var up = new Vector3f(0, 1, 0).rotateX((float)Math.toRadians(degrees));
        var direction = hand.last().pose().transformDirection(new Vector3f(0, 1, 0));
        expect(direction.distance(base.last().pose().transformDirection(up)) < .0005F, "incorrect wrist " + arm);
    }
}
