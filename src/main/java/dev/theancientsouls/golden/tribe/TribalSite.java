package dev.theancientsouls.golden.tribe;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.golden.court.Succession;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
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
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class TribalSite extends Structure {
    private static final String ID="tribal_seat";
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    private static final MapCodec<TribalSite> CODEC=RecordCodecBuilder.mapCodec(i->i.group(settingsCodec(i),
            Codec.BOOL.fieldOf("outpost").forGetter(s->s.outpost)).apply(i,TribalSite::new));
    private static final Supplier<StructureType<TribalSite>> TYPE=TYPES.register(ID,()->()->CODEC);
    static final Supplier<StructurePieceType> PIECE=PIECES.register(ID,()->TribalPiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register(ID,
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private static final ConcurrentHashMap<RandomState,ServerLevel> LEVELS=new ConcurrentHashMap<>();
    private final boolean outpost;

    private TribalSite(StructureSettings settings,boolean outpost) {
        super(settings);
        this.outpost=outpost;
    }
    @Override public StructureType<?> type() { return TYPE.get(); }

    static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
    }

    @SubscribeEvent public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.NETHER)
            LEVELS.put(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.NETHER)
            LEVELS.remove(level.getChunkSource().randomState(),level);
    }

    private static boolean clear(ServerLevel level,ChunkPos pos,boolean outpost) {
        var state=level.getChunkSource().getGeneratorState();
        for (var set:state.possibleStructureSets()) {
            int radius;
            if (set.is(BuiltinStructureSets.NETHER_COMPLEXES)) radius=5;
            else if (set.is(BuiltinStructureSets.RUINED_PORTALS)) radius=2;
            else if (set.unwrapKey().isPresent() && set.unwrapKey().get().location().getNamespace().equals(MOD_ID)) {
                String path=set.unwrapKey().get().location().getPath();
                if (path.equals("golden_court")) radius=9;
                else if (path.equals("ember_citadel") || path.equals("infernal_fortress") || outpost && path.equals(ID)) radius=3;
                else continue;
            } else continue;
            if (state.hasStructureChunkInRange(set,pos.x,pos.z,radius)) return false;
        }
        return true;
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level=LEVELS.get(context.randomState());
        if (level==null || WorldPressure.generationStage(level)<2) return Optional.empty();
        if (context.heightAccessor() instanceof ChunkAccess chunk && (chunk.isUpgrading()
                || !chunk.getPersistedStatus().isBefore(ChunkStatus.STRUCTURE_STARTS)
                || !chunk.getPos().equals(context.chunkPos()) || chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid))) return Optional.empty();
        var piece=choose(level,context.chunkPos(),outpost);
        return piece==null ? Optional.empty() :
                Optional.of(new GenerationStub(piece.seat,pieces->pieces.addPiece(piece)));
    }

    /** Sampling the same placement checks without touching chunks or the live progress snapshot. */
    public static int survey(ServerLevel level,ChunkPos pos) {
        var piece=choose(level,pos,false);
        return piece==null ? -1 : piece.tribe.ordinal();
    }

    private static TribalPiece choose(ServerLevel level,ChunkPos pos,boolean outpost) {
        if (level.dimension()!=Level.NETHER || !clear(level,pos,outpost)) return null;
        var start=pos.getMiddleBlockPosition(0);
        var gen=level.getChunkSource().getGenerator();
        var state=level.getChunkSource().randomState();
        var column=gen.getBaseColumn(start.getX(),start.getZ(),level,state);
        var biomes=new BiomeManager((x,y,z)->gen.getBiomeSource().getNoiseBiome(x,y,z,state.sampler()),
                BiomeManager.obfuscateSeed(level.getSeed()));
        long hash=RandomSupport.mixStafford13(level.getSeed()^pos.toLong());
        var rear=gen.getBaseColumn(start.getX(),start.getZ()+(outpost?5:24),level,state);
        for (int y=103;y>=gen.getSeaLevel()+1;y--) {
            if (!floor(column,y,outpost?5:7) || !nearGround(rear,y)) continue;
            var seat=start.atY(y);
            var nativeTribe=Tribe.local(biomes.getBiome(seat));
            if (nativeTribe==null || !outpost && !nativeGround(biomes,seat,nativeTribe)) continue;
            var tribe=outpost ? nativeTribe.foreign(hash) : nativeTribe;
            var piece=new TribalPiece(seat,tribe,outpost);
            var b=piece.getBoundingBox();
            if (level.getWorldBorder().isWithinBounds(new BlockPos(b.minX(),y,b.minZ()))
                    && level.getWorldBorder().isWithinBounds(new BlockPos(b.maxX(),y,b.maxZ())))
                return piece;
        }
        return null;
    }

    private static boolean nativeGround(BiomeManager biomes,BlockPos seat,Tribe tribe) {
        if (!biomes.getBiome(seat.south(20)).is(tribe.biome)) return false;
        // All nine positions probed by Succession.summon must belong to the ruling tribe.
        for (int x=-3;x<=3;x+=3) for (int z=-3;z<=3;z+=3)
            if (!biomes.getBiome(seat.offset(x,0,z)).is(tribe.biome)) return false;
        return true;
    }

    static boolean floor(NoiseColumn column,int y,int air) {
        if (!column.getBlock(y-1).isSolid()) return false;
        for (int h=0;h<air;h++) if (!column.getBlock(y+h).isAir()) return false;
        return true;
    }

    static boolean nearGround(NoiseColumn column,int y) {
        for (int h=-5;h<=3;h++) if (floor(column,y+h,4)) return true;
        return false;
    }

    @SubscribeEvent public static void visit(PlayerTickEvent.Post event) {
        var player=event.getEntity();
        if (!(player.level() instanceof ServerLevel level) || level.dimension()!=Level.NETHER
                || player.tickCount%10!=0 || player instanceof FakePlayer || player.isSpectator() || !player.isAlive()) return;
        var pos=player.chunkPosition();
        var chunk=level.getChunkSource().getChunkNow(pos.x,pos.z);
        if (chunk==null) return;
        var tag=chunk.getExistingDataOrNull(SITE.get());
        if (tag==null || tag.getBoolean("Outpost") || !tag.contains("Seat") || !tag.contains("Tribe")) return;
        int tribe=tag.getInt("Tribe");
        var seat=BlockPos.of(tag.getLong("Seat"));
        if (tribe<0 || tribe>=Tribe.ALL.length || !seat.closerToCenterThan(player.position(),18)) return;
        var throne=level.getChunkSource().getChunkNow(seat.getX()>>4,seat.getZ()>>4);
        if (throne!=null && tag.equals(throne.getExistingDataOrNull(SITE.get()))
                && level.getBiome(seat).is(Tribe.ALL[tribe].biome))
            Succession.summon(level,seat,l->PiglinTribes.create(l,tribe));
    }
}
