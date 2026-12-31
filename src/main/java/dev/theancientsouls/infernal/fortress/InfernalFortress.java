package dev.theancientsouls.infernal.fortress;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.infernal.command.BoneMarshal;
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
public final class InfernalFortress extends Structure {
    static final String ID="infernal_fortress";
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    private static final MapCodec<InfernalFortress> CODEC=simpleCodec(InfernalFortress::new);
    private static final Supplier<StructureType<InfernalFortress>> TYPE=TYPES.register(ID,()->()->CODEC);
    static final Supplier<StructurePieceType> PIECE=PIECES.register(ID,()->FortressPiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register(ID,
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private static final ConcurrentHashMap<RandomState,ServerLevel> NETHER=new ConcurrentHashMap<>();
    private static final ResourceKey<StructureSet> PALACE=set("golden_court"), CITADEL=set("ember_citadel");

    private static ResourceKey<StructureSet> set(String id) {
        return ResourceKey.create(Registries.STRUCTURE_SET,ResourceLocation.fromNamespaceAndPath(MOD_ID,id));
    }

    private InfernalFortress(StructureSettings settings) { super(settings); }

    @Override public StructureType<?> type() { return TYPE.get(); }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
    }

    @SubscribeEvent public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.NETHER)
            NETHER.put(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.NETHER)
            NETHER.remove(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        NETHER.values().removeIf(level->level.getServer()==event.getServer());
    }

    public static boolean unlocked(ServerLevel level,int stage) {
        return level.dimension()==Level.NETHER && stage>=2 && stage<=5;
    }

    @SubscribeEvent public static void patrol(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount()%10!=0) return;
        var level=event.getServer().getLevel(Level.NETHER);
        if (level==null) return;
        for (var player:level.players()) {
            if (player instanceof FakePlayer || player.isCreative() || player.isSpectator()
                    || !player.isAlive() || player.hasDisconnected()) continue;
            var at=player.chunkPosition();
            var chunk=level.getChunkSource().getChunkNow(at.x,at.z);
            if (chunk==null) continue;
            var site=FortressSite.read(chunk.getExistingDataOrNull(SITE.get()));
            if (site==null || !site.center().closerToCenterThan(player.position(),18)) continue;
            MarshalClaims.deploy(level,site,BoneMarshal::create);
        }
    }

    static boolean fresh(ChunkStatus status,boolean upgrading) {
        return !upgrading && status.isBefore(ChunkStatus.STRUCTURE_STARTS);
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level=NETHER.get(context.randomState());
        if (level==null) return Optional.empty();
        int stage=WorldPressure.generationStage(level);
        if (!unlocked(level,stage)) return Optional.empty();
        if (context.heightAccessor() instanceof ChunkAccess chunk && (!chunk.getPos().equals(context.chunkPos())
                || !fresh(chunk.getPersistedStatus(),chunk.isUpgrading()) || chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid))) return Optional.empty();
        var site=survey(level,context.chunkPos(),stage);
        if (site==null) return Optional.empty();
        return Optional.of(new GenerationStub(site.center(),pieces->pieces.addPiece(new FortressPiece(site))));
    }

    // Noise columns and placement candidates only. Never create or wait for a neighbour chunk.
    @Nullable static FortressSite survey(ServerLevel level,ChunkPos chunk,int stage) {
        if (!unlocked(level,stage)) return null;
        int x=chunk.getMiddleBlockX(),z=chunk.getMiddleBlockZ();
        var border=level.getWorldBorder();
        if (!border.isWithinBounds(new BlockPos(x-40,0,z-40)) || !border.isWithinBounds(new BlockPos(x+40,0,z+40))) return null;
        var source=level.getChunkSource();
        var sets=source.getGeneratorState();
        for (var set:sets.possibleStructureSets()) {
            int radius;
            if (set.is(BuiltinStructureSets.NETHER_COMPLEXES)) radius=8;
            else if (set.is(PALACE)) radius=9;
            else if (set.is(CITADEL)) radius=6;
            else if (set.is(BuiltinStructureSets.RUINED_PORTALS)) radius=4;
            else continue;
            if (sets.hasStructureChunkInRange(set,chunk.x,chunk.z,radius)) return null;
        }
        long seed=RandomSupport.mixStafford13(level.getSeed()^chunk.toLong()^0x694e4645524e4cL);
        var generator=source.getGenerator();
        var column=generator.getBaseColumn(x,z,level,source.randomState());
        for (int i=0;i<4;i++) {
            var d=Direction.from2DDataValue((int)(seed+i)&3);
            var approach=generator.getBaseColumn(x+41*d.getStepX(),z+41*d.getStepZ(),level,source.randomState());
            int min=Math.max(generator.getSeaLevel()+3,level.getMinBuildHeight()+13);
            int max=Math.min(96,Math.min(level.getMaxBuildHeight(),level.getMinBuildHeight()+level.dimensionType().logicalHeight())-29);
            for (int y=min;y<=max;y++) {
                if (!approach.getBlock(y-1).isSolid() || !approach.getBlock(y).isAir()
                        || !approach.getBlock(y+1).isAir() || !approach.getBlock(y+2).isAir()) continue;
                if (column.getBlock(y).isAir() && column.getBlock(y+4).isAir())
                    return new FortressSite(new BlockPos(x,y,z),stage,seed);
            }
        }
        return null;
    }
}
