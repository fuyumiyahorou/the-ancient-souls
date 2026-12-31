package dev.theancientsouls.equipment;

import dev.theancientsouls.materials.Materials;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Shape controls sockets. The underlying material controls grade, rune grid and repair cost. */
final class WeaponGrip extends Item {
    private static final Map<String, DeferredItem<WeaponGrip>> ITEMS = new LinkedHashMap<>();
    final String shape;
    final String material;
    final int uses;
    final int weight;
    final float damage;
    final double extension;
    final boolean rime;
    final boolean censer;

    private WeaponGrip(String shape, String material, int uses) {
        super(new Item.Properties().durability(uses).setNoRepair());
        this.shape = shape;
        // The gemstone is inlaid into steel. Keep the steel grid, grade and maintenance stock.
        rime = material.equals("rime");
        censer = material.equals("censer");
        this.material = rime || censer ? "steel" : material;
        this.uses = uses;
        // Relative to a wooden haft. A longer steel shaft trades recovery and stamina for leverage.
        switch (material) {
            case "stick" -> { weight = 0; damage = 0; extension = 0; }
            case "bone" -> { weight = 1; damage = .5f; extension = -.125; }
            case "steel" -> { weight = 3; damage = 1; extension = .25; }
            case "frost_iron" -> { weight = 2; damage = .75f; extension = .375; }
            case "rime" -> { weight = 4; damage = .5f; extension = .5; }
            case "censer" -> { weight = 2; damage = .25f; extension = 0; }
            case "ember_steel" -> { weight = 3; damage = .75f; extension = .125; }
            default -> throw new IllegalArgumentException(material);
        }
    }

    static void register(DeferredRegister.Items items) {
        for (String shape : List.of("long_shaft", "short_grip", "grip")) {
            for (String material : List.of("stick", "bone", "steel", "frost_iron")) {
                if (shape.equals("grip") && (material.equals("stick") || material.equals("bone"))) continue;
                String id = (material.equals("stick") ? "" : material + "_") + shape;
                int uses = switch (material) {
                    case "stick" -> 240;
                    case "bone" -> 480;
                    case "steel" -> 550;
                    default -> 640;
                };
                ITEMS.put(id, items.register(id, () -> new WeaponGrip(shape, material, uses)));
            }
        }
        ITEMS.put("rime_long_shaft", items.register("rime_long_shaft", () -> new WeaponGrip("long_shaft", "rime", 450)));
        ITEMS.put("censer_short_grip", items.register("censer_short_grip", () -> new WeaponGrip("short_grip", "censer", 380)));
        ITEMS.put("brand_long_shaft", items.register("brand_long_shaft", () -> new WeaponGrip("long_shaft", "ember_steel", 560)));
    }

    static ItemStack create(String id) { return ITEMS.get(id).toStack(); }
    static List<ItemStack> all() { return ITEMS.values().stream().map(item -> item.toStack()).toList(); }

    private static String shape(EquipmentTemplate template) {
        return switch (template) {
            case SPEAR -> "long_shaft";
            case DAGGER -> "short_grip";
            default -> "grip";
        };
    }

    static boolean fits(EquipmentTemplate template, ItemStack item) {
        String expected = shape(template);
        return item.getItem() instanceof WeaponGrip grip ? grip.shape.equals(expected)
            : expected.equals("grip") && Equipment.isHandle(item);
    }

    static List<ItemStack> options(EquipmentTemplate template) {
        var options = new ArrayList<ItemStack>();
        if (shape(template).equals("grip")) {
            options.add(new ItemStack(Items.STICK));
            options.add(Materials.HARDWOOD.toStack());
            options.add(Materials.EBONY.toStack());
            options.add(new ItemStack(Items.BONE));
            options.add(new ItemStack(Items.BAMBOO));
            options.add(dev.theancientsouls.materials.Materials.HARD_HORN.toStack());
        }
        for (var item : all()) if (fits(template, item)) options.add(item);
        return List.copyOf(options);
    }

    Item supply() {
        return switch (material) {
            case "stick" -> Items.STICK;
            case "bone" -> Items.BONE;
            default -> Honing.materialSupply(material);
        };
    }

    @Override public boolean canGrindstoneRepair(ItemStack stack) { return false; }
}
