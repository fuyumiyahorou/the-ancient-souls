package dev.theancientsouls.delve;

import static net.minecraft.world.level.block.Blocks.*;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/** Immutable after start creation. Different slices may be decorated concurrently or across restarts. */
public final class DelvePiece extends StructurePiece {
    private final DelveSite site;
    private final BlockPos entrance;
    private final int rewardStage;
    private final boolean carved;
    @Nullable private final DelveApproach approach;

    DelvePiece(DelveSite site, BlockPos entrance) {
        this(site,entrance,site.stage());
    }

    DelvePiece(DelveSite site, BlockPos entrance,int rewardStage) {
        this(site,entrance,rewardStage,null);
    }

    DelvePiece(DelveSite site,BlockPos entrance,int rewardStage,@Nullable DelveApproach approach) {
        super(DelveStructure.PIECE.get(), 0, bounds(site,entrance,approach));
        this.approach=approach;
        this.rewardStage=rewardStage;
        this.carved=true;
        this.site = site;
        this.entrance = entrance.immutable();
    }

    DelvePiece(StructurePieceSerializationContext context, CompoundTag tag) {
        super(DelveStructure.PIECE.get(), tag);
        site = readSite(tag);
        rewardStage=initialStage(tag);
        carved=tag.getBoolean("Carved");
        if (site == null) throw new IllegalArgumentException("Missing or invalid ancient_delve site");
        entrance = site.center().offset(-24, 0, -24).atY(tag.getInt("EntryY"));
        approach=tag.getInt("LayoutVersion")==2 ? new DelveApproach(
                entrance.getY()-site.center().getY(),tag.getInt("Crown")) : null;
        if (!bounds(site,entrance,approach).equals(boundingBox)) throw new IllegalArgumentException("Invalid ancient_delve bounds");
    }

    public DelveSite site() { return site; }
    static int initialStage(CompoundTag tag) {
        int stage=tag.getInt("RewardStage");
        int version=tag.getInt("LayoutVersion");
        return (version==1 || version==2) && stage>=1 && stage<=5 ? stage : 0;
    }
    static boolean beginner(@Nullable CompoundTag tag) {
        return tag!=null && tag.getInt("LayoutVersion")==2 && tag.getInt("RewardStage")==0;
    }
    public BlockPos entrance() { return entrance; }

    private static BoundingBox bounds(DelveSite site,BlockPos entry,@Nullable DelveApproach approach) {
        var center = site.center();
        if (entry.getX() != center.getX() - 24 || entry.getZ() != center.getZ() - 24
                || entry.getY() < center.getY() + 8 || entry.getY() > center.getY() + 128
                || approach!=null && entry.getY()-center.getY()!=approach.depth())
            throw new IllegalArgumentException("Invalid ancient_delve entrance " + entry);
        return new BoundingBox(center.getX() - 32, site.floor(site.stage()).getY() - 1, center.getZ() - 32,
                center.getX() + 32, entry.getY() + (approach==null?5:10), center.getZ() + 32);
    }

    @Nullable static DelveSite readSite(CompoundTag tag) {
        int stage = tag.getInt("Stage");
        if (stage < 1 || stage > 3 || !tag.contains("Center", Tag.TAG_LONG)
                || !tag.contains("LayoutSeed", Tag.TAG_LONG) || !tag.contains("EntryY", Tag.TAG_INT)) return null;
        return new DelveSite(BlockPos.of(tag.getLong("Center")), stage, tag.getLong("LayoutSeed"));
    }

    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        writeSite(tag);
    }

    void writeSite(CompoundTag tag) {
        if (carved) tag.putBoolean("Carved",true);
        if (approach!=null) {
            tag.putInt("LayoutVersion",2);
            tag.putInt("RewardStage",rewardStage);
            tag.putInt("Crown",approach.crown());
        } else if (rewardStage>0) {
            tag.putInt("LayoutVersion",1);
            tag.putInt("RewardStage",rewardStage);
        }
        tag.putLong("Center", site.center().asLong());
        tag.putInt("Stage", site.stage());
        tag.putLong("LayoutSeed", site.seed());
        tag.putInt("EntryY", entrance.getY());
    }

    @Nullable BoundingBox slice(BoundingBox requested, ChunkPos chunk) {
        int x0 = Math.max(Math.max(requested.minX(), boundingBox.minX()), chunk.getMinBlockX());
        int x1 = Math.min(Math.min(requested.maxX(), boundingBox.maxX()), chunk.getMaxBlockX());
        int z0 = Math.max(Math.max(requested.minZ(), boundingBox.minZ()), chunk.getMinBlockZ());
        int z1 = Math.min(Math.min(requested.maxZ(), boundingBox.maxZ()), chunk.getMaxBlockZ());
        if (x0 > x1 || z0 > z1 || requested.minY() > boundingBox.minY() || requested.maxY() < boundingBox.maxY())
            return null;
        return new BoundingBox(x0, boundingBox.minY(), z0, x1, boundingBox.maxY(), z1);
    }

    @Override public void postProcess(WorldGenLevel level, StructureManager manager, ChunkGenerator generator,
            RandomSource random, BoundingBox requested, ChunkPos pos, BlockPos origin) {
        if (!(level instanceof WorldGenRegion region) || region.getLevel().dimension() != Level.OVERWORLD
                || !region.getCenter().equals(pos)) return;
        var clip = slice(requested, pos);
        if (clip == null || !level.ensureCanWrite(new BlockPos(clip.minX(), clip.minY(), clip.minZ()))
                || !level.ensureCanWrite(new BlockPos(clip.maxX(), clip.maxY(), clip.maxZ()))) return;
        var chunk = region.getChunk(pos.x, pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(DelveStructure.SITE.get()) != null) return;
        DelveLayout.build(level, clip, site,rewardStage,carved);
        if (approach!=null) approach.lantern(level,clip,site);
        if (clip.isInside(entrance)) shaft(level, clip);
        var tag = new CompoundTag();
        writeSite(tag);
        chunk.setData(DelveStructure.SITE.get(), tag);
    }

    // The ladder and the entire surface lodge fit within the start chunk. Place the
    // backing wall before each rung. A continuous sleeve seals off cave water and lava.
    void shaft(WorldGenLevel level, BoundingBox clip) {
        var ladder = LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH);
        int top = entrance.getY();
        for (int y = site.center().getY(); y <= top; y++) {
            var at = entrance.atY(y);
            put(level, clip, at.south(), POLISHED_DEEPSLATE.defaultBlockState());
            if (y >= site.center().getY() + 5 && y < top) {
                put(level, clip, at.north(), DEEPSLATE_BRICKS.defaultBlockState());
                put(level, clip, at.west(), DEEPSLATE_BRICKS.defaultBlockState());
                put(level, clip, at.east(), DEEPSLATE_BRICKS.defaultBlockState());
            }
            put(level, clip, at, ladder);
        }
        if (approach!=null) {
            approach.gate(level,clip,entrance,site.seed());
            return;
        }
        if (carved) {
            DelveGate.raise(level,clip,entrance,site.seed());
            return;
        }
        // Unfinished starts from older saves retain their original lodge.
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
            int edge = Math.max(Math.abs(x), Math.abs(z));
            boolean pillar = Math.abs(x) == 2 && Math.abs(z) == 2;
            for (int dy = -3; dy <= 5; dy++) {
                if (dy <= 0 && x == 0 && (z == 0 || z == 1)) continue;
                Block block = AIR;
                if (dy < 0) block = dy == -1 ? POLISHED_TUFF : TUFF_BRICKS;
                else if (dy == 5 && edge <= 1) block = WAXED_WEATHERED_CUT_COPPER;
                else if (dy == 4 && edge <= 2) block = DEEPSLATE_TILES;
                else if (dy == 3) block = edge == 3 ? WAXED_CUT_COPPER : TUFF_BRICKS;
                else if (dy < 3 && pillar) block = dy == 2 ? SHROOMLIGHT : CHISELED_TUFF_BRICKS;
                else if (dy < 3 && x == 0 && z == 1) block = POLISHED_DEEPSLATE;
                else if (dy == 0 && edge == 1 && z >= 0) block = TUFF_BRICK_WALL;
                put(level, clip, entrance.offset(x, dy, z), block.defaultBlockState());
            }
        }
    }

    private static void put(WorldGenLevel level, BoundingBox clip, BlockPos pos, BlockState state) {
        if (clip.isInside(pos))
            level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }
}
