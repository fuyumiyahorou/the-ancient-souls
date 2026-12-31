package dev.theancientsouls.check;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.phys.shapes.Shapes;

/** Test real shoreline positions. Never place blocks, instantiate mobs or roll the world's RNG. */
final class WetlandSurvey {
    private static final class Sample {
        final List<ChunkPos> extra = new ArrayList<>();
        boolean listed;
        int probes, attempts, matches;
        BlockPos first;
    }

    static void survey(ServerLevel level) {
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(
                ResourceLocation.fromNamespaceAndPath("the_ancient_souls", "siltjaw")).orElse(null);
        if (type == null) return; // Old distribution used in the comparison run.
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        var results = new LinkedHashMap<ResourceKey<Biome>, Sample>();
        for (var key : List.of(Biomes.RIVER, Biomes.SWAMP, Biomes.MANGROVE_SWAMP)) {
            var sample = new Sample();
            sample.listed = biomes.getOrThrow(key).getMobSettings().getMobs(MobCategory.MONSTER)
                    .unwrap().stream().anyMatch(entry -> entry.type == type);
            results.put(key, sample);
        }

        var checked = new HashSet<ChunkPos>();
        var source = level.getChunkSource();
        var spawn = new ChunkPos(level.getSharedSpawnPos());
        var random = RandomSource.create(39387); // Same coordinate stream as ForageCheck.
        for (int i = -1; i < 1024; i++) {
            int cx = i < 0 ? spawn.x : random.nextInt(1200) - 600;
            int cz = i < 0 ? spawn.z : random.nextInt(1200) - 600;
            if (i >= 0 && source.getChunkNow(cx, cz) == null) continue;
            int radius = i < 0 ? 5 : 2;
            for (int x = cx - radius; x <= cx + radius; x++) for (int z = cz - radius; z <= cz + radius; z++) {
                var loaded = source.getChunkNow(x, z);
                if (loaded != null && checked.add(loaded.getPos())) scan(level, loaded, type, results);
            }
        }
        int reused = checked.size();

        // Noise and base heights cost no chunk tickets. Generate at most two likely shores per missing biome.
        var candidates = RandomSource.create(70131L);
        int sea = source.getGenerator().getSeaLevel();
        for (int i = 0; i < 16000; i++) {
            if ((i & 127) == 0 && results.values().stream().noneMatch(WetlandSurvey::needsSite)) break;
            var at = new ChunkPos(candidates.nextInt(1024) - 512, candidates.nextInt(1024) - 512);
            int x = at.getMiddleBlockX(), z = at.getMiddleBlockZ();
            var key = level.getUncachedNoiseBiome(x >> 2, (sea - 1) >> 2, z >> 2).unwrapKey();
            var sample = results.get(key.orElse(null));
            if (sample == null || !needsSite(sample) || checked.contains(at)) continue;
            sample.probes++;
            int floor = source.getGenerator().getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG,
                    level, source.randomState());
            if (floor < sea - 1 || floor > sea) continue;
            checked.add(at);
            sample.extra.add(at);
            scan(level, level.getChunk(at.x, at.z), type, results);
        }
        results.forEach((key, s) -> System.out.println("TAS_CHECK_WETLAND " + key.location()
                + " listed=" + s.listed + " reusedChunks=" + reused + " extraChunks=" + s.extra
                + " probes=" + s.probes + " attempts=" + s.attempts + " matches=" + s.matches
                + " first=" + (s.first == null ? "none" : s.first.toShortString())));
        if (Boolean.getBoolean("tas.shoreSurvey")) shores(level, type);
    }

    private static boolean needsSite(Sample sample) {
        return sample.listed && sample.matches == 0 && sample.extra.size() < 2 && sample.probes < 64;
    }

    private static void scan(ServerLevel level, LevelChunk chunk, EntityType<?> type,
                             Map<ResourceKey<Biome>, Sample> results) {
        var at = chunk.getPos();
        var random = RandomSource.create(level.getSeed() ^ at.toLong());
        // Leave a margin for collision and shoreline checks without loading adjacent chunks.
        for (int u = 3; u <= 12; u++) for (int v = 3; v <= 12; v++) {
            int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, u, v);
            var pos = at.getBlockAt(u, y, v);
            if (!chunk.getBlockState(pos).is(Blocks.WATER)) continue;
            var biome = level.getBiome(pos);
            var sample = results.get(biome.unwrapKey().orElse(null));
            if (sample == null) continue;
            sample.attempts++;
            if (!sample.listed || check(level, pos, biome, type, random) != Outcome.MATCH) continue;
            sample.matches++;
            if (sample.first == null) sample.first = pos;
        }
    }

    private enum Outcome { DEEP, NO_BANK, SUBSTRATE, OTHER_RULE, BLOCKED, SPAWN_TABLE, MATCH }

    private static Outcome check(ServerLevel level, BlockPos pos, Holder<Biome> biome, EntityType<?> type, RandomSource rng) {
        if (!SpawnPlacements.isSpawnPositionOk(type, level, pos)
                || !SpawnPlacements.checkSpawnRules(type, level, MobSpawnType.NATURAL, pos, rng)) return Outcome.OTHER_RULE;
        var box = type.getSpawnAABB(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        if (!level.noCollision(box) || !level.isUnobstructed(null, Shapes.create(box))) return Outcome.BLOCKED;
        // Structures can replace the biome default at an otherwise valid site.
        var table = level.getChunkSource().getGenerator().getMobsAt(biome, level.structureManager(), MobCategory.MONSTER, pos);
        return table.unwrap().stream().anyMatch(entry -> entry.type == type) ? Outcome.MATCH : Outcome.SPAWN_TABLE;
    }

    private static final int STEP = GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
    private static final int SITE_LIMIT = 8;
    private static final int GOAL = 3;

    private static void shores(ServerLevel level, EntityType<?> type) {
        var generator = level.getChunkSource().getGenerator();
        var ordered = FeatureSorter.buildFeaturesPerStep(List.copyOf(generator.getBiomeSource().possibleBiomes()),
                holder -> generator.getBiomeGenerationSettings(holder).features(), true);
        var registry = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        for (var key : List.of(Biomes.RIVER, Biomes.SWAMP)) {
            var disk = ResourceLocation.withDefaultNamespace(key == Biomes.RIVER ? "disk_sand" : "disk_clay");
            int index = ordered.get(STEP).features().indexOf(registry.get(disk));
            var total = new Counts();
            var sites = new ArrayList<BlockPos>();
            int good = 0;
            for (var center : candidates(level, key, index)) {
                if (sites.size() == SITE_LIMIT || good == GOAL) break;
                if (sites.stream().anyMatch(old -> old.closerThan(center, 256))) continue;
                sites.add(center);
                var start = new ChunkPos(center.offset(-8, 0, -8));
                var sample = new Counts();
                scanWindow(level, start, key, type, sample, total);
                if (sample.count(Outcome.MATCH) > 0) good++;
                System.out.println("TAS_CHECK_SHORE " + key.location() + " seed=" + level.getSeed()
                        + " site=" + sites.size() + " chunks=" + start + ".." + new ChunkPos(start.x + 1, start.z + 1)
                        + " x=" + (start.getMinBlockX() + 3) + ".." + (start.getMinBlockX() + 28)
                        + " z=" + (start.getMinBlockZ() + 3) + ".." + (start.getMinBlockZ() + 28) + sample);
            }
            System.out.println("TAS_CHECK_SHORE_TOTAL " + key.location() + " seed=" + level.getSeed()
                    + " sites=" + sites.size() + " successfulSites=" + good + "/" + GOAL
                    + " chunks=" + sites.size() * 4 + " disk=" + disk + total);
        }
    }

    // Predict only the first vanilla disk's X/Z. Ranking uses noise and base heights, never chunk tickets.
    // These are biased shoreline samples for feasibility, not estimates of normal spawn frequency.
    private static List<BlockPos> candidates(ServerLevel level, ResourceKey<Biome> key, int index) {
        var preferred = new ArrayList<BlockPos>();
        var fallback = new ArrayList<BlockPos>();
        var random = RandomSource.create(70131L);
        var placement = new WorldgenRandom(new XoroshiroRandomSource(level.getSeed()));
        int sea = level.getChunkSource().getGenerator().getSeaLevel();
        int probes = 0;
        for (int i = 0; i < 48000 && probes < 256 && preferred.size() < SITE_LIMIT; i++) {
            int x = (random.nextInt(1024) - 512) * 16, z = (random.nextInt(1024) - 512) * 16;
            placement.setFeatureSeed(placement.setDecorationSeed(level.getSeed(), x, z), index, STEP);
            x += placement.nextInt(16);
            z += placement.nextInt(16);
            if (!level.getUncachedNoiseBiome(x >> 2, (sea - 1) >> 2, z >> 2).is(key)) continue;
            probes++;
            var at = new BlockPos(x, sea - 1, z);
            if (height(level, at, key) != sea - 1) continue;
            boolean bank = false;
            for (var dir : Direction.Plane.HORIZONTAL) {
                if (height(level, at.relative(dir, 3), key) == sea) {
                    bank = true;
                    break;
                }
            }
            (bank ? preferred : fallback).add(at);
        }
        preferred.addAll(fallback);
        return preferred;
    }

    private static int height(ServerLevel level, BlockPos pos, ResourceKey<Biome> key) {
        var source = level.getChunkSource();
        int x = pos.getX(), z = pos.getZ();
        int y = source.getGenerator().getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, source.randomState());
        // The swamp surface rule can replace the shoreline's top block with a single water source.
        if (key == Biomes.SWAMP && y == pos.getY() + 1
                && source.randomState().getOrCreateNoise(Noises.SWAMP).getValue(x, 0, z) >= 0) return y - 1;
        return y;
    }

    private static void scanWindow(ServerLevel level, ChunkPos start, ResourceKey<Biome> key, EntityType<?> type,
                                   Counts sample, Counts total) {
        var chunks = new LevelChunk[2][2];
        for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++)
            chunks[x][z] = level.getChunk(start.x + x, start.z + z);
        var rng = RandomSource.create(level.getSeed() ^ start.toLong());
        // Only the outer boundary needs a margin. Cross the three-block shore checks over internal seams.
        for (int x = 3; x <= 28; x++) for (int z = 3; z <= 28; z++) {
            var chunk = chunks[x >> 4][z >> 4];
            int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
            var pos = new BlockPos(start.getMinBlockX() + x, y, start.getMinBlockZ() + z);
            if (!chunk.getBlockState(pos).is(Blocks.WATER)) continue;
            var biome = level.getBiome(pos);
            if (!biome.is(key)) continue;
            var below = chunk.getBlockState(pos.below());
            boolean shallow = !below.getFluidState().is(FluidTags.WATER);
            boolean bank = shallow && exposedBank(level, pos);
            var result = check(level, pos, biome, type, rng);
            // Explain rejections only. Never substitute the approximate terrain test for the registered rule.
            if (result == Outcome.OTHER_RULE) {
                if (!shallow) result = Outcome.DEEP;
                else if (!bank) result = Outcome.NO_BANK;
                else if (!softBed(below)) result = Outcome.SUBSTRATE;
            }
            var bed = bank ? BuiltInRegistries.BLOCK.getKey(below.getBlock()).toString() : null;
            sample.add(pos, result, bed);
            total.add(pos, result, bed);
        }
    }

    private static boolean softBed(BlockState state) {
        return state.is(BlockTags.SAND) || state.is(Blocks.MUD) || state.is(Blocks.CLAY) || state.is(Blocks.COARSE_DIRT);
    }

    private static boolean exposedBank(ServerLevel level, BlockPos pos) {
        for (var dir : Direction.Plane.HORIZONTAL) for (int i = 1; i <= 3; i++) {
            var at = pos.relative(dir, i);
            var state = level.getBlockState(at);
            if (state.is(Blocks.WATER)) continue;
            if (i > 1 && (softBed(state) || state.is(BlockTags.DIRT)) && level.getBlockState(at.above()).isAir())
                return true;
            break;
        }
        return false;
    }

    private static final class Counts {
        private final Map<Outcome, Integer> counts = new EnumMap<>(Outcome.class);
        private final Map<String, Integer> beds = new TreeMap<>();
        private final List<String> examples = new ArrayList<>();
        private int surface, bankShallows;

        int count(Outcome key) { return counts.getOrDefault(key, 0); }

        void add(BlockPos pos, Outcome result, String bed) {
            surface++;
            counts.merge(result, 1, Integer::sum);
            if (bed != null) {
                bankShallows++;
                beds.merge(bed, 1, Integer::sum);
            }
            if (result == Outcome.MATCH && examples.size() < 3)
                examples.add("(" + pos.toShortString() + ")=" + bed);
        }

        @Override public String toString() {
            int passed = count(Outcome.BLOCKED) + count(Outcome.SPAWN_TABLE) + count(Outcome.MATCH);
            return " surfaceWater=" + surface + " deep=" + count(Outcome.DEEP)
                    + " noBank=" + count(Outcome.NO_BANK) + " bankShallows=" + bankShallows + " beds=" + beds
                    + " wrongBed=" + count(Outcome.SUBSTRATE) + " otherRule=" + count(Outcome.OTHER_RULE)
                    + " passedRules=" + passed + " obstructed=" + count(Outcome.BLOCKED)
                    + " tableRejected=" + count(Outcome.SPAWN_TABLE) + " matches=" + count(Outcome.MATCH)
                    + " valid=" + examples;
        }
    }
}
