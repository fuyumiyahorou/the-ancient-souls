package dev.theancientsouls.souls;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.equipment.Equipment;
import net.minecraft.world.item.ItemStack;

/** Percentages and capacities shared by the owning mechanic and the sleep preview. */
public final class SkillEffects {
    private SkillEffects() {}

    private static int steps(int level, int cap) {
        return Math.clamp(level, 1, cap) - 1;
    }

    public static int batchLimit(int skill) { return 8 + steps(skill, 11); }
    public static int dodgeCooldown(int skill) { return 14 - steps(skill, 13) / 3; }
    public static int baitReduction(int skill) { return 2 * steps(skill, 21); }
    public static int skinChance(int skill, int perk) {
        return steps(skill, 21) + Math.clamp(perk, 0, 10) * 5;
    }
    public static int growthChance(int skill) { return 2 * steps(skill, 20); }
    public static int recoveryDiscount(int skill) { return 5 * steps(skill, 11); }
    public static int loadLimit(int skill) { return 36 + 6 * steps(skill, 21); }
    public static int repairPercent(int skill, int perk) { return 50 + steps(skill,11)*2 + Math.clamp(perk,0,10)*3; }
    public static int brewTicks(int skill, int perk) { return steps(skill,11) + Math.clamp(perk,0,10); }

    public static int penalty(int gap) { return Math.clamp(gap,0,10); }
    private static final int MIN_OUTPUT = 25;
    public static int damage(int gap) { return Math.max(MIN_OUTPUT, 100 - 10 * penalty(gap)); }
    public static int attackSpeed(int gap) { return 100 - 6 * penalty(gap); }
    public static int mining(int gap) { return Math.max(MIN_OUTPUT, 100 - 12 * penalty(gap)); }
    public static int armor(int gap) { return 100 - 8 * penalty(gap); }
    public static int blockCost(int gap) { return 100 + 10 * penalty(gap); }
    public static int heavyCost(int gap) { return heavyCost(Rules.server(), gap); }
    public static int heavyCost(Rules rules, int gap, ItemStack weapon) {
        return Math.min(100, heavyCost(rules, gap) + Equipment.gripWeight(weapon));
    }
    public static int heavyCost(Rules rules, int gap) {
        return Math.min(100, Math.ceilDiv(rules.heavyCost() * (100 + 10 * penalty(gap)), 100));
    }
}
