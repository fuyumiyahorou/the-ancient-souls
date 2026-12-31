package dev.theancientsouls.landmarks;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BubbleColumnBlock;
import dev.theancientsouls.adventure.cache.CachePlacement;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.storage.loot.LootTable;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

/** Non-boss destinations. The landing, both routes and the marked cache stay in a single new chunk. */
public final class FrontierRuin extends Feature<NoneFeatureConfiguration> {
    public static final String CITY = "sunken_city", CROSSING = "sky_crossing";
    public static final String MARK = MOD_ID + ":frontier_ruin", ANCHOR = MOD_ID + ":frontier_anchor";
    private static final Set<Block> BED = Set.of(STONE, ANDESITE, GRANITE, DIORITE, GRAVEL, SAND, CLAY, DIRT, TUFF);
    private final boolean ocean;
    private final String id;
    private final ResourceKey<LootTable> loot, advanced;

    FrontierRuin(String id) {
        super(NoneFeatureConfiguration.CODEC);
        this.ocean = id.equals(CITY);
        this.id = id;
        this.loot = ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath(MOD_ID, "chests/" + id));
        this.advanced = ResourceKey.create(Registries.LOOT_TABLE, loot.location().withSuffix("_advanced"));
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion world)
                || world.getLevel().dimension() != (ocean ? Level.OVERWORLD : Level.END)) return false;
        var pos = world.getCenter();
        int x = pos.getMiddleBlockX(), z = pos.getMiddleBlockZ();
        if (context.origin().getX() != x || context.origin().getZ() != z) return false;
        var chunk = world.getChunk(pos.x, pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.hasAnyStructureReferences() || chunk.getAllStarts().values().stream().anyMatch(start -> start.isValid()))
            return false;
        var biome = world.getBiome(context.origin());
        if (ocean) {
            if (!biome.is(BiomeTags.IS_DEEP_OCEAN) || context.origin().getY() > world.getSeaLevel() - 16) return false;
            return build(world, context.origin().above(), context.random());
        }
        if ((!biome.is(Biomes.SMALL_END_ISLANDS) && !biome.is(Biomes.END_BARRENS)
                && !biome.is(dev.theancientsouls.end.islands.IslandBands.EDGE))
                || (long)x * x + (long)z * z < 1040L * 1040L
                || world.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) > world.getMinBuildHeight()) return false;
        return build(world, context.origin(), context.random());
    }

    boolean build(WorldGenLevel world, BlockPos center, RandomSource random) {
        if ((center.getX() & 15) != 8 || (center.getZ() & 15) != 8) return false;
        var low = center.offset(-6, -5, -6);
        var high = center.offset(6, 8, 6);
        if (world.isOutsideBuildHeight(low) || world.isOutsideBuildHeight(high)
                || !world.ensureCanWrite(low) || !world.ensureCanWrite(high)
                || !world.getWorldBorder().isWithinBounds(low) || !world.getWorldBorder().isWithinBounds(high))
            return false;
        // Permit a sloping seabed, never a buried structure, a ravine or a pocket of air.
        var cursor = new BlockPos.MutableBlockPos();
        for (int x = -6; x <= 6; x++) for (int z = -6; z <= 6; z++) {
            boolean wet = false;
            for (int y = -5; y <= 8; y++) {
                var state = world.getBlockState(cursor.setWithOffset(center, x, y, z));
                if (!ocean) {
                    if (!state.isAir()) return false;
                } else if (!wet && y <= 0 && BED.contains(state.getBlock())) {
                    continue;
                } else if (y > -5 && state.is(WATER) && state.getFluidState().isSource()) {
                    wet = true;
                } else return false;
            }
        }
        var builder = new Builder(world, center, random);
        if (ocean) builder.city();
        else builder.crossing();
        var pos = ocean ? center.north(4).above() : center.east(5).above();
        return store(world, pos, random);
    }

    boolean store(WorldGenLevel world, BlockPos pos, RandomSource random) {
        var cache = CachePlacement.create(world, pos, net.minecraft.core.Direction.NORTH);
        if (cache == null) return false;
        var named = BARREL.asItem().getDefaultInstance();
        named.set(DataComponents.CUSTOM_NAME, Component.translatable("container." + MOD_ID + ".relic_cache_keys", Component.keybind("key.sneak"), Component.keybind("key.use")));
        cache.applyComponentsFromItemStack(named);
        cache.getPersistentData().putString(MARK, id);
        cache.getPersistentData().putLong(ANCHOR, pos.asLong());
        cache.setLootTable(dev.theancientsouls.expedition.WorldPressure.generationStage(world.getLevel()) >= 3
                ? advanced : loot, CachePlacement.seed(random.nextLong()));
        cache.setChanged();
        return true;
    }

    private record Builder(WorldGenLevel world, BlockPos center, RandomSource random) {
        void put(int x, int y, int z, Block block) {
            world.setBlock(center.offset(x, y, z), block.defaultBlockState(), Block.UPDATE_CLIENTS);
        }

        void city() {
            for (int x = -6; x <= 6; x++) for (int z = -6; z <= 6; z++) {
                if (Math.abs(x) + Math.abs(z) > 10) continue;
                for (int y = -1; world.getBlockState(center.offset(x, y, z)).is(WATER); y--)
                    put(x, y, z, PRISMARINE);
                put(x, 0, z, x == 0 || z == 0 ? DARK_PRISMARINE :
                        random.nextInt(4) == 0 ? PRISMARINE : PRISMARINE_BRICKS);
            }
            // Four ruined corner houses around a cross street, with two intact arcades.
            for (int sx : new int[]{-1, 1}) for (int sz : new int[]{-1, 1}) {
                int roof = sz < 0 ? 6 : 4;
                for (int x = 2; x <= 5; x++) for (int z = 2; z <= 5; z++) {
                    if ((x == 2 || x == 5) && (z == 2 || z == 5)) {
                        int height = x == 5 && z == 5 ? 1 + random.nextInt(3) : roof - 1;
                        for (int y = 1; y <= height; y++) put(sx*x, y, sz*z, y == 3 ? SEA_LANTERN : PRISMARINE_BRICKS);
                    }
                    if (x + z <= 7) put(sx*x, roof, sz*z, DARK_PRISMARINE);
                }
                for (int x = 2; x <= 5; x++) put(sx*x, 1, sz*5, PRISMARINE);
            }
            for (int x = -2; x <= 2; x++) {
                put(x, 4, 2, x == 0 ? SEA_LANTERN : DARK_PRISMARINE);
                for (int z = -5; z <= -2; z++) put(x, 6, z, x == 0 ? SEA_LANTERN : PRISMARINE_BRICKS);
            }
            // The north hall has a double clerestory. Ruined houses on the
            // remaining sides open onto two unobstructed diving lanes.
            for (int sign:new int[]{-1,1}) {
                for (int z=-5;z<=-2;z++) {
                    put(sign*3,6,z,DARK_PRISMARINE);
                    put(sign,7,z,PRISMARINE_BRICKS);
                    put(0,8,z,z==-3?SEA_LANTERN:DARK_PRISMARINE);
                }
                for (int z:new int[]{-5,-2,2}) {
                    for (int y=1;y<4;y++) put(2*sign,y,z,y==3?SEA_LANTERN:DARK_PRISMARINE);
                    put(sign,3,z,PRISMARINE_BRICKS);
                    put(0,4,z,SEA_LANTERN);
                }
                for (int x=2;x<=4;x++) {
                    put(x*sign,4,3,PRISMARINE_BRICKS);
                    put(x*sign,1,4,x==3?DARK_PRISMARINE:PRISMARINE);
                    put(x*sign,2,5,x==3?SEA_LANTERN:PRISMARINE_BRICKS);
                }
                put(sign*6,1,-3,PRISMARINE);
                put(sign*6,2,-3,DARK_PRISMARINE);
                put(sign*6,3,-3,SEA_LANTERN);
            }
            for (int x : new int[]{-4, 4}) {
                put(x, 0, 0, SOUL_SAND);
                for (int y = 1; y <= 8; y++)
                    world.setBlock(center.offset(x, y, 0), BUBBLE_COLUMN.defaultBlockState()
                            .setValue(BubbleColumnBlock.DRAG_DOWN, false), Block.UPDATE_CLIENTS);
            }
        }

        void crossing() {
            // A broken east-west span. The longer north gallery retains its parapets and canopy.
            for (int x = -6; x <= 6; x++) {
                int width = Math.abs(x);
                for (int z = -5; z <= 2; z++) {
                    if (width >= 3 || z <= -3)
                        put(x, 0, z, z == -4 || z == 0 ? END_STONE_BRICKS : PURPUR_BLOCK);
                }
                put(x, 1, -5, END_STONE_BRICKS);
                // A tapered, inverted keel under the safe north route; the
                // central gap remains a genuine shortcut over the void.
                int depth=width>=4?3:width>=2?2:1;
                for (int y=1;y<=depth;y++) put(x,-y,-4,y==depth?PURPUR_BLOCK:END_STONE_BRICKS);
                if (width==4) {
                    put(x,-4,-4,AMETHYST_BLOCK);
                    put(x,-5,-4,SEA_LANTERN);
                }
                if (width<=4) {
                    int crown=7-width/2;
                    for (int y=5;y<=crown;y++) put(x,y,-5,y==crown?END_STONE_BRICKS:PURPUR_PILLAR);
                    if (x==0) put(x,8,-5,END_ROD);
                }
                if (width <= 3 || width == 6) put(x, 1, -3, END_STONE_BRICKS);
                if (width <= 5) for (int z = -5; z <= -3; z++) put(x, 4, z, PURPUR_BLOCK);
                if (width == 4 || width == 0) {
                    for (int y = 1; y <= 3; y++) put(x, y, -5, PURPUR_PILLAR);
                    put(x, 5, -4, END_ROD);
                }
                if (width != 5) continue;
                for (int z : new int[]{-2, 2}) {
                    for (int y = -3; y <= 4; y++) put(x, y, z, PURPUR_PILLAR);
                    put(x, -4, z, SEA_LANTERN);
                }
                for (int z = -2; z <= 2; z++) put(x, 5, z, END_STONE_BRICKS);
                for (int z=-1;z<=1;z++) {
                    put(x,4,z,z==0?SEA_LANTERN:PURPUR_BLOCK);
                    put(x,-1,z,END_STONE_BRICKS);
                }
                put(x,-2,0,PURPUR_PILLAR);
                put(x,-3,0,AMETHYST_BLOCK);
                put(x, 6, 0, END_ROD);
            }
        }
    }
}
