package dev.theancientsouls.guide;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.expedition.ExpeditionItems;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.food.CampKitchen;
import dev.theancientsouls.food.Food;
import dev.theancientsouls.landmarks.Landmarks;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.souls.Souls;
import dev.theancientsouls.trauma.FieldMedicine;
import dev.theancientsouls.trauma.Trauma;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.guide.Milestone.*;
import static java.util.Map.entry;

/** Observe the player's own items even before they first open the guide. Never inspect menu previews. */
@EventBusSubscriber(modid = MOD_ID)
public final class GuideDiscovery {
    private GuideDiscovery() {}

    // Resolve deferred items only after registration, on the first server-side observation.
    private static final class Finds {
        static Item item(String id) {
            return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID, id));
        }
        static final Map<Item, Milestone> ITEMS = Map.ofEntries(
                entry(Materials.STONE_BLANK.get(), STONE), entry(Materials.PLANT_FIBER.get(), FIBER),
                entry(Materials.ASSEMBLY_TABLE.get().asItem(), TABLE), entry(Items.IRON_INGOT, IRON),
                entry(Items.CLAY_BALL, CLAY), entry(item("flask"), FLASK), entry(item("clean_water"), FLASK),
                entry(item("raw_water"), WATER), entry(Items.CAMPFIRE, FIRE), entry(Items.SOUL_CAMPFIRE, FIRE),
                entry(Food.STEW.get(), MEAL), entry(Food.CARROT.get(), MEAL), entry(CampKitchen.SOUP.get(), MEAL),
                entry(Materials.BRONZE_INGOT.get(), BRONZE), entry(Materials.STEEL_INGOT.get(), STEEL),
                entry(Enchanting.LEDGER.get(), LEDGER), entry(Trauma.BANDAGE.get(), BANDAGE),
                entry(FieldMedicine.ADVANCED_BANDAGE.get(), BANDAGE), entry(FieldMedicine.EMERGENCY_BANDAGE.get(), BANDAGE),
                entry(FieldMedicine.DRESSING.get(), BANDAGE), entry(FieldMedicine.SPLINT.get(), BANDAGE),
                entry(Materials.HARD_HORN.get(), HORN), entry(Materials.FROST_IRON_INGOT.get(), FROST),
                entry(Materials.REDCRAG_SCALE.get(), SCALE), entry(Materials.EMBER_CORE.get(), EMBER),
                entry(Materials.EMBER_STEEL_INGOT.get(), EMBERSTEEL), entry(Materials.AETHER_CRYSTAL.get(), CRYSTAL),
                entry(Items.ELYTRA, WING), entry(Bosses.FROST.get(), GUARDIAN),
                entry(Bosses.EMBER.get(), GUARDIAN), entry(Bosses.WIND.get(), GUARDIAN),
                entry(ExpeditionItems.ECHO_SHARD.get(), PRESSURE), entry(ExpeditionItems.SPIRE_SEAL.get(), SPIRE),
                entry(ExpeditionOres.RIME_GEM.get(), ORES), entry(ExpeditionOres.PYRE_GEM.get(), ORES),
                entry(ExpeditionOres.CHIME_GEM.get(), ORES), entry(Potential.CRYSTAL.get(), POTENTIAL),
                entry(item("ring_basalt"), MAZE), entry(item("censer_heart"), MAZE), entry(item("folded_star"), MAZE),
                entry(item("tide_pearl"), SANCTUM), entry(item("brand_core"), CITADEL), entry(item("veil_fin"), COURT),
                entry(item("pain_patch"), BANDAGE));
    }

    private static void observe(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        PhaseTwoDiscovery.item(player, stack);
        var find = Finds.ITEMS.get(stack.getItem());
        if (find != null) {
            find.mark(player);
            if (find == WATER) FLASK.mark(player);
        }
        if (stack.is(Items.ENCHANTED_BOOK)) {
            var spells = stack.get(DataComponents.STORED_ENCHANTMENTS);
            if (spells != null) for (var spell : spells.keySet()) {
                if (spell.is(net.minecraft.world.item.enchantment.Enchantments.SMITE)
                        || spell.is(net.minecraft.world.item.enchantment.Enchantments.BANE_OF_ARTHROPODS)
                        || spell.unwrapKey().map(k -> k.location().getNamespace().equals(MOD_ID)
                                && k.location().getPath().endsWith("_slayer")).orElse(false)) SLAYERS.mark(player);
                switch (RuneTiers.tier(spell)) {
                    case RuneTiers.ADVANCED -> { ADVANCED.mark(player); GREATER_RUNES.mark(player); }
                    case RuneTiers.PINNACLE -> { PINNACLE.mark(player); GREATER_RUNES.mark(player); }
                    case RuneTiers.STANDARD -> STANDARD.mark(player);
                }
            }
        }
        if (stack.is(ItemTags.LOGS)) WOOD.mark(player);
        if (stack.is(ItemTags.BEDS)) BED.mark(player);
        if (stack.is(Items.FILLED_MAP) && stack.has(DataComponents.MAP_ID)) MAP.mark(player);
        if (Equipment.isEquipment(stack)) {
            var parts = Equipment.parts(stack);
            if (parts.isEmpty()) return;
            var template = EquipmentTemplate.forParts(parts);
            if (template != null) {
                BLUEPRINTS.mark(player);
                if (template.armor() || template == EquipmentTemplate.BOW || template == EquipmentTemplate.CROSSBOW)
                    FITTINGS.mark(player);
            }
            switch (template) {
                case null -> { return; }
                case AXE, DOUBLE_AXE -> AXE.mark(player);
                case PICKAXE -> PICK.mark(player);
                case SWORD, SPEAR, DAGGER -> SWORD.mark(player);
                case HELMET, CHESTPLATE, LEGGINGS, BOOTS -> {
                    MAIL.mark(player);
                    if (ArmorSets.piece(stack).frameActive()) FRAMES.mark(player);
                }
                default -> {}
            }
            // The assembled stack can hide runes on a damaged part, or contain unrelated enchantments.
            for (var part : parts) if (part.isEnchanted()) {
                RUNE.mark(player);
                break;
            }
        } else if (stack.isEnchanted() && (Equipment.isHead(stack) || Equipment.isGuard(stack)
                || Equipment.isHandle(stack) || Equipment.isBinding(stack))) {
            RUNE.mark(player);
        }
    }

    private static final Map<ServerPlayer, Watch> WATCHES = new WeakHashMap<>();

    private static final class Watch {
        private int revision;
        private final ItemStack[] equipment;
        private CompoundTag rack;
        private BlockPos lastCache;
        private long readAgainAt;

        Watch(ServerPlayer player) {
            equipment = new ItemStack[player.getInventory().getContainerSize()];
        }

        void inventory(ServerPlayer player) {
            var inv = player.getInventory();
            revision = inv.getTimesChanged();
            boolean armorChanged = false;
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack stack = inv.getItem(i);
                if (Equipment.isEquipment(stack)) {
                    // Parts are validated and copied only for new/changed assemblies.
                    if (equipment[i] != null && ItemStack.matches(stack, equipment[i])) continue;
                    armorChanged |= stack.getItem() instanceof ArmorItem;
                    equipment[i] = stack.copy();
                } else equipment[i] = null;
                observe(player, stack);
            }
            // A pair may still count when both frames are broken. Frame discovery is never a prerequisite.
            if (armorChanged && !SETS.done(player) && ArmorSets.inspect(player).total() > 0) SETS.mark(player);
            // Accessories.replace always replaces the entire record. Don't decode an unchanged pack.
            if (PACK.done(player) && CHARM.done(player)) return;
            var next = PlayerState.permanent(player).get("accessories");
            if (next == rack) return;
            rack = next instanceof CompoundTag tag ? tag : null;
            if (rack == null) return;
            var worn = Accessories.decode(player, rack);
            if (worn == null) return;
            if (!worn.get(0).isEmpty()) PACK.mark(player);
            if (!worn.get(2).isEmpty() || !worn.get(3).isEmpty() || !worn.get(4).isEmpty()) CHARM.mark(player);
        }
    }

    // Restore facts verifiable in older worlds, without inventing past actions such as a completed trip.
    public static void scan(ServerPlayer player) {
        if (player.isSpectator() || !player.isAlive()) return;
        var watch = new Watch(player);
        WATCHES.put(player, watch);
        watch.inventory(player);
        PhaseTwoDiscovery.visit(player);
        if (player.level().dimension() == Level.NETHER) NETHER.mark(player);
        if (player.level().dimension() == Level.END) END.mark(player);
        if (PlayerState.souls(player) > 0) SOUL.mark(player);
        for (String id : Souls.IDS) {
            if (PlayerState.skill(player, id) > 1) SKILL.mark(player);
            if (PlayerState.perk(player, id) > 0) PERK.mark(player);
        }
        if (WAYSTONE.done(player)) return;
        var network = PlayerState.permanent(player).getCompound("waystones");
        for (String dimension : network.getAllKeys()) {
            var sites = network.getCompound(dimension);
            for (String key : sites.getAllKeys()) {
                if (sites.contains(key, Tag.TAG_LONG) && key.equals(Long.toString(sites.getLong(key)))) {
                    WAYSTONE.mark(player);
                    return;
                }
            }
        }
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) scan(player);
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) scan(player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) WATCHES.remove(player);
    }

    // Wait until the inventory is out of the way. A cache may be read even after it has been looted.
    @SubscribeEvent
    public static void closeCache(PlayerContainerEvent.Close event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getContainer() instanceof ChestMenu menu
                && menu.getContainer() instanceof BarrelBlockEntity barrel) readInscription(player, barrel);
    }

    static boolean readInscription(ServerPlayer player, BarrelBlockEntity barrel) {
        var level = player.serverLevel();
        var pos = barrel.getBlockPos();
        if (!player.isAlive() || player.isSpectator() || barrel.getLevel() != level || barrel.isRemoved()
                || !level.hasChunkAt(pos) || !barrel.stillValid(player)
                || Landmarks.challengeOrigin(level, pos) == null) return false;
        var watch = WATCHES.get(player);
        if (watch != null) {
            if (pos.equals(watch.lastCache) && level.getGameTime() < watch.readAgainAt) return false;
            watch.lastCache = pos;
            watch.readAgainAt = level.getGameTime() + 200;
        }
        String inscription = "guide." + MOD_ID + ".inscription.";
        String site = level.dimension() == Level.OVERWORLD ? "snow" : level.dimension() == Level.NETHER ? "fire" : "sky";
        var text = Component.translatable(inscription + site).withStyle(ChatFormatting.AQUA);
        player.sendSystemMessage(text.append("\n").append(
                Component.translatable(inscription + "challenge", Component.keybind("key.sneak"),
                        Component.keybind("key.use")).withStyle(ChatFormatting.GRAY)));
        return true;
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isSpectator() || !player.isAlive()) {
            WATCHES.remove(player);
            return;
        }
        if (player.tickCount % 10 == 0) PhaseTwoDiscovery.visit(player);
        if (!player.isCreative() && player.tickCount % 10 == 0) {
            var window = WorldEvents.active(player.serverLevel(), player.blockPosition());
            if (window != null) {
                LOCAL_EVENTS.mark(player);
                switch (window.kind()) {
                    case HUNT -> HUNT.mark(player);
                    case TIDE -> TIDE.mark(player);
                    case DRIFT -> DRIFT.mark(player);
                }
            }
        }
        var watch = WATCHES.get(player);
        if (watch == null || watch.equipment.length != player.getInventory().getContainerSize()) scan(player);
        // Direct slot replacements and equipment edits do not always increment the inventory counter.
        else if (watch.revision != player.getInventory().getTimesChanged() || player.tickCount % 10 == 0)
            watch.inventory(player);
    }

    // A pickup or crafted result may be used up before the next inventory check.
    private static void obtained(Player owner, ItemStack stack) {
        if (owner instanceof ServerPlayer player && player.isAlive() && !player.isSpectator()) observe(player, stack);
    }

    @SubscribeEvent
    public static void pickup(ItemEntityPickupEvent.Post event) {
        obtained(event.getPlayer(), event.getOriginalStack());
    }

    @SubscribeEvent
    public static void craft(PlayerEvent.ItemCraftedEvent event) {
        obtained(event.getEntity(), event.getCrafting());
    }

    @SubscribeEvent
    public static void smelt(PlayerEvent.ItemSmeltedEvent event) {
        obtained(event.getEntity(), event.getSmelting());
    }
}
