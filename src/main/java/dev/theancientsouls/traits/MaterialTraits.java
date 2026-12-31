package dev.theancientsouls.traits;

import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentEvents;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.world.Climate;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Innate effects are derived from the current parts. They never write enchantments or growth data. */
public final class MaterialTraits {
    public static final ResourceKey<Enchantment> REGULATION = ResourceKey.create(Registries.ENCHANTMENT,
        ResourceLocation.fromNamespaceAndPath(MOD_ID, "regulation"));
    private static final int AUTO_CAP = 8, LINING_CAP = 3, FIRE_SECONDS = 3, RED_FIRE_SECONDS = 6;
    static final int SHOCK_SECONDS = 2, GOLD_EFFECT_SECONDS = 4;
    private static final int STEEL_HARVEST = 20, GOLD_HARVEST = 30, HARVEST_CAP = 40;
    private static final int FAST_PICK_PERCENT = 50, FAST_GOLD_PICK_PERCENT = 40;
    private static final float AETHER_SPRINT = 0.75f;
    private static final int AETHER_DODGE = 2;
    private static final int HORN_PERCENT = 10, SINEW_PERCENT = 30, CORE_CAP = 40;
    private static final EquipmentSlot[] ARMOR = { EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET };

    private MaterialTraits() {}

    enum Trait {
        NONE, EMBER_BLADE, FROST_BLADE, VIOLET_BLADE, RED_BLADE, WHITE_BLADE, VIOLET_GOLD_BLADE,
        HOT_TOOL, COLD_TOOL, WET_TOOL, RED_TOOL, WHITE_TOOL, VIOLET_GOLD_TOOL,
        SMELT_PICK, FAST_PICK, FAST_GOLD_PICK, VEIN_PICK, VEIN_GOLD_PICK,
        STEEL_SHOT, FROST_SHOT, EMBER_SHOT, VIOLET_SHOT, RED_SHOT, WHITE_SHOT, VIOLET_GOLD_SHOT,
        DARK_STEEL_SHOT, DARK_GOLD_SHOT, AUTO, GOLD_AUTO, LEATHER, COLD, HEAT, WIND, AETHER, HARD_HORN, SINEW,
        FUR, MESH, ADAPTIVE, FROST_GRIP
    }

    static Trait trait(ItemStack part) {
        if (part.isEmpty() || Equipment.inactive(part)) return Trait.NONE;
        var id = BuiltInRegistries.ITEM.getKey(part.getItem());
        if (!id.getNamespace().equals(MOD_ID)) return Trait.NONE;
        return switch (id.getPath()) {
            case "ember_steel_sword_blade", "ember_steel_spear_head", "ember_steel_dagger_blade" -> Trait.EMBER_BLADE;
            case "frost_iron_sword_blade", "frost_iron_spear_head", "frost_iron_dagger_blade" -> Trait.FROST_BLADE;
            case "violet_steel_sword_blade", "violet_steel_spear_head", "violet_steel_dagger_blade" -> Trait.VIOLET_BLADE;
            case "red_gold_sword_blade", "red_gold_spear_head", "red_gold_dagger_blade" -> Trait.RED_BLADE;
            case "white_gold_sword_blade", "white_gold_spear_head", "white_gold_dagger_blade" -> Trait.WHITE_BLADE;
            case "violet_gold_sword_blade", "violet_gold_spear_head", "violet_gold_dagger_blade" -> Trait.VIOLET_GOLD_BLADE;
            case "ember_steel_axe_head" -> Trait.HOT_TOOL;
            case "frost_iron_axe_head" -> Trait.COLD_TOOL;
            case "violet_steel_axe_head" -> Trait.WET_TOOL;
            case "red_gold_axe_head" -> Trait.RED_TOOL;
            case "white_gold_axe_head" -> Trait.WHITE_TOOL;
            case "violet_gold_axe_head" -> Trait.VIOLET_GOLD_TOOL;
            case "ember_steel_pickaxe_head", "red_gold_pickaxe_head" -> Trait.SMELT_PICK;
            case "frost_iron_pickaxe_head" -> Trait.FAST_PICK;
            case "white_gold_pickaxe_head" -> Trait.FAST_GOLD_PICK;
            case "violet_steel_pickaxe_head" -> Trait.VEIN_PICK;
            case "violet_gold_pickaxe_head" -> Trait.VEIN_GOLD_PICK;
            case "core_steel_bow", "core_steel_crossbow" -> Trait.STEEL_SHOT;
            case "core_frost_iron_bow", "core_frost_iron_crossbow" -> Trait.FROST_SHOT;
            case "core_ember_steel_bow", "core_ember_steel_crossbow" -> Trait.EMBER_SHOT;
            case "core_violet_steel_bow", "core_violet_steel_crossbow" -> Trait.VIOLET_SHOT;
            case "core_red_gold_bow", "core_red_gold_crossbow" -> Trait.RED_SHOT;
            case "core_white_gold_bow", "core_white_gold_crossbow" -> Trait.WHITE_SHOT;
            case "core_violet_gold_bow", "core_violet_gold_crossbow" -> Trait.VIOLET_GOLD_SHOT;
            case "core_dark_steel_bow", "core_dark_steel_crossbow" -> Trait.DARK_STEEL_SHOT;
            case "core_dark_gold_bow", "core_dark_gold_crossbow" -> Trait.DARK_GOLD_SHOT;
            case "core_frost_iron_helmet", "core_frost_iron_chestplate", "core_frost_iron_leggings", "core_frost_iron_boots",
                 "core_violet_steel_helmet", "core_violet_steel_chestplate", "core_violet_steel_leggings", "core_violet_steel_boots",
                 "core_ember_steel_helmet", "core_ember_steel_chestplate", "core_ember_steel_leggings", "core_ember_steel_boots" -> Trait.AUTO;
            case "core_white_gold_helmet", "core_white_gold_chestplate", "core_white_gold_leggings", "core_white_gold_boots",
                 "core_red_gold_helmet", "core_red_gold_chestplate", "core_red_gold_leggings", "core_red_gold_boots",
                 "core_violet_gold_helmet", "core_violet_gold_chestplate", "core_violet_gold_leggings", "core_violet_gold_boots" -> Trait.GOLD_AUTO;
            case "core_leather_helmet", "core_leather_chestplate", "core_leather_leggings", "core_leather_boots" -> Trait.LEATHER;
            case "frost_plate" -> Trait.COLD;
            case "ember_scale", "redcrag_scale" -> Trait.HEAT;
            case "wind_membrane" -> Trait.WIND;
            case "aether_crystal" -> Trait.AETHER;
            case "hard_horn" -> Trait.HARD_HORN;
            case "sinew" -> Trait.SINEW;
            case "fur_lining" -> Trait.FUR;
            case "mesh_lining" -> Trait.MESH;
            case "adaptive_lining" -> Trait.ADAPTIVE;
            case "frost_iron_grip", "frost_iron_short_grip", "frost_iron_long_shaft" -> Trait.FROST_GRIP;
            default -> Trait.NONE;
        };
    }

    static ItemStack rangedCore(ItemStack weapon) {
        if (weapon == null || weapon.isEmpty() || !(weapon.getItem() instanceof BowItem
                || weapon.getItem() instanceof CrossbowItem) || Equipment.broken(weapon)) return ItemStack.EMPTY;
        // Validate the assembled product against its actual core, including older saved components.
        var parts = Equipment.parts(weapon);
        return parts.isEmpty() || Equipment.inactive(parts.getFirst()) ? ItemStack.EMPTY : parts.getFirst();
    }

    static Trait toolHead(ItemStack stack) {
        if (!Equipment.isEquipment(stack) || Equipment.broken(stack)) return Trait.NONE;
        return activeHead(stack);
    }

    private static Trait activeHead(ItemStack stack) {
        var parts = EquipmentEvents.installedParts(stack);
        var head = parts.getStackInSlot(0);
        if (EquipmentTemplate.forHead(head) == EquipmentTemplate.PICKAXE
                && (parts.getSlots() != 3 || !stack.is(Equipment.product(head)))) return Trait.NONE;
        return trait(head);
    }

    private static int level(ItemStack stack, ResourceKey<Enchantment> key) {
        return dev.theancientsouls.equipment.EquippedRunes.level(stack,key);
    }

    public static void onHit(ItemStack weapon, LivingEntity target) {
        onHit(weapon, target, null);
    }

    public static void onHit(ItemStack weapon, LivingEntity target, LivingEntity attacker) {
        var blade = toolHead(weapon);
        switch (blade) {
            case EMBER_BLADE, RED_BLADE -> {
                // Both vanilla and the offhand path run Fire Aspect after hurt() returns.
                // Let that hook apply the longer duration exactly once, including burn resistance.
                int enchanted = 4 * level(weapon, Enchantments.FIRE_ASPECT);
                int seconds = blade == Trait.RED_BLADE ? RED_FIRE_SECONDS : FIRE_SECONDS;
                if (seconds > enchanted && !target.fireImmune()) target.igniteForSeconds(seconds);
            }
            case FROST_BLADE -> target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0));
            case WHITE_BLADE -> target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, GOLD_EFFECT_SECONDS * 20), attacker);
            case VIOLET_BLADE, VIOLET_GOLD_BLADE -> shock(attacker, target,
                    blade == Trait.VIOLET_BLADE ? SHOCK_SECONDS : GOLD_EFFECT_SECONDS);
            default -> {}
        }
    }

    // Only the victim of an accepted hit is affected. No secondary damage, lightning or area search.
    static void shock(LivingEntity attacker, LivingEntity target, int seconds) {
        if (!(target.level() instanceof ServerLevel world) || attacker == null || attacker.level() != world
                || attacker == target || !target.isAlive() || target.isSpectator()
                || attacker.isAlliedTo(target) || target.isAlliedTo(attacker)
                || target instanceof OwnableEntity pet && attacker.getUUID().equals(pet.getOwnerUUID())
                || attacker instanceof Player player && target instanceof Player victim && !player.canHarmPlayer(victim)) return;
        if (target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, seconds * 20), attacker))
            world.sendParticles(ParticleTypes.ELECTRIC_SPARK, target.getX(), target.getY(.55), target.getZ(),
                    8, .25, .3, .25, .035);
    }

    public static float harvestMultiplier(ItemStack tool, Player player, BlockState block) {
        if (!Equipment.isEquipment(tool) || Equipment.broken(tool)) return 1;
        // Resolve from the saved head at use time. A pick has one head and no double-axe cap.
        if (block.is(BlockTags.MINEABLE_WITH_PICKAXE)) {
            var primary = activeHead(tool);
            if (primary == Trait.FAST_PICK) return 1 + FAST_PICK_PERCENT / 100f;
            if (primary == Trait.FAST_GOLD_PICK) return 1 + FAST_GOLD_PICK_PERCENT / 100f;
        }
        if (!block.is(BlockTags.MINEABLE_WITH_AXE)) return 1;
        int bonus = 0, constant = 0;
        for (var part : EquipmentEvents.installedParts(tool).nonEmptyItems()) {
            var head = trait(part);
            if (head == Trait.COLD_TOOL) constant = Math.max(constant, FAST_PICK_PERCENT);
            if (head == Trait.WHITE_TOOL) constant = Math.max(constant, FAST_GOLD_PICK_PERCENT);
            int percent = switch (head) {
                case COLD_TOOL, HOT_TOOL, WET_TOOL -> STEEL_HARVEST;
                case WHITE_TOOL, RED_TOOL, VIOLET_GOLD_TOOL -> GOLD_HARVEST;
                default -> 0;
            };
            if (percent == 0) continue;
            Level world = player.level();
            boolean favored = switch (head) {
                case WET_TOOL, VIOLET_GOLD_TOOL -> player.isInWaterOrRain();
                case COLD_TOOL, WHITE_TOOL -> world.getBiome(player.blockPosition()).value().getBaseTemperature() <= 0.25f;
                default -> world.dimension() == Level.NETHER || world.getBiome(player.blockPosition()).value().getBaseTemperature() >= 0.9f;
            };
            if (favored) bonus += percent;
        }
        // The white blades' unconditional speed and the old climate bonus overlap.
        return 1 + Math.max(constant, Math.min(HARVEST_CAP, bonus)) / 100f;
    }

    record AxeEffects(boolean smelt, int treeLimit) {
        static final AxeEffects NONE = new AxeEffects(false, 0);
    }

    static AxeEffects axeEffects(ItemStack tool) {
        if (tool.getCount() != 1 || Equipment.broken(tool)) return AxeEffects.NONE;
        var parts = Equipment.parts(tool);
        if (parts.isEmpty() || EquipmentTemplate.forHead(parts.getFirst()) != EquipmentTemplate.AXE
                || !tool.is(Equipment.product(parts.getFirst()))) return AxeEffects.NONE;
        boolean smelt = false;
        int limit = 0;
        for (int slot = 0; slot < parts.size(); slot += 3) {
            switch (trait(parts.get(slot))) {
                case HOT_TOOL, RED_TOOL -> smelt = true;
                case WET_TOOL -> limit = Math.max(limit, PickaxeEvents.STEEL_LIMIT);
                case VIOLET_GOLD_TOOL -> limit = PickaxeEvents.GOLD_LIMIT;
                default -> {}
            }
        }
        return new AxeEffects(smelt, limit);
    }

    /** One combined roll protects just the primary component; fittings still wear and earn practice. */
    public static int coreProtection(ItemStack handle, ItemStack binding) {
        int chance = handle.is(Materials.HARD_HORN.get()) && !Equipment.inactive(handle) ? HORN_PERCENT : 0;
        if (!Equipment.inactive(binding)) {
            if (binding.is(Materials.SINEW.get())) chance += SINEW_PERCENT;
            else if (binding.is(Items.LEATHER)) chance += 20;
        }
        return Math.min(CORE_CAP, chance);
    }

    private static boolean frostResilient(ItemStack part) {
        var id = BuiltInRegistries.ITEM.getKey(part.getItem());
        return id.getNamespace().equals(MOD_ID) && (id.getPath().startsWith("core_frost_iron_")
            || id.getPath().startsWith("frost_iron_") && Equipment.isHead(part));
    }

    /** Armor connectors replace the ordinary grip contribution, not the lining or shared cap. */
    public static int connectorProtection(ItemStack frame) {
        if (Equipment.inactive(frame)) return 0;
        return switch (dev.theancientsouls.equipment.PartGrades.key(frame)) {
            case "bamboo" -> 2;
            case "stick" -> 4;
            case "bone" -> 8;
            case "hard_horn" -> HORN_PERCENT;
            case "steel" -> 12;
            case "frost_iron" -> 14;
            default -> 0;
        };
    }

    public static int coreProtection(ItemStack core, ItemStack handle, ItemStack binding, LivingEntity holder) {
        var type = EquipmentTemplate.forHead(core);
        int chance = type != null && type.armor()
                ? Math.min(CORE_CAP, connectorProtection(handle) + coreProtection(ItemStack.EMPTY, binding))
                : coreProtection(handle, binding);
        if (holder == null || chance >= CORE_CAP || Equipment.inactive(core) || !frostResilient(core)) return chance;
        return frostProtection(chance, Climate.regionalAir(holder.level(), holder.getX(), holder.getY(), holder.getZ()));
    }

    static int frostProtection(int chance, float air) {
        return air <= 0 ? Math.min(CORE_CAP, chance + 20) : chance;
    }

    /** Only an active binding on a held tool counts. Holding a spare lining or armor does not. */
    public static int dodgeSavings(ItemStack stack) {
        if (!Equipment.isEquipment(stack) || Equipment.broken(stack) || stack.getItem() instanceof ArmorItem) return 0;
        var parts = Equipment.parts(stack);
        return !parts.isEmpty() && trait(parts.get(2)) == Trait.AETHER ? AETHER_DODGE : 0;
    }

    private static int points(ItemStack core, Trait effect) {
        String path = BuiltInRegistries.ITEM.getKey(core.getItem()).getPath();
        int base = path.endsWith("_chestplate") ? 4 : path.endsWith("_leggings") ? 3 : 2;
        return effect == Trait.GOLD_AUTO ? base + 1 : base;
    }

    private static int grip(ItemStack held) {
        if (!Equipment.isEquipment(held) || Equipment.broken(held) || held.getItem() instanceof ArmorItem) return 0;
        var parts = EquipmentEvents.installedParts(held);
        return parts.getSlots() >= 3 && trait(parts.getStackInSlot(1)) == Trait.FROST_GRIP ? 1 : 0;
    }

    /** One bounded, read-only pass over worn armor per survival update. No copied parts or cached stacks. */
    public static Outfit outfit(LivingEntity wearer) {
        int auto = 0, warmth = 0, cold = 0, heat = 0;
        float sprint = 0;
        int[] levels = null;
        for (int i = 0; i < ARMOR.length; i++) {
            ItemStack stack = wearer.getItemBySlot(ARMOR[i]);
            if (!(stack.getItem() instanceof ArmorItem armor) || armor.getEquipmentSlot() != ARMOR[i]
                || !Equipment.isEquipment(stack) || Equipment.broken(stack)) continue;
            var parts = EquipmentEvents.installedParts(stack);
            if (parts.getSlots() != 3) continue;
            int slot = 0;
            for (ItemStack part : parts.nonEmptyItems()) {
                if (slot == 0) {
                    var effect = trait(part);
                    switch (effect) {
                        case AUTO, GOLD_AUTO -> auto += points(part, effect);
                        case LEATHER -> warmth += 3;
                        default -> {}
                    }
                } else if (slot == 2) {
                    switch (trait(part)) {
                        case COLD -> cold++;
                        case HEAT -> heat++;
                        case WIND -> sprint++;
                        case AETHER -> sprint += AETHER_SPRINT;
                        case FUR -> warmth += 3;
                        case MESH -> warmth -= 3;
                        case ADAPTIVE -> auto += points(parts.getStackInSlot(0), Trait.AUTO);
                        default -> {}
                    }
                }
                slot++;
            }
            int rank = level(stack, REGULATION);
            if (rank > 0) {
                if (levels == null) levels = new int[ARMOR.length];
                levels[i] = rank;
            }
        }
        int enchanted = levels == null ? 0 : 2 * Enchanting.combine(levels);
        return new Outfit(Math.max(Math.min(AUTO_CAP, auto), enchanted), Mth.clamp(warmth, -12, 12),
            Math.min(LINING_CAP, cold), Math.min(LINING_CAP, heat), Math.min(LINING_CAP, sprint),
            grip(wearer.getMainHandItem()) + grip(wearer.getOffhandItem()));
    }

    public record Outfit(int regulation, int warmth, int cold, int heat, float sprint, int grip) {
        public float adjustAir(float air) {
            air += warmth;
            if (air < 21) air = Math.min(21, air + grip);
            return air + Mth.clamp(21 - air, -regulation, regulation);
        }

        public float adjustBody(float temp) {
            if (temp < 37) return Math.min(37, temp + cold * 0.02f);
            return Math.max(37, temp - heat * 0.02f);
        }
    }

    public static void tooltip(ItemStack stack, List<Component> lines) {
        if (Equipment.isEquipment(stack)) {
            if (Equipment.broken(stack)) return;
            for (var part : EquipmentEvents.installedParts(stack).nonEmptyItems()) {
                if (Equipment.isLining(part) && !(stack.getItem() instanceof ArmorItem) &&
                    !part.is(Materials.SINEW.get()) && !part.is(Materials.AETHER_CRYSTAL.get())) continue;
                describe(part, stack, lines);
            }
        } else if (Equipment.isHead(stack) || Equipment.isLining(stack) || stack.is(Materials.HARD_HORN.get())
                || trait(stack) == Trait.FROST_GRIP)
            describe(stack, stack, lines);
        else return;
        int rank = level(stack, REGULATION);
        if (rank > 0 && !Equipment.inactive(stack)) add(lines, "regulation", rank * 2);
    }

    private static void describe(ItemStack part, ItemStack stack, List<Component> lines) {
        var effect = trait(part);
        if (!Equipment.inactive(part) && frostResilient(part)) add(lines, "frost_resilient", 20, CORE_CAP);
        switch (effect) {
            case EMBER_BLADE, RED_BLADE -> {
                int seconds = effect == Trait.RED_BLADE ? RED_FIRE_SECONDS : FIRE_SECONDS;
                add(lines, "fire", seconds, Math.max(seconds, 4 * level(stack, Enchantments.FIRE_ASPECT)));
            }
            case FROST_BLADE -> add(lines, "slow");
            case WHITE_BLADE -> add(lines, "white_blade", GOLD_EFFECT_SECONDS);
            case VIOLET_BLADE, VIOLET_GOLD_BLADE -> add(lines, "shock_blade",
                    effect == Trait.VIOLET_BLADE ? SHOCK_SECONDS : GOLD_EFFECT_SECONDS);
            case SMELT_PICK -> add(lines, "pick_smelt");
            case FAST_PICK -> add(lines, "pick_speed", FAST_PICK_PERCENT);
            case FAST_GOLD_PICK -> add(lines, "pick_speed", FAST_GOLD_PICK_PERCENT);
            case VEIN_PICK -> add(lines, "pick_vein", PickaxeEvents.STEEL_LIMIT);
            case VEIN_GOLD_PICK -> add(lines, "pick_vein", PickaxeEvents.GOLD_LIMIT);
            case HOT_TOOL, RED_TOOL -> {
                add(lines, "axe_smelt");
                if (effect == Trait.HOT_TOOL) add(lines, "hot_tool");
                else add(lines, "red_tool", GOLD_HARVEST, HARVEST_CAP);
            }
            case COLD_TOOL, WHITE_TOOL -> add(lines, "axe_speed",
                    effect == Trait.COLD_TOOL ? FAST_PICK_PERCENT : FAST_GOLD_PICK_PERCENT);
            case WET_TOOL, VIOLET_GOLD_TOOL -> {
                add(lines, "axe_tree", effect == Trait.WET_TOOL ? PickaxeEvents.STEEL_LIMIT : PickaxeEvents.GOLD_LIMIT);
                add(lines, "wet_tool", effect == Trait.WET_TOOL ? STEEL_HARVEST : GOLD_HARVEST, HARVEST_CAP);
            }
            case STEEL_SHOT -> add(lines, "ranged_steel", RangedTraits.STEEL_PERCENT);
            case FROST_SHOT -> add(lines, "ranged_frost", RangedTraits.FROST_SECONDS);
            case EMBER_SHOT -> add(lines, "ranged_ember", RangedTraits.EMBER_SECONDS);
            case WHITE_SHOT -> add(lines, "white_shot", GOLD_EFFECT_SECONDS);
            case RED_SHOT -> add(lines, "red_shot", RangedTraits.RED_SECONDS);
            case VIOLET_SHOT, VIOLET_GOLD_SHOT -> add(lines, "shock_shot",
                    effect == Trait.VIOLET_SHOT ? SHOCK_SECONDS : GOLD_EFFECT_SECONDS);
            case DARK_STEEL_SHOT, DARK_GOLD_SHOT -> add(lines, "dark_shot", RangedTraits.bonus(effect));
            case AUTO, GOLD_AUTO -> add(lines, "auto", points(part, effect), AUTO_CAP);
            case LEATHER -> add(lines, "leather");
            case FUR -> add(lines, "fur_lining");
            case MESH -> add(lines, "mesh_lining");
            case ADAPTIVE -> add(lines, "adaptive_lining", AUTO_CAP);
            case FROST_GRIP -> add(lines, "frost_grip");
            case COLD -> add(lines, "cold", LINING_CAP);
            case HEAT -> add(lines, "heat", LINING_CAP);
            case WIND -> add(lines, "wind", LINING_CAP);
            case HARD_HORN -> add(lines, "hard_horn", HORN_PERCENT);
            case SINEW -> add(lines, "sinew", SINEW_PERCENT);
            case AETHER -> {
                if (part == stack || stack.getItem() instanceof ArmorItem)
                    add(lines, "aether_lining", AETHER_SPRINT, LINING_CAP);
                if (!(stack.getItem() instanceof ArmorItem))
                    add(lines, "aether_binding", AETHER_DODGE, 2 * AETHER_DODGE);
            }
            default -> {}
        }
    }

    private static void add(List<Component> lines, String key, Object... args) {
        lines.add(Component.translatable("trait.the_ancient_souls." + key, args).withStyle(ChatFormatting.AQUA));
    }
}
