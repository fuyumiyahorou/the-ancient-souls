package dev.theancientsouls.realms;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.delve.DelveStructure;
import dev.theancientsouls.expedition.WorldPressure;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.Structure;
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

@EventBusSubscriber(modid = MOD_ID)
public final class RealmStructure extends Structure {
    private static final DeferredRegister<StructureType<?>> TYPES = DeferredRegister.create(Registries.STRUCTURE_TYPE, MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES = DeferredRegister.create(Registries.STRUCTURE_PIECE, MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MOD_ID);
    private static final Supplier<StructureType<RealmStructure>> TIDE = registerType("tide_sanctum", 1);
    private static final Supplier<StructureType<RealmStructure>> EMBER = registerType("ember_citadel", 2);
    private static final Supplier<StructureType<RealmStructure>> ASTRAL = registerType("astral_court", 3);
    static final Supplier<StructurePieceType> PIECE = PIECES.register("realm", () -> RealmPiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE = DATA.register("realm_site",
            () -> AttachmentType.builder(() -> new CompoundTag()).serialize(CompoundTag.CODEC).build());

    // A RandomState belongs to one generator in one active level, even with identical seeds.
    private static final ConcurrentHashMap<RandomState, ServerLevel> LEVELS = new ConcurrentHashMap<>();
    private final int kind;

    private RealmStructure(StructureSettings settings, int kind) {
        super(settings);
        this.kind = kind;
    }

    private static Supplier<StructureType<RealmStructure>> registerType(String id, int kind) {
        MapCodec<RealmStructure> codec = simpleCodec(settings -> new RealmStructure(settings, kind));
        return TYPES.register(id, () -> () -> codec);
    }

    @Override public StructureType<?> type() {
        return switch (kind) {
            case 1 -> TIDE.get();
            case 2 -> EMBER.get();
            default -> ASTRAL.get();
        };
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
    }

    @SubscribeEvent
    public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level)
            LEVELS.put(level.getChunkSource().randomState(), level);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level)
            LEVELS.remove(level.getChunkSource().randomState(), level);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        LEVELS.values().removeIf(level -> level.getServer() == event.getServer());
    }

    public boolean unlocked(ServerLevel level, int stage) {
        return stage >= kind && stage <= 5 && level.dimension() == switch (kind) {
            case 1 -> Level.OVERWORLD;
            case 2 -> Level.NETHER;
            default -> Level.END;
        };
    }

    static boolean fresh(ChunkStatus status, boolean upgrading) {
        return !upgrading && status.isBefore(ChunkStatus.STRUCTURE_STARTS);
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level = LEVELS.get(context.randomState());
        if (level == null) return Optional.empty();
        int stage = WorldPressure.generationStage(level);
        if (!unlocked(level, stage)) return Optional.empty();
        if (context.heightAccessor() instanceof ChunkAccess chunk &&
                (!chunk.getPos().equals(context.chunkPos()) || !fresh(chunk.getPersistedStatus(), chunk.isUpgrading())
                        || chunk.hasAnyStructureReferences()
                        || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid)))
            return Optional.empty();
        var site = sample(level, context.chunkPos(), Math.min(stage,3));
        if (site == null) return Optional.empty();
        return Optional.of(new GenerationStub(site.entrance(), pieces -> pieces.addPiece(new RealmPiece(site,stage))));
    }

    /** Terrain preflight after structure-set placement. Never loads chunks or reads mutable progress. */
    public boolean candidate(ServerLevel level, ChunkPos start) {
        return unlocked(level, 3) && sample(level, start, kind) != null;
    }

    @Nullable private RealmSite sample(ServerLevel level, ChunkPos start, int stage) {
        int x = start.getMiddleBlockX(), z = start.getMiddleBlockZ();
        if (!level.getWorldBorder().isWithinBounds(new BlockPos(x - 12, 0, z - 12))
                || !level.getWorldBorder().isWithinBounds(new BlockPos(x + 44, 0, z + 44))) return null;
        var source = level.getChunkSource();
        var generator = source.getGenerator();
        var state = source.randomState();
        int y = switch (kind) {
            case 1 -> generator.getSeaLevel() + 1;
            case 2 -> cave(level, x, z);
            default -> island(level, x, z);
        };
        int centerY = kind == 1 ? 15 : y - 8;
        if (y <= 0 || centerY - 6 <= level.getMinBuildHeight() || y + 6 >= level.getMaxBuildHeight()) return null;
        var biome = generator.getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y),
                QuartPos.fromBlock(z), state.sampler());
        if (!biomes().contains(biome)) return null;
        if (kind == 1 && !ocean(level, x, z, y - 1)) return null;
        if (kind != 3 && conflicts(level, start)) return null;
        long seed = RandomSupport.mixStafford13(level.getSeed() ^ start.toLong() ^ 0x5245414C4D53L * kind);
        return new RealmSite(new BlockPos(x + 16, centerY, z + 16), kind, stage, seed, new BlockPos(x, y, z));
    }

    private static NoiseColumn column(ServerLevel level, int x, int z) {
        var source = level.getChunkSource();
        return source.getGenerator().getBaseColumn(x, z, level, source.randomState());
    }

    private static int ground(ServerLevel level, int x, int z) {
        var source = level.getChunkSource();
        return source.getGenerator().getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, source.randomState());
    }

    private static boolean ocean(ServerLevel level, int x, int z, int sea) {
        if (sea < 32 || sea > 142 || !column(level, x, z).getBlock(sea - 1).is(Blocks.WATER)) return false;
        // Keep the dry vault below the seabed. Only the enclosed shaft pierces the water.
        for (int dx : new int[]{-12, 16, 44}) for (int dz : new int[]{-12, 16, 44}) {
            int floor = ground(level, x + dx, z + dz);
            if (floor < 22 || floor > sea - 8) return false;
        }
        return true;
    }

    private static int cave(ServerLevel level, int x, int z) {
        var entry = column(level, x, z);
        var landing = column(level, x, z - 13);
        // Never use the Nether heightmap: its top is the roof. The base stays above the lava sea.
        for (int y = 46; y <= 83; y++) {
            if (!walkable(entry, y, 7)) continue;
            if (walkable(landing, y, 3) || walkable(landing, y - 1, 3) || walkable(landing, y + 1, 3))
                return y;
        }
        return -1;
    }

    private static boolean walkable(NoiseColumn column, int y, int clearance) {
        if (!column.getBlock(y - 1).isSolid()) return false;
        for (int i = 0; i < clearance; i++) if (!column.getBlock(y + i).isAir()) return false;
        return true;
    }

    private static int island(ServerLevel level, int x, int z) {
        if ((long)x * x + (long)z * z < 1100L * 1100L) return -1;
        int y = ground(level, x, z) + 1;
        if (y < 55 || y > 78 || Math.abs(ground(level, x, z - 13) + 1 - y) > 1) return -1;
        return column(level, x + 16, z + 16).getBlock(y - 9).is(Blocks.END_STONE) ? y : -1;
    }

    // The structure sets exclude large same-dimension landmarks. Screen the smaller
    // possible starts deterministically as adjacent chunks can still be completely empty.
    private boolean conflicts(ServerLevel level, ChunkPos start) {
        if (kind == 1 && DelveStructure.conflicts(level, new ChunkPos(start.x - 1, start.z - 1))) return true;
        var state = level.getChunkSource().getGeneratorState();
        for (var set : state.possibleStructureSets()) {
            int range;
            if (set.is(BuiltinStructureSets.RUINED_PORTALS)) range = 3;
            else if (kind == 1 && (set.is(BuiltinStructureSets.SHIPWRECKS) || set.is(BuiltinStructureSets.OCEAN_RUINS)))
                range = 3;
            else if (kind == 1 && set.is(ResourceKey.create(Registries.STRUCTURE_SET, DelveStructure.ID))) range = 5;
            else continue;
            if (state.hasStructureChunkInRange(set, start.x + 1, start.z + 1, range)) return true;
        }
        return false;
    }

    /** Legacy sites keep their original guardian assignments. */
    public static int encounter(ServerLevel level, RealmSite site, int wing) {
        if (wing<0 || wing>=3) return wing;
        var node=site.node(wing);
        var chunk=level.getChunkSource().getChunkNow(node.getX()>>4,node.getZ()>>4);
        var data=chunk==null?null:chunk.getExistingDataOrNull(SITE.get());
        return data!=null && data.getInt("LayoutVersion")==1 ? (wing+Math.floorMod(site.seed(),3))%3 : wing;
    }

    @Nullable public static RealmSite find(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        var record = chunk.getExistingDataOrNull(SITE.get());
        if (record == null) return null;
        var site = RealmPiece.readSite(record);
        if (site == null || site.dimension() != level.dimension()) return null;
        var c = site.center();
        if (Math.abs(pos.getX() - c.getX()) > 28 || Math.abs(pos.getZ() - c.getZ()) > 28
                || pos.getY() < c.getY() - (site.kind() == 1 ? 3 : 6) || pos.getY() > site.entrance().getY() + 6)
            return null;
        return site;
    }
}
