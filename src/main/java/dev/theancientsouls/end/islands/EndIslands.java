package dev.theancientsouls.end.islands;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.brewing.RegisterBrewingRecipesEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.end.islands.IslandBands.*;

@EventBusSubscriber(modid=MOD_ID)
public final class EndIslands extends Feature<NoneFeatureConfiguration> {
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES=DeferredRegister.create(Registries.FEATURE,MOD_ID);
    public static final DeferredBlock<Block> GLOWCAP=plant("glowcap",8);
    public static final DeferredBlock<Block> STARGRASS=plant("stargrass",4);
    public static final DeferredBlock<Block> LANTERN=BLOCKS.registerSimpleBlock("glowcap_lantern",
            BlockBehaviour.Properties.ofFullCopy(Blocks.SHROOMLIGHT).lightLevel(state->15));

    private static DeferredBlock<Block> plant(String name,int light) {
        return BLOCKS.register(name,()->new Sprout(BlockBehaviour.Properties.ofFullCopy(Blocks.SHORT_GRASS)
                .lightLevel(state->light)));
    }

    private EndIslands() { super(NoneFeatureConfiguration.CODEC); }

    private static final class Sprout extends BushBlock {
        private static final MapCodec<Sprout> CODEC=simpleCodec(Sprout::new);
        private static final VoxelShape SHAPE=Block.box(2,0,2,14,11,14);

        private Sprout(Properties properties) { super(properties); }
        @Override protected MapCodec<Sprout> codec() { return CODEC; }
        @Override protected boolean mayPlaceOn(BlockState soil,BlockGetter world,BlockPos pos) {
            return soil.is(Blocks.END_STONE);
        }
        @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext ctx) {
            return SHAPE;
        }
    }

    public static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(GLOWCAP);
        ITEMS.registerSimpleBlockItem(STARGRASS);
        ITEMS.registerSimpleBlockItem(LANTERN);
        FEATURES.register("island_flora",EndIslands::new);
        FEATURES.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        StarSkate.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.NATURAL_BLOCKS) {
                e.accept(GLOWCAP.get());
                e.accept(STARGRASS.get());
            } else if (e.getTabKey()==CreativeModeTabs.FUNCTIONAL_BLOCKS) e.accept(LANTERN.get());
        });
    }

    @SubscribeEvent
    public static void brew(RegisterBrewingRecipesEvent event) {
        event.getBuilder().addMix(Potions.AWKWARD,STARGRASS.asItem(),Potions.NIGHT_VISION);
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion region) || region.getLevel().dimension()!=Level.END)
            return false;
        var owner=region.getCenter();
        if ((long)owner.x*owner.x+(long)owner.z*owner.z<=4096 || (context.origin().getX()>>4)!=owner.x
                || (context.origin().getZ()>>4)!=owner.z) return false;
        var chunk=region.getChunk(owner.x,owner.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.hasAnyStructureReferences() || !chunk.getBlockEntitiesPos().isEmpty()
                || chunk.getAllStarts().values().stream().anyMatch(s->s.isValid())) return false;
        var biome=chunk.getNoiseBiome(owner.x*4+2,16,owner.z*4+2);
        if (!biome.is(ALL) || biome.is(SEA)) return false;
        if (!biome.is(SILENT) && !biome.is(RIFT) && IslandRuin.place(region,owner)) return true;
        var random=context.random();
        boolean placed=false;
        if (biome.is(RIFT)) {
            // A narrow shallow fault, not a shaft. Leave ores and the island underside intact.
            int x=owner.getMiddleBlockX();
            for (int dz=-5;dz<=5;dz++) {
                if (dz%3==0) x+=random.nextInt(3)-1;
                int z=owner.getMiddleBlockZ()+dz;
                int y=region.getHeight(Heightmap.Types.WORLD_SURFACE,x,z);
                if (y<42) continue;
                var lip=new BlockPos(x,y-1,z);
                int depth=4-Math.abs(dz)/2;
                if (!chunk.getBlockState(lip.below(depth+2)).is(Blocks.END_STONE)) continue;
                for (int d=0;d<depth;d++) {
                    var at=lip.below(d);
                    if (!chunk.getBlockState(at).is(Blocks.END_STONE) || !region.ensureCanWrite(at)) break;
                    placed|=region.setBlock(at,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
                }
            }
        }
        int tries=biome.is(STEPPE) ? 24 : biome.is(FOREST) ? 14 : biome.is(SILENT) ? 1 : 5;
        for (int i=0;i<tries;i++) {
            boolean grove=biome.is(FOREST) && i<5;
            int margin=grove?4:1;
            int x=owner.getMinBlockX()+margin+random.nextInt(16-margin*2);
            int z=owner.getMinBlockZ()+margin+random.nextInt(16-margin*2);
            int y=region.getHeight(Heightmap.Types.WORLD_SURFACE,x,z);
            if (y<22 || y>90) continue;
            var at=new BlockPos(x,y,z);
            if (!chunk.getBlockState(at.below()).is(Blocks.END_STONE) || !region.ensureCanWrite(at)
                    || !chunk.getBlockState(at).isAir()) continue;
            if (grove) {
                // maxHorizontalDistance is exclusive. Keep both branches and neighbour reads local.
                ChorusFlowerBlock.generatePlant(region,at,random,4);
                placed=true;
            } else if (i==0 && (biome.is(CLIFFS) || biome.is(PLATEAU))) {
                int height=biome.is(CLIFFS)?4+random.nextInt(4):2;
                for (int dy=0;dy<height;dy++)
                    placed|=region.setBlock(at.above(dy),Blocks.END_STONE.defaultBlockState(),Block.UPDATE_CLIENTS);
                at=at.above(height);
            }
            if (!grove) {
                var plant=biome.is(FOREST) || biome.is(RIFT) || biome.is(CLIFFS) ? GLOWCAP : STARGRASS;
                placed|=region.setBlock(at,plant.get().defaultBlockState(),Block.UPDATE_CLIENTS);
            }
        }
        return placed;
    }
}
