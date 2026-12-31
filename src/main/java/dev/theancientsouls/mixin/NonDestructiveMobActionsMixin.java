package dev.theancientsouls.mixin;

import dev.theancientsouls.expedition.PressureCombat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Evoker;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin({Mob.class, Piglin.class, Evoker.EvokerWololoSpellGoal.class})
abstract class NonDestructiveMobActionsMixin {
    // Only these checks govern loot or sheep dye. Block actions still use the unscoped hook.
    @Redirect(method = {"aiStep", "wantsToPickUp", "canUse"}, at = @At(value = "INVOKE",
        target = "Lnet/neoforged/neoforge/event/EventHooks;canEntityGrief(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean ancient$nonDestructive(Level level, Entity actor) {
        return PressureCombat.nonDestructive(level, actor);
    }
}
