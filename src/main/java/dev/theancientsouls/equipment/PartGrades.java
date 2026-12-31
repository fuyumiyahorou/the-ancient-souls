package dev.theancientsouls.equipment;

import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Evaluate the saved parts against a single snapshot, independent of their remaining durability. */
public final class PartGrades {
    private PartGrades() {}

    public static String key(ItemStack part) {
        if (part.isEmpty()) return "";
        if (part.getItem() instanceof Equipment.Part head) return head.material.name();
        if (part.getItem() instanceof WeaponGrip grip) return grip.material;
        if (Fittings.isCore(part)) return Fittings.materialKey(part);
        if (part.is(dev.theancientsouls.traits.Linings.BASTION.get())) return "rock_shell";
        if (part.is(dev.theancientsouls.traits.Linings.CURRENT.get())) return "adaptive_lining";
        if (part.is(Items.LEATHER)) return "leather_binding";
        if (part.is(dev.theancientsouls.primitive.PrimitiveCraft.BARK_CORD.get())) return "plant_fiber";
        if (Equipment.isHandle(part) || Equipment.isBinding(part))
            return BuiltInRegistries.ITEM.getKey(part.getItem()).getPath();
        return "";
    }

    public static WorkshopRules.Material material(ItemStack part) {
        return Workshop.current().materials().get(key(part));
    }

    public static int grade(ItemStack part) {
        var material = material(part);
        return material == null ? 0 : material.level();
    }

    // Cache only the schema. Never retain the weights or levels from a previous data pack.
    private record Layout(String id, String[] slots) {}
    private static final EnumMap<EquipmentTemplate, Layout> LAYOUTS = new EnumMap<>(EquipmentTemplate.class);
    private static final Layout LEGACY = new Layout("legacy_sword", new String[]{"blade", "grip", "tie"});

    static {
        for (var template : EquipmentTemplate.values()) {
            if (template.storage()) continue;
            String id = template.coreTemplate().name().toLowerCase(Locale.ROOT);
            var slots = new String[template.size()];
            for (int i = 0; i < slots.length; i++) slots[template.storageIndex(i)] = template.roleKey(i);
            LAYOUTS.put(template, new Layout(id, slots));
        }
    }

    private static Layout layout(List<ItemStack> stored) {
        var template = EquipmentTemplate.forParts(stored);
        if (template == null || !template.acceptsStored(stored)) return null;
        return template == EquipmentTemplate.SWORD && stored.size() == 3 ? LEGACY : LAYOUTS.get(template);
    }

    /** An assembled item uses its persistent slot numbers, even for pre-guard swords. */
    public static int weight(List<ItemStack> stored, int storageIndex) {
        if (storageIndex < 0 || storageIndex >= stored.size()) return 0;
        var layout = layout(stored);
        return layout == null ? 0 : Workshop.current().weights().get(layout.id).get(layout.slots[storageIndex]);
    }

    /** An incomplete blueprint only has display columns. */
    public static int weight(EquipmentTemplate template, int column) {
        if (template == null || template.storage() || column < 0 || column >= template.size()) return 0;
        var layout = LAYOUTS.get(template);
        return Workshop.current().weights().get(layout.id).get(layout.slots[template.storageIndex(column)]);
    }

    public static int level(List<ItemStack> stored) {
        return level(Workshop.current(), stored);
    }

    public static int level(WorkshopRules rules, List<ItemStack> stored) {
        var layout = layout(stored);
        if (layout == null) return 0;
        var weights = rules.weights().get(layout.id);
        int total = 0;
        for (int slot = 0; slot < stored.size(); slot++) {
            var material = rules.materials().get(key(stored.get(slot)));
            if (material == null) return 0;
            total += material.level() * weights.get(layout.slots[slot]);
        }
        return Math.ceilDiv(total, 100);
    }
}
