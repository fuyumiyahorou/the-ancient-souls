package dev.theancientsouls.illager.city;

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
public final class IllagerCity extends Structure {
    static final String ID="illager_city";
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    private static final Supplier<StructureType<IllagerCity>> CITY=variant(ID,CitySite.CITY),
            POST=variant("illager_post",CitySite.POST), CAMP=variant("illager_camp",CitySite.CAMP);
    static final Supplier<StructurePieceType> PIECE=PIECES.register(ID,()->CityPiece::new);
    static final Supplier<AttachmentType<CompoundTag>> SITE=DATA.register(ID,
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    private static final ConcurrentHashMap<RandomState,ServerLevel> OVERWORLD=new ConcurrentHashMap<>();
    private static final ResourceKey<StructureSet> ROYAL=set(ID), BARRACKS=set("illager_camp");

    private static ResourceKey<StructureSet> set(String id) {
        return ResourceKey.create(Registries.STRUCTURE_SET,ResourceLocation.fromNamespaceAndPath(MOD_ID,id));
    }

    private final int kind;
    private IllagerCity(StructureSettings settings,int kind) {
        super(settings);
        this.kind=kind;
    }

    private static Supplier<StructureType<IllagerCity>> variant(String id,int kind) {
        MapCodec<IllagerCity> codec=simpleCodec(settings->new IllagerCity(settings,kind));
        return TYPES.register(id,()->()->codec);
    }

    @Override public StructureType<?> type() {
        return switch(kind) {
            case CitySite.POST -> POST.get();
            case CitySite.CAMP -> CAMP.get();
            default -> CITY.get();
        };
    }

    public static void register(IEventBus bus) {
        TYPES.register(bus);
        PIECES.register(bus);
        DATA.register(bus);
    }

    @SubscribeEvent public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.OVERWORLD)
            OVERWORLD.put(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.OVERWORLD)
            OVERWORLD.remove(level.getChunkSource().randomState(),level);
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        OVERWORLD.values().removeIf(level->level.getServer()==event.getServer());
    }

    public boolean unlocked(ServerLevel level,int stage) {
        return level.dimension()==Level.OVERWORLD && stage>=kind && stage<=5;
    }

    @SubscribeEvent public static void patrol(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount()%10!=0) return;
        var level=event.getServer().overworld();
        for (var player:level.players()) {
            if (player instanceof FakePlayer || player.isCreative() || player.isSpectator()
                    || !player.isAlive() || player.hasDisconnected()) continue;
            var at=player.chunkPosition();
            var chunk=level.getChunkSource().getChunkNow(at.x,at.z);
            if (chunk==null) continue;
            var site=CitySite.read(chunk.getExistingDataOrNull(SITE.get()));
            if (site==null || site.kind()!=CitySite.CITY || !site.center().closerToCenterThan(player.position(),24)) continue;
            KingClaims.deploy(level,site);
        }
    }

    static boolean fresh(ChunkStatus status,boolean upgrading) {
        return !upgrading && status.isBefore(ChunkStatus.STRUCTURE_STARTS);
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level=OVERWORLD.get(context.randomState());
        if (level==null) return Optional.empty();
        int stage=WorldPressure.generationStage(level);
        if (!unlocked(level,stage)) return Optional.empty();
        if (context.heightAccessor() instanceof ChunkAccess chunk && (!chunk.getPos().equals(context.chunkPos())
                || !fresh(chunk.getPersistedStatus(),chunk.isUpgrading()) || chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid))) return Optional.empty();
        var site=survey(level,context.chunkPos(),stage);
        if (site==null) return Optional.empty();
        return Optional.of(new GenerationStub(site.center(),pieces->pieces.addPiece(new CityPiece(site))));
    }

    // Noise columns and placement candidates only. Never create or wait for a neighbour chunk.
    @Nullable CitySite survey(ServerLevel level,ChunkPos chunk,int stage) {
        if (!unlocked(level,stage)) return null;
        int x=chunk.getMiddleBlockX(),z=chunk.getMiddleBlockZ();
        int r=CitySite.radius(kind);
        var border=level.getWorldBorder();
        if (!border.isWithinBounds(new BlockPos(x-r,0,z-r)) || !border.isWithinBounds(new BlockPos(x+r,0,z+r))) return null;
        var source=level.getChunkSource();
        var sets=source.getGeneratorState();
        for (var set:sets.possibleStructureSets()) {
            int radius;
            if (set.is(BuiltinStructureSets.VILLAGES)) radius=kind==CitySite.CITY?8:kind+5;
            else if (set.is(BuiltinStructureSets.WOODLAND_MANSIONS)) radius=kind+5;
            else if (set.is(BuiltinStructureSets.PILLAGER_OUTPOSTS)) radius=kind+4;
            else if (set.is(BuiltinStructureSets.RUINED_PORTALS)) radius=kind+2;
            else if (kind<CitySite.CITY && set.is(ROYAL)) radius=6;
            else if (kind==CitySite.POST && set.is(BARRACKS)) radius=4;
            else continue;
            if (sets.hasStructureChunkInRange(set,chunk.x,chunk.z,radius)) return null;
        }
        int y=ground(level,x,z);
        if (y<level.getMinBuildHeight()+12 || y+20>=level.getMaxBuildHeight()) return null;
        int grades=0;
        for (var d:Direction.Plane.HORIZONTAL) {
            int edge=ground(level,x+d.getStepX()*(r+1),z+d.getStepZ()*(r+1));
            if (Math.abs(edge-y)>5) return null;
            grades|=((edge-y)&255)<<(8*d.get2DDataValue());
        }
        for (int dx:new int[]{-r,r}) for (int dz:new int[]{-r,r})
            if (Math.abs(ground(level,x+dx,z+dz)-y)>8) return null;
        long seed=RandomSupport.mixStafford13(level.getSeed()^chunk.toLong()^0x43524f574eL);
        return new CitySite(new BlockPos(x,y,z),kind,stage,seed,grades);
    }

    private static int ground(ServerLevel level,int x,int z) {
        var source=level.getChunkSource();
        var generator=source.getGenerator();
        int floor=generator.getFirstOccupiedHeight(x,z,Heightmap.Types.OCEAN_FLOOR_WG,level,source.randomState());
        return floor<generator.getSeaLevel()?-2048:floor+1;
    }
}
