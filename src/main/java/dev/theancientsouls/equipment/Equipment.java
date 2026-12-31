package dev.theancientsouls.equipment;

import dev.theancientsouls.souls.SkillEffects;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.traits.Linings;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.Tool;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.*;
import java.util.function.Supplier;

/** Parts are stored as native, independently serialized item stacks, not as ids or references to inventory slots. */
public final class Equipment {
    static final String MOD = "the_ancient_souls";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD);
    public static final DeferredItem<Item> FIELD_PATCH = ITEMS.registerSimpleItem("field_patch");
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(net.minecraft.core.registries.Registries.DATA_COMPONENT_TYPE, MOD);
    static final Supplier<DataComponentType<Boolean>> HEAVY_PLATE =
        COMPONENTS.registerComponentType("heavy_plate", b -> b.persistent(com.mojang.serialization.Codec.BOOL)
            .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.BOOL));
    static final Supplier<DataComponentType<ItemContainerContents>> PARTS =
        COMPONENTS.registerComponentType("equipment_parts", b -> b.persistent(ItemContainerContents.CODEC)
            .networkSynchronized(ItemContainerContents.STREAM_CODEC));

    private static final Map<String, DeferredItem<Part>> HEADS = new LinkedHashMap<>();
    private static final Map<String, DeferredItem<Part>> GUARDS = new LinkedHashMap<>();
    private static final Map<String, DeferredItem<Gear>> GEAR = new LinkedHashMap<>();
    private static final ResourceLocation REACH = ResourceLocation.fromNamespaceAndPath(MOD, "weapon_reach");
    public record Material(String name, int level, int uses, Tiers tier, float speed, float bonus) {}
    private static final List<Material> MATERIALS = List.of(
        new Material("wooden", 1, 59, Tiers.WOOD, 2, 0),
        new Material("stone", 1, 75, Tiers.STONE, 3, 0.75f),
        new Material("flint", 2, 60, Tiers.STONE, 4, 1),
        new Material("copper", 4, 150, Tiers.STONE, 4.5f, 1.25f),
        new Material("iron", 8, 360, Tiers.IRON, 6.8f, 2.75f),
        new Material("bronze", 6, 225, Tiers.IRON, 5.6f, 2),
        new Material("steel", 12, 650, Tiers.IRON, 7.5f, 3.5f),
        new Material("diamond", 16, 1800, Tiers.DIAMOND, 10, 5.5f),
        new Material("gold", 5, 64, Tiers.GOLD, 12, 1),
        new Material("netherite", 24, 3200, Tiers.NETHERITE, 13, 7.5f),
        new Material("frost_iron", 13, 800, Tiers.IRON, 8, 3.75f),
        new Material("ember_steel", 13, 1120, Tiers.DIAMOND, 9, 4.5f),
        new Material("violet_steel", 13, 1120, Tiers.DIAMOND, 9, 4.5f),
        new Material("dark_steel", 13, 1300, Tiers.DIAMOND, 9.5f, 5),
        new Material("white_gold", 22, 2400, Tiers.NETHERITE, 11.5f, 6.5f),
        new Material("red_gold", 22, 2400, Tiers.NETHERITE, 11.5f, 6.5f),
        new Material("violet_gold", 22, 2400, Tiers.NETHERITE, 11.5f, 6.5f),
        new Material("dark_gold", 22, 2700, Tiers.NETHERITE, 12, 7),
        new Material("hardwood", 3, 100, Tiers.STONE, 4, 1),
        new Material("ebony", 6, 200, Tiers.IRON, 5.5f, 1.75f),
        new Material("royal", 25, 4100, Tiers.NETHERITE, 14, 8.5f),
        new Material("regal", 25, 3750, Tiers.NETHERITE, 15, 8));

    static {
        for (Material material : MATERIALS) {
            GUARDS.put(material.name, ITEMS.register(material.name + "_sword_guard", () -> new Part("guard",material)));
        }
        for (String kind : List.of("pickaxe","axe","sword","spear","dagger")) {
            GEAR.put(kind, ITEMS.register("modular_" + kind, () -> new Gear(kind)));
            for (Material material : MATERIALS) {
                String key = key(kind, material.name);
                HEADS.put(key, ITEMS.register(key, () -> new Part(kind, material)));
            }
        }
        String blade = key("sword", "sepulchral");
        HEADS.put(blade, ITEMS.register(blade, () -> new Part("sword",
                new Material("sepulchral", 25, 3600, Tiers.NETHERITE, 14, 8.25f))));
        WeaponGrip.register(ITEMS);
    }

    private Equipment() {}

    // Additive swings per second. Identical increments on every head preserve template spacing.
    static float materialTempo(String material) {
        return switch (material) {
            case "wooden", "stone" -> -.12f;
            case "flint", "hardwood", "copper" -> -.06f;
            case "bronze", "ebony" -> -.02f;
            case "steel", "frost_iron" -> .06f;
            case "ember_steel", "dark_steel" -> .10f;
            case "violet_steel", "diamond" -> .14f;
            case "white_gold", "red_gold", "dark_gold" -> .18f;
            case "violet_gold", "netherite", "royal" -> .22f;
            case "regal", "sepulchral", "gold", "golden" -> .26f;
            default -> 0;
        };
    }

    static int armorFactor(String material, int original) {
        return switch (material) {
            case "iron" -> 19;
            case "steel" -> 23;
            case "frost_iron" -> 27;
            case "ember_steel", "violet_steel" -> 32;
            case "dark_steel" -> 35;
            case "diamond" -> 40;
            case "white_gold", "red_gold", "violet_gold" -> 48;
            case "dark_gold" -> 52;
            case "netherite" -> 56;
            case "regal" -> 60;
            case "royal" -> 65;
            default -> original;
        };
    }

    public static List<Material> materials() { return MATERIALS; }

    public static void register(IEventBus bus) {
        COMPONENTS.register(bus);
        ITEMS.register(bus);
        bus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(FIELD_PATCH.get());
            if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
                GUARDS.values().forEach(g -> event.accept(g.get()));
                HEADS.forEach((key, head) -> {
                    if (key.endsWith("_spear_head") || key.endsWith("_dagger_blade") || key.equals("sepulchral_sword_blade")) event.accept(head.get());
                });
                WeaponGrip.all().forEach(stack -> event.accept(stack));
            }
        });
    }

    private static String key(String kind, String material) {
        return material + "_" + kind + (kind.equals("sword") || kind.equals("dagger") ? "_blade" : "_head");
    }

    public static boolean isSpear(ItemStack stack) { return stack.getItem() instanceof Gear gear && gear.kind.equals("spear"); }
    public static boolean isDagger(ItemStack stack) { return stack.getItem() instanceof Gear gear && gear.kind.equals("dagger"); }
    public static int gripWeight(ItemStack stack) {
        if (!(stack.getItem() instanceof Gear)) return 0;
        var stored = stack.get(PARTS.get());
        if (stored == null || stored.getSlots() < 3) return 0;
        var handle = stored.getStackInSlot(1);
        return handle.getItem() instanceof WeaponGrip grip && !inactive(handle) ? grip.weight : 0;
    }
    public static boolean isBattleAxe(ItemStack stack) {
        return stack.getItem() instanceof Gear gear && gear.kind.equals("axe")
            && stack.getOrDefault(PARTS.get(), ItemContainerContents.EMPTY).getSlots() == 4;
    }
    public static boolean isEquipment(ItemStack stack) { return stack.getItem() instanceof Gear || Fittings.fitted(stack); }
    public static boolean inactive(ItemStack part) {
        return part.isDamageableItem() && part.getDamageValue() >= part.getMaxDamage();
    }
    public static ItemStack guard(String material) {
        var part = GUARDS.get(material);
        return part == null ? ItemStack.EMPTY : part.get().getDefaultInstance();
    }
    public static boolean isGuard(ItemStack stack) { return stack.getItem() instanceof Part p && p.kind.equals("guard"); }
    public static boolean isHead(ItemStack stack) { return stack.getItem() instanceof Part && !isGuard(stack) || Fittings.isCore(stack); }

    /** Resolve the finished item for enchantment compatibility without assembling another stack. */
    public static Item product(ItemStack head) {
        if (head == null || head.isEmpty()) return Items.AIR;
        if (!(head.getItem() instanceof Part part)) return Fittings.product(head);
        var item = GEAR.get(isGuard(head) ? "sword" : part.kind);
        return item == null ? Items.AIR : item.get();
    }

    public static boolean isHandle(ItemStack stack) {
        return stack.is(Items.STICK) || stack.is(Materials.HARDWOOD.get()) || stack.is(Materials.EBONY.get())
            || stack.is(Items.BONE) || stack.is(Items.BAMBOO)
            || stack.is(Materials.HARD_HORN.get()) || stack.getItem() instanceof WeaponGrip;
    }
    static int handleLevel(ItemStack handle) {
        return PartGrades.grade(handle);
    }
    public static boolean isLining(ItemStack stack) {
        return stack.is(Materials.SINEW.get()) || stack.is(Materials.REDCRAG_SCALE.get()) ||
            stack.is(Materials.AETHER_CRYSTAL.get()) || Bosses.isLining(stack) || Linings.isLining(stack);
    }
    static int bindingLevel(ItemStack binding) {
        return PartGrades.grade(binding);
    }
    public static boolean isBinding(ItemStack stack) {
        if (isLining(stack)) return true;
        return stack.is(Items.STRING) || stack.is(Items.LEATHER) ||
            stack.is(dev.theancientsouls.primitive.PrimitiveCraft.BARK_CORD.get()) ||
            BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(MOD + ":plant_fiber");
    }
    static int socket(ItemStack spare) {
        return isHead(spare) ? 0 : isHandle(spare) ? 1 : isBinding(spare) ? 2 : isGuard(spare) ? 3 : -1;
    }

    /** Broken equipment still accepts replacements, but cannot do anything else. */
    public static boolean canSwap(Player player, ItemStack stack) {
        return player.isShiftKeyDown() && player.getMainHandItem() == stack &&
            isEquipment(stack) && stack.has(PARTS.get()) && socket(player.getOffhandItem()) >= 0;
    }
    static ItemStack head(String kind, String material) {
        var head = HEADS.get(key(kind, material));
        return head == null ? ItemStack.EMPTY : head.get().getDefaultInstance();
    }

    public static ItemStack create(String kind, String material) {
        var grip = switch (kind) {
            case "spear" -> WeaponGrip.create("long_shaft");
            case "dagger" -> WeaponGrip.create("short_grip");
            default -> new ItemStack(Items.STICK);
        };
        return assemble(head(kind, material), grip, new ItemStack(Items.STRING));
    }

    /** Factory for three-part stacks, including legacy swords. New swords use EquipmentTemplate. */
    public static ItemStack assemble(ItemStack head, ItemStack handle, ItemStack binding) {
        return assembleStored(List.of(head, handle, binding));
    }

    static ItemStack assembleStored(List<ItemStack> parts) {
        ItemStack head = parts.getFirst();
        if (Fittings.isCore(head)) return Fittings.assemble(parts);
        if (!(head.getItem() instanceof Part part) || isGuard(head)) return ItemStack.EMPTY;
        return withParts(GEAR.get(part.kind).toStack(), parts);
    }

    /** Independent copies, in order head, handle, binding and optional guard or rear blade. Changes are committed only via withParts. */
    public static List<ItemStack> parts(ItemStack stack) {
        if (!isEquipment(stack)) return List.of();
        var data = stack.get(PARTS.get());
        if (data == null || data.getSlots() < 3 || data.getSlots() > 4) return List.of();
        var parts = new ArrayList<>(data.stream().toList());
        // Reassembly normalises ingredients to one. Never silently truncate a stored stack on wear.
        for (var part : parts) if (part.getCount() != 1) return List.of();
        EquipmentTemplate schema = EquipmentTemplate.forParts(parts);
        if (schema == null || !schema.acceptsStored(parts)) return List.of();
        if (stack.getItem() instanceof Gear gear && (!(parts.getFirst().getItem() instanceof Part part)
                || !part.kind.equals(gear.kind))) return List.of();
        if (Fittings.fitted(stack) && !Fittings.matchesProduct(parts.getFirst(),stack)) return List.of();
        // Older saves contain plain materials. Upgrade only the detached copies.
        FittingWear.initialize(parts.get(1));
        FittingWear.initialize(parts.get(2));
        // A direct damage component update can bypass Gear.setDamage. All detach and rebuild
        // paths must see the same wear, even on stacks saved before the change.
        if (parts.getFirst().getDamageValue() != stack.getDamageValue())
            parts.getFirst().setDamageValue(stack.getDamageValue());
        // The vanilla smithing table writes the trim to the worn stack. Detach it with the plate.
        if (stack.getItem() instanceof ArmorItem) {
            if (stack.has(DataComponents.TRIM)) parts.getFirst().set(DataComponents.TRIM, stack.get(DataComponents.TRIM));
            else parts.getFirst().remove(DataComponents.TRIM);
        }
        return parts;
    }

    public static ItemStack withParts(ItemStack stack, List<ItemStack> parts) {
        return rebuild(stack, parts, false);
    }

    /** Only for wear of the current parts. Placement, repair and swaps must use withParts. */
    static ItemStack afterWear(ItemStack stack, List<ItemStack> parts) {
        return rebuild(stack, parts, true);
    }

    private static ItemStack rebuild(ItemStack stack, List<ItemStack> parts, boolean wear) {
        if (Fittings.fitted(stack)) {
            ItemStack updated = Fittings.assemble(parts, wear, stack);
            if (updated.isEmpty() || !Fittings.compatible(stack, updated)) return ItemStack.EMPTY;
            // Retain the item's custom name, loaded ammunition and other independent data.
            ItemStack copy = stack.transmuteCopy(updated.getItem(), 1);
            // Freeze legacy weight BEFORE replacing the installed connector, even on a broken plate.
            if (copy.getItem() instanceof ArmorItem && !stack.has(HEAVY_PLATE.get()))
                copy.set(HEAVY_PLATE.get(), ArmorSets.piece(stack).heavy());
            copy.set(PARTS.get(), updated.get(PARTS.get()));
            copy.set(DataComponents.MAX_DAMAGE, updated.getMaxDamage());
            copy.setDamageValue(updated.getDamageValue());
            if (updated.getItem() instanceof net.minecraft.world.item.ArmorItem) {
                if (updated.has(DataComponents.TRIM)) copy.set(DataComponents.TRIM, updated.get(DataComponents.TRIM));
                else copy.remove(DataComponents.TRIM);
            }
            // assemble() already checked compatibility and computed the active enchantments.
            copy.set(DataComponents.ENCHANTMENTS, updated.getEnchantments());
            return copy;
        }
        if (!(stack.getItem() instanceof Gear gear) || parts.size() < 3 || parts.size() > 4 ||
            !(parts.getFirst().getItem() instanceof Part part) || !part.kind.equals(gear.kind) ||
            !isHandle(parts.get(1)) || !isBinding(parts.get(2))) return ItemStack.EMPTY;
        var schema = EquipmentTemplate.forParts(parts);
        if (schema == null || !schema.acceptsStored(parts)) return ItemStack.EMPTY;
        var saved = stack.get(PARTS.get());
        if (saved != null && saved.getSlots() != parts.size()) return ItemStack.EMPTY;
        ItemStack result = stack.copyWithCount(1);
        parts = FittingWear.prepare(parts);
        Honing.restoreHead(parts.getFirst());
        if (parts.size() == 4) Honing.restoreHead(parts.get(3));
        result.set(PARTS.get(), ItemContainerContents.fromItems(parts));
        Material m = part.material;
        result.set(DataComponents.MAX_DAMAGE, parts.getFirst().getMaxDamage() + 1);
        result.setDamageValue(parts.getFirst().getDamageValue());
        if (wear) dev.theancientsouls.enchant.Enchanting.applyWear(result, parts, broken(result));
        else if (!dev.theancientsouls.enchant.Enchanting.apply(result, parts, broken(result))) return ItemStack.EMPTY;
        if (broken(result)) {
            result.remove(DataComponents.ATTRIBUTE_MODIFIERS);
            result.remove(DataComponents.TOOL);
            return result;
        }
        float damage = switch (part.kind) {
            case "axe" -> 5f;
            case "sword" -> 3f;
            case "spear" -> 3.5f;
            case "dagger" -> 1.5f;
            default -> 1f;
        };
        // The head's growth must not multiply the grip bonus or a second blade's own growth.
        float power = 1 + Honing.power(parts.getFirst()) / 100f;
        damage = (damage + m.bonus) * power;
        float speed = switch (part.kind) {
            case "axe" -> -3.1f;
            case "sword" -> -2.4f;
            case "spear" -> -2.8f;
            case "dagger" -> -1.8f;
            default -> -2.8f;
        };
        speed += materialTempo(m.name) + .08f * Specialization.SPEED.points(parts.getFirst());
        ItemStack handle = parts.get(1);
        double reach = isSpear(result) ? 1.5 : -0.5;
        if (!inactive(handle)) {
            if (handle.getItem() instanceof WeaponGrip grip) {
                damage += grip.damage;
                speed -= .05f * grip.weight;
                if (isSpear(result)) reach += grip.extension;
            }
            if (handle.is(Items.BONE)) damage += 0.5f;
            if (handle.is(Items.BAMBOO)) speed += 0.1f;
            if (handle.is(Materials.HARDWOOD.get())) damage += .15f;
            if (handle.is(Materials.EBONY.get())) damage += .35f;
        }
        if (parts.size() == 4 && !inactive(parts.get(3))) {
            var extra = parts.get(3);
            Material secondary = ((Part)extra.getItem()).material;
            float extraPower = 1 + Honing.power(extra) / 100f;
            if (gear.kind.equals("axe")) {
                damage += (1f + secondary.bonus * 0.35f) * extraPower;
                speed += .08f * Specialization.SPEED.points(extra) - .2f;
            } else {
                // The guard improves handling, independently of any runes on it.
                speed += (0.04f + 0.005f * secondary.level) * extraPower;
            }
        }
        var attributes = DiggerItem.createAttributes(m.tier, damage - m.tier.getAttackDamageBonus(), speed);
        boolean thrust = isSpear(result) || isDagger(result);
        if (thrust) attributes = attributes.withModifierAdded(Attributes.ENTITY_INTERACTION_RANGE,
            new AttributeModifier(REACH, reach, AttributeModifier.Operation.ADD_VALUE),
            EquipmentSlotGroup.MAINHAND);
        result.set(DataComponents.ATTRIBUTE_MODIFIERS, attributes);
        result.set(DataComponents.TOOL, part.kind.equals("sword") || thrust ? SwordItem.createToolProperties() :
            new Tool(List.of(Tool.Rule.deniesDrops(m.tier.getIncorrectBlocksForDrops()),
                Tool.Rule.minesAndDrops(part.kind.equals("axe") ? BlockTags.MINEABLE_WITH_AXE : BlockTags.MINEABLE_WITH_PICKAXE, m.speed * power)), 1, 1));
        return result;
    }

    public static net.minecraft.network.chat.MutableComponent brokenReason(ItemStack stack) {
        var stored = stack.get(PARTS.get());
        if (stored != null && stored.getSlots() >= 2 && brokenGrip(stack, stored) && !inactive(stored.getStackInSlot(0)))
            return net.minecraft.network.chat.Component.translatable(isSpear(stack) || isDagger(stack)
                    ? "tooltip.the_ancient_souls.haft_broken" : "tooltip.the_ancient_souls.grip_broken",
                    FittingWear.supply(stored.getStackInSlot(1)).getDescription());
        return net.minecraft.network.chat.Component.translatable("tooltip.the_ancient_souls.gear_broken");
    }

    public static boolean broken(ItemStack stack) {
        if (!isEquipment(stack)) return false;
        var stored = stack.get(PARTS.get());
        return stored == null || stored.getSlots() < 3 || stored.getSlots() > 4
                || stack.getDamageValue() >= stack.getMaxDamage() - 1
                || brokenGrip(stack, stored);
    }

    /** The new weapons have load-bearing grips. Three-part legacy swords retain their original behaviour. */
    static boolean brokenGrip(ItemStack stack, ItemContainerContents stored) {
        if (isSpear(stack) || isDagger(stack)) {
            if (stored.getSlots() != 3) return true;
            var grip = stored.getStackInSlot(1);
            var template = isSpear(stack) ? EquipmentTemplate.SPEAR : EquipmentTemplate.DAGGER;
            return !template.accepts(1, grip) || inactive(grip);
        }
        if (stored.getSlots() != 4 || !(stack.getItem() instanceof Gear gear) || !gear.kind.equals("sword"))
            return false;
        var grip = stored.getStackInSlot(1);
        return !isHandle(grip) || inactive(grip);
    }

    public static int level(ItemStack stack) {
        return PartGrades.level(parts(stack));
    }

    public static List<String> skills(ItemStack stack) {
        if (Fittings.fitted(stack)) return List.of(Fittings.skill(stack));
        if (!(stack.getItem() instanceof Gear gear)) return List.of();
        return switch (gear.kind) {
            case "pickaxe" -> List.of("mining");
            case "axe" -> isBattleAxe(stack) ? List.of("attack", "gathering", "agility") : List.of("attack", "gathering");
            default -> List.of("attack");
        };
    }

    public static int requirement(ItemStack stack, String skill) {
        return skills(stack).contains(skill) ? requirement(stack, skill, level(stack)) : 0;
    }

    private static int requirement(ItemStack stack, String skill, int grade) {
        if (!isBattleAxe(stack)) return grade;
        return switch (skill) {
            case "gathering" -> Math.ceilDiv(grade * 3, 4);
            case "agility" -> Math.ceilDiv(grade, 2);
            default -> grade;
        };
    }

    public static int skillGap(Player player, ItemStack stack) {
        return skillGap(player, stack, null, 0);
    }

    /** Override one skill for a preview without changing persistent player state. */
    public static int skillGap(Player player, ItemStack stack, String previewSkill, int projected) {
        int needed = level(stack), gap = 0;
        for (String skill : skills(stack)) {
            int rank = skill.equals(previewSkill) ? projected : PlayerState.skill(player, skill);
            gap = Math.max(gap, requirement(stack, skill, needed) - rank);
        }
        return gap;
    }

    /** Balance cap for penalties only. Display the actual gap in equipment previews. */
    public static int deficit(Player player, ItemStack stack) {
        return SkillEffects.penalty(skillGap(player, stack));
    }

    // Old saves omit item defaults. Keep those for decoding, write new limits explicitly.
    private static int legacyUses(String key, int current) {
        return switch (key) {
            case "iron" -> 250;
            case "steel" -> 550;
            case "diamond" -> 1561;
            case "netherite" -> 2031;
            case "frost_iron" -> 640;
            case "ember_steel", "violet_steel" -> 930;
            case "dark_steel" -> 1000;
            case "white_gold", "red_gold", "violet_gold" -> 1800;
            case "dark_gold" -> 1950;
            case "royal" -> 2330;
            case "regal" -> 2210;
            case "sepulchral" -> 2170;
            default -> current;
        };
    }

    static Item fittedPart(String id, int uses) {
        int split = id.lastIndexOf('_');
        String material = split < 0 ? "" : id.substring(0, split);
        String slot = id.substring(split + 1);
        int original = switch (slot) {
            case "bow" -> legacyUses(material, uses);
            case "crossbow" -> legacyUses(material, uses - 80) + 80;
            case "shovel", "hoe" -> material.equals("golden") ? Tiers.GOLD.getUses() : legacyUses(material, uses);
            case "helmet", "chestplate", "leggings", "boots" -> {
                int factor = switch (material) {
                    case "iron" -> 15;
                    case "steel" -> 20;
                    case "diamond" -> 33;
                    case "netherite" -> 37;
                    case "frost_iron" -> 22;
                    case "ember_steel", "violet_steel" -> 25;
                    case "dark_steel" -> 27;
                    case "white_gold", "red_gold", "violet_gold" -> 36;
                    case "dark_gold" -> 38;
                    case "royal" -> 42;
                    case "regal" -> 40;
                    default -> 0;
                };
                yield factor == 0 ? uses : ArmorItem.Type.valueOf(slot.toUpperCase(Locale.ROOT)).getDurability(factor);
            }
            default -> uses;
        };
        return new SizedPart(original, uses);
    }

    static int baseDurability(ItemStack core) {
        return core.getItem() instanceof SizedPart part ? part.current
                : core.getItem().components().getOrDefault(DataComponents.MAX_DAMAGE, 1);
    }

    static class SizedPart extends Item {
        final int original, current;

        SizedPart(int original, int current) {
            super(new Properties().durability(original).setNoRepair());
            this.original = original;
            this.current = current;
        }

        @Override public ItemStack getDefaultInstance() {
            var stack = super.getDefaultInstance();
            if (current != original) stack.set(DataComponents.MAX_DAMAGE, current);
            return stack;
        }
    }

    static final class Part extends SizedPart {
        final String kind;
        final Material material;
        Part(String kind, Material material) {
            super(legacyUses(material.name, material.uses), material.uses);
            this.kind = kind;
            this.material = material;
        }
        @Override public boolean canGrindstoneRepair(ItemStack stack) { return false; }
    }
}

