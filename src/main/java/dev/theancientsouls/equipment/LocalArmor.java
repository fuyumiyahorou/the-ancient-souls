package dev.theancientsouls.equipment;

import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.souls.SkillEffects;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Protection of a single worn piece, before Trauma distributes a hit over body regions. */
public final class LocalArmor {
    private LocalArmor() {}

    private static final Contribution NONE = new Contribution(0, 0, 100, false, false, 0, 0, false);

    /** Active defense points before the skill penalty, efficiency in percent, reduction as a fraction. */
    public record Contribution(int plate, int lining, int efficiency, boolean coreBroken, boolean liningBroken,
                               float toughness, float knockback, boolean shell) {
        public float reduction() {
            return reduction(5, false);
        }

        /** Keep the wearer's current set and upgrades when comparing the skill requirement. */
        public Contribution atFullSkill() {
            if (efficiency <= 0 || efficiency == 100) return this;
            return new Contribution(plate, lining, 100, coreBroken, liningBroken,
                    toughness / (efficiency / 100f), knockback, shell);
        }

        /** Local calibration of CombatRules. Keep the existing six percent per point up to a
         * five-point regional hit. Only the excess pressure penetrates the plate. */
        public float reduction(float regionalDamage, boolean impact) {
            float armor = (plate + lining + (shell && impact ? 1 : 0)) * 1.5f * (efficiency / 100f);
            if (armor <= 0) return 0;
            float pressure = Math.max(0, regionalDamage - 5);
            float divisor = CombatRules.BASE_ARMOR_TOUGHNESS + toughness / 4;
            float floor = Math.min(CombatRules.MAX_ARMOR, armor * CombatRules.MIN_ARMOR_RATIO);
            return Mth.clamp(armor - pressure / divisor, floor,
                    CombatRules.MAX_ARMOR) / CombatRules.ARMOR_PROTECTION_DIVIDER;
        }
    }

    public static float reduction(Player player, EquipmentSlot slot) {
        return describe(player, player.getItemBySlot(slot), slot).reduction();
    }

    /** Preview a stack without equipping it. Without a wearer, show its unpenalized protection. */
    public static Contribution describe(@Nullable Player player, ItemStack stack, EquipmentSlot slot) {
        if (slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR || stack.isEmpty()
                || !(stack.getItem() instanceof ArmorItem armor) || armor.getEquipmentSlot() != slot
                || BuiltInRegistries.ITEM.getKey(armor).getNamespace().equals("minecraft")) return NONE;

        int defense = Math.max(0, armor.getDefense());
        // External armor keeps its own plate value, with no modular skill or lining requirement.
        if (!Fittings.fitted(stack)) {
            return Equipment.inactive(stack) ? NONE : new Contribution(defense, 0, 100, false, false,
                armor.getToughness(), armor.getMaterial().value().knockbackResistance(), false);
        }
        // Reading through Equipment.parts also upgrades legacy plain bindings on detached copies.
        var parts = Equipment.parts(stack);
        if (parts.size() != 3) return new Contribution(0, 0, 100, true, false, 0, 0, false);
        var binding = parts.get(2);
        var piece = ArmorSets.piece(stack);
        boolean coreBroken = !piece.active();
        boolean liningBroken = Equipment.inactive(binding);
        int efficiency = player == null ? 100 : SkillEffects.armor(Fittings.deficit(player, stack, parts));
        float setToughness = player == null ? 0 : ArmorSets.localToughness(player, piece, slot);
        return new Contribution(coreBroken ? 0 : defense,
            coreBroken || liningBroken ? 0 : liningPoints(binding), efficiency, coreBroken, liningBroken,
            coreBroken ? 0 : (armor.getToughness() + piece.toughnessBonus() + setToughness
                    + .5f * Specialization.ARMOR.points(parts.getFirst())) * (efficiency / 100f),
            coreBroken ? 0 : armor.getMaterial().value().knockbackResistance() + piece.knockbackBonus(),
            !coreBroken && Fittings.materialKey(parts.getFirst()).equals("rock_shell"));
    }

    private static int liningPoints(ItemStack binding) {
        if (binding.is(Items.LEATHER) || binding.is(Materials.SINEW.get())) return 1;
        // The remaining lining materials are drake scales, aether crystals and guardian trophies.
        return Equipment.isLining(binding) ? 2 : 0;
    }
}
