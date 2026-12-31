package dev.theancientsouls.adventure.frontier;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

import static dev.theancientsouls.adventure.frontier.FrontierSite.*;
import static java.lang.Math.abs;
import static java.lang.Math.max;
import static java.lang.Math.min;

final class FrontierPiece extends StructurePiece {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    final FrontierSite site;

    FrontierPiece(FrontierSite site) {
        super(FrontierStructure.PIECE.get(), 0, site.bounds());
        this.site = site;
    }

    FrontierPiece(StructurePieceSerializationContext context, CompoundTag tag) {
        super(FrontierStructure.PIECE.get(), tag);
        site = FrontierSite.read(tag);
        if (site == null || !site.bounds().equals(boundingBox)) throw new IllegalArgumentException("Invalid frontier piece");
    }

    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        site.write(tag);
    }

    @Nullable BoundingBox slice(BoundingBox requested, ChunkPos owner) {
        int x0 = max(owner.getMinBlockX(), max(requested.minX(), boundingBox.minX()));
        int x1 = min(owner.getMaxBlockX(), min(requested.maxX(), boundingBox.maxX()));
        int z0 = max(owner.getMinBlockZ(), max(requested.minZ(), boundingBox.minZ()));
        int z1 = min(owner.getMaxBlockZ(), min(requested.maxZ(), boundingBox.maxZ()));
        if (x0 > x1 || z0 > z1 || requested.minY() > boundingBox.minY() || requested.maxY() < boundingBox.maxY())
            return null;
        return new BoundingBox(x0, boundingBox.minY(), z0, x1, boundingBox.maxY(), z1);
    }

    @Override public void postProcess(WorldGenLevel world, StructureManager manager, ChunkGenerator generator,
            RandomSource random, BoundingBox requested, ChunkPos owner, BlockPos origin) {
        if (!(world instanceof WorldGenRegion region) || !region.getCenter().equals(owner)
                || region.getLevel().dimension() != Level.OVERWORLD) return;
        var clip = slice(requested, owner);
        if (clip == null || !region.ensureCanWrite(new BlockPos(clip.minX(), clip.minY(), clip.minZ()))
                || !region.ensureCanWrite(new BlockPos(clip.maxX(), clip.maxY(), clip.maxZ()))) return;
        var chunk = region.getChunk(owner.x, owner.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(FrontierStructure.SITE.get()) != null) return;
        var reserved = prepare(clip, chunk, (p, state) -> region.setBlock(p, state, FLAGS));
        draw(clip, new FrontierLayout.Sink() {
            @Override public void block(int x, int y, int z, BlockState state) {
                region.setBlock(site.center().offset(x, y, z), state, FLAGS);
            }
            @Override public void guard(int x, int y, int z, int index) {
                FrontierEncounter.guard(region, site, site.center().offset(x, y, z), index);
            }
            @Override public void loot(int x, int y, int z, int index) {
                FrontierEncounter.loot(region, site, site.center().offset(x, y, z), index);
            }
        }, reserved);
        chunk.setData(FrontierStructure.SITE.get(), site.write(new CompoundTag()));
    }

    // Every slice replays the same plan. Filtering only after its decisions keeps block,
    // chest and guard identities independent of chunk order and previous unloads.
    void draw(BoundingBox clip, FrontierLayout.Sink out) {
        draw(clip, out, Map.of());
    }

    void draw(BoundingBox clip, FrontierLayout.Sink out, Map<BlockPos, Integer> reserved) {
        var c = site.center();
        FrontierLayout.build(site, new FrontierLayout.Sink() {
            private boolean inside(int x, int y, int z, int below) {
                return clip.isInside(c.getX() + x, c.getY() + y, c.getZ() + z)
                        && (reserved.isEmpty() || c.getY() + y - below >
                                reserved.getOrDefault(c.offset(x, 0, z), Integer.MIN_VALUE));
            }
            @Override public void block(int x, int y, int z, BlockState state) {
                if (inside(x, y, z, 0)) out.block(x, y, z, state);
            }
            @Override public void guard(int x, int y, int z, int index) {
                if (inside(x, y, z, 1)) out.guard(x, y, z, index);
            }
            @Override public void loot(int x, int y, int z, int index) {
                if (inside(x, y, z, 1)) out.loot(x, y, z, index);
            }
        });
    }

    private static boolean footing(BlockState state) {
        return state.blocksMotion() && state.getFluidState().isEmpty() && !state.is(BlockTags.LOGS)
                && !state.is(BlockTags.LEAVES) && !state.is(Blocks.BEE_NEST) && !state.is(Blocks.POWDER_SNOW);
    }

    private int surface(BlockGetter chunk, int x, int z, BlockPos.MutableBlockPos p) {
        for (int y = boundingBox.maxY(); y >= boundingBox.minY(); y--)
            if (footing(chunk.getBlockState(p.set(x, y, z)))) return y - site.center().getY();
        return -DEPTH;
    }

    // The five wide south road and three wide west path each fit completely inside a
    // single edge chunk. Read their landings before modifying any column in that slice.
    Map<BlockPos, Integer> prepare(BoundingBox clip, BlockGetter chunk, BiConsumer<BlockPos, BlockState> put) {
        var c = site.center();
        var p = new BlockPos.MutableBlockPos();
        var reserved = new HashMap<BlockPos, Integer>();
        int south = clip.isInside(c.south(EDGE)) ? surface(chunk, c.getX(), c.getZ() + EDGE, p) : 0;
        int west = clip.isInside(c.west(EDGE)) ? surface(chunk, c.getX() - EDGE, c.getZ(), p) : 0;
        for (int x = clip.minX(); x <= clip.maxX(); x++) column: for (int z = clip.minZ(); z <= clip.maxZ(); z++) {
            int dx = x - c.getX(), dz = z - c.getZ();
            int bank = max(abs(dx), abs(dz)) - RADIUS;
            boolean main = dz > RADIUS && abs(dx) <= 2;
            boolean path = dx < -RADIUS && abs(dz) <= 1;
            int target = 0;
            if (bank > 0) {
                int natural = surface(chunk, x, z, p);
                target = Math.clamp(main ? south : path ? west : natural, -bank, bank);
                if (!main && !path && (target == natural || bank == RAMP)) continue;
            }
            int floor = c.getY() + target;
            for (int y = clip.maxY(); y >= floor - 1; y--) {
                var state = chunk.getBlockState(p.set(x, y, z));
                // A foreign chest needs its support and lid space. It must not veto the
                // entire chunk or even a separate storey higher up the same column.
                if (state.hasBlockEntity() && !state.is(Blocks.BEE_NEST)) {
                    reserved.put(new BlockPos(x, c.getY(), z), y + 1);
                    continue column;
                }
                if (y > floor && !state.isAir()) put.accept(p.immutable(), Blocks.AIR.defaultBlockState());
            }
            // Stop at solid ground. This leaves the underlying rock, caves and ores intact.
            int bottom = floor;
            for (int y = floor - 1; y >= clip.minY(); y--) {
                var state = chunk.getBlockState(p.set(x, y, z));
                if (state.hasBlockEntity()) {
                    bottom = y + 2; // Leave room for a buried chest's lid.
                    break;
                }
                if (footing(state)) break;
                bottom = y;
            }
            for (int y = bottom; y < floor; y++) {
                p.set(x, y, z);
                put.accept(p.immutable(), (y >= floor - 2 ? Blocks.COBBLESTONE : Blocks.STONE).defaultBlockState());
            }
            long patch = RandomSupport.mixStafford13(site.seed() ^ BlockPos.asLong(x >> 2, 0, z >> 2));
            var top = main || path ? Blocks.COBBLESTONE : (patch & 3) == 0 ? Blocks.STONE : Blocks.COARSE_DIRT;
            put.accept(new BlockPos(x, floor, z), top.defaultBlockState());
        }
        return reserved;
    }
}
