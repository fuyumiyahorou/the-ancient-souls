package dev.theancientsouls.ecology;

import dev.theancientsouls.expedition.WorldPressure;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** GameTest can reopen a progressed world. Check both species stats and the live pressure bonus. */
final class EcologyTestsHealth {
    private EcologyTestsHealth() {}

    static void check(GameTestHelper test, Mob mob, int base) {
        var level = test.getLevel();
        double points = WorldPressure.points(level);
        double pressure = mob.isAddedToLevel() && level.getDifficulty() != Difficulty.PEACEFUL
                ? Math.floor(Math.clamp(points, 0, 100) * 10) / 1000 : 0;
        float expected = (float)(base * (1 + pressure * pressure));
        test.assertTrue(mob.getAttributeBaseValue(Attributes.MAX_HEALTH) == base && mob.getMaxHealth() == expected,
                "wrong species base or pressure bonus at " + points + " points, expected " + base + "/" + expected
                        + " got " + mob.getAttributeBaseValue(Attributes.MAX_HEALTH) + "/" + mob.getMaxHealth());
    }
}
