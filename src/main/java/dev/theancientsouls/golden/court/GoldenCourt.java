package dev.theancientsouls.golden.court;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.golden.GoldenSovereign;
import java.util.HashMap;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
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
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

@EventBusSubscriber(modid=MOD_ID)
public final class GoldenCourt extends Structure {
    private static final String ID="golden_court";
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    private static final MapCodec<GoldenCourt> CODEC=simpleCodec(GoldenCourt::new);
    private static final Supplier<StructureType<GoldenCourt>> TYPE=TYPES.register(ID,() -> () -> CODEC);
    static final Supplier<StructurePieceType> PIECE=PIECES.register(ID,() -> CourtPiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register(ID,
            () -> AttachmentType.builder(() -> new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private static final ConcurrentHashMap<RandomState,ServerLevel> NETHER=new ConcurrentHashMap<>();
    private static final ResourceKey<StructureSet> EMBER =
            ResourceKey.create(Registries.STRUCTURE_SET,ResourceLocation.fromNamespaceAndPath(MOD_ID,"ember_citadel"));

    private GoldenCourt(StructureSettings settings) { super(settings); }
    @Override public StructureType<?> type() { return TYPE.get(); }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
    }

    @SubscribeEvent
    public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.NETHER)
            NETHER.put(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.NETHER)
            NETHER.remove(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        NETHER.values().removeIf(level -> level.getServer()==event.getServer());
    }

    public static boolean unlocked(ServerLevel level,int stage) {
        return level.dimension()==Level.NETHER && stage>=2 && stage<=5;
    }

    static boolean fresh(ChunkStatus status,boolean upgrading) {
        return !upgrading && status.isBefore(ChunkStatus.STRUCTURE_STARTS);
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level=NETHER.get(context.randomState());
        if (level==null || !unlocked(level,WorldPressure.generationStage(level))) return Optional.empty();
        if (context.heightAccessor() instanceof ChunkAccess chunk && (!chunk.getPos().equals(context.chunkPos())
                || !fresh(chunk.getPersistedStatus(),chunk.isUpgrading()) || chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid))) return Optional.empty();
        var site=survey(level,context.chunkPos());
        if (site==null) return Optional.empty();
        return Optional.of(new GenerationStub(site.seat(),pieces -> pieces.addPiece(new CourtPiece(site))));
    }

    @Nullable static CourtSite survey(ServerLevel level,ChunkPos start) {
        var source=level.getChunkSource();
        var generator=source.getGenerator();
        var seat=start.getMiddleBlockPosition(generator.getSeaLevel()+4);
        if (level.dimension()!=Level.NETHER || seat.getY()-11<=level.getMinBuildHeight()
                || seat.getY()+22>=level.getMaxBuildHeight()) return null;
        long seed=RandomSupport.mixStafford13(level.getSeed() ^ start.toLong() ^ 0x434f555254L);
        var columns=new HashMap<Long,NoiseColumn>();
        return CourtSurvey.choose(seat,seed,(x,z) -> columns.computeIfAbsent(ChunkPos.asLong(x,z),
                ignored -> generator.getBaseColumn(x,z,level,source.randomState())),site -> clear(level,site));
    }

    // Adjacent structure starts can be undecided on other workers. Screen their possible
    // placements along the whole bridge as well as around the central district.
    private static boolean clear(ServerLevel level,CourtSite site) {
        var bounds=site.bounds();
        var border=level.getWorldBorder();
        if (!border.isWithinBounds(new BlockPos(bounds.minX(),0,bounds.minZ()))
                || !border.isWithinBounds(new BlockPos(bounds.maxX(),0,bounds.maxZ()))) return false;
        var state=level.getChunkSource().getGeneratorState();
        for (var set:state.possibleStructureSets()) {
            int radius;
            if (set.is(BuiltinStructureSets.NETHER_COMPLEXES)) radius=6;
            else if (set.is(EMBER)) radius=4;
            else if (set.is(BuiltinStructureSets.RUINED_PORTALS)) radius=3;
            else continue;
            for (int v=12;v<=site.span()+15;v+=32) {
                var p=site.at(0,0,Math.min(v,site.span()));
                if (state.hasStructureChunkInRange(set,p.getX()>>4,p.getZ()>>4,v==12 ? radius : radius-1))
                    return false;
            }
        }
        return true;
    }

    // The local slice identifies the throne. No global list to tick, no /locate and no chunk ticket.
    @SubscribeEvent
    public static void visit(ServerTickEvent.Post event) {
        var level=event.getServer().getLevel(Level.NETHER);
        if (level==null) return;
        for (var p:level.players()) {
            if ((p.tickCount%10)!=0 || p instanceof FakePlayer || p.isSpectator() || !p.isAlive() || p.hasDisconnected())
                continue;
            var pos=p.chunkPosition();
            var chunk=level.getChunkSource().getChunkNow(pos.x,pos.z);
            if (chunk==null) continue;
            var tag=chunk.getExistingDataOrNull(SITE.get());
            if (tag==null) continue;
            var site=CourtSite.read(tag);
            if (site==null || !site.seat().closerToCenterThan(p.position(),25)) continue;
            var seat=site.seat();
            var palace=level.getChunkSource().getChunkNow(seat.getX()>>4,seat.getZ()>>4);
            if (palace!=null && tag.equals(palace.getExistingDataOrNull(SITE.get())))
                Succession.summon(level,seat,GoldenSovereign::create);
        }
    }
}
