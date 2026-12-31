package dev.theancientsouls.clienthud;

import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.LocalArmor;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.trauma.Trauma;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.lang.ref.WeakReference;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** One owner sample for both the status page and HUD. Only armor can outlive a frame. */
final class VitalSnapshot {
    private static final EquipmentSlot[] SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static Protection cached;

    private static final class Protection {
        private final WeakReference<Player> owner;
        private final WorkshopRules rules;
        private final int defense;
        private final ItemStack[] worn = new ItemStack[SLOTS.length];
        private final LocalArmor.Contribution[] parts = new LocalArmor.Contribution[SLOTS.length];
        private final float armor, toughness;

        Protection(Player player, WorkshopRules rules, int defense) {
            this.owner = new WeakReference<>(player);
            this.rules = rules;
            this.defense = defense;
            double hundredths = 0, tough = 0;
            for (var slot : SLOTS) {
                var stack = player.getItemBySlot(slot);
                // Compare against a copy so wear and nested component changes on the same stack invalidate it.
                worn[slot.getIndex()] = stack.copy();
                var part = LocalArmor.describe(player, stack, slot);
                parts[slot.getIndex()] = part;
                hundredths += ((double) part.plate() + part.lining()) * part.efficiency();
                tough += part.toughness(); // LocalArmor already applied the wearer's efficiency.
            }
            armor = (float) (hundredths / 100);
            toughness = (float) tough;
        }

        boolean matches(Player player, WorkshopRules current, int level) {
            if (owner.get() != player || rules != current || defense != level) return false;
            for (var slot : SLOTS)
                if (!ItemStack.matches(worn[slot.getIndex()], player.getItemBySlot(slot))) return false;
            return true;
        }
    }

    private final Protection protection;
    private final float[] hp = new float[Trauma.count()];
    private final float[] max = new float[Trauma.count()];
    private final double health, maximum;
    private final float stamina, water, temperature, absorption;
    private final int food, oxygen, souls;
    private final boolean traceOxygen;

    static VitalSnapshot read(Player player) {
        int level = PlayerState.skill(player, "defense");
        var rules = Workshop.current();
        var armor = cached;
        if (armor == null || !armor.matches(player, rules, level))
            cached = armor = new Protection(player, rules, level);
        return new VitalSnapshot(player, armor);
    }

    private VitalSnapshot(Player player, Protection protection) {
        this.protection = protection;
        double current = 0, capacity = 0;
        for (int i = 0; i < hp.length; i++) {
            max[i] = Math.max(0, Trauma.max(player, i));
            float value = Trauma.hp(player, i);
            hp[i] = Float.isFinite(value) ? Math.clamp(value, 0f, max[i]) : 0f;
            current += hp[i];
            capacity += max[i];
        }
        health = current;
        maximum = capacity;
        absorption = Math.max(0, player.getAbsorptionAmount());
        stamina = Combat.stamina(player);
        food = Math.clamp(player.getFoodData().getFoodLevel(), 0, 20);
        water = Math.clamp(Survival.water(player), 0f, 20f);
        var vitals = PlayerState.vitals(player);
        temperature = vitals.contains("temperature") ? vitals.getFloat("temperature") : 37f;
        souls = PlayerState.souls(player);
        int air = player.getAirSupply(), full = player.getMaxAirSupply();
        // Integer division keeps partially depleted air below 100%, even with very large modded capacities.
        oxygen = full > 0 ? Math.clamp(100L * air / full, 0, 100) : 0;
        traceOxygen = full > 0 && air > 0 && oxygen == 0;
    }

    double health() { return health; }
    double maximum() { return maximum; }
    float hp(int i) { return hp[i]; }
    float max(int i) { return max[i]; }
    float armor() { return protection.armor; }
    float toughness() { return protection.toughness; }
    LocalArmor.Contribution contribution(EquipmentSlot slot) {
        if (slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR) throw new IllegalArgumentException(slot.name());
        return protection.parts[slot.getIndex()];
    }
    float absorption() { return absorption; }
    float stamina() { return stamina; }
    int food() { return food; }
    float water() { return water; }
    float temperature() { return temperature; }
    int souls() { return souls; }
    int oxygen() { return oxygen; }
    boolean traceOxygen() { return traceOxygen; }
}
