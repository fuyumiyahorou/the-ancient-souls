package dev.theancientsouls.souls;

import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.workshop.WorkshopRules;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/** Maximum equipment grades for one immutable workshop rule set, computed only on a rule change. */
final class SkillCeilings {
    private record Cached(WeakReference<WorkshopRules> ref, int[] caps) {}
    private static final ArrayDeque<Cached> CACHE = new ArrayDeque<>();
    private static volatile Cached recent;

    private SkillCeilings() {}

    static int get(WorkshopRules rules, int index) {
        if (rules == null) return 0;
        Cached fast = recent;
        if (fast != null && fast.ref().refersTo(rules)) return fast.caps()[index];
        return lookup(rules, index);
    }

    private static synchronized int lookup(WorkshopRules rules, int index) {
        Cached found = null;
        for (Iterator<Cached> it = CACHE.iterator(); it.hasNext();) {
            Cached entry = it.next();
            if (entry.ref().refersTo(null)) it.remove();
            else if (entry.ref().refersTo(rules)) {
                found = entry;
            }
        }
        if (found == null) {
            int[] caps = calculate(rules);
            // Registration may not have produced template options yet. Do not cache that preview.
            if (caps != null) {
                found = new Cached(new WeakReference<>(rules), caps);
                CACHE.addFirst(found);
            }
        }
        if (found == null) return 0;
        recent = found;
        return found.caps()[index];
    }

    private static ItemStack best(WorkshopRules rules, List<ItemStack> options) {
        ItemStack best = ItemStack.EMPTY;
        int grade = Integer.MIN_VALUE;
        for (ItemStack option : options) {
            if (option.isEmpty()) continue;
            var material = rules.materials().get(PartGrades.key(option));
            if (material != null && material.level() > grade) {
                best = option;
                grade = material.level();
            }
        }
        return best;
    }

    private static int[] calculate(WorkshopRules rules) {
        // Recovery is a passive perk row; only the first eight IDs are buyable skills.
        int[] result = new int[8];
        for (EquipmentTemplate type : EquipmentTemplate.values()) {
            if (type.storage()) continue; // Storage slots consume raw materials without a skill requirement.
            var stored = new ArrayList<ItemStack>(type.size());
            for (int i = 0; i < type.size(); i++) stored.add(ItemStack.EMPTY);
            for (int column = 0; column < type.size(); column++) {
                ItemStack part = best(rules, type.options(column));
                if (part.isEmpty()) return null;
                stored.set(type.storageIndex(column), part);
            }
            int grade = PartGrades.level(rules, stored);
            if (grade <= 0) return null;
            include(result, type.coreTemplate(), grade);
        }
        // Existing three-piece swords omit the guard. They still have their own weight rule.
        var sword = EquipmentTemplate.SWORD;
        ItemStack blade = best(rules, sword.options(0));
        ItemStack grip = best(rules, sword.options(1));
        ItemStack tie = best(rules, sword.options(3));
        if (blade.isEmpty() || grip.isEmpty() || tie.isEmpty()) return null;
        int legacy = PartGrades.level(rules, List.of(blade, grip, tie));
        if (legacy <= 0) return null;
        include(result, sword, legacy);
        return result;
    }

    private static void include(int[] caps, EquipmentTemplate type, int grade) {
        switch (type) {
            case SWORD, SPEAR, DAGGER, TRIDENT, MACE -> raise(caps, "attack", grade);
            case DOUBLE_AXE -> {
                raise(caps, "attack", grade);
                raise(caps, "gathering", Math.ceilDiv(3 * grade, 4));
                raise(caps, "agility", Math.ceilDiv(grade, 2));
            }
            case AXE -> {
                raise(caps, "attack", grade);
                raise(caps, "gathering", grade);
            }
            case PICKAXE, SHOVEL -> raise(caps, "mining", grade);
            case HOE -> raise(caps, "farming", grade);
            case HELMET, CHESTPLATE, LEGGINGS, BOOTS, SHIELD -> raise(caps, "defense", grade);
            case BOW, CROSSBOW -> raise(caps, "agility", grade);
            case FISHING_ROD, SHEARS, BRUSH, FLINT_AND_STEEL -> raise(caps, "gathering", grade);
        }
    }

    private static void raise(int[] caps, String skill, int grade) {
        int index = Souls.IDS.indexOf(skill);
        caps[index] = Math.max(caps[index], grade);
    }
}
