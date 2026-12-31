package dev.theancientsouls.enchant;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import java.util.*;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.GrindstoneEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Enchanting {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final net.neoforged.neoforge.registries.DeferredItem<Item> LEDGER =
        ITEMS.registerSimpleItem("enchantment_ledger", new Item.Properties().stacksTo(1));

    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MOD_ID);
    static final java.util.function.Supplier<MenuType<Ledger>> LEDGER_MENU = MENUS.register("enchantment_ledger",
        () -> new MenuType<>(Ledger::new, FeatureFlags.VANILLA_SET));
    static final java.util.function.Supplier<MenuType<RuneMenu>> RUNE_MENU = MENUS.register("rune_table",
        () -> new MenuType<>((id, inv) -> new RuneMenu(id, inv.player, net.minecraft.core.BlockPos.ZERO, false), FeatureFlags.VANILLA_SET));
    static final java.util.function.Supplier<MenuType<RuneMenu>> GRIND_MENU = MENUS.register("rune_grindstone",
        () -> new MenuType<>((id, inv) -> new RuneMenu(id, inv.player, net.minecraft.core.BlockPos.ZERO, true), FeatureFlags.VANILLA_SET));

    public static void register(IEventBus bus) { ITEMS.register(bus); MENUS.register(bus); }

    static Component text(String key, Object... args) {
        return Component.translatable("runes." + MOD_ID + "." + key, args);
    }

    /** Pair the lowest equal levels first, including newly produced levels. */
    public static int combine(int... levels) {
        TreeSet<Integer> bits = new TreeSet<>();
        for (int level : levels) {
            if (level < 1) continue;
            while (!bits.add(level)) { bits.remove(level); level++; }
        }
        return bits.isEmpty() ? 0 : bits.last();
    }

    public static boolean isPart(ItemStack part) {
        return Equipment.isHead(part) || Equipment.isBinding(part) || Equipment.isHandle(part) || Equipment.isGuard(part);
    }

    static int cap(Holder<Enchantment> key) {
        var rule = dev.theancientsouls.workshop.Workshop.current().runes().get(key.getRegisteredName());
        return rule == null ? key.value().getMaxLevel() : rule.cap();
    }

    /** Physical part indices. A problem confined to one part has no second index. */
    public record Conflict(int first, int second, Component reason) {}

    private record Contribution(int first, List<Integer> active) {}

    /** Partial previews may pass empty slots. The required equipment type is known once the head is in place. */
    @Nullable
    public static Conflict conflict(List<ItemStack> parts) {
        return evaluate(parts, null, false);
    }

    /** Apply only to the assembled stack. Match the preview in one pass, including dormant runes. */
    public static boolean apply(ItemStack result, List<ItemStack> parts, boolean broken) {
        if (evaluate(parts, broken ? null : result, false) != null) return false;
        if (broken) result.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        return true;
    }

    /** A reload can make existing runes incompatible. Never cancel durability loss or change the
     * saved pieces. Recompute the effective enchantments from them on every subsequent wear. */
    public static void applyWear(ItemStack result, List<ItemStack> parts, boolean broken) {
        if (broken || evaluate(parts, result, true) != null)
            result.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
    }

    @Nullable
    private static Conflict evaluate(List<ItemStack> parts, @Nullable ItemStack result, boolean wear) {
        Map<Holder<Enchantment>, Contribution> seen = null;
        Set<Holder<Enchantment>> dormant = null;
        Target target = null;
        for (int i = 0; i < parts.size(); i++) {
            ItemStack part = parts.get(i);
            if (part.isEmpty()) continue;
            // Only stored runes occupy cells and follow the part. Gameplay hooks can
            // temporarily add or suppress levels, including on damaged equipment.
            var entries = part.getTagEnchantments();
            if (entries.isEmpty()) continue;
            if (seen == null) {
                seen = new LinkedHashMap<>();
                if (!parts.getFirst().isEmpty()) target = new Target(parts.getFirst());
            }
            // Registry order may change on reload. Keep the first reported pair reproducible.
            Collection<Holder<Enchantment>> keys = entries.keySet();
            if (keys.size() > 1) {
                var sorted = new ArrayList<>(keys);
                sorted.sort(Comparator.comparing(Holder::getRegisteredName));
                keys = sorted;
            }
            boolean active = result != null && !Equipment.inactive(part);
            for (var key : keys) {
                int level = entries.getLevel(key);
                int limit = cap(key);
                if (level > limit && !EnchantmentGrid.grandfathered(part,key,level))
                    return new Conflict(i, -1, text("over_cap", key.value().description(), limit));
                var contribution = seen.get(key);
                if (contribution == null) {
                    if (target != null && !target.supports(key))
                        return new Conflict(i, -1, text("unsupported", key.value().description()));
                    for (var other : seen.entrySet()) {
                        if (RuneTiers.compatible(other.getKey(), key)) continue;
                        if (wear) {
                            if (dormant == null) dormant = new HashSet<>();
                            dormant.add(other.getKey());
                            dormant.add(key);
                            continue;
                        }
                        int first = other.getValue().first();
                        return new Conflict(first, first == i ? -1 : i, text("conflict",
                                other.getKey().value().description(), key.value().description()));
                    }
                    contribution = new Contribution(i, result == null ? List.of() : new ArrayList<>(parts.size()));
                    seen.put(key, contribution);
                }
                if (active) contribution.active().add(level);
            }
            if (!EnchantmentGrid.fits(part,entries))
                return new Conflict(i, -1, text("invalid_grid"));
        }
        if (result != null && seen == null) {
            result.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        } else if (result != null) {
            if (dormant != null) seen.keySet().removeAll(dormant);
            var assembled = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            seen.forEach((key, contribution) -> {
                var levels = contribution.active();
                if (!levels.isEmpty()) assembled.set(key, levels.size() == 1 ? levels.getFirst()
                        : combine(levels.stream().mapToInt(Integer::intValue).toArray()));
            });
            result.set(DataComponents.ENCHANTMENTS, assembled.toImmutable());
        }
        return null;
    }

    private static Item proxy(ItemStack part) {
        String path = BuiltInRegistries.ITEM.getKey(part.getItem()).getPath();
        if (path.startsWith("core_")) {
            String vanilla = path.substring(5).replace("frost_iron_", "iron_").replace("ember_steel_", "iron_");
            var proxy = BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(vanilla));
            if (proxy != Items.AIR) return proxy;
            if (path.endsWith("_hoe")) return Items.WOODEN_HOE;
            if (path.endsWith("_shovel")) return Items.WOODEN_SHOVEL;
        }
        return path.endsWith("_pickaxe_head") ? Items.IRON_PICKAXE : path.endsWith("_axe_head") ? Items.IRON_AXE
            : path.contains("crossbow") ? Items.CROSSBOW : path.contains("bow") ? Items.BOW
            : path.contains("chestplate") ? Items.IRON_CHESTPLATE : path.contains("helmet") ? Items.IRON_HELMET
            : path.contains("leggings") ? Items.IRON_LEGGINGS : path.contains("boots") ? Items.IRON_BOOTS : Items.IRON_SWORD;
    }

    // Packs can target the finished modular item directly, or use the conventional vanilla tags.
    private record Target(Item product, Item vanilla, boolean thrust) {
        Target(ItemStack head) {
            this(Equipment.product(head), proxy(head), EquipmentTemplate.forHead(head) == EquipmentTemplate.SPEAR
                    || EquipmentTemplate.forHead(head) == EquipmentTemplate.DAGGER);
        }

        boolean supports(Holder<Enchantment> key) {
            // Thrusts share ordinary melee enchantments with swords. They have no sweep attack.
            if (thrust && key.is(Enchantments.SWEEPING_EDGE)) return false;
            var items = key.value().definition().supportedItems();
            return product != Items.AIR && (items.contains(product.builtInRegistryHolder())
                    || items.contains(vanilla.builtInRegistryHolder()));
        }
    }

    // Resolve only after item setup. Cache item identities, never a data pack's current enchantment tags.
    private static final class FittingTargets {
        static final Map<Item, Set<Target>> ITEMS = build();

        private static Map<Item, Set<Target>> build() {
            var products = new HashMap<Item, Set<Target>>();
            for (var template : EquipmentTemplate.values()) {
                var targets = template.options(0).stream().map(Target::new).distinct().toList();
                for (int column = 1; column < template.size(); column++) {
                    if (template.storageIndex(column) == 3) continue;
                    for (var fitting : template.options(column)) {
                        if (!template.accepts(column, fitting)) continue;
                        products.computeIfAbsent(fitting.getItem(), ignored -> new LinkedHashSet<>()).addAll(targets);
                    }
                }
            }
            return products;
        }
    }

    static boolean supported(ItemStack part, Holder<Enchantment> key) {
        // A shaft or a short grip fits only its own weapon. Armour linings cannot
        // offer tool enchantments just because both occupy the third socket.
        if (Equipment.isHandle(part) || Equipment.isBinding(part)) {
            for (Target target : FittingTargets.ITEMS.getOrDefault(part.getItem(), Set.of()))
                if (target.supports(key)) return true;
            return false;
        }
        return (Equipment.isHead(part) || Equipment.isGuard(part)) && new Target(part).supports(key);
    }

    static int put(ItemStack part, Holder<Enchantment> key, int level) {
        return put(part,key,level,null);
    }

    static int put(ItemStack part, Holder<Enchantment> key, int level, Map<Holder<Enchantment>, Integer> layout) {
        if (part.getCount() != 1) return 0;
        boolean book = part.is(Items.ENCHANTED_BOOK);
        if (!book && !supported(part, key)) return 0;
        var runes = new ItemEnchantments.Mutable(EnchantmentHelper.getEnchantmentsForCrafting(part));
        int prior = runes.getLevel(key);
        if (level < 1 || prior > level) return 0;
        if (prior == level) level++;
        if (level > RuneTiers.limit(key,book)) return 0;
        for (var other : runes.keySet())
            if (!other.equals(key) && !RuneTiers.compatible(other, key)) return 0;
        runes.set(key, level);
        var updated = runes.toImmutable();
        if (!book && layout == null) {
            layout = EnchantmentGrid.layout(part, updated);
            if (layout == null) return 0;
        }
        var original = part.getTagEnchantments();
        EnchantmentHelper.setEnchantments(part, updated);
        if (!book && !EnchantmentGrid.save(part, layout)) {
            EnchantmentHelper.setEnchantments(part,original);
            return 0;
        }
        part.remove(DataComponents.REPAIR_COST);
        return level;
    }

    @SubscribeEvent
    public static void anvil(AnvilUpdateEvent event) {
        BookPlan.update(event);
    }

    @SubscribeEvent
    public static void grind(GrindstoneEvent.OnPlaceItem event) {
        for (var input : List.of(event.getTopItem(), event.getBottomItem())) {
            if (Equipment.isEquipment(input) || (isPart(input) && input.isEnchanted())) {
                event.setCanceled(true);
                return;
            }
        }
    }

    @SubscribeEvent
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || event.getUseBlock() == net.neoforged.neoforge.common.util.TriState.FALSE) return;
        var state = event.getLevel().getBlockState(event.getPos());
        boolean grind = state.is(Blocks.GRINDSTONE);
        if (!grind && !state.is(Blocks.ENCHANTING_TABLE)) return;
        var player = event.getEntity();
        // The book and reagents go in real slots after opening. Let players sneak-place blocks.
        if (player.isSecondaryUseActive() && event.getItemStack().getItem() instanceof BlockItem) {
            event.setUseBlock(net.neoforged.neoforge.common.util.TriState.FALSE);
            return;
        }
        // The vanilla grindstone still handles non-modular disenchanting and repairs.
        if (grind && player.isShiftKeyDown() && player.getMainHandItem().isEmpty()
                && player.getOffhandItem().isEmpty()) return;
        event.setCancellationResult(InteractionResult.sidedSuccess(player.level().isClientSide));
        event.setCanceled(true);
        if (player.level().isClientSide || event.getHand() != InteractionHand.MAIN_HAND || player.isSpectator()) return;
        player.openMenu(new SimpleMenuProvider((id, inv, user) -> new RuneMenu(id, user, event.getPos(), grind),
                text(grind ? "grind" : "table")));
    }
}
