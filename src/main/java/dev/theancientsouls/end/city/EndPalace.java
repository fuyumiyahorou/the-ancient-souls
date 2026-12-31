package dev.theancientsouls.end.city;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.expedition.WorldPressure;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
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
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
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
public final class EndPalace extends Structure {
    static final String ID="end_palace";
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    private static final Supplier<StructureType<EndPalace>> PORT=variant("end_harbor",PalaceSite.PORT),
            RUIN=variant("lost_settlement",PalaceSite.RUIN);
    static final Supplier<StructurePieceType> PIECE=PIECES.register(ID,()->PalacePiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register(ID,
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private static final ConcurrentHashMap<RandomState,ServerLevel> END_LEVELS=new ConcurrentHashMap<>();
    private static final ResourceKey<StructureSet> COURT=ResourceKey.create(Registries.STRUCTURE_SET,
            ResourceLocation.fromNamespaceAndPath(MOD_ID,"astral_court"));
    private final int kind;
    private EndPalace(StructureSettings settings,int kind) {
        super(settings);
        this.kind=kind;
    }

    private static Supplier<StructureType<EndPalace>> variant(String id,int kind) {
        MapCodec<EndPalace> codec=simpleCodec(settings->new EndPalace(settings,kind));
        return TYPES.register(id,()->()->codec);
    }

    @Override public StructureType<?> type() {
        return kind==PalaceSite.PORT?PORT.get():RUIN.get();
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
    }

    @SubscribeEvent public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.END)
            END_LEVELS.put(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.END)
            END_LEVELS.remove(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        END_LEVELS.values().removeIf(level->level.getServer()==event.getServer());
    }

    @SubscribeEvent public static void patrol(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount()%10!=0) return;
        var level=event.getServer().getLevel(Level.END);
        if (level==null) return;
        for (var player:level.players()) {
            if (player instanceof FakePlayer || player.isCreative() || player.isSpectator()
                    || !player.isAlive() || player.hasDisconnected()) continue;
            var at=player.chunkPosition();
            var chunk=level.getChunkSource().getChunkNow(at.x,at.z);
            if (chunk==null) continue;
            var site=PalaceSite.read(chunk.getExistingDataOrNull(SITE.get()));
            if (site==null || site.kind()!=PalaceSite.PALACE || !site.center().closerToCenterThan(player.position(),24)) continue;
            MonarchClaims.deploy(level,site);
        }
    }

    static boolean fresh(ChunkStatus status,boolean upgrading) {
        return !upgrading && status.isBefore(ChunkStatus.STRUCTURE_STARTS);
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level=END_LEVELS.get(context.randomState());
        if (level==null) return Optional.empty();
        int stage=WorldPressure.generationStage(level);
        if (context.heightAccessor() instanceof ChunkAccess chunk && (!chunk.getPos().equals(context.chunkPos())
                || !fresh(chunk.getPersistedStatus(),chunk.isUpgrading()) || chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid))) return Optional.empty();
        var site=survey(level,context.chunkPos(),stage);
        if (site==null) return Optional.empty();
        return Optional.of(new GenerationStub(site.center(),pieces->pieces.addPiece(new PalacePiece(site))));
    }

    static boolean outer(BlockPos center,int radius) {
        long x=Math.max(0L,Math.abs((long)center.getX())-radius);
        long z=Math.max(0L,Math.abs((long)center.getZ())-radius);
        return x*x+z*z>=1040L*1040;
    }

    static boolean royal(int stage,long seed) {
        return stage>=2 && stage<=5 && Math.floorMod(seed,3)==0;
    }

    static long layoutSeed(long world,ChunkPos pos) {
        return RandomSupport.mixStafford13(world^pos.toLong()^0x50414c414345L);
    }

    /** Only called by the vanilla start builder, never on a loaded StructureStart. */
    public static void extend(StructurePiecesBuilder pieces,BlockPos start,GenerationContext context) {
        var level=END_LEVELS.get(context.randomState());
        if (level==null || pieces.isEmpty()) return;
        if (context.heightAccessor() instanceof ChunkAccess chunk && (!chunk.getPos().equals(context.chunkPos())
                || !fresh(chunk.getPersistedStatus(),chunk.isUpgrading()))) return;
        var site=extension(level,context.chunkPos(),start.getY(),pieces,WorldPressure.generationStage(level));
        if (site!=null) pieces.addPiece(new PalacePiece(site));
    }

    @Nullable static PalaceSite extension(ServerLevel level,ChunkPos chunk,int y,StructurePiecesBuilder pieces,int stage) {
        var center=chunk.getMiddleBlockPosition(y);
        if (level.dimension()!=Level.END || !outer(center,12) || !inside(level,center,11)) return null;
        long seed=layoutSeed(level.getSeed(),chunk);
        int deck=pieces.getBoundingBox().maxY()+9;
        if (royal(stage,seed) && outer(center,43) && inside(level,center,42) && deck+24<level.getMaxBuildHeight()) {
            // All upper floors clear the complete vanilla bounding box. The stairwell alone descends;
            // reject a shaft if it touches even one original template, including the ship's empty space.
            for (int i=0;i<4;i++) {
                int side=(int)(seed+i)&3;
                var direction=Direction.from2DDataValue(side);
                var base=center.relative(direction,PalaceSite.TOWER);
                int ground=height(level,base.relative(direction.getOpposite(),5));
                if (ground<44 || ground>deck-8 || deck-ground>240 || Math.abs(height(level,base)-ground)>5) continue;
                var shaft=BoundingBox.fromCorners(base.offset(-4,0,-4).atY(ground-6),base.offset(4,0,4).atY(deck));
                if (pieces.findCollisionPiece(shaft)==null)
                    return new PalaceSite(center.atY(deck),PalaceSite.PALACE,stage,seed,side,ground);
            }
        }
        return new PalaceSite(center,PalaceSite.CITY,stage,seed,0,y);
    }

    private static boolean inside(ServerLevel level,BlockPos pos,int r) {
        var border=level.getWorldBorder();
        return border.isWithinBounds(pos.offset(-r,0,-r)) && border.isWithinBounds(pos.offset(r,0,r));
    }

    private static int height(ServerLevel level,BlockPos at) {
        var source=level.getChunkSource();
        return source.getGenerator().getFirstOccupiedHeight(at.getX(),at.getZ(),
                Heightmap.Types.WORLD_SURFACE_WG,level,source.randomState())+1;
    }

    @Nullable private PalaceSite survey(ServerLevel level,ChunkPos chunk,int stage) {
        var origin=chunk.getMiddleBlockPosition(0);
        if (!outer(origin,22) || !inside(level,origin,21)) return null;
        var state=level.getChunkSource().getGeneratorState();
        for (var set:state.possibleStructureSets()) {
            int radius=set.is(COURT)?6:set.is(BuiltinStructureSets.END_CITIES)?7:0;
            if (radius>0 && state.hasStructureChunkInRange(set,chunk.x,chunk.z,radius)) return null;
        }
        int y=height(level,origin);
        if (y<44 || y+17>=level.getMaxBuildHeight()) return null;
        long seed=layoutSeed(level.getSeed(),chunk);
        // At least one land approach. Quays face the steepest available drop.
        int side=-1,drop=Integer.MIN_VALUE;
        for (int i=0;i<4;i++) {
            int index=(int)(seed+i)&3;
            var direction=Direction.from2DDataValue(index);
            if (Math.abs(height(level,origin.relative(direction.getOpposite(),14))-y)>1) continue;
            int slope=y-height(level,origin.relative(direction,21));
            if (slope>drop) { side=index; drop=slope; }
        }
        if (side<0 || kind==PalaceSite.PORT && drop<3) return null;
        return new PalaceSite(origin.atY(y),kind,stage,seed,side,y);
    }
}
