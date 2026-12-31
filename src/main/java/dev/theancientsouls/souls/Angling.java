package dev.theancientsouls.souls;

import dev.theancientsouls.core.PlayerState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Server-side wait adjustment for a cast made with the modular fishing rod. */
public final class Angling {
    private static final ResourceLocation ROD = ResourceLocation.fromNamespaceAndPath(MOD_ID, "fitted_fishing_rod");
    private static final String CAST_SKILL = MOD_ID + ":angling_cast_skill";

    private Angling() {}

    public static boolean modularRod(ItemStack stack) {
        return !stack.isEmpty() && ROD.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /** Called only after FishingRodItem.use has successfully inserted its new hook. */
    public static void markCast(FishingHook hook, Player caster) {
        if (!hook.level().isClientSide() && !hook.isRemoved() && hook.getPlayerOwner() == caster) {
            hook.getPersistentData().putInt(CAST_SKILL, Math.clamp(PlayerState.skill(caster, "gathering"), 1, Souls.limit(false, Souls.IDS.indexOf("gathering"))));
        }
    }

    /** Return the pre-lure value expected by the vanilla field assignment. */
    public static int adjustRoll(FishingHook hook, int roll, int lureSpeed) {
        if (hook.level().isClientSide()) return roll;
        int castSkill = hook.getPersistentData().getInt(CAST_SKILL);
        if (castSkill < 1) return roll;
        return preLureWait(roll, lureSpeed, castSkill);
    }

    /** Scale the actual wait after Lure, then undo Lure for vanilla's final subtraction. */
    public static int preLureWait(int roll, int lureSpeed, int skill) {
        long vanilla = Math.max(1L, (long) roll - Math.max(0, lureSpeed));
        int reduction = SkillEffects.baitReduction(skill);
        long shortened = Math.max(1L, (vanilla * (100 - reduction) + 99) / 100);
        return (int) Math.min(Integer.MAX_VALUE, shortened + Math.max(0, lureSpeed));
    }
}
