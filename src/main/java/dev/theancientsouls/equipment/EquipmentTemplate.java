package dev.theancientsouls.equipment;

import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.traits.Linings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * One set of blueprints for the assembly table and recipe viewers. Columns are in
 * presentation order. The saved component keeps its original head/grip/binding
 * indices, with a guard or a second axe head appended at index three.
 */
public enum EquipmentTemplate {
    SWORD("blade","grip","guard","tie"),
    AXE("axe","grip","tie"),
    DOUBLE_AXE("primary","secondary","grip","tie"),
    PICKAXE("pick","grip","tie"),
    SHOVEL("shovel","grip","tie"),
    HOE("hoe","grip","tie"),
    HELMET("helmet","frame","lining"),
    CHESTPLATE("chestplate","frame","lining"),
    LEGGINGS("leggings","frame","lining"),
    BOOTS("boots","frame","lining"),
    BOW("bow","grip","string"),
    CROSSBOW("crossbow","grip","string"),
    SHIELD("shield","grip","tie"),
    FISHING_ROD("fishing_rod","grip","string"),
    SHEARS("shears","grip","tie"),
    BRUSH("brush","grip","tie"),
    TRIDENT("trident","grip","tie"),
    MACE("mace","grip","tie"),
    SPEAR("point","shaft","tie"),
    DAGGER("edge","short_grip","tie"),
    FLINT_AND_STEEL("flint_and_steel","grip","tie"),
    HEAVY_HELMET("helmet","frame","lining"),
    HEAVY_CHESTPLATE("chestplate","frame","lining"),
    HEAVY_LEGGINGS("leggings","frame","lining"),
    HEAVY_BOOTS("boots","frame","lining"),
    ROUND_SHIELD("shield","grip","tie"),
    TOWER_SHIELD("shield","grip","tie"),
    BACKPACK("pack_material","frame","tie"),
    BELT("pack_material","buckle","tie");

    /** Both weights share a core, socket layout and grade table. */
    public EquipmentTemplate coreTemplate() {
        return switch (this) {
            case HEAVY_HELMET -> HELMET;
            case HEAVY_CHESTPLATE -> CHESTPLATE;
            case HEAVY_LEGGINGS -> LEGGINGS;
            case HEAVY_BOOTS -> BOOTS;
            case ROUND_SHIELD, TOWER_SHIELD -> SHIELD;
            default -> this;
        };
    }

    public EquipmentTemplate heavyTemplate() {
        return switch (this) {
            case HELMET -> HEAVY_HELMET;
            case CHESTPLATE -> HEAVY_CHESTPLATE;
            case LEGGINGS -> HEAVY_LEGGINGS;
            case BOOTS -> HEAVY_BOOTS;
            default -> this;
        };
    }

    public boolean armor() { return !shield() && coreTemplate() != heavyTemplate(); }
    public boolean shield() { return coreTemplate()==SHIELD; }
    public boolean storage() { return this==BACKPACK || this==BELT; }

    private List<ItemStack> storageOptions(int column) {
        return switch (column) {
            case 0 -> List.of(new ItemStack(Items.LEATHER),new ItemStack(Items.RABBIT_HIDE),
                    new ItemStack(Items.TURTLE_SCUTE), Materials.REDCRAG_SCALE.toStack());
            case 1 -> this==BACKPACK ? List.of(new ItemStack(Items.STICK), Materials.HARDWOOD.toStack(), Materials.EBONY.toStack())
                    : List.of(new ItemStack(Items.IRON_NUGGET),new ItemStack(Items.GOLD_NUGGET),new ItemStack(Items.COPPER_INGOT));
            case 2 -> List.of(new ItemStack(Items.STRING),Materials.PLANT_FIBER.toStack(),Materials.SINEW.toStack(),
                    dev.theancientsouls.primitive.PrimitiveCraft.BARK_CORD.toStack());
            default -> List.of();
        };
    }

    /** A list of loose parts alone cannot encode the chosen weight. */
    public static EquipmentTemplate forStack(ItemStack stack) {
        if (dev.theancientsouls.accessories.Accessories.capacity(stack)>0)
            return stack.is(dev.theancientsouls.accessories.Accessories.POUCH_BELT.get()) ? BELT : BACKPACK;
        var base = forParts(Equipment.parts(stack));
        if (base==SHIELD) return Fittings.shieldType(stack);
        return base != null && base.armor() && ArmorSets.piece(stack).heavy() ? base.heavyTemplate() : base;
    }

    private final String[] roles;
    private final String key;

    EquipmentTemplate(String... roles) {
        this.roles = roles;
        this.key = name().toLowerCase(Locale.ROOT);
    }

    public Component label() {
        return Component.translatable("assembly." + Equipment.MOD + ".template." + key);
    }

    public Component role(int column) {
        return Component.translatable("assembly." + Equipment.MOD + ".role." + roles[column]);
    }

    // Resolve the stored index through the blueprint, including the two blades of a double axe.
    public static Component partName(ItemStack input, int slot) {
        if (Equipment.isEquipment(input)) {
            var template = EquipmentTemplate.forParts(Equipment.parts(input));
            if (template != null) {
                for (int column = 0; column < template.size(); column++)
                    if (template.storageIndex(column) == slot) return template.role(column);
            }
        }
        return input.getHoverName();
    }

    public String roleKey(int column) { return roles[column]; }

    public int size() { return roles.length; }

    public int storageIndex(int column) {
        return switch (this) {
            case SWORD -> switch (column) { case 2 -> 3; case 3 -> 2; default -> column; };
            case DOUBLE_AXE -> switch (column) { case 1 -> 3; case 2 -> 1; case 3 -> 2; default -> column; };
            default -> column;
        };
    }

    public static EquipmentTemplate forHead(ItemStack head) {
        if (head.getItem() instanceof Equipment.Part part) {
            return switch (part.kind) {
                case "sword" -> SWORD;
                case "spear" -> SPEAR;
                case "dagger" -> DAGGER;
                case "pickaxe" -> PICKAXE;
                case "axe" -> AXE;
                default -> null;
            };
        }
        return Fittings.template(head);
    }

    public static EquipmentTemplate forParts(List<ItemStack> stored) {
        if (stored.isEmpty()) return null;
        var primary = forHead(stored.getFirst());
        return primary == AXE && stored.size() == 4 ? DOUBLE_AXE : primary;
    }

    public boolean accepts(int column, ItemStack input) {
        if (column < 0 || column >= size() || input.isEmpty()) return false;
        if (storage()) return input.isComponentsPatchEmpty() && storageOptions(column).stream().anyMatch(s -> s.is(input.getItem()));
        return switch (storageIndex(column)) {
            case 0 -> forHead(input) == (this == DOUBLE_AXE ? AXE : coreTemplate());
            case 1 -> WeaponGrip.fits(shield()?SHIELD:this, input);
            case 2 -> Equipment.isBinding(input) && (!Linings.isLining(input) || roles[column].equals("lining"));
            case 3 -> this == SWORD ? Equipment.isGuard(input) : forHead(input) == AXE;
            default -> false;
        };
    }

    /** Fresh stacks only. No mutable item objects are kept in the enum. */
    public List<ItemStack> options(int column) {
        if (storage()) return storageOptions(column);
        return switch (storageIndex(column)) {
            case 1 -> WeaponGrip.options(shield()?SHIELD:this);
            case 2 -> {
                var ties = new ArrayList<>(List.of(Materials.PLANT_FIBER.toStack(),new ItemStack(Items.STRING),new ItemStack(Items.LEATHER),
                    Materials.REDCRAG_SCALE.toStack(),Bosses.FROST.toStack(),Bosses.EMBER.toStack(),Bosses.WIND.toStack(),
                    Materials.AETHER_CRYSTAL.toStack(),Materials.SINEW.toStack()));
                ties.add(dev.theancientsouls.primitive.PrimitiveCraft.BARK_CORD.toStack());
                if (roles[column].equals("lining")) ties.addAll(Linings.options());
                yield List.copyOf(ties);
            }
            case 3 -> this == SWORD ? Equipment.materials().stream().map(m -> Equipment.guard(m.name())).toList()
                    : AXE.options(0);
            default -> {
                if (this != SWORD && this != AXE && this != PICKAXE && this != DOUBLE_AXE && this != SPEAR && this != DAGGER)
                    yield Fittings.cores(coreTemplate());
                var heads = new ArrayList<ItemStack>();
                for (var material : Equipment.materials())
                    heads.add(Equipment.head(this == DOUBLE_AXE ? "axe" : key,material.name()));
                // The king's ingot makes only a blade. Do not enumerate fictitious guards or tools.
                if (this == SWORD) heads.add(Equipment.head("sword", "sepulchral"));
                yield List.copyOf(heads);
            }
        };
    }

    /** Validate every input before mapping the selected slots to persistent component order. */
    public ItemStack assemble(List<ItemStack> inputs) {
        if (inputs.size() != size()) return ItemStack.EMPTY;
        var parts = new ArrayList<>(inputs);
        for (int i = 0; i < size(); i++) {
            if (!accepts(i, inputs.get(i)) || inputs.get(i).getCount() > inputs.get(i).getMaxStackSize())
                return ItemStack.EMPTY;
            parts.set(storageIndex(i), inputs.get(i).copyWithCount(1));
        }
        if (storage()) return dev.theancientsouls.accessories.Accessories.assemble(this==BELT,parts.getFirst());
        if (shield()) return Fittings.shield(parts,this);
        var result = Equipment.assembleStored(parts);
        if (!result.isEmpty() && armor()) result.set(Equipment.HEAVY_PLATE.get(), this != coreTemplate());
        return result;
    }

    boolean acceptsStored(List<ItemStack> stored) {
        if (this == SWORD && stored.size() == 3)
            return accepts(0,stored.getFirst()) && accepts(1,stored.get(1)) && accepts(3,stored.get(2));
        if (stored.size()!=size()) return false;
        for (int i=0; i<size(); i++) if (!accepts(i,stored.get(storageIndex(i)))) return false;
        return true;
    }

    /** A legacy sword has no guard to return. Never fabricate one during recovery. */
    public List<ItemStack> displayParts(List<ItemStack> stored) {
        if (!acceptsStored(stored)) return List.of();
        if (stored.size()==3) return stored;
        var display = new ArrayList<ItemStack>(size());
        for (int i=0; i<size(); i++) display.add(stored.get(storageIndex(i)));
        return display;
    }
}
