package dev.theancientsouls.exploration;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.item.component.MapItemColor;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapDecorationType;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.landmarks.FrontierRuin.CITY;
import static dev.theancientsouls.landmarks.FrontierRuin.CROSSING;

/** An old survey marks suitable terrain, never a particular vein, dungeon or waystone. */
@EventBusSubscriber(modid = MOD_ID)
public final class ResourceMaps extends LootModifier {
    private static final MapCodec<ResourceMaps> CODEC =
            RecordCodecBuilder.mapCodec(i -> codecStart(i).apply(i, ResourceMaps::new));

    public enum Ore {
        FROST("frost_iron_ore", MapDecorationTypes.LIGHT_BLUE_BANNER, MapColor.COLOR_LIGHT_BLUE),
        COPPER("canyon_copper", MapDecorationTypes.ORANGE_BANNER, MapColor.COLOR_ORANGE),
        IRON("highland_iron", MapDecorationTypes.GRAY_BANNER, MapColor.COLOR_GRAY);

        final ResourceLocation feature;
        final Holder<MapDecorationType> flag;
        final MapColor color;

        Ore(String id, Holder<MapDecorationType> flag, MapColor color) {
            this.feature = ResourceLocation.fromNamespaceAndPath(MOD_ID, id);
            this.flag = flag;
            this.color = color;
        }
    }

    private static final Map<ResourceLocation, Ore> SOURCES = Map.of(
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "chests/snow_tomb"), Ore.FROST,
            BuiltInLootTables.IGLOO_CHEST.location(), Ore.FROST,
            BuiltInLootTables.DESERT_PYRAMID.location(), Ore.COPPER,
            BuiltInLootTables.PILLAGER_OUTPOST.location(), Ore.IRON);

    private static final Map<ResourceLocation, String> RUINS = Map.of(
            BuiltInLootTables.SHIPWRECK_MAP.location(), CITY,
            BuiltInLootTables.UNDERWATER_RUIN_BIG.location(), CITY,
            BuiltInLootTables.END_CITY_TREASURE.location(), CROSSING,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "chests/crystal_hollow"), CROSSING);

    private ResourceMaps(LootItemCondition[] conditions) { super(conditions); }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS,
                ResourceLocation.fromNamespaceAndPath(MOD_ID, "resource_maps"), () -> CODEC);
    }

    @Override
    public MapCodec<? extends IGlobalLootModifier> codec() { return CODEC; }

    @Override
    protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
        Ore ore = SOURCES.get(context.getQueriedLootTableId());
        if (loot.isEmpty()) return loot;
        if (ore == null) {
            var kind = RUINS.get(context.getQueriedLootTableId());
            var level = context.getLevel();
            if (kind == null || !level.getServer().isSameThread()) return loot;
            var at = context.getParamOrNull(LootContextParams.ORIGIN);
            if (at == null || level.dimension() != (CITY.equals(kind) ? Level.OVERWORLD : Level.END)) return loot;
            var site = SiteDirectory.get(level).find(level, BlockPos.containing(at), SiteDirectory.RANGE, kind);
            if (site != null) loot.add(SiteMaps.draw(level, site));
            return loot;
        }
        var origin = context.getParamOrNull(LootContextParams.ORIGIN);
        // Pyramids have four adjacent chests.
        if (origin == null || ore == Ore.COPPER && context.getRandom().nextInt(4) != 0) return loot;
        var map = chart(context.getLevel(), BlockPos.containing(origin), ore);
        if (!map.isEmpty()) loot.add(map);
        return loot;
    }

    @SubscribeEvent
    public static void cartographers(VillagerTradesEvent event) {
        if (event.getType() != VillagerProfession.CARTOGRAPHER) return;
        event.getTrades().get(4).add((trader, random) -> {
            if (!(trader.level() instanceof ServerLevel level)) return null;
            var map = chart(level, trader.blockPosition(), Ore.values());
            if (map.isEmpty()) return null;
            return new MerchantOffer(new ItemCost(Items.EMERALD, 9), Optional.of(new ItemCost(Items.COMPASS)),
                    map, 8, 15, 0.2f);
        });
    }

    // Probe at a height within all three ore bands. Chunk centres leave at least two
    // pixels inside the map edge, even at negative coordinates and across grid seams.
    private static final int Y = 80, RANGE = 1024, STEP = 128;
    private static final List<BlockPos> OFFSETS = offsets();

    private static List<BlockPos> offsets() {
        var points = new ArrayList<BlockPos>();
        for (int x = -RANGE; x <= RANGE; x += STEP)
            for (int z = -RANGE; z <= RANGE; z += STEP)
                if (x * x + z * z <= RANGE * RANGE && (x != 0 || z != 0))
                    points.add(new BlockPos(x, 0, z));
        points.sort(Comparator.comparingDouble(pos -> pos.distSqr(BlockPos.ZERO)));
        return List.copyOf(points);
    }

    public static ItemStack chart(ServerLevel level, BlockPos origin, Ore... options) {
        if (!level.getServer().isSameThread() || level.dimension() != Level.OVERWORLD) return ItemStack.EMPTY;
        return survey(level).chart(origin, options);
    }

    static Survey survey(ServerLevel level) {
        // Keep vanilla biome zoom/fuzz, but never wait for a partially generated chunk.
        var biomes = level.getBiomeManager().withDifferentSource((x, y, z) -> {
            var loaded = level.getChunkSource().getChunkNow(QuartPos.toSection(x), QuartPos.toSection(z));
            return loaded == null ? level.getUncachedNoiseBiome(x, y, z) : loaded.getNoiseBiome(x, y, z);
        });
        return new Survey(level, biomes);
    }

    // Match 1.21.1 BiomeFilter. A generator can override a biome's set of placed features.
    @SuppressWarnings("deprecation")
    public record Survey(ServerLevel level, BiomeManager biomes) {
        // Saved expert listings can outlive a map file, border or biome modifier.
        // Recheck the one marked biome on opening, never roll a replacement trade.
        boolean obsolete(ItemStack stack) {
            if (!stack.is(Items.FILLED_MAP)) return false;
            var markers = stack.getOrDefault(DataComponents.MAP_DECORATIONS, MapDecorations.EMPTY).decorations();
            var name = stack.get(DataComponents.ITEM_NAME);
            for (var ore : Ore.values()) {
                var marker = markers.get(ore.feature.toString());
                boolean named = Component.translatable(ore.feature.toLanguageKey("filled_map")).equals(name);
                if (!named && marker == null) continue;
                if (level.dimension() != Level.OVERWORLD || !named || marker == null || !marker.type().equals(ore.flag)
                        || !stack.has(DataComponents.MAP_ID)) return true;
                var target = BlockPos.containing(marker.x(), Y, marker.z());
                if (target.getX() != marker.x() || target.getZ() != marker.z()
                        || !level.isInWorldBounds(target) || !level.getWorldBorder().isWithinBounds(target)) return true;
                var map = MapItem.getSavedData(stack, level);
                if (map == null || map.dimension != level.dimension()
                        || Math.abs((long)target.getX() - map.centerX) > (63 << map.scale)
                        || Math.abs((long)target.getZ() - map.centerZ) > (63 << map.scale)) return true;
                return !supports(target, ore);
            }
            return false;
        }

        private boolean supports(BlockPos target, Ore ore) {
            var feature = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(ore.feature);
            return feature != null && level.getChunkSource().getGenerator()
                    .getBiomeGenerationSettings(biomes.getBiome(target)).hasFeature(feature);
        }

        public ItemStack chart(BlockPos origin, Ore... options) {
            if (!level.getServer().isSameThread() || level.dimension() != Level.OVERWORLD
                    || level.isOutsideBuildHeight(Y) || !level.isInWorldBounds(origin)
                    || !level.getWorldBorder().isWithinBounds(origin)) return ItemStack.EMPTY;
            var features = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
            var generator = level.getChunkSource().getGenerator();
            var start = new ChunkPos(origin).getMiddleBlockPosition(Y);
            for (var offset : OFFSETS) {
                var at = start.offset(offset);
                // Only the marker snaps to a chunk centre. Measure from the actual chest or seller.
                int dx = at.getX() - origin.getX(), dz = at.getZ() - origin.getZ();
                if (dx * dx + dz * dz > RANGE * RANGE) continue;
                if (!level.isInWorldBounds(at) || !level.getWorldBorder().isWithinBounds(at)) continue;
                var biome = biomes.getBiome(at);
                var key = biome.unwrapKey();
                if (key.isEmpty()) continue;
                var settings = generator.getBiomeGenerationSettings(biome);
                for (var ore : options) {
                    var feature = features.get(ore.feature);
                    if (feature == null || !settings.hasFeature(feature)) continue;
                    var name = Component.translatable(key.get().location().toLanguageKey("biome"));
                    return draw(ore, feature, at, name);
                }
            }
            return ItemStack.EMPTY;
        }

        private ItemStack draw(Ore ore, PlacedFeature feature, BlockPos target, Component biome) {
            var stack = MapItem.create(level, target.getX(), target.getZ(), (byte) 2, true, true);
            var data = MapItem.getSavedData(stack, level);
            if (data == null) return ItemStack.EMPTY;
            shade(data, feature, target);
            MapItemSavedData.addTargetDecoration(stack, target, ore.feature.toString(), ore.flag);
            stack.set(DataComponents.MAP_COLOR, new MapItemColor(ore.color.col));
            stack.set(DataComponents.ITEM_NAME, Component.translatable(ore.feature.toLanguageKey("filled_map")));
            stack.set(DataComponents.LORE, new ItemLore(List.of(
                    Component.translatable(ore.feature.toLanguageKey("lore"), biome).withStyle(ChatFormatting.GRAY),
                    Component.translatable("lore." + MOD_ID + ".survey").withStyle(ChatFormatting.GRAY))));
            return stack;
        }

        // A faint sepia hatching of suitable land, overwritten normally as the player explores.
        // 17 x 17 samples interpolate the contour instead of 16,384 remote biome queries.
        private void shade(MapItemSavedData data, PlacedFeature feature, BlockPos target) {
            var generator = level.getChunkSource().getGenerator();
            // Anchor a sample exactly on the marker so even a narrow ridge receives ink.
            int dx = Math.floorMod(target.getX() - data.centerX + 16, 32) - 16;
            int dz = Math.floorMod(target.getZ() - data.centerZ + 16, 32) - 16;
            int[][] mask = new int[17][17];
            for (int x = 0; x <= 16; x++) for (int z = 0; z <= 16; z++) {
                var pos = new BlockPos(data.centerX + (x - 8) * 32 + dx, Y, data.centerZ + (z - 8) * 32 + dz);
                if (level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos)
                        && generator.getBiomeGenerationSettings(biomes.getBiome(pos)).hasFeature(feature))
                    mask[x][z] = 1;
            }
            for (int x = 1; x < 127; x++) for (int z = 1; z < 127; z++) {
                int u = Mth.clamp(x - dx / 4, 0, 127), v = Mth.clamp(z - dz / 4, 0, 127);
                int a = u / 8, b = v / 8;
                double intensity = Mth.lerp2((u % 8) / 8.0, (v % 8) / 8.0,
                        mask[a][b], mask[a + 1][b], mask[a][b + 1], mask[a + 1][b + 1]);
                if (intensity >= 0.45 && intensity < 0.6)
                    data.setColor(x, z, MapColor.COLOR_BROWN.getPackedId(MapColor.Brightness.NORMAL));
                else if (intensity >= 0.6 && (x + z) % 5 == 0)
                    data.setColor(x, z, MapColor.COLOR_ORANGE.getPackedId(MapColor.Brightness.LOW));
            }
        }
    }
}
