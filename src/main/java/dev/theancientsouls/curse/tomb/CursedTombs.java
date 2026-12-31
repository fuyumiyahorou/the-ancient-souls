package dev.theancientsouls.curse.tomb;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.expedition.WorldPressure;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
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
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class CursedTombs extends Structure {
    static final String ID="royal_crypt";
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    private static final Supplier<StructureType<CursedTombs>> ROYAL=variant(ID,CryptSite.ROYAL),
            BLOOD=variant("blood_crypt",CryptSite.BLOOD), HAUNTED=variant("haunted_crypt",CryptSite.HAUNTED),
            MOON=variant("moon_crypt",CryptSite.MOON);
    static final Supplier<StructurePieceType> PIECE=PIECES.register(ID,()->CryptPiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register(ID,
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private static final ConcurrentHashMap<RandomState,ServerLevel> LEVELS=new ConcurrentHashMap<>();
    private static final ResourceLocation ROYAL_ID=ResourceLocation.fromNamespaceAndPath(MOD_ID,ID);
    private final int kind;
    private CursedTombs(StructureSettings settings,int kind) {
        super(settings);
        this.kind=kind;
    }

    private static Supplier<StructureType<CursedTombs>> variant(String id,int kind) {
        MapCodec<CursedTombs> codec=simpleCodec(settings->new CursedTombs(settings,kind));
        return TYPES.register(id,()->()->codec);
    }

    @Override public StructureType<?> type() {
        return switch(kind) {
            case CryptSite.BLOOD -> BLOOD.get();
            case CryptSite.HAUNTED -> HAUNTED.get();
            case CryptSite.MOON -> MOON.get();
            default -> ROYAL.get();
        };
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
        bus.addListener(CryptMaps::register);
    }

    @SubscribeEvent public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && (level.dimension()==Level.NETHER || level.dimension()==Level.OVERWORLD))
            LEVELS.put(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && (level.dimension()==Level.NETHER || level.dimension()==Level.OVERWORLD))
            LEVELS.remove(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        LEVELS.values().removeIf(level->level.getServer()==event.getServer());
    }

    /** Accept both the throne and the Y=0 locate offset. Claims are dimension-local. */
    public static boolean cleared(ServerLevel level,BlockPos pos) {
        return level.getServer().isSameThread() && CryptClaims.get(level).cleared(key(pos));
    }

    static BlockPos key(BlockPos pos) { return new ChunkPos(pos).getMiddleBlockPosition(0); }

    /** Server-side compass probe. Never creates chunks, tickets or structure starts. */
    @Nullable public static BlockPos royalCandidate(ServerLevel level,ChunkPos chunk) {
        if (level.dimension()!=Level.NETHER || !level.getServer().isSameThread()) return null;
        var source=level.getChunkSource();
        var current=source.getChunkNow(chunk.x,chunk.z);
        if (current!=null) {
            var site=CryptSite.read(current.getExistingDataOrNull(SITE.get()));
            return site!=null && site.royal() && new ChunkPos(site.center()).equals(chunk)?site.center():null;
        }
        var set=level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(ROYAL_ID);
        if (set==null || !set.placement().isStructureChunk(source.getGeneratorState(),chunk.x,chunk.z)) return null;
        var site=survey(level,chunk,CryptSite.ROYAL,WorldPressure.generationStage(level));
        return site==null?null:site.center();
    }

    @SubscribeEvent public static void patrol(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount()%10!=0) return;
        for (var player:event.getServer().getPlayerList().getPlayers()) {
            if (player instanceof FakePlayer || player.isCreative() || player.isSpectator()
                    || !player.isAlive() || player.hasDisconnected()) continue;
            var level=player.serverLevel();
            if (level.dimension()!=Level.OVERWORLD && level.dimension()!=Level.NETHER) continue;
            var at=player.chunkPosition();
            var chunk=level.getChunkSource().getChunkNow(at.x,at.z);
            if (chunk==null) continue;
            var site=CryptSite.read(chunk.getExistingDataOrNull(SITE.get()));
            if (site!=null && site.center().closerToCenterThan(player.position(),site.room()+8))
                CryptClaims.deploy(level,site);
        }
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level=LEVELS.get(context.randomState());
        if (level==null || level.dimension()!=(kind==CryptSite.ROYAL?Level.NETHER:Level.OVERWORLD)) return Optional.empty();
        if (context.heightAccessor() instanceof ChunkAccess chunk && (!chunk.getPos().equals(context.chunkPos())
                || chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.STRUCTURE_STARTS)
                || chunk.hasAnyStructureReferences() || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid)))
            return Optional.empty();
        var site=survey(level,context.chunkPos(),kind,WorldPressure.generationStage(level));
        return site==null?Optional.empty():Optional.of(new GenerationStub(site.center(),
                pieces->pieces.addPiece(new CryptPiece(site))));
    }

    // Match actual placement sets, even before the surrounding chunks have starts.
    private static boolean clear(ServerLevel level,ChunkPos chunk,boolean royal) {
        var state=level.getChunkSource().getGeneratorState();
        for (var set:state.possibleStructureSets()) {
            int radius=0;
            if (royal && set.is(BuiltinStructureSets.NETHER_COMPLEXES)) radius=7;
            else if (set.is(BuiltinStructureSets.RUINED_PORTALS)) radius=3;
            else if (!royal && set.is(BuiltinStructureSets.VILLAGES)) radius=6;
            else if (!royal && (set.is(BuiltinStructureSets.STRONGHOLDS) || set.is(BuiltinStructureSets.TRIAL_CHAMBERS))) radius=6;
            else if (set.unwrapKey().isPresent() && set.unwrapKey().get().location().getNamespace().equals(MOD_ID)) {
                String name=set.unwrapKey().get().location().getPath();
                radius=switch(name) {
                    case "infernal_fortress","golden_court","ember_citadel" -> royal?7:0;
                    case "tribal_seat","tribal_outpost" -> royal?4:0;
                    case "ancient_delve","illager_city" -> royal?0:7;
                    case "illager_camp","illager_post" -> royal?0:5;
                    default -> 0;
                };
            }
            if (radius>0 && state.hasStructureChunkInRange(set,chunk.x,chunk.z,radius)) return false;
        }
        return true;
    }

    @Nullable static CryptSite survey(ServerLevel level,ChunkPos chunk,int kind,int stage) {
        boolean royal=kind==CryptSite.ROYAL;
        if (level.dimension()!=(royal?Level.NETHER:Level.OVERWORLD) || !clear(level,chunk,royal)) return null;
        int x=chunk.getMiddleBlockX(),z=chunk.getMiddleBlockZ();
        if (!level.getWorldBorder().isWithinBounds(new BlockPos(x-34,0,z-34))
                || !level.getWorldBorder().isWithinBounds(new BlockPos(x+34,0,z+39))) return null;
        var source=level.getChunkSource();
        var generator=source.getGenerator();
        long seed=RandomSupport.mixStafford13(level.getSeed()^chunk.toLong()^0x4352595054L);
        int y;
        if (royal) {
            // Hidden in solid rock. The narrow southern exit may lead to another cave or a dig face.
            var column=generator.getBaseColumn(x,z,level,source.randomState());
            int highest=Math.min(101,level.getMinBuildHeight()+level.dimensionType().logicalHeight()-19);
            int lowest=Math.max(level.getMinBuildHeight()+4,generator.getSeaLevel()+5);
            if (highest<lowest) return null;
            int span=highest-lowest+1;
            for (int i=0;i<span;i++) {
                y=highest-Math.floorMod(seed+i,span);
                if (column.getBlock(y-1).isSolid() && column.getBlock(y+12).isSolid())
                    return new CryptSite(new BlockPos(x,y,z),kind,stage,seed);
            }
            return null;
        }
        int floor=generator.getFirstOccupiedHeight(x,z+39,Heightmap.Types.OCEAN_FLOOR_WG,level,source.randomState());
        if (floor<generator.getSeaLevel() || floor<level.getMinBuildHeight()+20 || floor+10>=level.getMaxBuildHeight()) return null;
        y=floor+1-17;
        for (int dx:new int[]{-20,0,20}) {
            int cover=generator.getFirstOccupiedHeight(x+dx,z,Heightmap.Types.OCEAN_FLOOR_WG,level,source.randomState());
            if (cover<y+10) return null;
        }
        return new CryptSite(new BlockPos(x,y,z),kind,stage,seed);
    }
}
