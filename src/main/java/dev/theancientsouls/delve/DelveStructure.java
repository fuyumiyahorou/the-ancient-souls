package dev.theancientsouls.delve;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.expedition.WorldPressure;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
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
public final class DelveStructure extends Structure {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "ancient_delve");
    private static final MapCodec<DelveStructure> CODEC = simpleCodec(DelveStructure::new);
    private static final DeferredRegister<StructureType<?>> TYPES = DeferredRegister.create(Registries.STRUCTURE_TYPE, MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES = DeferredRegister.create(Registries.STRUCTURE_PIECE, MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MOD_ID);
    private static final Supplier<StructureType<DelveStructure>> TYPE = TYPES.register(ID.getPath(), () -> () -> CODEC);
    static final Supplier<StructurePieceType> PIECE = PIECES.register(ID.getPath(), () -> DelvePiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE = DATA.register(ID.getPath(),
            () -> AttachmentType.builder(() -> new CompoundTag()).serialize(CompoundTag.CODEC).build());

    // Both StructureCheck and createStructures receive this particular level's RandomState.
    // Same-seed saves and concurrent integrated servers must never share unlock progress.
    private static final ConcurrentHashMap<RandomState, ServerLevel> LEVELS = new ConcurrentHashMap<>();

    private DelveStructure(StructureSettings settings) { super(settings); }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
    }

    @Override public StructureType<?> type() { return TYPE.get(); }

    @SubscribeEvent
    public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD)
            LEVELS.put(level.getChunkSource().randomState(), level);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD)
            LEVELS.remove(level.getChunkSource().randomState(), level);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        LEVELS.values().removeIf(level -> level.getServer() == event.getServer());
    }

    static boolean fresh(int stage, ChunkStatus status, boolean upgrading) {
        return stage >= 0 && stage <= 5 && !upgrading && status.isBefore(ChunkStatus.STRUCTURE_STARTS);
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level = LEVELS.get(context.randomState());
        if (level == null) return Optional.empty();
        int stage = WorldPressure.generationStage(level);
        if (stage < 0 || stage > 5) return Optional.empty();
        if (context.heightAccessor() instanceof ChunkAccess chunk &&
                (!chunk.getPos().equals(context.chunkPos()) || !fresh(stage, chunk.getPersistedStatus(), chunk.isUpgrading())
                        || chunk.hasAnyStructureReferences()
                        || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid)))
            return Optional.empty();

        int x = context.chunkPos().getMiddleBlockX(), z = context.chunkPos().getMiddleBlockZ();
        if (!level.getWorldBorder().isWithinBounds(new BlockPos(x - 8, 0, z - 8))
                || !level.getWorldBorder().isWithinBounds(new BlockPos(x + 56, 0, z + 56))) return Optional.empty();
        int surface = ground(context, x, z);
        int sea=context.chunkGenerator().getSeaLevel();
        if (surface < sea || surface > 160 || surface+14 >= context.heightAccessor().getMaxBuildHeight())
            return Optional.empty();
        var biome = context.biomeSource().getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(surface),
                QuartPos.fromBlock(z), context.randomState().sampler());
        if (!context.validBiome().test(biome) || biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER))
            return Optional.empty();
        if (conflicts(level, context.chunkPos()) || surfaceConflict(level,context.chunkPos())) return Optional.empty();
        var approach=DelveApproach.survey(surface,sea,(dx,dz)->ground(context,x+dx,z+dz));
        if (approach==null) return Optional.empty();
        int top=surface+1-approach.depth();
        int floors=Math.clamp(stage,1,3);
        if (top-8*(floors-1)-1<=context.heightAccessor().getMinBuildHeight()) return Optional.empty();

        long seed = RandomSupport.mixStafford13(context.seed() ^ context.chunkPos().toLong() ^ 0x44454c56454c4142L);
        var site = new DelveSite(new BlockPos(x + 24, top, z + 24), floors, seed);
        var entry = new BlockPos(x, surface + 1, z);
        return Optional.of(new GenerationStub(entry, pieces -> pieces.addPiece(new DelvePiece(site,entry,stage,approach))));
    }

    // Neighbor starts are not guaranteed to exist at STRUCTURE_STARTS. Check placement
    // candidates from the seed, never issue a chunk request or wait for a neighbor.
    public static boolean conflicts(ServerLevel level, ChunkPos start) {
        var state = level.getChunkSource().getGeneratorState();
        for (var set : state.possibleStructureSets()) {
            int radius;
            if (set.is(BuiltinStructureSets.STRONGHOLDS)) radius = 10;
            else if (set.is(BuiltinStructureSets.MINESHAFTS)) radius = 7;
            else if (set.is(BuiltinStructureSets.TRIAL_CHAMBERS)) radius = 6;
            else continue;
            if (state.hasStructureChunkInRange(set, start.x + 2, start.z + 2, radius)) return true;
        }
        return false;
    }

    // RealmStructure shares the underground check above. These clearances only apply to a land entrance.
    public static boolean surfaceConflict(ServerLevel level,ChunkPos start) {
        var state=level.getChunkSource().getGeneratorState();
        for (var set:state.possibleStructureSets()) {
            int radius;
            if (set.is(BuiltinStructureSets.VILLAGES)) radius=5;
            else if (set.is(BuiltinStructureSets.WOODLAND_MANSIONS)) radius=6;
            else if (set.is(BuiltinStructureSets.PILLAGER_OUTPOSTS)
                    || set.is(BuiltinStructureSets.RUINED_PORTALS)) radius=3;
            else if (set.is(BuiltinStructureSets.DESERT_PYRAMIDS) || set.is(BuiltinStructureSets.JUNGLE_TEMPLES)
                    || set.is(BuiltinStructureSets.IGLOOS) || set.is(BuiltinStructureSets.SWAMP_HUTS)) radius=2;
            else {
                var key=set.unwrapKey().orElse(null);
                if (key==null || !key.location().getNamespace().equals(MOD_ID)) continue;
                radius=switch (key.location().getPath()) {
                    case "illager_city" -> 6;
                    case "illager_camp" -> 4;
                    case "illager_post" -> 3;
                    default -> 0;
                };
            }
            if (radius>0 && state.hasStructureChunkInRange(set,start.x+2,start.z+2,radius)) return true;
        }
        return false;
    }

    private static int ground(GenerationContext context, int x, int z) {
        var generator = context.chunkGenerator();
        return generator.getFirstOccupiedHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG,
                context.heightAccessor(), context.randomState());
    }

    /** A participating chunk retains its own lookup. No need to load the distant start chunk. */
    @Nullable
    public static DelveSite find(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD) return null;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        var record = chunk.getExistingDataOrNull(SITE.get());
        if (record == null) return null;
        var site = DelvePiece.readSite(record);
        if (site == null) return null;
        var center = site.center();
        int dx = pos.getX() - center.getX(), dz = pos.getZ() - center.getZ();
        if (Math.abs(dx) > 32 || Math.abs(dz) > 32 || pos.getY() < center.getY() - 1 - 8 * (site.stage() - 1))
            return null;
        if (pos.getY() <= center.getY() + 5) return site;
        boolean stepped=record.getInt("LayoutVersion")==2;
        int radius=stepped?7:record.getBoolean("Carved")?6:3;
        return Math.abs(dx + 24) <= radius && Math.abs(dz + 24) <= radius
                && pos.getY() <= record.getInt("EntryY") + (stepped?10:5) ? site : null;
    }
}
