package dev.theancientsouls.world;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** Two entrances and a dry path below the local surface, carved only into intact rock. */
public final class WildPassage extends Feature<NoneFeatureConfiguration> {
    private static final TagKey<Biome> HABITAT = TagKey.create(Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "wild_passages"));

    enum Kind { RIVER, GLACIER, RIFT, ISLAND }

    public WildPassage() { super(NoneFeatureConfiguration.CODEC); }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion region)) return false;
        var pos = region.getCenter();
        if (!pos.equals(new ChunkPos(context.origin()))) return false;
        var dimension = region.getLevel().dimension();
        if (dimension != Level.OVERWORLD && dimension != Level.NETHER && dimension != Level.END) return false;
        if (dimension == Level.END) {
            long x = pos.getMiddleBlockX(), z = pos.getMiddleBlockZ();
            if (x*x + z*z < 1040L*1040L || AetherCavern.candidate(region.getSeed(), pos.x, pos.z)) return false;
        }
        long bits = RandomSupport.mixStafford13(region.getSeed() ^ pos.toLong() ^ 0x524946545741594CL);
        if ((bits & 7) != 0) return false;
        var chunk = region.getChunk(pos.x, pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.hasAnyStructureReferences() || !chunk.getBlockEntitiesPos().isEmpty()
                || chunk.getAllStarts().values().stream().anyMatch(s -> s.isValid())) return false;
        // Try the central strip first, then two neighboring strips on uneven ledges.
        for (int i = 0; i < (dimension == Level.END ? 4 : 12); ++i) {
            int turn = ((int)(bits >>> 3) + i) & 3;
            int shift = i < 4 ? 0 : i < 8 ? -3 : 3;
            var probe = new Site(pos, 0, turn, shift);
            var a = probe.at(1, 7, 0);
            var b = probe.at(14, 7, 0);
            // In the Nether, start from an open ledge below the bedrock ceiling.
            int high = dimension == Level.NETHER ? Math.min(115, chunk.getMaxBuildHeight() - 5)
                    : Math.min(surface(chunk, a), surface(chunk, b));
            int low = dimension == Level.NETHER ? 37 : dimension == Level.END ? 45 : 66;
            if (high < low) continue;
            var cursor = a.mutable();
            for (int y = high; y >= low; --y) {
                if (dimension == Level.NETHER && (!chunk.getBlockState(cursor.setY(y + 1)).isAir()
                        || !rock(Kind.RIFT, chunk.getBlockState(cursor.setY(y))))) continue;
                var biome = region.getBiome(pos.getBlockAt(8, y + 1, 8));
                if (biome.is(HABITAT)) {
                    Kind kind = dimension == Level.NETHER ? Kind.RIFT : dimension == Level.END ? Kind.ISLAND
                            : biome.value().getBaseTemperature() <= .25f ? Kind.GLACIER : Kind.RIVER;
                    // Both banks and the roof vary by a block or two. Sink the cut only
                    // where the same three blocks of exit headroom remain unobstructed.
                    int depth = kind == Kind.ISLAND ? 4 : 5;
                    for (int d = 4; d <= depth; ++d)
                        if (build(region, chunk, new Site(pos, y - d, turn, shift), kind)) return true;
                }
                if (dimension != Level.NETHER) break;
            }
        }
        return false;
    }

    private static int surface(ChunkAccess chunk, BlockPos p) {
        int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, p.getX() & 15, p.getZ() & 15);
        return cover(chunk.getBlockState(p.atY(y))) ? y - 1 : y;
    }

    private static boolean cover(BlockState state) {
        return state.is(SNOW) || state.is(SHORT_GRASS) || state.is(FERN)
                || state.is(Materials.LOOSE_STONES.get()) || state.is(Materials.DRY_BRANCHES.get());
    }

    private static boolean rock(Kind kind, BlockState state) {
        if (state.hasBlockEntity() || !state.getFluidState().isEmpty()) return false;
        return switch (kind) {
            case RIFT -> state.is(NETHERRACK) || state.is(BASALT) || state.is(BLACKSTONE);
            case ISLAND -> state.is(END_STONE);
            case RIVER, GLACIER -> state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(GRASS_BLOCK)
                    || state.is(DIRT) || state.is(COARSE_DIRT) || state.is(PODZOL)
                    || state.is(CALCITE) || state.is(SNOW_BLOCK) || state.is(PACKED_ICE);
        };
    }

    // Coordinates run along the pass, across the bank and up from the waterline.
    record Site(ChunkPos chunk, int y, int turn, int shift) {
        Site(ChunkPos chunk, int y, int turn) { this(chunk, y, turn, 0); }
        BlockPos at(int x, int side, int dy) {
            side += shift;
            return switch (turn) {
                case 0 -> chunk.getBlockAt(x, y + dy, side);
                case 1 -> chunk.getBlockAt(15 - side, y + dy, x);
                case 2 -> chunk.getBlockAt(15 - x, y + dy, 15 - side);
                case 3 -> chunk.getBlockAt(side, y + dy, 15 - x);
                default -> throw new IllegalArgumentException("passage rotation");
            };
        }
    }

    private static int edge(int x) { return Math.min(x, 15 - x); }
    static int tread(int x) { return Math.max(0, 5 - edge(x)); }

    static boolean build(WorldGenLevel world, ChunkAccess chunk, Site site, Kind kind) {
        if (!chunk.getPos().equals(site.chunk()) || Math.abs(site.shift()) > 3) return false;
        var low = site.chunk().getBlockAt(1, site.y() - 1, 1);
        var high = site.chunk().getBlockAt(14, site.y() + 8, 14);
        if (world.isOutsideBuildHeight(low) || world.isOutsideBuildHeight(high)
                || !world.getWorldBorder().isWithinBounds(low) || !world.getWorldBorder().isWithinBounds(high)
                || !world.ensureCanWrite(low) || !world.ensureCanWrite(high)) return false;
        int first = kind == Kind.ISLAND ? 6 : 4;
        int last = kind == Kind.RIFT ? 10 : 8;
        // The source beds, both end caps and the vault must already have natural support.
        // Reject an entire excavation on any ore, fluid pocket, void or other feature.
        for (int x = 1; x <= 14; x++) for (int z = first; z <= last; z++) {
            boolean open = open(x, z, kind);
            int top = open ? 8 : 4;
            for (int dy = -1; dy <= top; dy++) {
                var block = chunk.getBlockState(site.at(x, z, dy));
                if (rock(kind, block)) {
                    if (open && dy == top) return false;
                } else if (!open || dy <= tread(x) || !block.isAir() && !cover(block)) return false;
            }
        }
        boolean terrace = site.shift() <= 0 && (kind == Kind.GLACIER || kind == Kind.RIVER) && terraceFits(chunk, site);
        excavate(world, site, kind, terrace);
        return true;
    }

    private static boolean open(int x, int z, Kind kind) {
        return edge(x) <= 4 || kind == Kind.RIFT && z < 8;
    }

    private static boolean terraceFits(ChunkAccess chunk, Site site) {
        for (int x = 5; x <= 10; x++) for (int z = 9; z <= 14; z++) {
            for (int dy = 2; dy <= 8; dy++) {
                var block = chunk.getBlockState(site.at(x, z, dy));
                if (rock(Kind.RIVER, block)) {
                    if (dy == 8) return false;
                } else if (dy <= 3 || !block.isAir() && !cover(block)) return false;
            }
        }
        return true;
    }

    private static void put(WorldGenLevel world, BlockPos at, Block block) {
        var original = world.getBlockState(at);
        if (original.is(block) || block == AIR && original.isAir()) return;
        world.setBlock(at, block.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    private static void excavate(WorldGenLevel world, Site site, Kind kind, boolean terrace) {
        boolean hot = kind == Kind.RIFT;
        boolean ice = kind == Kind.GLACIER;
        long pattern = RandomSupport.mixStafford13(world.getSeed() ^ site.at(7, 7, 0).asLong());
        for (int x = 1; x <= 14; ++x) {
            int step = tread(x);
            boolean raised = (pattern & (1L << x)) != 0;
            int high = edge(x) <= 4 ? 7 : 3;
            if (kind == Kind.ISLAND) {
                for (int z = 6; z <= 8; z++) {
                    int floor = z == 6 && raised ? step + 1 : step;
                    for (int dy = floor + 1; dy <= high; dy++) put(world, site.at(x, z, dy), AIR);
                    if (z == 6 && raised && step == 0) put(world, site.at(x, z, floor), AMETHYST_BLOCK);
                }
                continue;
            }
            // Unequal cliff ribs produce a winding outer margin without narrowing the dry route.
            int bank = Math.min(4, step + (raised ? 2 : 1));
            int crest = hot ? 7 : high;
            for (int dy = 0; dy <= crest; dy++) {
                put(world, site.at(x, 4, dy), dy > bank ? AIR
                        : hot ? BASALT : ice ? PACKED_ICE : raised ? ANDESITE : STONE);
            }
            for (int z = 5; z <= 6; z++) {
                if (edge(x) == 1) continue;
                for (int dy = 1; dy <= crest; dy++) put(world, site.at(x, z, dy), AIR);
                put(world, site.at(x, z, -1), hot ? BLACKSTONE : ice ? PACKED_ICE : CLAY);
                put(world, site.at(x, z, 0), hot ? LAVA : WATER);
            }
            for (int z = 7; z <= (hot ? 10 : 8); ++z) {
                if (hot && z == 8 && edge(x) >= 5) continue;
                for (int dy = step + 1; dy <= (hot && z == 7 ? 7 : high); dy++)
                    put(world, site.at(x, z, dy), AIR);
                if (hot && z >= 9 && step == 0) {
                    put(world, site.at(x, z, 0), SMOOTH_BASALT);
                    put(world, site.at(x, z, 4), BLACKSTONE);
                } else {
                    put(world, site.at(x, z, step), hot ? BASALT : ice ? CALCITE : raised ? ANDESITE : STONE);
                }
            }
        }
        if (terrace) for (int x = 5; x <= 10; x++) for (int z = 9; z <= 14; z++) {
            for (int dy = 5; dy <= 7; dy++) put(world, site.at(x, z, dy), AIR);
            put(world, site.at(x, z, 4), ice ? SNOW_BLOCK : GRASS_BLOCK);
        }
    }
}
