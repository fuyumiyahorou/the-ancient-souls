package dev.theancientsouls.expedition.deposits;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.world.AetherCavern;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.valueproviders.UniformInt;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Reconstruct a vein from its anchor on both sides of a border. Each side is written once,
 * only when its own chunk reaches ore decoration. Stage controls visibility, not placement. */
public final class ExpeditionDeposits extends Feature<NoneFeatureConfiguration> {
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES=DeferredRegister.create(Registries.FEATURE,MOD_ID);
    public static final DeferredBlock<DropExperienceBlock> ASTRAL_ORE=ore("astral_ore",Blocks.END_STONE);
    public static final DeferredBlock<DropExperienceBlock> SKYHEART_ORE=ore("skyheart_ore",Blocks.STONE);
    public static final DeferredBlock<DropExperienceBlock> ANCIENT_VEIN=ore("ancient_vein",Blocks.DEEPSLATE);
    public static final DeferredBlock<DropExperienceBlock> INFERNO_ORE=ore("inferno_ore",Blocks.NETHERRACK);
    public static final DeferredItem<Item> VOID_CRYSTAL=ITEMS.registerSimpleItem("void_crystal");
    public static final DeferredItem<Item> SKYHEART_GEM=ITEMS.registerSimpleItem("skyheart_gem");
    public static final DeferredItem<Item> ANCIENT_FRAGMENT=ITEMS.registerSimpleItem("ancient_fragment",new Item.Properties().fireResistant());
    public static final DeferredItem<Item> INFERNO_GEM=ITEMS.registerSimpleItem("inferno_gem",new Item.Properties().fireResistant());
    public static final DeferredItem<Item> SKYHEART_CHARM=charm("skyheart_charm");
    public static final DeferredItem<Item> ANCIENT_WARD=charm("ancient_ward");
    public static final DeferredItem<ProspectingRod> ROD=ITEMS.registerItem("prospecting_rod",ProspectingRod::new);

    private ExpeditionDeposits() { super(NoneFeatureConfiguration.CODEC); }

    private static DeferredBlock<DropExperienceBlock> ore(String name,Block host) {
        var block=BLOCKS.register(name,()->new DropExperienceBlock(UniformInt.of(3,7),
                BlockBehaviour.Properties.ofFullCopy(host).strength(5,10).requiresCorrectToolForDrops()));
        ITEMS.registerSimpleBlockItem(block);
        return block;
    }

    private static DeferredItem<Item> charm(String name) {
        return ITEMS.registerItem(name,properties->Accessories.neckCharm(properties,name));
    }

    public static void register(IEventBus bus) {
        DormantVeins.register(BLOCKS,bus);
        FEATURES.register("expedition_deposits",ExpeditionDeposits::new);
        FEATURES.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if (e.getTabKey()==CreativeModeTabs.NATURAL_BLOCKS) {
                for (var seam:Seam.ALL) e.accept(seam.ore.get());
            } else if (e.getTabKey()==CreativeModeTabs.INGREDIENTS) {
                e.accept(VOID_CRYSTAL.get());
                e.accept(SKYHEART_GEM.get());
                e.accept(ANCIENT_FRAGMENT.get());
                e.accept(INFERNO_GEM.get());
            } else if (e.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES) {
                e.accept(SKYHEART_CHARM.get());
                e.accept(ANCIENT_WARD.get());
                e.accept(ROD.get());
            }
        });
    }

    public enum Seam implements DormantVeins.Mineral {
        ASTRAL(Level.END,4,34,72,3,0xb3de794125bed48aL,ASTRAL_ORE),
        SKYHEART(Level.OVERWORLD,4,96,184,3,0x86f584d53fe28497L,SKYHEART_ORE),
        ANCIENT(Level.OVERWORLD,5,-54,-23,7,0xf06a3ce1da553a0cL,ANCIENT_VEIN),
        INFERNO(Level.NETHER,5,22,72,5,0x718ec794d884e8b1L,INFERNO_ORE);

        static final Seam[] ALL=values();
        private final ResourceKey<Level> dimension;
        private final int stage,low,high,spacing;
        private final long salt;
        private final DeferredBlock<DropExperienceBlock> ore;

        Seam(ResourceKey<Level> dimension,int stage,int low,int high,int spacing,long salt,
                DeferredBlock<DropExperienceBlock> ore) {
            this.dimension=dimension;
            this.stage=stage;
            this.low=low;
            this.high=high;
            this.spacing=spacing;
            this.salt=salt;
            this.ore=ore;
        }

        public ResourceKey<Level> dimension() { return dimension; }
        public int stage() { return stage; }
        public DeferredBlock<DropExperienceBlock> ore() { return ore; }
        public DeferredItem<Item> product() {
            return switch(this) {
                case ASTRAL -> VOID_CRYSTAL;
                case SKYHEART -> SKYHEART_GEM;
                case ANCIENT -> ANCIENT_FRAGMENT;
                case INFERNO -> INFERNO_GEM;
            };
        }
        public boolean habitat(Holder<Biome> biome) {
            return this!=SKYHEART || biome.is(BiomeTags.IS_MOUNTAIN);
        }
        public int minY() { return low; }
        public int maxY() { return high; }
        public Block block() { return ore.get(); }
        public boolean active(ResourceKey<Level> level,int unlocked) { return level==dimension && unlocked>=stage; }

        private static boolean outer(int x,int z) { return (long)x*x+(long)z*z>=1040L*1040; }

        @Nullable public BlockPos anchor(long seed,int x,int z) {
            long h=RandomSupport.mixStafford13(seed^salt^ChunkPos.asLong(x,z));
            if (Math.floorMod(h,spacing)!=0) return null;
            long n=RandomSupport.mixStafford13(h+salt);
            int bx=x*16+(int)(n&15),bz=z*16+(int)((n>>>4)&15);
            if (this==ASTRAL && (!outer(bx,bz) || AetherCavern.candidate(seed,x,z))) return null;
            return new BlockPos(bx,low+1+(int)((n>>>8)%(high-low-1)),bz);
        }

        void slice(long seed,ChunkPos owner,Consumer<BlockPos> visitor) {
            if (this==ASTRAL && AetherCavern.candidate(seed,owner.x,owner.z)) return;
            // The two-block horizontal reach can intersect only the eight adjacent anchor cells.
            for (int x=owner.x-1;x<=owner.x+1;x++) for (int z=owner.z-1;z<=owner.z+1;z++) {
                var anchor=anchor(seed,x,z);
                if (anchor==null) continue;
                long bits=RandomSupport.mixStafford13(anchor.asLong()^seed^salt);
                boolean east=(bits&1)==0;
                int reach=1+(int)((bits>>>1)&1);
                for (int d=-reach;d<=reach;d++) {
                    var point=anchor.offset(east?d:0,0,east?0:d);
                    emit(owner,point,visitor);
                }
                emit(owner,(bits&4)==0 ? anchor.above() : anchor.below(),visitor);
            }
        }

        private void emit(ChunkPos owner,BlockPos point,Consumer<BlockPos> visitor) {
            if (point.getX()>>4==owner.x && point.getZ()>>4==owner.z
                    && (this!=ASTRAL || outer(point.getX(),point.getZ()))) visitor.accept(point);
        }

        public boolean accepts(BlockState host) {
            return switch(this) {
                case ASTRAL -> host.is(Blocks.END_STONE);
                case SKYHEART -> host.is(Blocks.STONE) || host.is(Blocks.GRANITE)
                        || host.is(Blocks.ANDESITE) || host.is(Blocks.DIORITE);
                case ANCIENT -> host.is(Blocks.DEEPSLATE);
                case INFERNO -> host.is(Blocks.NETHERRACK) || host.is(Blocks.BLACKSTONE) || host.is(Blocks.BASALT);
            };
        }
    }

    static boolean fresh(ChunkPos owner,BlockPos origin,ChunkStatus status,boolean upgrading) {
        return !upgrading && status.isBefore(ChunkStatus.FEATURES)
                && origin.getX()>>4==owner.x && origin.getZ()>>4==owner.z;
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion region)) return false;
        var level=region.getLevel();
        int stage=WorldPressure.generationStage(level);
        if (level.dimension()!=Level.OVERWORLD && level.dimension()!=Level.NETHER && level.dimension()!=Level.END)
            return false;
        var owner=region.getCenter();
        var chunk=region.getChunk(owner.x,owner.z);
        if (!fresh(owner,context.origin(),chunk.getPersistedStatus(),chunk.isUpgrading())
                || chunk.hasAnyStructureReferences() || !chunk.getBlockEntitiesPos().isEmpty()
                || chunk.getAllStarts().values().stream().anyMatch(start->start.isValid())) return false;
        boolean[] placed={false};
        for (var seam:Seam.ALL) if (seam.dimension()==level.dimension()) {
            seam.slice(region.getSeed(),owner,pos->{
                if (region.isOutsideBuildHeight(pos) || !region.getWorldBorder().isWithinBounds(pos)
                        || !seam.accepts(chunk.getBlockState(pos)) || !region.ensureCanWrite(pos)) return;
                if (!seam.habitat(chunk.getNoiseBiome(QuartPos.fromBlock(pos.getX()),
                        QuartPos.fromBlock(pos.getY()),QuartPos.fromBlock(pos.getZ())))) return;
                placed[0]|=DormantVeins.place(region,chunk,pos,seam,stage);
            });
        }
        return placed[0];
    }
}
