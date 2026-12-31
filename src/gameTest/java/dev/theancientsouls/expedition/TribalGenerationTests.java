package dev.theancientsouls.expedition;

import dev.theancientsouls.golden.court.Succession;
import dev.theancientsouls.golden.trade.PiglinTrade;
import dev.theancientsouls.golden.tribe.TribalSite;
import java.nio.file.Files;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class TribalGenerationTests {
    private static final ResourceLocation ID=ResourceLocation.fromNamespaceAndPath(MOD_ID,"tribal_seat");

    private static ChunkPos find(ServerLevel level) {
        var set=level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(ID);
        var spread=(RandomSpreadStructurePlacement)set.placement();
        // The headless server reuses run/world across runs. Never test generation against a previously
        // completed chunk (even when that chunk has a valid start but was decorated with structures off).
        var directory=level.getServer().getWorldPath(LevelResource.ROOT).resolve("DIM-1/region");
        for (int i=0;i<576;i++) {
            var pos=spread.getPotentialStructureChunk(level.getSeed(),(319+i%24)*spread.spacing(),(-151+i/24)*spread.spacing());
            if ((pos.x&31)<2 || (pos.x&31)>29 || (pos.z&31)<2 || (pos.z&31)>28
                    || !Files.notExists(directory.resolve("r."+(pos.x>>5)+"."+(pos.z>>5)+".mca"))
                    || level.getChunkSource().getChunkNow(pos.x,pos.z)!=null) continue;
            if (spread.isStructureChunk(level.getChunkSource().getGeneratorState(),pos.x,pos.z)
                    && TribalSite.survey(level,pos)>=0) return pos;
        }
        throw new AssertionError("no viable tribal seat in 576 candidate cells");
    }

    /** GameTestServer hardcodes WorldOptions(0,false,false), skipping ChunkGenerator.createStructures.
     * Swap only this disposable server's level data, never the static preset or a gameplay save. */
    public static final class StructureWindow implements AutoCloseable {
        private final PrimaryLevelData data;
        private final WorldOptions previous;
        private final java.lang.reflect.Field settings;
        private final StructureManager manager;
        private final java.lang.reflect.Field decoration;
        private final WorldOptions previousDecoration;

        public StructureWindow(GameTestServer server) {
            this(server,server.getLevel(Level.NETHER));
        }
        public StructureWindow(GameTestServer server,ServerLevel level) {
            if (level.getServer()!=server) throw new IllegalArgumentException("foreign level");
            data=(PrimaryLevelData)server.getWorldData();
            manager=level.structureManager();
            previous=data.worldGenOptions();
            try {
                settings=PrimaryLevelData.class.getDeclaredField("worldOptions");
                // ChunkGenerator.applyBiomeDecoration checks a separate snapshot captured at level startup.
                decoration=StructureManager.class.getDeclaredField("worldOptions");
                settings.setAccessible(true);
                decoration.setAccessible(true);
                previousDecoration=(WorldOptions)decoration.get(manager);
                settings.set(data,previous.withStructures(true));
                try {
                    decoration.set(manager,previousDecoration.withStructures(true));
                } catch (ReflectiveOperationException failure) {
                    settings.set(data,previous);
                    throw failure;
                }
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError("cannot enable structures for the temporary GameTest world",failure);
            }
        }
        @Override public void close() {
            try {
                try { decoration.set(manager,previousDecoration); }
                finally { settings.set(data,previous); }
                if (decoration.get(manager)!=previousDecoration) throw new AssertionError("decoration options not restored");
            } catch (IllegalAccessException failure) {
                throw new AssertionError("cannot restore test world options",failure);
            }
            if (data.worldGenOptions()!=previous) throw new AssertionError("test world options not restored");
        }
    }

    @GameTest(template="empty",batch="tribal_generation",timeoutTicks=2400)
    public static void visitNewNetherCapital(GameTestHelper t) {
        var home=t.getLevel();
        if (!(home.getServer() instanceof GameTestServer server))
            throw new AssertionError("run only in the disposable GameTestServer world");
        var level=home.getServer().getLevel(Level.NETHER);
        var pos=find(level);
        int tribe=TribalSite.survey(level,pos);
        var store=home.getDataStorage();
        var previous=WorldPressure.data(level);
        var progress=new PressureData();
        progress.visit(Level.END);
        progress.visit(Level.NETHER);
        for (int i=0;i<5;i++) progress.record("boss","trial_"+i,3);
        BlockPos seat;
        try (var window=new StructureWindow(server)) {
            t.assertTrue(server.getWorldData().worldGenOptions().generateStructures()
                    && level.structureManager().shouldGenerateStructures(),"structure generation disabled");
            store.set(WorldPressure.KEY,progress);
            WorldPressure.refresh(home);
            t.assertTrue(WorldPressure.generationStage(level)>=2,"stage fixture");
            var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(ID);
            var first=level.getChunk(pos.x,pos.z);
            var start=first.getStartForStructure(structure);
            t.assertTrue(start!=null && start.isValid(),"missing natural start at "+pos+" tribe="+tribe);
            seat=pos.getMiddleBlockPosition(start.getBoundingBox().minY()+6);
            level.getChunkAt(seat.south(25));
            t.assertTrue(level.getBlockState(seat.below()).is(Blocks.POLISHED_BLACKSTONE)
                    && level.getBlockState(seat.north(5)).is(Blocks.GILDED_BLACKSTONE)
                    && level.getBlockState(seat.south(25).west(5)).isSolid(),"missing seat/market "+seat
                    +" floor="+level.getBlockState(seat.below())+" throne="+level.getBlockState(seat.north(5))
                    +" stall="+level.getBlockState(seat.south(25).west(5))+" starts="+first.getAllStarts().size()
                    +" station entities="+first.getBlockEntitiesPos());
        } finally {
            store.set(WorldPressure.KEY,previous);
            WorldPressure.refresh(home);
        }
        var market=seat.south(25);
        var marketChunk=new ChunkPos(market);
        var source=level.getChunkSource();
        // Prime both 5x5 entity-ticking neighbourhoods on a fresh Nether before waiting.
        for (int x=pos.x-2;x<=pos.x+2;x++) for (int z=pos.z-2;z<=marketChunk.z+2;z++)
            level.getChunk(x,z);
        t.startSequence().thenWaitUntil(()->{
            source.addRegionTicket(TicketType.POST_TELEPORT,pos,2,7720,true);
            source.addRegionTicket(TicketType.POST_TELEPORT,marketChunk,2,7721,true);
            boolean throneTicking=level.isPositionEntityTicking(seat),marketTicking=level.isPositionEntityTicking(market);
            boolean throneLoaded=level.areEntitiesLoaded(pos.toLong()),marketLoaded=level.areEntitiesLoaded(marketChunk.toLong());
            t.assertTrue(throneTicking && marketTicking && throneLoaded && marketLoaded,
                    "waiting for "+seat+" seat tick/entities="+throneTicking+"/"+throneLoaded
                            +" market tick/entities="+marketTicking+"/"+marketLoaded);
        }).thenExecute(()->{
            try (var hunter=new HuntCreditTests.Visitor(home,"TribeVisit")) {
                var traders=level.getEntitiesOfClass(Piglin.class,new AABB(market).inflate(9),
                        pig->PiglinTrade.role(pig)==PiglinTrade.Role.TRADER && PiglinTrade.tribe(pig)==tribe);
                t.assertTrue(traders.size()==1,"missing native trader at "+market+" count="+traders.size());
                hunter.move(level,seat.south(4));
                for (int i=0;i<2;i++) TribalSite.visit(new PlayerTickEvent.Post(hunter.p));
                var chiefs=level.getEntitiesOfClass(PiglinBrute.class,new AABB(seat).inflate(8),
                        pig->seat.equals(Succession.home(pig)));
                t.assertTrue(chiefs.size()==1 && BossIdentities.of(chiefs.getFirst())!=null,
                        "wrong succession at "+seat+" count="+chiefs.size());
                var chief=chiefs.getFirst();
                var oath=BossIdentities.of(chief).id().replace("_chief","_oath");
                var weapon=chief.getMainHandItem().copy();
                weapon.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(
                        ResourceKey.create(Registries.ENCHANTMENT,ResourceLocation.fromNamespaceAndPath(MOD_ID,oath))),1);
                float damage=EnchantmentHelper.modifyDamage(level,weapon,chief,level.damageSources().playerAttack(hunter.p),5);
                t.assertTrue(damage==7.5f,"no native bonus "+oath+" damage="+damage);
                chiefs.getFirst().discard();
            } finally {
                source.removeRegionTicket(TicketType.POST_TELEPORT,pos,2,7720,true);
                source.removeRegionTicket(TicketType.POST_TELEPORT,marketChunk,2,7721,true);
            }
        }).thenSucceed();
    }
}
