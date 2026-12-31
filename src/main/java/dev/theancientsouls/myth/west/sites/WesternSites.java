package dev.theancientsouls.myth.west.sites;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.expedition.WorldPressure;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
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
public final class WesternSites extends Structure {
    static final String ID="western_site";
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    private static final Map<String,Integer> GATES=Map.of("chimera",1,"hydra",2,"leviathan",3,
            "cyclops",1,"medusa",2,"minotaur",2,"kraken",2,"cerberus",3);
    private static final Map<String,Supplier<StructureType<WesternSites>>> KINDS=Map.of(
            "cyclops",variant("cyclops_cavern","cyclops"),"medusa",variant("medusa_temple","medusa"),
            "minotaur",variant("minotaur_labyrinth","minotaur"),"kraken",variant("kraken_wrecks","kraken"),
            "cerberus",variant("cerberus_ruins","cerberus"));
    static final Supplier<StructurePieceType> PIECE=PIECES.register(ID,()->WesternPiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register(ID,
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private static final ConcurrentHashMap<RandomState,ServerLevel> LEVELS=new ConcurrentHashMap<>();
    private final String kind;
    private WesternSites(StructureSettings settings,String kind) {
        super(settings);
        this.kind=kind;
    }

    private static Supplier<StructureType<WesternSites>> variant(String id,String kind) {
        MapCodec<WesternSites> codec=simpleCodec(settings->new WesternSites(settings,kind));
        return TYPES.register(id,()->()->codec);
    }

    @Override public StructureType<?> type() {
        return KINDS.get(kind).get();
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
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

    static boolean guardian(String id) { return id!=null && KINDS.containsKey(id); }
    static boolean open(String id,int stage) { return id!=null && stage>=GATES.getOrDefault(id,6) && stage<=5; }

    public boolean unlocked(ServerLevel level,int stage) {
        return open(kind,stage) && level.dimension()==(kind.equals("cerberus")?Level.NETHER:Level.OVERWORLD);
    }

    /** The gallery, outside walls, approach stairs, boats and overhead flight lane are outside. */
    public static boolean inside(BlockPos center,String id,Vec3 at) {
        if (center==null || at==null || !guardian(id)) return false;
        boolean water=id.equals("kraken");
        double radius=water?13.5:12.5;
        var delta=at.subtract(center.getBottomCenter());
        return Math.abs(delta.x)<=radius && Math.abs(delta.z)<=radius
                && delta.y>=(water?-2:0) && delta.y<(water?9:10);
    }

    @SubscribeEvent public static void visit(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount()%10!=0) return;
        for (var player:event.getServer().getPlayerList().getPlayers()) {
            var level=player.serverLevel();
            if (level.dimension()!=Level.OVERWORLD && level.dimension()!=Level.NETHER
                    || player instanceof FakePlayer || player.isCreative() || player.isSpectator()
                    || !player.isAlive() || player.hasDisconnected()) continue;
            WesternEncounters.visit(player);
        }
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level=LEVELS.get(context.randomState());
        if (level==null) return Optional.empty();
        int stage=WorldPressure.generationStage(level);
        if (!unlocked(level,stage)) return Optional.empty();
        if (context.heightAccessor() instanceof ChunkAccess chunk && (!chunk.getPos().equals(context.chunkPos())
                || chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.STRUCTURE_STARTS)
                || chunk.hasAnyStructureReferences() || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid)))
            return Optional.empty();
        var site=survey(level,context.chunkPos(),kind,stage);
        return site==null?Optional.empty():Optional.of(new GenerationStub(site.center(),
                pieces->pieces.addPiece(new WesternPiece(site))));
    }

    private static boolean clear(ServerLevel level,ChunkPos chunk,boolean infernal) {
        var state=level.getChunkSource().getGeneratorState();
        for (var set:state.possibleStructureSets()) {
            int radius=0;
            if (infernal && set.is(BuiltinStructureSets.NETHER_COMPLEXES)) radius=7;
            else if (set.is(BuiltinStructureSets.RUINED_PORTALS)) radius=3;
            else if (!infernal && (set.is(BuiltinStructureSets.VILLAGES) || set.is(BuiltinStructureSets.STRONGHOLDS)
                    || set.is(BuiltinStructureSets.TRIAL_CHAMBERS) || set.is(BuiltinStructureSets.OCEAN_MONUMENTS))) radius=6;
            else if (set.unwrapKey().isPresent() && set.unwrapKey().get().location().getNamespace().equals(MOD_ID)) {
                radius=switch(set.unwrapKey().get().location().getPath()) {
                    case "infernal_fortress","golden_court","ember_citadel" -> infernal?6:0;
                    case "royal_crypt","tribal_seat","tribal_outpost" -> infernal?4:0;
                    case "ancient_delve","illager_city","tide_sanctum" -> infernal?0:6;
                    case "illager_camp","illager_post","cursed_crypts" -> infernal?0:4;
                    default -> 0;
                };
            }
            if (radius>0 && state.hasStructureChunkInRange(set,chunk.x,chunk.z,radius)) return false;
        }
        return true;
    }

    /** Noise-only survey. The biome test and placement set are evaluated by vanilla. */
    @Nullable static WesternSite survey(ServerLevel level,ChunkPos chunk,String id,int stage) {
        boolean nether="cerberus".equals(id);
        if (!guardian(id) || !open(id,stage) || level.dimension()!=(nether?Level.NETHER:Level.OVERWORLD)
                || !clear(level,chunk,nether)) return null;
        int x=chunk.getMiddleBlockX(),z=chunk.getMiddleBlockZ();
        if (!level.getWorldBorder().isWithinBounds(new BlockPos(x-29,0,z-29))
                || !level.getWorldBorder().isWithinBounds(new BlockPos(x+29,0,z+37))) return null;
        var source=level.getChunkSource();
        var generator=source.getGenerator();
        var state=source.randomState();
        long seed=RandomSupport.mixStafford13(level.getSeed()^chunk.toLong()^id.hashCode());
        int sea=generator.getSeaLevel();
        if (nether) {
            var approach=generator.getBaseColumn(x,z+30,level,state);
            var center=generator.getBaseColumn(x,z,level,state);
            int top=Math.min(104,level.getMinBuildHeight()+level.dimensionType().logicalHeight()-16);
            for (int y=top;y>=Math.max(sea+5,level.getMinBuildHeight()+8);y--)
                if (approach.getBlock(y-1).isSolid() && approach.getBlock(y).isAir()
                        && approach.getBlock(y+1).isAir() && approach.getBlock(y+2).isAir()
                        && center.getBlock(y).isAir() && center.getBlock(y+6).isAir())
                    return new WesternSite(new BlockPos(x,y,z),id,stage,seed);
            return null;
        }
        int y;
        if (id.equals("kraken")) {
            y=sea-13;
            for (int dx:new int[]{-18,0,18}) for (int dz:new int[]{-18,0,18}) {
                var col=generator.getBaseColumn(x+dx,z+dz,level,state);
                if (!col.getBlock(y-3).is(Blocks.WATER) || !col.getBlock(y+9).is(Blocks.WATER)) return null;
            }
        } else {
            boolean buried=!id.equals("medusa");
            int floor=generator.getFirstOccupiedHeight(x,z+(buried?38:30),Heightmap.Types.OCEAN_FLOOR_WG,level,state);
            if (floor<sea) return null;
            y=floor+1-(buried?16:0);
            for (int dx:new int[]{-17,0,17}) {
                int cover=generator.getFirstOccupiedHeight(x+dx,z,Heightmap.Types.OCEAN_FLOOR_WG,level,state);
                if (buried?cover<y+11:Math.abs(cover+1-y)>6) return null;
            }
        }
        return y<level.getMinBuildHeight()+8 || y+31>=level.getMaxBuildHeight()?null:
                new WesternSite(new BlockPos(x,y,z),id,stage,seed);
    }
}
