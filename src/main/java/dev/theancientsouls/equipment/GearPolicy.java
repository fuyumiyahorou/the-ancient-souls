package dev.theancientsouls.equipment;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.materials.Materials;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.event.enchanting.GetEnchantmentLevelEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.*;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

@EventBusSubscriber(modid = Equipment.MOD)
public final class GearPolicy {
    private static final EquipmentSlot[] SLOTS = EquipmentSlot.values();
    private static final String SPAWNED = Equipment.MOD + ":spawned";
    private static final String PART_CHANCE = Equipment.MOD + ":part_chance";
    private static final Set<String> DISABLED = disabledPaths();

    private static Set<String> disabledPaths() {
        var paths = new HashSet<>(List.of("shield", "bow", "crossbow", "fishing_rod", "trident", "brush",
                "mace", "shears", "turtle_helmet", "flint_and_steel"));
        for (String base : List.of("stone", "wooden", "iron", "golden", "diamond", "netherite"))
            for (String kind : List.of("pickaxe", "axe", "sword", "hoe", "shovel")) paths.add(base + "_" + kind);
        for (String base : List.of("leather", "chainmail", "iron", "golden", "diamond", "netherite"))
            for (String kind : List.of("boots", "leggings", "chestplate", "helmet")) paths.add(base + "_" + kind);
        return Set.copyOf(paths);
    }

    public static boolean disabled(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id.getNamespace().equals("minecraft") && DISABLED.contains(id.getPath());
    }

    public static ItemStack replacement(ItemStack input) {
        if (!disabled(input)) return input;
        String name = BuiltInRegistries.ITEM.getKey(input.getItem()).getPath();
        var core = Fittings.core(name);
        if (!core.isEmpty()) return core;
        String[] fields = name.split("_", 2);
        String material = switch(fields[0]) {
            case "golden" -> "gold";
            default -> fields[0];
        };
        return Equipment.head(fields[1], material);
    }

    /** Only the matching core survives. Never transfer arbitrary product data or mint fresh durability. */
    public static ItemStack recoveredCore(ItemStack input) {
        if (!disabled(input) || input.getCount() != 1 || input.getMaxDamage() <= 0
                || input.has(Equipment.PARTS.get()) || !input.has(DataComponents.DAMAGE)
                || input.has(DataComponents.CONTAINER) || input.has(DataComponents.CONTAINER_LOOT)
                || input.has(DataComponents.BUNDLE_CONTENTS) || input.has(DataComponents.BLOCK_ENTITY_DATA)
                || CrossbowItem.isCharged(input)) return ItemStack.EMPTY;
        var core = replacement(input);
        if (!Equipment.isHead(core) || core.getMaxDamage() <= 0) return ItemStack.EMPTY;
        int damage = (int)Math.ceilDiv((long) input.getDamageValue() * core.getMaxDamage(), input.getMaxDamage());
        core.setDamageValue(damage);
        if (input.getItem() instanceof ArmorItem && input.has(DataComponents.TRIM))
            core.set(DataComponents.TRIM, input.get(DataComponents.TRIM));
        return core;
    }

    // Pick once at first spawn. Only the creature's own strength participates.
    private enum Rank {
        COMMON(List.of("stone", "copper", "iron"), List.of("leather", "copper", "chainmail", "iron"), .1f),
        VETERAN(List.of("bronze", "iron", "steel"), List.of("bronze", "iron", "steel", "diamond"), .25f),
        BOSS(List.of("steel", "frost_iron", "ember_steel"), List.of("frost_iron", "ember_steel"), .5f);

        final List<String> blades, plates;
        final float dropChance;

        Rank(List<String> blades, List<String> plates, float dropChance) {
            this.blades = blades;
            this.plates = plates;
            this.dropChance = dropChance;
        }

        static Rank of(Mob mob) {
            if (dev.theancientsouls.expedition.ThreatLedger.bossReward(mob)) return BOSS;
            if (mob.getPersistentData().getBoolean(Elites.ELITE)
                    || mob.getAttributeBaseValue(Attributes.MAX_HEALTH) >= 30)
                return VETERAN;
            return COMMON;
        }

        // FinalizeSpawnEvent chooses the elite kind before vanilla equips its template.
        // A 24 HP pillager gets a steel crossbow but keeps the common plate pool and drop chance.
        ItemStack rangedCore(Mob mob, String weapon) {
            String kind = mob.getPersistentData().getString(Equipment.MOD + ":elite_kind");
            if (this == BOSS || this == VETERAN && Elites.Kind.CHAMPION.name().equals(kind))
                return Fittings.core((mob.getRandom().nextBoolean() ? "frost_iron_" : "ember_steel_") + weapon);
            if (this == VETERAN && Elites.Kind.SENTINEL.name().equals(kind))
                return Fittings.core("frost_iron_" + weapon);
            if (this == VETERAN || mob.getAttributeBaseValue(Attributes.MAX_HEALTH) >= 24)
                return Fittings.core("steel_" + weapon);
            return Fittings.core(weapon);
        }
    }

    /** Never issue a missing or reclassified rune as a shortcut to a pinnacle unlock. */
    static ItemStack advanced(Level level, String family, ItemStack head) {
        var key = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(ResourceLocation.fromNamespaceAndPath(Equipment.MOD, "advanced_" + family)).orElse(null);
        if (key == null || !RuneTiers.ADVANCED.equals(RuneTiers.tier(key))) return ItemStack.EMPTY;
        if (head.isEmpty()) return EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key, 1));
        var part = head.copy();
        part.enchant(key, 1);
        var layout = EnchantmentGrid.layout(part, part.getTagEnchantments());
        return layout != null && EnchantmentGrid.save(part, layout)
                && Enchanting.apply(part.copy(), List.of(part), false) ? part : head;
    }

    private static ItemStack spawnEquipment(ItemStack stack, Mob mob, Rank rank) {
        String type = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        var random = mob.getRandom();
        boolean elite = rank != Rank.COMMON;
        ItemStack core;
        if (type.endsWith("_sword") || type.endsWith("_axe") || type.endsWith("_pickaxe")) {
            String material = rank.blades.get(random.nextInt(rank.blades.size()));
            String shape = type.substring(type.indexOf('_') + 1);
            // Preserve enchanted templates (particularly Sweeping Edge) and ordinary village zombies.
            if (shape.equals("sword") && !stack.isEnchanted() && (mob.getType() == EntityType.PIGLIN
                    || mob.getType() == EntityType.ZOMBIFIED_PIGLIN || mob.getType() == EntityType.WITHER_SKELETON
                    || mob.getType() == EntityType.HUSK)) {
                shape = switch (random.nextInt(4)) {
                    case 0 -> "spear";
                    case 1 -> "dagger";
                    default -> "sword";
                };
            }
            core = Equipment.head(shape, material);
        } else if (type.endsWith("_shovel") || type.endsWith("_hoe")) {
            // These templates have no copper or alloy variants. Keep rare woods out of spawn loot.
            String material = switch (rank) {
                case COMMON -> random.nextBoolean() ? "stone" : "iron";
                case VETERAN -> random.nextBoolean() ? "iron" : "diamond";
                case BOSS -> "diamond";
            };
            core = Fittings.core(material + type.substring(type.indexOf('_')));
        } else if (stack.getItem() instanceof ArmorItem armor) {
            String plate = rank.plates.get(random.nextInt(rank.plates.size()));
            core = Fittings.core(plate + "_" + armor.getType().getName());
        } else if (stack.is(Items.BOW) || stack.is(Items.CROSSBOW)) {
            core = rank.rangedCore(mob, type);
        } else core = replacement(stack);
        core.set(DataComponents.ENCHANTMENTS, stack.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY));
        var template = EquipmentTemplate.forHead(core);
        if (elite && !stack.isEnchanted() && random.nextInt(8) == 0) {
            String family = switch (template) {
                case SPEAR, DAGGER -> "sharpness";
                case BOW -> "power";
                case HELMET, CHESTPLATE, LEGGINGS, BOOTS -> "protection";
                default -> "";
            };
            if (!family.isEmpty()) {
                var enhanced = advanced(mob.level(), family, core);
                if (!enhanced.isEmpty()) core = enhanced;
            }
        }
        ItemStack grip = switch (template) {
            case SPEAR -> WeaponGrip.create(elite ? "bone_long_shaft" : "long_shaft");
            case DAGGER -> WeaponGrip.create(elite ? "bone_short_grip" : "short_grip");
            case HELMET, CHESTPLATE, LEGGINGS, BOOTS -> elite && random.nextBoolean()
                    ? (rank == Rank.BOSS ? WeaponGrip.create("frost_iron_grip") : WeaponGrip.create("steel_grip"))
                    : !elite && random.nextInt(5) == 0 ? Materials.HARD_HORN.toStack()
                    : new ItemStack(elite ? Items.BONE : Items.STICK);
            default -> new ItemStack(elite ? Items.BONE : Items.STICK);
        };
        ItemStack tie = new ItemStack(elite ? Items.LEATHER : Items.STRING);
        ItemStack gear = template == EquipmentTemplate.SWORD
            ? EquipmentTemplate.SWORD.assemble(List.of(core, grip, Equipment.guard(PartGrades.key(core)), tie))
            : Equipment.assemble(core, grip, tie);
        if (gear.isEmpty()) return ItemStack.EMPTY;
        if (stack.is(Items.CROSSBOW) && stack.has(DataComponents.CHARGED_PROJECTILES))
            gear.set(DataComponents.CHARGED_PROJECTILES, stack.get(DataComponents.CHARGED_PROJECTILES));
        // Only generated equipment is recycled. Picked up player items never acquire this marker.
        CustomData.update(DataComponents.CUSTOM_DATA, gear, tag -> {
            tag.putBoolean(SPAWNED, true);
            tag.putFloat(PART_CHANCE, rank.dropChance);
        });
        return gear;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void outfit(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || event.loadedFromDisk()) return;
        if (event.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item && generated(item.getItem())) {
            // A mob can replace its weapon before dying. That drop bypasses LivingDropsEvent.
            var reward = salvage(item.getItem(), item.getRandom(), null);
            if (reward.isEmpty()) event.setCanceled(true);
            else item.setItem(reward);
            return;
        }
        if (!(event.getEntity() instanceof Mob mob)) return;
        Rank rank = null;
        for (EquipmentSlot slot : SLOTS) {
            ItemStack stack = mob.getItemBySlot(slot);
            if (!disabled(stack)) continue;
            if (rank == null) rank = Rank.of(mob);
            mob.setItemSlot(slot, spawnEquipment(stack, mob, rank));
            mob.setDropChance(slot, rank.dropChance);
        }
    }

    @SubscribeEvent
    public static void drops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob mob)) return;
        event.getDrops().removeIf(drop -> {
            var stack = drop.getItem();
            if (disabled(stack)) drop.setItem(replacement(stack));
            else if (generated(stack)) {
                var reward = salvage(stack, mob.getRandom(), mob);
                if (reward.isEmpty()) return true;
                drop.setItem(reward);
            }
            return false;
        });
    }

    /** Called inside vanilla's doMobLoot gate and NeoForge's captured drops collection.
     * Vanilla would otherwise roll a second chance, randomize wear and skip environmental deaths. */
    public static void dropIssuedEquipment(Mob mob) {
        for (var slot : SLOTS) {
            var stack = mob.getItemBySlot(slot);
            if (!generated(stack)) continue;
            mob.setItemSlot(slot, ItemStack.EMPTY);
            if (EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_EQUIPMENT_DROP)) continue;
            var reward = salvage(stack, mob.getRandom(), mob);
            if (!reward.isEmpty()) mob.spawnAtLocation(reward);
        }
    }

    /** Only issued gear is recycled. Restricted alloys never yield a usable part or their ingot. */
    static ItemStack salvage(ItemStack stack, RandomSource random, @javax.annotation.Nullable Mob owner) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!data.getBoolean(SPAWNED)) return stack;
        var parts = Equipment.parts(stack);
        if (parts.isEmpty()) return ItemStack.EMPTY;
        parts.removeIf(Equipment::inactive);
        if (parts.isEmpty()) return ItemStack.EMPTY;
        var part = parts.get(random.nextInt(parts.size()));
        float chance = data.contains(PART_CHANCE) ? data.getFloat(PART_CHANCE)
                : owner != null ? Rank.of(owner).dropChance : Rank.COMMON.dropChance;
        boolean keep = random.nextFloat() < chance;
        return switch (PartGrades.key(part)) {
            case "frost_iron", "ember_steel", "violet_steel", "dark_steel",
                 "white_gold", "red_gold", "violet_gold", "dark_gold",
                 "royal", "regal", "sepulchral" -> Materials.STEEL_INGOT.toStack();
            default -> keep ? part : Honing.supply(part).getDefaultInstance();
        };
    }

    public static boolean generated(ItemStack stack) {
        return Equipment.isEquipment(stack) && stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
            .copyTag().getBoolean(SPAWNED);
    }

    public static boolean sameRangedKind(ItemStack candidate, ItemStack current) {
        return Fittings.fitted(candidate) && Fittings.fitted(current)
                && (candidate.getItem() instanceof BowItem && current.getItem() instanceof BowItem
                    || candidate.getItem() instanceof CrossbowItem && current.getItem() instanceof CrossbowItem);
    }

    public static boolean usableProjectileWeapon(ItemStack stack) {
        return stack.getItem() instanceof ProjectileWeaponItem && !disabled(stack) && !Equipment.broken(stack);
    }

    // NeoForge supplies a mutable gameplay view. Leave the actual component and tooltip intact.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void enchantments(GetEnchantmentLevelEvent event) {
        if (disabled(event.getStack()) || Equipment.broken(event.getStack()))
            event.getEnchantments().removeIf(enchantment -> true);
        else EquippedRunes.filter(event);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void protectLegacyArmor(ArmorHurtEvent event) {
        event.getArmorMap().forEach((slot, entry) -> {
            if (disabled(entry.armorItemStack)) event.setNewDamage(slot, 0);
        });
    }

    @SubscribeEvent
    public static void attributes(ItemAttributeModifierEvent e) {
        if (disabled(e.getItemStack()) || Equipment.broken(e.getItemStack())) e.clearModifiers();
    }

    @SubscribeEvent
    public static void use(LivingEntityUseItemEvent.Start e) {
        if (disabled(e.getItem()) || Equipment.broken(e.getItem())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void swing(AttackEntityEvent e) {
        if (disabled(e.getEntity().getMainHandItem())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void speed(PlayerEvent.BreakSpeed e) {
        if (disabled(e.getEntity().getMainHandItem())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void block(PlayerInteractEvent.RightClickBlock e) {
        if (disabled(e.getItemStack()) || Equipment.broken(e.getItemStack())) e.setUseItem(net.neoforged.neoforge.common.util.TriState.FALSE);
    }

    @SubscribeEvent
    public static void air(PlayerInteractEvent.RightClickItem e) {
        if (disabled(e.getItemStack()) || Equipment.broken(e.getItemStack()) && !Equipment.canSwap(e.getEntity(), e.getItemStack()))
            e.setCanceled(true);
    }

    @SubscribeEvent
    public static void entity(PlayerInteractEvent.EntityInteract e) {
        if (disabled(e.getItemStack()) || Equipment.broken(e.getItemStack())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void entityAt(PlayerInteractEvent.EntityInteractSpecific e) {
        if (disabled(e.getItemStack()) || Equipment.broken(e.getItemStack())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent e) {
        if (disabled(e.getItemStack())) e.getToolTip().add(Component.translatable("message.the_ancient_souls.disabled").withStyle(ChatFormatting.RED));
        if (Fittings.fitted(e.getItemStack())) e.getToolTip().add(Component.translatable(
            Equipment.broken(e.getItemStack()) ? "tooltip.the_ancient_souls.gear_broken" : "tooltip.the_ancient_souls.gear_level",
            Equipment.level(e.getItemStack())).withStyle(ChatFormatting.GOLD));
    }

    public static void register(IEventBus bus) {
        var modifiers = DeferredRegister.create(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, Equipment.MOD);
        modifiers.register("replace_gear", () -> ReplaceGear.CODEC);
        modifiers.register(bus);
        // NeoForge provides its own overrides for vanilla tools. Load ours after them.
        bus.addListener((net.neoforged.neoforge.event.AddPackFindersEvent event) ->
            event.addPackFinders(ResourceLocation.fromNamespaceAndPath(Equipment.MOD, "gear_recipes"),
                net.minecraft.server.packs.PackType.SERVER_DATA, Component.literal("The Ancient Souls · Equipment"),
                net.minecraft.server.packs.repository.PackSource.BUILT_IN, true,
                net.minecraft.server.packs.repository.Pack.Position.TOP));
    }

    public static final class ReplaceGear extends LootModifier {
        private static final ResourceLocation CROSSING = ResourceLocation.fromNamespaceAndPath(
                Equipment.MOD, "chests/sky_crossing");
        private static final ResourceLocation ADVANCED_CROSSING = CROSSING.withSuffix("_advanced");
        static final MapCodec<ReplaceGear> CODEC = RecordCodecBuilder.mapCodec(i -> codecStart(i).apply(i, ReplaceGear::new));
        ReplaceGear(LootItemCondition[] conditions) { super(conditions); }
        @Override protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
            loot.replaceAll(GearPolicy::replacement);
            var table = context.getQueriedLootTableId();
            if ((CROSSING.equals(table) || ADVANCED_CROSSING.equals(table)) && context.getRandom().nextInt(6) == 0) {
                var book = advanced(context.getLevel(), "unbreaking", ItemStack.EMPTY);
                if (!book.isEmpty()) loot.add(book);
            }
            return loot;
        }
        @Override public MapCodec<? extends IGlobalLootModifier> codec() { return CODEC; }
    }
}
