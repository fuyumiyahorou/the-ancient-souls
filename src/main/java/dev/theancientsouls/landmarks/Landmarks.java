package dev.theancientsouls.landmarks;

import dev.theancientsouls.adventure.cache.CachePlacement;
import dev.theancientsouls.expedition.WorldPressure;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** All reads and writes stay inside one chunk. No chunk load callbacks or saved-world retrofits. */
@EventBusSubscriber(modid = MOD_ID)
public final class Landmarks extends Feature<NoneFeatureConfiguration> {
    static final String SHRINE = MOD_ID + ":shrine";

    /** Only original cache barrels retain the mark. Moving a barrel never copies an encounter. */
    public static BlockPos challengeOrigin(net.minecraft.server.level.ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity barrel)) return null;
        String site = barrel.getPersistentData().getString(SHRINE);
        if (site.equals("snow_tomb") && level.dimension() == Level.OVERWORLD) return pos.south(2);
        if (site.equals("ruined_foundry") && level.dimension() == Level.NETHER) return pos.west(2).south();
        if (site.equals("crystal_hollow") && level.dimension() == Level.END) return pos.above(4).south(3);
        if (site.equals("crystal_hollow_dungeon") && level.dimension() == Level.END) return pos.south(3);
        return null;
    }
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, MOD_ID);

    enum Site {
        TOMB("snow_tomb", Level.OVERWORLD, Set.of(Blocks.SNOW_BLOCK, Blocks.PACKED_ICE, Blocks.ICE,
                Blocks.STONE, Blocks.CALCITE, Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.GRAVEL, Blocks.ANDESITE)),
        FOUNDRY("ruined_foundry", Level.NETHER, Set.of(Blocks.NETHERRACK, Blocks.SOUL_SAND, Blocks.SOUL_SOIL,
                Blocks.GRAVEL, Blocks.BASALT, Blocks.BLACKSTONE)),
        HOLLOW("crystal_hollow", Level.END, Set.of(Blocks.END_STONE));

        final String id;
        final ResourceKey<Level> dimension;
        final Set<Block> terrain;
        final ResourceKey<LootTable> loot;

        Site(String id, ResourceKey<Level> dimension, Set<Block> terrain) {
            this.id = id;
            this.dimension = dimension;
            this.terrain = terrain;
            this.loot = ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(MOD_ID, "chests/" + id));
        }
    }

    public static void register(IEventBus bus) {
        for (Site site : Site.values()) {
            FEATURES.register(site.id, () -> new Landmarks(site));
            FEATURES.register(site.id + "_dungeon", () -> new Dungeon(site));
        }
        FEATURES.register(FrontierRuin.CITY, () -> new FrontierRuin(FrontierRuin.CITY));
        FEATURES.register(FrontierRuin.CROSSING, () -> new FrontierRuin(FrontierRuin.CROSSING));
        FEATURES.register(bus);
    }

    static void relic(WorldGenLevel level, BlockPos pos, RandomSource random, Site site, boolean surfaceHollow) {
        var cache = CachePlacement.create(level, pos, Direction.NORTH);
        if (cache != null) {
            var named = Blocks.BARREL.asItem().getDefaultInstance();
            named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.translatable("container." + MOD_ID + ".relic_cache_keys", net.minecraft.network.chat.Component.keybind("key.sneak"), net.minecraft.network.chat.Component.keybind("key.use")));
            cache.applyComponentsFromItemStack(named);
            cache.getPersistentData().putString(SHRINE, surfaceHollow ? "crystal_hollow_dungeon" : site.id);
            cache.setLootTable(site.loot, CachePlacement.seed(random.nextLong()));
            cache.setChanged();
        }
    }

    private final Site site;

    Landmarks(Site site) {
        super(NoneFeatureConfiguration.CODEC);
        this.site = site;
    }

    // Surface tombs decorate before the frontier's final terrain pass. A barrel inside
    // its footprint could displace a guard or chest. References already exist
    // across all intersecting chunks here, including when the start is in a neighbour.
    static boolean reserved(WorldGenLevel level, BlockPos pos) {
        if (!(level instanceof net.minecraft.server.level.WorldGenRegion region)
                || region.getLevel().dimension() != Level.OVERWORLD) return false;
        var chunk = region.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        for (var ref : chunk.getAllReferences().entrySet()) {
            if (!ref.getValue().isEmpty() && (ref.getKey() instanceof dev.theancientsouls.adventure.frontier.FrontierStructure
                    || ref.getKey() instanceof dev.theancientsouls.delve.DelveStructure)) return true;
        }
        return false;
    }

    // The generator's feature ordering determines the rarity roll. Resolve it once per
    // generator without retaining any worlds. Never use the underground feature index.
    private static final Map<ChunkGenerator,Integer> TOMB_INDICES = Collections.synchronizedMap(new WeakHashMap<>());

    @SuppressWarnings("deprecation")
    private static int tombIndex(WorldGenLevel level, ChunkGenerator generator) {
        return TOMB_INDICES.computeIfAbsent(generator,g -> {
            var steps = FeatureSorter.buildFeaturesPerStep(List.copyOf(g.getBiomeSource().possibleBiomes()),
                    holder -> g.getBiomeGenerationSettings(holder).features(), true);
            int step = GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal();
            var tomb = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE)
                    .get(ResourceLocation.fromNamespaceAndPath(MOD_ID,Site.TOMB.id));
            return tomb == null || step >= steps.size() ? -1 : steps.get(step).features().indexOf(tomb);
        });
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        WorldGenLevel level = context.level();
        BlockPos origin = context.origin();
        if (level.getLevel().dimension() != site.dimension || reserved(level, origin)) return false;
        // /place feature runs on a ServerLevel and intentionally bypasses natural spacing.
        if (site == Site.TOMB && level instanceof WorldGenRegion
                && !RoadsideSites.surfaceTomb(level.getSeed(), origin.getX() >> 4, origin.getZ() >> 4,
                        tombIndex(level, context.chunkGenerator()))) return false;
        if (!fits(level, origin)) return false;
        build(level, origin, context.random());
        return true;
    }

    void build(WorldGenLevel level, BlockPos origin, RandomSource random) {
        Builder builder = new Builder(level, origin, random);
        switch (site) {
            case TOMB -> builder.tomb();
            case FOUNDRY -> builder.foundry();
            case HOLLOW -> builder.hollow();
        }
    }

    // Only change a still-sealed supply roll. An opened barrel has no loot table,
    // even after it has been emptied or refilled by a player.
    @SubscribeEvent
    public static void revisit(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || WorldPressure.stage(player.serverLevel()) < 3) return;
        var pos = event.getPos();
        var level = player.serverLevel();
        if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(Blocks.BARREL)
                || !(level.getBlockEntity(pos) instanceof BarrelBlockEntity cache)) return;
        upgrade(cache);
    }

    static boolean upgrade(BarrelBlockEntity cache) {
        var table = cache.getLootTable();
        if (table == null || !table.location().getNamespace().equals(MOD_ID)) return false;
        var path = table.location().getPath();
        var data = cache.getPersistentData();
        if (!path.equals("chests/dungeon_supplies")) {
            String kind = data.getString(FrontierRuin.MARK);
            if (!(kind.equals(FrontierRuin.CITY) || kind.equals(FrontierRuin.CROSSING))
                    || !path.equals("chests/" + kind) || !data.contains(FrontierRuin.ANCHOR)
                    || data.getLong(FrontierRuin.ANCHOR) != cache.getBlockPos().asLong()) return false;
        }
        cache.setLootTable(ResourceKey.create(Registries.LOOT_TABLE,table.location().withSuffix("_advanced")),
                cache.getLootTableSeed());
        cache.setChanged();
        return true;
    }

    // Check the entire footprint before modifying anything. Leave a solid floor even over caves and the void.
    private boolean fits(WorldGenLevel level, BlockPos origin) {
        int x = origin.getX() & 15;
        int z = origin.getZ() & 15;
        if (x < 3 || x > 12 || z < 3 || z > 12 || level.isOutsideBuildHeight(origin.below(6))
                || level.isOutsideBuildHeight(origin.above(4))) return false;
        int bottom = site == Site.HOLLOW ? -6 : -3;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-3, bottom, -3), origin.offset(3, 4, 3))) {
            var state = level.getBlockState(pos);
            int dy = pos.getY() - origin.getY();
            if (state.isAir() || state.is(Blocks.SNOW)) {
                if (dy <= (site == Site.HOLLOW ? -2 : bottom)) return false;
            } else if (dy > 1 || !site.terrain.contains(state.getBlock())) {
                return false;
            }
        }
        return true;
    }

    private final class Builder {
        private final WorldGenLevel level;
        private final BlockPos origin;
        private final RandomSource random;

        Builder(WorldGenLevel level, BlockPos origin, RandomSource random) {
            this.level = level;
            this.origin = origin;
            this.random = random;
        }

        private void put(int x, int y, int z, Block block) {
            level.setBlock(origin.offset(x, y, z), block.defaultBlockState(), Block.UPDATE_CLIENTS);
        }

        private void barrel(int x, int y, int z) {
            relic(level, origin.offset(x, y, z), random, site, false);
        }

        private void terrace(Block brick, Block cracked) {
            for (int x = -3; x <= 3; x++) {
                for (int z = -3; z <= 3; z++) {
                    if (Math.abs(x) + Math.abs(z) == 6) continue;
                    if (level.isEmptyBlock(origin.offset(x, -2, z))) put(x, -2, z, brick);
                    put(x, -1, z, random.nextInt(4) == 0 ? cracked : brick);
                    for (int y = 0; y <= 1; y++) put(x, y, z, Blocks.AIR);
                }
            }
        }

        private void tomb() {
            terrace(Blocks.STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS);
            // Cut the rear into a stepped ice cairn. The aisle between the two
            // sarcophagi remains wide enough for the summoned guardian.
            for (int x=-2;x<=2;x++) {
                int h=3-Math.abs(x);
                for (int y=0;y<=h;y++) put(x,y,-3,y==h?Blocks.PACKED_ICE:Blocks.DEEPSLATE_BRICKS);
                put(x,h+1,-3,Blocks.DEEPSLATE_TILE_SLAB);
            }
            for (int x : new int[]{-2, 2}) {
                int wing=x<0?-3:3;
                for (int z=-2;z<=1;z++) {
                    put(wing,0,z,Blocks.STONE_BRICKS);
                    if (z<=0) put(wing,1,z,z==-1?Blocks.BLUE_ICE:Blocks.STONE_BRICK_SLAB);
                }
                for (int y = 0; y <= 2; y++) put(x, y, -2, Blocks.DEEPSLATE_BRICKS);
                put(x, 0, 2, Blocks.CHISELED_STONE_BRICKS);
                put(x, 1, 2, Blocks.SOUL_LANTERN);
                put(x, 0, -1, Blocks.CHISELED_STONE_BRICKS);
                put(x, 1, -1, Blocks.PACKED_ICE);
                for (int z = 0; z <= 1; z++) put(x, 0, z, Blocks.DEEPSLATE_BRICK_SLAB);
            }
            for (int x = -2; x <= 2; x++) put(x, 3, -2, Blocks.STONE_BRICKS);
            for (int x:new int[]{-1,1}) {
                put(x,2,-2,Blocks.CHISELED_STONE_BRICKS);
                put(x,4,-2,Blocks.DEEPSLATE_TILE_SLAB);
            }
            put(0,3,-2,Blocks.SEA_LANTERN);
            put(0, 4, -2, Blocks.CHISELED_STONE_BRICKS);
            barrel(0, 0, -2);
        }

        private void foundry() {
            terrace(Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS);
            // An open-sided slag furnace with a vent and a broken return flue.
            for (int x=-2;x<=2;x++) {
                for (int y=0;y<=2;y++)
                    put(x,y,-3,x==-1 && y==1?Blocks.MAGMA_BLOCK:Blocks.POLISHED_BLACKSTONE_BRICKS);
                if (x<1) put(x,3,-3,Blocks.POLISHED_BLACKSTONE_BRICK_SLAB);
            }
            for (int z=-2;z<=1;z++) {
                put(-3,0,z,Blocks.BLACKSTONE);
                put(-3,1,z,Blocks.POLISHED_BASALT);
                put(-3,2,z,z==-1?Blocks.SHROOMLIGHT:Blocks.BLACKSTONE_SLAB);
            }
            for (int x = -2; x <= 2; x++) {
                int height = switch (x) {
                    case -2 -> 5;
                    case 2 -> 3;
                    default -> 1;
                };
                for (int y = 0; y < height; y++) put(x, y, -2, Blocks.POLISHED_BASALT);
            }
            for (int z = -1; z <= 2; z++) {
                put(-1, -1, z, Blocks.MAGMA_BLOCK);
                put(-2, 0, z, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB);
            }
            put(-1, 0, -2, Blocks.SHROOMLIGHT);
            put(-1, 1, -2, Blocks.CHISELED_POLISHED_BLACKSTONE);
            put(0, 0, -2, Blocks.BLAST_FURNACE);
            put(0,1,-2,Blocks.IRON_BARS);
            put(0,2,-2,Blocks.POLISHED_BLACKSTONE_BRICKS);
            put(-1,2,-2,Blocks.POLISHED_BLACKSTONE_BRICKS);
            put(-1,3,-2,Blocks.POLISHED_BASALT);
            put(-1,4,-2,Blocks.BLACKSTONE_SLAB);
            put(1, 0, 1, Blocks.SMITHING_TABLE);
            barrel(2, 0, -1);
        }

        private void hollow() {
            // A marked stairwell descends into a vaulted pocket below the island surface.
            for (int z = -3; z <= 0; z++) {
                for (int x = -2; x <= 2; x++) {
                    put(x, -5, z, random.nextBoolean() ? Blocks.END_STONE_BRICKS : Blocks.PURPUR_BLOCK);
                    for (int y = -4; y <= (Math.abs(x) == 2 ? -3 : -2); y++) put(x, y, z, Blocks.AIR);
                }
            }
            for (int z = 0; z <= 3; z++) {
                for (int y = z - 4; y <= 1; y++) put(0, y, z, Blocks.AIR);
                level.setBlock(origin.offset(0, z - 4, z), Blocks.PURPUR_STAIRS.defaultBlockState()
                        .setValue(StairBlock.FACING, Direction.SOUTH), Block.UPDATE_CLIENTS);
            }
            for (int x : new int[]{-1, 1}) {
                // Two split geode fins around the open flight path.
                for (int z=-2;z<=1;z++) {
                    int h=z==-1?3:z==0?2:1;
                    for(int y=0;y<h;y++) put(x*3,y,z,y==0?Blocks.END_STONE_BRICKS:Blocks.PURPUR_PILLAR);
                    put(x*3,h,z,Blocks.AMETHYST_BLOCK);
                    put(x*3,h+1,z,Blocks.AMETHYST_CLUSTER);
                }
                put(x*2,-3,0,Blocks.SEA_LANTERN);
                put(x*2,-2,-1,Blocks.PURPUR_SLAB);
                for (int y = -1; y <= 1; y++) put(x, y, 2, Blocks.PURPUR_PILLAR);
                put(x, 2, 2, Blocks.END_ROD);
                put(x * 2, -4, -2, Blocks.AMETHYST_BLOCK);
                put(x * 2, -3, -2, Blocks.AMETHYST_CLUSTER);
                put(x, -4, -3, Blocks.AMETHYST_BLOCK);
                put(x, -3, -3, Blocks.END_ROD);
            }
            barrel(0, -4, -3);
        }
    }
}
