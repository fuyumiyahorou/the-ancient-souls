package dev.theancientsouls.equipment;

import static java.util.Map.entry;

import java.util.Map;
import java.util.function.ToIntFunction;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Derived solely from the four current slots. No persisted counters or entity modifiers. */
public final class ArmorSets {
    private ArmorSets() {}

    private static final Piece NONE = new Piece("", false, false, false);

    /** A core's identity is independent of socket materials, trim, name and mob affinity. */
    public enum GoldKind { PURE, ALLOY, ROYAL, OTHER }

    public static GoldKind goldKind(String core) {
        return switch(core) {
            case "gold" -> GoldKind.PURE;
            case "white_gold","red_gold","violet_gold","dark_gold" -> GoldKind.ALLOY;
            case "royal" -> GoldKind.ROYAL;
            default -> GoldKind.OTHER;
        };
    }

    /** Connector failure affects preservation alone. Plate weight survives until the core breaks. */
    public record Piece(String material, boolean heavy, boolean active, boolean frameActive) {
        public int dodgeDelta() {
            return !active ? 0 : heavy ? 1 : -1;
        }

        public float toughnessBonus() {
            return active && heavy ? 1 : 0;
        }

        public float knockbackBonus() {
            return active && heavy ? .025f : 0;
        }

        private int counts(String key) {
            return active && material.equals(key) ? 1 : 0;
        }
    }

    /** A preview identifies the plate even when it is broken. Never count a loose part as worn. */
    public static Piece piece(ItemStack stack) {
        if (!(stack.getItem() instanceof ArmorItem) || !Fittings.fitted(stack) || stack.getCount() != 1) return NONE;
        var parts = EquipmentEvents.installedParts(stack);
        if (parts.getSlots() != 3) return NONE;
        // Read without copying rune payloads, adding legacy durability or transferring trims.
        // Requiring three nonempty entries also rejects a missing frame shifting the lining left.
        var entries = parts.nonEmptyItems().iterator();
        if (!entries.hasNext()) return NONE;
        var core = entries.next();
        if (core.getCount() != 1 || !Fittings.matchesProduct(core, stack) || !entries.hasNext()) return NONE;
        var template = Fittings.template(core);
        var frame = entries.next();
        if (frame.getCount() != 1 || !template.accepts(1, frame) || !entries.hasNext()) return NONE;
        var lining = entries.next();
        if (lining.getCount() != 1 || !template.accepts(2, lining)) return NONE;
        boolean active = !Equipment.broken(stack) && !Equipment.inactive(core);
        boolean heavy = stack.getOrDefault(Equipment.HEAVY_PLATE.get(), legacyHeavy(frame));
        return new Piece(Fittings.materialKey(core), heavy, active, active && !Equipment.inactive(frame));
    }

    public static boolean legacyHeavy(ItemStack frame) {
        return !frame.is(Items.STICK) && !frame.is(Items.BAMBOO) && !frame.is(Items.BONE)
                && !frame.is(dev.theancientsouls.materials.Materials.HARDWOOD.get())
                && !frame.is(dev.theancientsouls.materials.Materials.EBONY.get());
    }

    private static Piece worn(Player player, EquipmentSlot slot) {
        var stack = player.getItemBySlot(slot);
        return stack.getItem() instanceof ArmorItem armor && armor.getEquipmentSlot() == slot ? piece(stack) : NONE;
    }

    /** Health and dodge are outfit-wide. Toughness applies only to matching, equipped plates. */
    public record Benefit(int life, int dodgeDelta, float toughness) {}
    private static final Benefit ZERO = new Benefit(0, 0, 0);

    private record SetRule(Benefit pair, Benefit full) {}
    private static SetRule agile(int pair, int full) {
        return new SetRule(new Benefit(pair, -1, 0), new Benefit(full, -2, 0));
    }
    private static SetRule sturdy(int pair, int full) {
        return new SetRule(new Benefit(pair, 0, .5f), new Benefit(full, 0, 1));
    }
    private static SetRule vital(int pair, int full) {
        return new SetRule(new Benefit(pair, 0, 0), new Benefit(full, 0, 0));
    }

    private static final SetRule SINGLE = new SetRule(ZERO, ZERO);

    /** This grouping describes the plate's set bonus only. Frame weight is independent. */
    private static final Map<String, SetRule> RULES = Map.ofEntries(
            entry("leather", agile(2, 4)),
            entry("regal", agile(6, 13)),
            entry("gold", agile(2, 5)),
            entry("chainmail", agile(2, 6)),
            entry("frost_iron", agile(3, 9)),
            entry("violet_steel", agile(3, 9)),
            entry("white_gold", agile(4, 11)),
            entry("violet_gold", agile(4, 11)),
            entry("bronze", sturdy(2, 6)),
            entry("rock_shell", sturdy(2, 6)),
            entry("steel", sturdy(3, 8)),
            entry("ember_steel", sturdy(3, 9)),
            entry("dark_steel", sturdy(3, 9)),
            entry("red_gold", sturdy(4, 11)),
            entry("dark_gold", sturdy(4, 11)),
            entry("copper", vital(2, 6)),
            entry("iron", vital(3, 8)),
            entry("diamond", vital(5, 11)),
            entry("netherite", vital(6, 13)),
            entry("turtle", SINGLE)); // Helmet only.

    private static SetRule rule(String material) {
        return RULES.getOrDefault(material, SINGLE);
    }

    public static Benefit benefit(String material, int pieces) {
        return switch (pieces) {
            case 2, 3 -> rule(material).pair();
            case 4 -> rule(material).full();
            default -> ZERO;
        };
    }

    public static int bonus(String material, int pieces) {
        return benefit(material, pieces).life();
    }

    static float localToughness(Player player, Piece plate, EquipmentSlot slot) {
        if (!plate.active() || rule(plate.material()).pair().toughness() == 0) return 0;
        var outfit = inspect(player);
        var current = switch (slot) {
            case HEAD -> outfit.head();
            case CHEST -> outfit.chest();
            case LEGS -> outfit.legs();
            case FEET -> outfit.feet();
            default -> NONE;
        };
        if (current.counts(plate.material()) == 0) return 0;
        return benefit(plate.material(), outfit.count(plate.material())).toughness();
    }

    /** The view contains values, not live stacks. A new observation sees same-tick repairs and swaps. */
    public record Snapshot(Piece head, Piece chest, Piece legs, Piece feet) {
        public int count(String material) {
            return head.counts(material) + chest.counts(material) + legs.counts(material) + feet.counts(material);
        }

        public int tier(String material) {
            int n = count(material);
            return n == 4 ? 4 : n >= 2 ? 2 : 0;
        }

        public int dodgeDelta() {
            return head.dodgeDelta() + chest.dodgeDelta() + legs.dodgeDelta() + feet.dodgeDelta()
                    + sum(Benefit::dodgeDelta);
        }

        public int total() { return sum(Benefit::life); }

        private int sum(ToIntFunction<Benefit> value) {
            // Each family contributes on its first active slot only, including two simultaneous pairs.
            int total = 0;
            if (head.active()) total += value.applyAsInt(benefit(head.material(), count(head.material())));
            if (chest.active() && head.counts(chest.material()) == 0)
                total += value.applyAsInt(benefit(chest.material(), count(chest.material())));
            if (legs.active() && head.counts(legs.material()) + chest.counts(legs.material()) == 0)
                total += value.applyAsInt(benefit(legs.material(), count(legs.material())));
            // A previously unseen family on boots alone cannot be a set.
            return total;
        }
    }

    public static Snapshot inspect(Player player) {
        return new Snapshot(worn(player, EquipmentSlot.HEAD), worn(player, EquipmentSlot.CHEST),
                worn(player, EquipmentSlot.LEGS), worn(player, EquipmentSlot.FEET));
    }

    /** Pool all sets before distributing remainders to head, chest, arms then legs. */
    public static int[] temporary(Player player) {
        int total = inspect(player).total();
        int[] result = new int[6];
        for (int i = 0; i < result.length; i++)
            result[i] = total / result.length + (i < total % result.length ? 1 : 0);
        return result;
    }
}
