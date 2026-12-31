package dev.theancientsouls.expedition;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.expedition.deposits.DormantVeins;
import dev.theancientsouls.world.AetherCavern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.TagKey;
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
import net.minecraft.world.level.chunk.ChunkAccess;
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

/** One local vein per successful decoration. Later unlocks only affect its dormant blocks. */
public final class ExpeditionOres extends Feature<NoneFeatureConfiguration> {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, MOD_ID);
    public static final DeferredItem<Item> RIME_GEM = ITEMS.registerSimpleItem("rime_gem");
    public static final DeferredItem<Item> PYRE_GEM = ITEMS.registerSimpleItem("pyre_gem");
    public static final DeferredItem<Item> CHIME_GEM = ITEMS.registerSimpleItem("chime_gem");
    public static final DeferredBlock<DropExperienceBlock> RIME_ORE = ore("rime_ore", Blocks.STONE);
    public static final DeferredBlock<DropExperienceBlock> PYRE_ORE = ore("pyre_ore", Blocks.NETHERRACK);
    public static final DeferredBlock<DropExperienceBlock> CHIME_ORE = ore("chime_ore", Blocks.END_STONE);
    private static final Direction[] FACES = Direction.values();

    private ExpeditionOres() { super(NoneFeatureConfiguration.CODEC); }

    private static DeferredBlock<DropExperienceBlock> ore(String id, Block host) {
        var ore = BLOCKS.register(id, () -> new DropExperienceBlock(UniformInt.of(2, 5),
                BlockBehaviour.Properties.ofFullCopy(host).strength(4, 8).requiresCorrectToolForDrops()));
        ITEMS.registerSimpleBlockItem(ore);
        return ore;
    }

    public static void register(IEventBus bus) {
        FEATURES.register("expedition_ore", ExpeditionOres::new);
        FEATURES.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.NATURAL_BLOCKS) {
                event.accept(RIME_ORE.get());
                event.accept(PYRE_ORE.get());
                event.accept(CHIME_ORE.get());
            } else if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
                event.accept(RIME_GEM.get());
                event.accept(PYRE_GEM.get());
                event.accept(CHIME_GEM.get());
            }
        });
    }

    public enum Seam implements DormantVeins.Mineral {
        RIME(Level.OVERWORLD, 1, 80, 152, RIME_ORE, "rime_ore"),
        PYRE(Level.NETHER, 2, 28, 94, PYRE_ORE, "pyre_ore"),
        CHIME(Level.END, 3, 32, 72, CHIME_ORE, "chime_ore");

        private static final Seam[] ALL = values();
        final ResourceKey<Level> dimension;
        final int stage, low, high;
        final DeferredBlock<DropExperienceBlock> ore;
        final TagKey<Biome> habitats;

        Seam(ResourceKey<Level> dimension, int stage, int low, int high,
             DeferredBlock<DropExperienceBlock> ore, String id) {
            this.dimension = dimension;
            this.stage = stage;
            this.low = low;
            this.high = high;
            this.ore = ore;
            this.habitats = TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(MOD_ID, id));
        }

        public ResourceKey<Level> dimension() { return dimension; }
        public int stage() { return stage; }
        public DeferredBlock<DropExperienceBlock> ore() { return ore; }
        public DeferredItem<Item> product() {
            return switch (this) {
                case RIME -> RIME_GEM;
                case PYRE -> PYRE_GEM;
                case CHIME -> CHIME_GEM;
            };
        }
        public int minY() { return low; }
        public int maxY() { return high; }
        public boolean habitat(net.minecraft.core.Holder<Biome> biome) { return biome.is(habitats); }

        private long bits(long seed, int cx, int cz) {
            return RandomSupport.mixStafford13(seed ^ ChunkPos.asLong(cx, cz) ^ (stage * 0x64b510ef9bc921adL));
        }

        public boolean candidate(long seed, int cx, int cz) {
            if (this == CHIME) {
                long x = cx * 16L + 8, z = cz * 16L + 8;
                if (x * x + z * z < 1040L * 1040L || AetherCavern.candidate(seed, cx, cz)) return false;
            }
            return Math.floorMod(bits(seed, cx, cz), 3) == 0;
        }

        public BlockPos center(long seed, int cx, int cz, int attempt) {
            long n = RandomSupport.mixStafford13(bits(seed, cx, cz) + attempt * 0x9e3779b97f4a7c15L);
            return new BlockPos(cx * 16 + 2 + (int)((n & 65535) % 12),
                    low + (int)((n >>> 32) % (high - low + 1)),
                    cz * 16 + 2 + (int)(((n >>> 16) & 65535) % 12));
        }

        boolean accepts(ChunkPos chunk, BlockPos pos, BlockState host) {
            if (pos.getY() < low || pos.getY() > high || pos.getX() >> 4 != chunk.x || pos.getZ() >> 4 != chunk.z
                    || (pos.getX() & 15) < 1 || (pos.getX() & 15) > 14
                    || (pos.getZ() & 15) < 1 || (pos.getZ() & 15) > 14) return false;
            return accepts(host);
        }

        public boolean accepts(BlockState host) {
            return switch (this) {
                case RIME -> host.is(Blocks.STONE) || host.is(Blocks.ANDESITE)
                        || host.is(Blocks.DIORITE) || host.is(Blocks.GRANITE);
                case PYRE -> host.is(Blocks.NETHERRACK) || host.is(Blocks.BASALT) || host.is(Blocks.BLACKSTONE);
                case CHIME -> host.is(Blocks.END_STONE);
            };
        }
    }

    private static Seam local(ResourceKey<Level> dimension) {
        for (var seam : Seam.ALL) if (seam.dimension == dimension) return seam;
        return null;
    }

    static Seam active(ResourceKey<Level> dimension, int stage) {
        var seam = local(dimension);
        return seam != null && stage >= seam.stage ? seam : null;
    }

    static boolean fresh(ChunkPos center, BlockPos origin, ChunkStatus status, boolean upgrading) {
        return !upgrading && status.isBefore(ChunkStatus.FEATURES)
                && origin.getX() >> 4 == center.x && origin.getZ() >> 4 == center.z;
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion region)) return false;
        var level = region.getLevel();
        var seam = local(level.dimension());
        int stage = WorldPressure.generationStage(level);
        var pos = region.getCenter();
        long seed = region.getSeed();
        if (seam == null || !seam.candidate(seed, pos.x, pos.z)) return false;
        var chunk = region.getChunk(pos.x, pos.z);
        if (!fresh(pos, context.origin(), chunk.getPersistedStatus(), chunk.isUpgrading())
                || chunk.hasAnyStructureReferences() || !chunk.getBlockEntitiesPos().isEmpty()
                || chunk.getAllStarts().values().stream().anyMatch(s -> s.isValid())) return false;
        for (int i = 0; i < 4; i++) {
            var center = seam.center(seed, pos.x, pos.z, i);
            if (!replace(region, chunk, seam, center, stage)) continue;
            // Each satellite touches the center. Filter boundaries on every block.
            long vein = RandomSupport.mixStafford13(center.asLong() ^ seed);
            int start = Math.floorMod(vein, FACES.length);
            int remaining = 1 + (int)((vein >>> 8) % 3);
            for (int j = 0; j < FACES.length && remaining > 0; j++) {
                if (replace(region, chunk, seam, center.relative(FACES[(start + j) % FACES.length]), stage)) remaining--;
            }
            return true;
        }
        return false;
    }

    private static boolean replace(WorldGenRegion region, ChunkAccess chunk, Seam seam, BlockPos pos, int stage) {
        if (region.isOutsideBuildHeight(pos) || !region.getWorldBorder().isWithinBounds(pos)
                || !region.ensureCanWrite(pos) || !seam.accepts(chunk.getPos(), pos, chunk.getBlockState(pos))
                || !seam.habitat(chunk.getNoiseBiome(QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()),
                        QuartPos.fromBlock(pos.getZ())))) return false;
        return DormantVeins.place(region, chunk, pos, seam, stage);
    }
}
