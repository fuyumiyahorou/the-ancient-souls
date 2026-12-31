package dev.theancientsouls.world;

import com.mojang.serialization.Codec;
import dev.theancientsouls.materials.Materials;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

/** A descending cleft and a vaulted seam entirely inside one outer island chunk. */
public final class AetherCavern extends Feature<NoneFeatureConfiguration> {
    private static final TagKey<Biome> HIGHLANDS = TagKey.create(Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "outer_highlands"));
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> DATA =
        DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MOD_ID);
    // The only saved datum is the height of the landing. No block entity or load-time excavation.
    private static final Supplier<AttachmentType<Integer>> LANDING = DATA.register("aether_cavern",
        () -> AttachmentType.builder(() -> 0).serialize(Codec.INT).build());

    private static final BlockPos[] SEAMS = {
        new BlockPos(1, 0, -5), new BlockPos(1, 1, -5), new BlockPos(2, 1, -5),
        new BlockPos(3, 1, -5), new BlockPos(3, 2, -5), new BlockPos(3, 2, -6),
        new BlockPos(6, 2, -1), new BlockPos(6, 1, -1), new BlockPos(6, 1, 0),
        new BlockPos(6, 0, 0), new BlockPos(6, 0, 1),
        new BlockPos(1, 1, 5), new BlockPos(2, 1, 5), new BlockPos(2, 2, 5)
    };

    private AetherCavern() { super(NoneFeatureConfiguration.CODEC); }

    public static void register(IEventBus bus) {
        FEATURES.register("aether_cavern", AetherCavern::new);
        FEATURES.register(bus);
        DATA.register(bus);
    }

    public static boolean candidate(long seed, int cx, int cz) {
        long x = cx * 16L + 8, z = cz * 16L + 8;
        if (x * x + z * z < 1040L * 1040L) return false;
        long region = Math.floorDiv(cx, 4) * 341873128712L + Math.floorDiv(cz, 4) * 132897987541L;
        long bits = RandomSupport.mixStafford13(seed + region + 0x414554484552L);
        return Math.floorMod(cx, 4) == 1 + (bits & 1) && Math.floorMod(cz, 4) == 1 + (bits >>> 1 & 1);
    }

    @Nullable
    public static BlockPos center(ChunkAccess chunk) {
        Integer y = chunk.getExistingDataOrNull(LANDING.get());
        return y == null ? null : chunk.getPos().getBlockAt(8, y, 8);
    }

    /** A drop event may arrive after the block is gone. Ecology separately excludes player placements. */
    public static boolean oreSite(ChunkAccess chunk, BlockPos pos) {
        var center = center(chunk);
        if (center == null) return false;
        var offset = pos.subtract(center);
        for (var seam : SEAMS) if (seam.equals(offset)) return true;
        return false;
    }

    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        if (!(context.level() instanceof WorldGenRegion region) || region.getLevel().dimension() != Level.END)
            return false;
        var pos = region.getCenter();
        if (pos.x != (context.origin().getX() >> 4) || pos.z != (context.origin().getZ() >> 4)
                || !candidate(region.getSeed(), pos.x, pos.z)) return false;
        var chunk = region.getChunk(pos.x, pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)) return false;
        int x = pos.getMiddleBlockX(), z = pos.getMiddleBlockZ();
        int lip = region.getHeight(Heightmap.Types.WORLD_SURFACE, x - 4, z + 7);
        if (lip < 40 || lip > 88) return false;
        var center = new BlockPos(x, lip - 10, z);
        var biome = region.getBiome(center);
        return (biome.is(HIGHLANDS) || biome.is(Biomes.END_MIDLANDS)
                || biome.is(dev.theancientsouls.end.islands.IslandBands.MID)) && build(region, center);
    }

    static boolean build(WorldGenLevel world, BlockPos center) {
        if ((center.getX() & 15) != 8 || (center.getZ() & 15) != 8) return false;
        var low = center.offset(-7, -5, -7);
        var high = center.offset(7, 13, 7);
        if (world.isOutsideBuildHeight(low) || world.isOutsideBuildHeight(high)
                || !world.getWorldBorder().isWithinBounds(low) || !world.getWorldBorder().isWithinBounds(high)
                || !world.ensureCanWrite(low) || !world.ensureCanWrite(high)) return false;
        var chunk = world.getChunk(center);
        if (center(chunk) != null || chunk.hasAnyStructureReferences()
                || chunk.getAllStarts().values().stream().anyMatch(start -> start.isValid())
                || !fits(chunk, center)) return false;
        excavate(world, center);
        chunk.setData(LANDING.get(), center.getY());
        return true;
    }

    // Require actual island rock beneath every tread, the ore, and the room. No void filling.
    // Check the full shell before the first write, including the back of each mineable wall.
    private static boolean fits(ChunkAccess chunk, BlockPos center) {
        var cursor = new BlockPos.MutableBlockPos();
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 7; z++) {
            boolean stair = x >= -5 && x <= -3 && z >= -4;
            if (z == 7 && x != -4) continue;
            int roof = stair && z >= 2 ? Math.max(5, z + 2) : 7;
            if (x == -6 && z == 4) roof = 8;
            for (int y = -5; y <= roof; y++)
                if (!chunk.getBlockState(cursor.setWithOffset(center, x, y, z)).is(END_STONE)) return false;
            if (!(stair && z >= 2) && !rim(x, z)) continue;
            boolean open = false;
            for (int y = roof + 1; y <= 13; y++) {
                var state = chunk.getBlockState(cursor.setWithOffset(center, x, y, z));
                if (state.isAir()) open = true;
                else if (open || !state.is(END_STONE) || y == 13 || z == 7) return false;
            }
        }
        return true;
    }

    private static boolean rim(int x, int z) {
        return (x == -6 && (z == 3 || z == 4)) || (x == -2 && z >= 3 && z <= 5);
    }

    private static void excavate(WorldGenLevel world, BlockPos c) {
        // Break the outline of the opening with unequal shelves either side of the cleft.
        for (int x : new int[]{-6, -2}) for (int z = 3; z <= 5; z++) {
            if (!rim(x, z)) continue;
            for (int y = x == -2 && z == 4 ? 8 : 9; y <= 12; y++) clear(world, c.offset(x, y, z));
        }
        // A three-wide stair down the west side. Turn east beneath a stone arch at the foot.
        for (int z = -4; z <= 6; z++) for (int x = -5; x <= -3; x++) {
            int feet = Math.max(0, z + 3);
            int top = z >= 2 ? 12 : feet + 3;
            for (int y = feet; y <= top; y++) clear(world, c.offset(x, y, z));
        }
        for (int z = -4; z <= -3; z++) for (int y = 0; y < 3; y++)
            clear(world, c.offset(-2, y, z));

        // Uneven ribs drop towards the perimeter. Keep the central sight line and headroom clear.
        long relief = RandomSupport.mixStafford13(world.getSeed() ^ c.asLong());
        for (int x = -1; x <= 5; x++) for (int z = -4; z <= 4; z++) {
            int edge = Math.abs(x - 2) + Math.abs(z);
            if ((edge == 7 && !(x == -1 && z == -4)) || (x == -1 && z == 3)) continue;
            int height = edge <= 3 ? 5 : edge == 4 ? 4 : 3 + (int)(relief >>> ((x + 1) * 9 + z + 4) & 1);
            for (int y = 0; y < height; y++) clear(world, c.offset(x, y, z));
        }
        for (var seam : SEAMS) world.setBlock(c.offset(seam), Materials.AETHER_ORE.get().defaultBlockState(), 2);
        crystal(world, c.offset(-6, 8, 4), Direction.EAST, LARGE_AMETHYST_BUD);
        crystal(world, c.offset(-6, 3, -1), Direction.EAST, AMETHYST_CLUSTER);
        crystal(world, c.offset(0, 1, -5), Direction.SOUTH, AMETHYST_CLUSTER);
        crystal(world, c.offset(4, 2, -5), Direction.SOUTH, LARGE_AMETHYST_BUD);
        crystal(world, c.offset(6, 2, -2), Direction.WEST, AMETHYST_CLUSTER);
        crystal(world, c.offset(3, 1, 5), Direction.NORTH, AMETHYST_CLUSTER);
        crystal(world, c.offset(1, 5, -1), Direction.DOWN, AMETHYST_CLUSTER);
        crystal(world, c.offset(-1, 0, 1), Direction.UP, LARGE_AMETHYST_BUD);
        world.setBlock(c.offset(-6, 7, 4), AMETHYST_BLOCK.defaultBlockState(), 2);
        world.setBlock(c.offset(0, 0, -5), CALCITE.defaultBlockState(), 2);
        world.setBlock(c.offset(4, 1, -5), AMETHYST_BLOCK.defaultBlockState(), 2);
        world.setBlock(c.offset(6, 1, -2), CALCITE.defaultBlockState(), 2);
    }

    private static void clear(WorldGenLevel world, BlockPos pos) {
        if (world.getBlockState(pos).is(END_STONE)) world.setBlock(pos, AIR.defaultBlockState(), 2);
    }

    private static void crystal(WorldGenLevel world, BlockPos support, Direction facing, Block bud) {
        world.setBlock(support, AMETHYST_BLOCK.defaultBlockState(), 2);
        world.setBlock(support.relative(facing), bud.defaultBlockState().setValue(AmethystClusterBlock.FACING, facing), 2);
    }
}
