package dev.theancientsouls.end.nest;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.expedition.BossIdentities;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid=MOD_ID)
public final class VoidNests extends Structure {
    static final String SMALL="void_nest", LARGE="ancient_void_nest", ELDER="ancient_void_dragon";
    private static final DeferredRegister<EntityType<?>> ENTITIES=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final DeferredRegister<StructureType<?>> TYPES=DeferredRegister.create(Registries.STRUCTURE_TYPE,MOD_ID);
    private static final DeferredRegister<StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> SITES=DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,MOD_ID);
    static final Supplier<AttachmentType<CompoundTag>> SITE=SITES.register(SMALL,
            ()->AttachmentType.builder(()->new CompoundTag()).serialize(CompoundTag.CODEC).build());
    public static final DeferredItem<Item> SCALE=ITEMS.registerSimpleItem("void_scale");
    public static final DeferredItem<Item> FANG=ITEMS.registerSimpleItem("void_fang");
    public static final DeferredItem<Item> PENDANT=ITEMS.registerItem("hollow_pendant",p->Accessories.neckCharm(p,"hollow_pendant"));
    public static final Supplier<EntityType<VoidDragon>> DRAGON=dragon("void_dragon",false), ANCIENT=dragon(ELDER,true);
    static final Supplier<StructurePieceType> PIECE=PIECES.register(SMALL,()->NestPiece::new);
    private static final Supplier<StructureType<VoidNests>> NEST=type(SMALL,false), AERIE=type(LARGE,true);
    private static final ConcurrentHashMap<RandomState,ServerLevel> END_LEVELS=new ConcurrentHashMap<>();
    private final boolean ancient;

    private VoidNests(StructureSettings settings,boolean ancient) {
        super(settings);
        this.ancient=ancient;
    }

    static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(MOD_ID,name); }

    private static Supplier<EntityType<VoidDragon>> dragon(String name,boolean ancient) {
        return ENTITIES.register(name,id->EntityType.Builder.<VoidDragon>of(
                (type,level)->new VoidDragon(type,level,ancient),MobCategory.MONSTER)
                .sized(ancient?3.9f:3.1f,ancient?2.7f:2.15f).eyeHeight(ancient?2.35f:1.85f)
                .clientTrackingRange(9).updateInterval(2).build(id.toString()));
    }

    private static Supplier<StructureType<VoidNests>> type(String name,boolean large) {
        MapCodec<VoidNests> codec=simpleCodec(settings->new VoidNests(settings,large));
        return TYPES.register(name,()->()->codec);
    }

    @Override public StructureType<?> type() { return ancient ? AERIE.get() : NEST.get(); }

    public static void register(IEventBus bus) {
        ENTITIES.register(bus);
        TYPES.register(bus);
        PIECES.register(bus);
        SITES.register(bus);
        ITEMS.register(bus);
        BossIdentities.registerBoss(id(ELDER),new BossIdentities.Identity(ELDER,4,Level.END,false));
        bus.addListener((EntityAttributeCreationEvent event)->{
            event.put(DRAGON.get(),VoidDragon.attributes(false));
            event.put(ANCIENT.get(),VoidDragon.attributes(true));
        });
        bus.addListener((BuildCreativeModeTabContentsEvent event)->{
            if (event.getTabKey()==CreativeModeTabs.INGREDIENTS) {
                event.accept(SCALE.get());
                event.accept(FANG.get());
            }
            if (event.getTabKey()==CreativeModeTabs.COMBAT) event.accept(PENDANT.get());
        });
    }

    @SubscribeEvent public static void load(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.END)
            END_LEVELS.put(level.getChunkSource().randomState(),level);
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension()==Level.END)
            END_LEVELS.remove(level.getChunkSource().randomState(),level);
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event) { END_LEVELS.clear(); }

    static boolean outer(BlockPos pos) {
        // Leave space for the entire pursuit radius, including the dragon's body.
        long x=pos.getX(),z=pos.getZ();
        return x*x+z*z>=1056L*1056L;
    }

    @Override protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        var level=END_LEVELS.get(context.randomState());
        if (level==null) return Optional.empty();
        var at=context.chunkPos();
        if (context.heightAccessor() instanceof ChunkAccess chunk && (chunk.isUpgrading()
                || !chunk.getPersistedStatus().isBefore(ChunkStatus.STRUCTURE_STARTS) || chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(StructureStart::isValid))) return Optional.empty();
        var site=site(level,at,ancient);
        return site==null ? Optional.empty() : Optional.of(new GenerationStub(site,
                pieces->pieces.addPiece(new NestPiece(site,ancient))));
    }

    static BlockPos site(ServerLevel level,ChunkPos at,boolean ancient) {
        var origin=at.getMiddleBlockPosition(0);
        if (level.dimension()!=Level.END || !outer(origin)
                || !level.getWorldBorder().isWithinBounds(origin.offset(-30,0,-30))
                || !level.getWorldBorder().isWithinBounds(origin.offset(30,0,30))) return null;
        var source=level.getChunkSource();
        var state=source.getGeneratorState();
        for (var set : state.possibleStructureSets()) {
            var key=set.unwrapKey().orElse(null);
            if (key==null) continue;
            var loc=key.location();
            if ((loc.equals(ResourceLocation.withDefaultNamespace("end_cities"))
                    || loc.equals(id("end_relics")) || loc.equals(id("astral_court")))
                    && state.hasStructureChunkInRange(set,at.x,at.z,4)) return null;
        }
        // Probe the generator's height field. No synchronous reads of neighbouring chunks.
        int floor=height(level,origin);
        if (floor<48 || floor+18>=level.getMaxBuildHeight()) return null;
        int low=floor,high=floor;
        for (var d:Direction.Plane.HORIZONTAL) {
            int y=height(level,origin.relative(d,ancient?12:7));
            low=Math.min(low,y);
            high=Math.max(high,y);
        }
        if (high-low>7) return null;
        return new BlockPos(origin.getX(),high+1,origin.getZ());
    }

    private static int height(ServerLevel level,BlockPos pos) {
        var source=level.getChunkSource();
        return source.getGenerator().getBaseHeight(pos.getX(),pos.getZ(),Heightmap.Types.WORLD_SURFACE_WG,
                level,source.randomState());
    }
}
