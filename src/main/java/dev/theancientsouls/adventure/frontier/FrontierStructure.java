package dev.theancientsouls.adventure.frontier;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.expedition.WorldPressure;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.adventure.frontier.FrontierSite.*;

@EventBusSubscriber(modid = MOD_ID)
public final class FrontierStructure extends Structure {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "frontier");
    private static final ResourceKey<StructureSet> DELVE = ResourceKey.create(Registries.STRUCTURE_SET,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "ancient_delve"));
    private static final DeferredRegister<StructureType<?>> TYPES = DeferredRegister.create(Registries.STRUCTURE_TYPE, MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES = DeferredRegister.create(Registries.STRUCTURE_PIECE, MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MOD_ID);
    private static final MapCodec<FrontierStructure> CODEC = simpleCodec(FrontierStructure::new);
    private static final Supplier<StructureType<FrontierStructure>> TYPE = TYPES.register(ID.getPath(), () -> () -> CODEC);
    static final Supplier<StructurePieceType> PIECE = PIECES.register(ID.getPath(), () -> FrontierPiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE = DATA.register(ID.getPath(),
            () -> AttachmentType.builder(() -> new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private static final ConcurrentHashMap<RandomState, ServerLevel> LEVELS = new ConcurrentHashMap<>();

    private FrontierStructure(StructureSettings settings) { super(settings); }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
    }

    @Override public StructureType<?> type() { return TYPE.get(); }

    @SubscribeEvent public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD)
            LEVELS.put(level.getChunkSource().randomState(), level);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) LEVELS.remove(level.getChunkSource().randomState(), level);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        LEVELS.values().removeIf(level -> level.getServer() == event.getServer());
    }

    static boolean fresh(ChunkStatus status, boolean upgrading) {
        return !upgrading && status.isBefore(ChunkStatus.STRUCTURE_STARTS);
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level = LEVELS.get(context.randomState());
        if (level == null) return Optional.empty();
        if (context.heightAccessor() instanceof ChunkAccess chunk && (!chunk.getPos().equals(context.chunkPos())
                || !fresh(chunk.getPersistedStatus(), chunk.isUpgrading()) || chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid))) return Optional.empty();
        var site = sample(level, context.chunkPos(), WorldPressure.generationStage(level));
        return site == null ? Optional.empty() :
                Optional.of(new GenerationStub(site.center(), pieces -> pieces.addPiece(new FrontierPiece(site))));
    }

    /** Placement plus noise-only eligibility. Does not inspect or create a single chunk. */
    @Nullable public static FrontierSite survey(ServerLevel level, ChunkPos pos, int stage) {
        if (level.dimension() != Level.OVERWORLD || stage < 0 || stage > 5) return null;
        var set = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(ID);
        if (set == null || !set.placement().isStructureChunk(level.getChunkSource().getGeneratorState(), pos.x, pos.z))
            return null;
        var structure = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(ID);
        return structure instanceof FrontierStructure frontier ? frontier.sample(level, pos, stage) : null;
    }

    /** A saved slice is sufficient, even if the start chunk is unloaded. */
    @Nullable public static FrontierSite find(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD) return null;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        var site = chunk == null ? null : FrontierSite.read(chunk.getExistingDataOrNull(SITE.get()));
        return site != null && site.bounds().isInside(pos) ? site : null;
    }

    // Villages have a six-chunk exclusion zone in the placement JSON. Check other surface
    // starts using placement math only, so the decision is independent of neighbour load order.
    private static boolean clear(ServerLevel level, ChunkPos pos, int stage) {
        var state = level.getChunkSource().getGeneratorState();
        for (var set : state.possibleStructureSets()) {
            if (set.is(DELVE)) {
                // The maze's centre is two chunks southeast of its start, including at stage I.
                if (state.hasStructureChunkInRange(set, pos.x - 2, pos.z - 2, 3)) return false;
                continue;
            }
            int radius;
            if (set.is(BuiltinStructureSets.WOODLAND_MANSIONS)) radius = 5;
            else if (set.is(BuiltinStructureSets.PILLAGER_OUTPOSTS)) radius = 3;
            else if (set.is(BuiltinStructureSets.RUINED_PORTALS) || set.is(BuiltinStructureSets.DESERT_PYRAMIDS)
                    || set.is(BuiltinStructureSets.JUNGLE_TEMPLES) || set.is(BuiltinStructureSets.SWAMP_HUTS)
                    || set.is(BuiltinStructureSets.IGLOOS)) radius = 2;
            else {
                var key = set.unwrapKey().orElse(null);
                if (key == null || !key.location().getNamespace().equals(MOD_ID)) continue;
                radius = switch (key.location().getPath()) {
                    case "illager_post" -> 2;
                    case "illager_camp" -> stage >= 1 ? 3 : 0;
                    case "illager_city" -> stage >= 2 ? 5 : 0;
                    case "western_domains" -> stage >= 1 ? 3 : 0;
                    case "cursed_crypts" -> 2;
                    default -> 0;
                };
            }
            if (radius > 0 && state.hasStructureChunkInRange(set, pos.x, pos.z, radius)) return false;
        }
        return true;
    }

    private static int ground(ServerLevel level, int x, int z) {
        var source = level.getChunkSource();
        return source.getGenerator().getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG,
                level, source.randomState());
    }

    @Nullable private FrontierSite sample(ServerLevel level, ChunkPos pos, int stage) {
        int x = pos.getMiddleBlockX(), z = pos.getMiddleBlockZ();
        var border = level.getWorldBorder();
        if (!border.isWithinBounds(new BlockPos(x - EDGE, 0, z - EDGE))
                || !border.isWithinBounds(new BlockPos(x + EDGE, 0, z + EDGE))) return null;
        int sea = level.getChunkSource().getGenerator().getSeaLevel();
        int y = ground(level, x, z);
        if (y < sea - 1 || y + HEIGHT >= level.getMaxBuildHeight() || !clear(level, pos, stage)) return null;
        int[] heights = {y, ground(level, x - EDGE, z), ground(level, x, z + EDGE),
                ground(level, x + RADIUS, z), ground(level, x, z - RADIUS),
                ground(level, x - RADIUS, z - RADIUS), ground(level, x + RADIUS, z - RADIUS),
                ground(level, x - RADIUS, z + RADIUS), ground(level, x + RADIUS, z + RADIUS)};
        int floor = floor(heights, sea);
        if (floor < level.getMinBuildHeight() + DEPTH || floor + HEIGHT >= level.getMaxBuildHeight()) return null;
        var source = level.getChunkSource();
        var biome = source.getGenerator().getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x),
                QuartPos.fromBlock(floor), QuartPos.fromBlock(z), source.randomState().sampler());
        if (!biomes().contains(biome)) return null;
        long seed = RandomSupport.mixStafford13(level.getSeed() ^ pos.toLong() ^ 0x46524f4e54494552L);
        return new FrontierSite(new BlockPos(x, floor, z), choose(biome, seed, floor - sea), stage, seed);
    }

    // Fit the median to the cut/fill budget and both walkable approaches. Entry samples
    // are #1 (west) and #2 (south). A cliff or submerged site fails before any writes.
    static int floor(int[] heights, int sea) {
        int west = heights[1], south = heights[2];
        int[] sorted = heights.clone();
        Arrays.sort(sorted);
        if (sorted[0] < sea - 3 || sorted[4] < sea - 1) return Integer.MIN_VALUE;
        int lo = Math.max(Math.max(sea, sorted[8] - 7), Math.max(west, south) - RAMP);
        int hi = Math.min(sorted[0] + 9, Math.min(west, south) + RAMP);
        return lo > hi ? Integer.MIN_VALUE : Math.clamp(sorted[4], lo, hi);
    }

    static int choose(Holder<Biome> biome, long seed, int aboveSea) {
        int roll = Math.floorMod(seed, 8);
        if (roll < 6) return roll;
        if (biome.value().getBaseTemperature() < .25F) return 1;
        if (biome.is(Biomes.SWAMP) || aboveSea <= 2) return 3;
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_JUNGLE)) return 2;
        if (biome.is(BiomeTags.IS_HILL) || biome.is(BiomeTags.IS_MOUNTAIN)) return 4;
        if (biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BADLANDS)) return 5;
        return 0;
    }
}
