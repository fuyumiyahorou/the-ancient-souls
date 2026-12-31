package dev.theancientsouls.exploration;

import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.item.component.MapItemColor;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.landmarks.FrontierRuin.CITY;
import static dev.theancientsouls.landmarks.FrontierRuin.CROSSING;

/** A chart points to an actual cache, never a predicted generation position or a waystone. */
@EventBusSubscriber(modid = MOD_ID)
public final class SiteMaps {
    public static final String MARKER = MOD_ID + ":site";
    private static final String TYPE = MOD_ID + ":site_type";
    private static final String CHART_ISSUED = MOD_ID + ":site_chart_issued";

    private SiteMaps() {}

    @SubscribeEvent
    public static void cartographers(VillagerTradesEvent event) {
        if (event.getType() == VillagerProfession.CARTOGRAPHER)
            event.getTrades().get(2).add((trader, random) -> trader.level() instanceof ServerLevel level
                    ? offer(level, trader.blockPosition()) : null);
    }

    public static MerchantOffer offer(ServerLevel level, BlockPos origin) {
        return offer(level, origin, SiteDirectory.RANGE);
    }

    static MerchantOffer offer(ServerLevel level, BlockPos origin, int range) {
        if (!level.getServer().isSameThread() || level.dimension() != Level.OVERWORLD
                || !level.isInWorldBounds(origin) || !level.getWorldBorder().isWithinBounds(origin)) return null;
        return listing(level, SiteDirectory.get(level).find(level, origin, range));
    }

    private static MerchantOffer listing(ServerLevel level, SiteDirectory.Site site) {
        if (site == null) return null;
        return new MerchantOffer(new ItemCost(Items.EMERALD, 10), Optional.of(new ItemCost(Items.COMPASS)),
                draw(level, site), 8, 10, .2f);
    }

    // Ordinary apprentice rolls stay random. Half of cartographers can also
    // acquire a first chart later, after nearby chunks have been explored.
    // Decide by persistent identity, never by a new roll on each interaction.
    // This hook precedes Villager.startTrading, so vanilla applies reputation
    // and Hero of the Village to the new offer exactly once with all the others.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void visit(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Villager seller) || seller.getType() != EntityType.VILLAGER
                || !(seller.level() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD
                || !level.getServer().isSameThread() || event.getEntity().level() != level
                || !seller.isAlive() || seller.isBaby() || seller.isTrading() || seller.isSleeping()
                || event.getEntity().isSpectator() || event.getEntity().isSecondaryUseActive()
                || event.getItemStack().getItem() instanceof SpawnEggItem
                || event.getItemStack().is(Items.NAME_TAG) && event.getItemStack().has(DataComponents.CUSTOM_NAME)) return;
        var data = seller.getVillagerData();
        if (data.getProfession() != VillagerProfession.CARTOGRAPHER || data.getLevel() < 2
                || (seller.getUUID().hashCode() & 1) != 0
                || !level.isInWorldBounds(seller.blockPosition()) || !level.getWorldBorder().isWithinBounds(seller.blockPosition())
                || seller.getPersistentData().getBoolean(CHART_ISSUED)) return;

        var offers = seller.getOffers();
        if (offers.isEmpty()) return;
        if (offers.stream().noneMatch(o -> isSiteChart(o.getResult()))) {
            var extra = listing(level, SiteDirectory.get(level).findOnVisit(level, seller));
            if (extra == null) return;
            offers.add(extra);
        }
        // Also remember an existing vanilla-roll chart, including sold-out
        // ones. Pruning a destroyed cache must never mint fresh stock on reopen.
        seller.getPersistentData().putBoolean(CHART_ISSUED, true);
    }

    // Recheck persisted offers when the screen opens, before vanilla sends the trade list.
    @SubscribeEvent
    public static void open(PlayerContainerEvent.Open event) {
        if (event.getContainer() instanceof MerchantMenu menu && event.getEntity().level() instanceof ServerLevel level
                && level.getServer().isSameThread()) {
            menu.getOffers().removeIf(offer -> {
                var result = offer.getResult();
                return result.is(Items.FILLED_MAP) && (obsolete(level, result)
                        || ResourceMaps.survey(level).obsolete(result));
            });
        }
    }

    // A damaged chart is still our listing. Do not replace a sold-out offer
    // just because its saved decoration or map ID was lost.
    private static boolean isSiteChart(ItemStack stack) {
        if (!stack.is(Items.FILLED_MAP)) return false;
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        return data.contains(MARKER) || data.contains(TYPE)
                || stack.getOrDefault(DataComponents.MAP_DECORATIONS, MapDecorations.EMPTY).decorations().containsKey(MARKER);
    }

    static boolean obsolete(ServerLevel level, ItemStack stack) {
        if (!isSiteChart(stack)) return false;
        var pos = target(stack);
        if (pos == null || level.dimension() != Level.OVERWORLD && level.dimension() != Level.END) return true;
        // An intact barrel alone is insufficient. Vanilla discards non-player
        // icons outside the central 63 pixels in either direction.
        var map = MapItem.getSavedData(stack, level);
        if (map == null || map.dimension != level.dimension()) return true;
        int reach = 63 << map.scale;
        if (Math.abs((long)pos.getX() - map.centerX) > reach
                || Math.abs((long)pos.getZ() - map.centerZ) > reach) return true;
        var type = stack.get(DataComponents.CUSTOM_DATA).copyTag().getString(TYPE);
        return !SiteDirectory.get(level).valid(level, pos, type);
    }

    public static BlockPos target(ItemStack stack) {
        if (!stack.is(Items.FILLED_MAP) || !stack.has(DataComponents.MAP_ID)) return null;
        var marker = stack.getOrDefault(DataComponents.MAP_DECORATIONS, MapDecorations.EMPTY).decorations().get(MARKER);
        if (marker == null || !marker.type().equals(MapDecorationTypes.RED_X)) return null;
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.contains(MARKER, Tag.TAG_LONG)) return null;
        var pos = BlockPos.of(tag.getLong(MARKER));
        return pos.getX() == marker.x() && pos.getZ() == marker.z() ? pos : null;
    }

    static ItemStack draw(ServerLevel level, SiteDirectory.Site site) {
        BlockPos pos = site.pos();
        // Vanilla drops non-player markers beyond 63 map pixels. Keep the site in
        // the middle half even on negative map seams, on a four-block pixel grid.
        var fresh = MapItemSavedData.createFresh(pos.getX(), pos.getZ(), (byte)2, true, true, level.dimension());
        var tag = fresh.save(new CompoundTag(), level.registryAccess());
        tag.putInt("xCenter", (pos.getX() & ~255) + 128);
        tag.putInt("zCenter", (pos.getZ() & ~255) + 128);
        var map = MapItemSavedData.load(tag, level.registryAccess());
        terrain(level, map);
        var id = level.getFreeMapId();
        level.setMapData(id, map);
        var stack = new ItemStack(Items.FILLED_MAP);
        stack.set(DataComponents.MAP_ID, id);
        MapItemSavedData.addTargetDecoration(stack, pos, MARKER, MapDecorationTypes.RED_X);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, data -> {
            data.putLong(MARKER, pos.asLong());
            data.putString(TYPE, site.kind());
        });
        MapColor color = switch (site.kind()) {
            case CITY -> MapColor.COLOR_CYAN;
            case CROSSING -> MapColor.COLOR_PURPLE;
            case SiteDirectory.TOMB -> MapColor.ICE;
            default -> MapColor.TERRACOTTA_ORANGE;
        };
        stack.set(DataComponents.MAP_COLOR, new MapItemColor(color.col));
        stack.set(DataComponents.ITEM_NAME, Component.translatable("filled_map." + MOD_ID + "." + site.kind()));
        String clue = site.kind().equals(CITY) || site.kind().equals(CROSSING) ? site.kind() : "site";
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("lore." + MOD_ID + "." + clue).withStyle(ChatFormatting.GRAY))));
        return stack;
    }

    // Coarse ink contours around water, mountains and forests. No terrain or
    // container lookups in remote chunks. Vanilla fills in detail while exploring.
    public static void terrain(ServerLevel level, MapItemSavedData map) {
        int[][] samples = new int[17][17];
        int seaLevel = level.getChunkSource().getGenerator().getSeaLevel();
        boolean outer = level.dimension() == Level.END;
        if (outer) seaLevel = 64;
        int y = seaLevel >> 2;
        for (int x = 0; x <= 16; x++) for (int z = 0; z <= 16; z++) {
            int bx = map.centerX + (x - 8) * 32, bz = map.centerZ + (z - 8) * 32;
            var pos = new BlockPos(bx, seaLevel, bz);
            if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)) continue;
            var chunk = level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
            var biome = chunk == null ? level.getUncachedNoiseBiome(bx >> 2, y, bz >> 2)
                    : chunk.getNoiseBiome(bx >> 2, y, bz >> 2);
            samples[x][z] = outer ? (biome.is(net.minecraft.world.level.biome.Biomes.SMALL_END_ISLANDS)
                    || biome.is(dev.theancientsouls.end.islands.IslandBands.SEA) ? -1 : 2)
                    : biome.is(BiomeTags.WATER_ON_MAP_OUTLINES) ? -1
                    : biome.is(BiomeTags.IS_MOUNTAIN) ? 2 : biome.is(BiomeTags.IS_FOREST) ? 1 : 0;
        }
        for (int x = 1; x < 127; x++) for (int z = 1; z < 127; z++) {
            int i = x / 8, j = z / 8, u = x % 8, v = z % 8;
            int tone = (samples[i][j] * (8 - u) + samples[i+1][j] * u) * (8 - v)
                    + (samples[i][j+1] * (8 - u) + samples[i+1][j+1] * u) * v;
            if (tone < -32 && z % 2 == 0)
                map.setColor(x, z, MapColor.COLOR_ORANGE.getPackedId(MapColor.Brightness.LOW));
            else if (tone >= -32 && tone < -24 || tone >= 92 && tone < 101)
                map.setColor(x, z, MapColor.COLOR_BROWN.getPackedId(MapColor.Brightness.LOW));
            else if (tone > 28 && (x + z) % (tone > 96 ? 4 : 8) == 0)
                map.setColor(x, z, MapColor.TERRACOTTA_BROWN.getPackedId(MapColor.Brightness.HIGH));
        }
    }
}
