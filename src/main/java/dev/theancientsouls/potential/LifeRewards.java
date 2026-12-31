package dev.theancientsouls.potential;

import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

/** The caller supplies the stage locked at generation or before the effective boss kill. */
public final class LifeRewards {
    private LifeRewards() {}

    public static ItemStack roll(int stage, RandomSource random) {
        if (stage < 3) return ItemStack.EMPTY;
        int roll = random.nextInt(100);
        if (stage >= 5 && roll < 10) return Potential.HEART_FRAGMENT.toStack();
        if (roll < (stage >= 5 ? 35 : stage == 4 ? 20 : 12)) return Potential.ESSENCE.toStack();
        return ItemStack.EMPTY;
    }
}
