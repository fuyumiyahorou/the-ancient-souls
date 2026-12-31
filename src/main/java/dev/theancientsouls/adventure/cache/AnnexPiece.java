package dev.theancientsouls.adventure.cache;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.neoforged.neoforge.common.world.PieceBeardifierModifier;
import static net.minecraft.world.level.block.Blocks.*;

final class AnnexPiece extends StructurePiece implements PieceBeardifierModifier {
    final BlockPos at;
    final AnnexKind kind;
    final long seed;
    final int stage;
    final boolean wet;

    private static BoundingBox bounds(BlockPos at) {
        return BoundingBox.fromCorners(at.offset(-6,-3,-6),at.offset(6,5,6));
    }

    // The parent may use BEARD_THIN or ENCAPSULATE. Our box includes three foundation
    // layers and must not itself lower the surveyed ledge or bury the open entrances.
    @Override public TerrainAdjustment getTerrainAdjustment() { return TerrainAdjustment.NONE; }
    @Override public BoundingBox getBeardifierBox() { return boundingBox; }
    @Override public int getGroundLevelDelta() { return 0; }

    AnnexPiece(BlockPos at,AnnexKind kind,long seed,int stage,boolean wet) {
        super(AdvancedAnnex.PIECE.get(),0,bounds(at));
        this.at=at.immutable();
        this.kind=kind;
        this.seed=seed;
        this.stage=stage;
        this.wet=wet;
    }

    AnnexPiece(StructurePieceSerializationContext context,CompoundTag tag) {
        super(AdvancedAnnex.PIECE.get(),tag);
        at=BlockPos.of(tag.getLong("Anchor"));
        kind=AnnexKind.valueOf(tag.getString("Trade"));
        seed=tag.getLong("Layout");
        stage=tag.getInt("Stage");
        wet=tag.getBoolean("Flooded");
        if (stage<1 || stage>5 || !bounds(at).equals(boundingBox)
                || (at.getX()&15)!=8 || (at.getZ()&15)!=8
                || (kind!=AnnexKind.QUAY && wet!=kind.wet()))
            throw new IllegalArgumentException("Invalid annex");
    }

    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context,CompoundTag tag) {
        tag.putLong("Anchor",at.asLong());
        tag.putString("Trade",kind.name());
        tag.putLong("Layout",seed);
        tag.putInt("Stage",stage);
        tag.putBoolean("Flooded",wet);
    }

    @Override public void postProcess(WorldGenLevel level,StructureManager manager,ChunkGenerator generator,
            RandomSource random,BoundingBox requested,ChunkPos pos,BlockPos origin) {
        if (boundingBox.maxY()>=generator.getMinY()+generator.getGenDepth()
                || !(level instanceof WorldGenRegion region) || !region.getCenter().equals(pos)
                || !pos.equals(new ChunkPos(at)) || !requested.isInside(at.offset(-6,-3,-6))
                || !requested.isInside(at.offset(6,5,6))) return;
        var chunk=region.getChunk(pos.x,pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getAllReferences().values().stream().mapToInt(set->set.size()).sum()>1) return;
        place(level);
    }

    boolean place(WorldGenLevel level) {
        if (!level.ensureCanWrite(at.offset(-6,-3,-6)) || !level.ensureCanWrite(at.offset(6,5,6))) return false;
        var cursor=new BlockPos.MutableBlockPos();
        int access=0;
        for (int x=-6;x<=6;x++) for (int z=-6;z<=6;z++) {
            int ground=-5;
            for (int y=-4;y<=5;y++) {
                var state=level.getBlockState(cursor.setWithOffset(at,x,y,z));
                if (y==-4 && state.is(BEDROCK)) { ground=-4; continue; }
                if (state.hasBlockEntity() || state.is(BEDROCK) || state.is(LAVA)) return false;
                if (soil(state)) ground=y;
                else if (state.is(WATER) ? !wet && kind!=AnnexKind.COVEN :
                        !state.isAir() && !state.is(SNOW) && !state.is(BlockTags.REPLACEABLE)) return false;
                if (wet && y>=2 && !state.is(WATER)) return false;
            }
            if (ground < -4 || ground>1) return false;
            if (Math.abs(x)+Math.abs(z)==6 && (x==0 || z==0) && ground>=-2 && ground<=0) access++;
        }
        if (!wet && access==0) return false;
        new AnnexLayout(level,this).build();
        return true;
    }

    private static boolean soil(BlockState s) {
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.BASE_STONE_NETHER)
                || s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(BlockTags.TERRACOTTA)
                || s.is(BlockTags.ICE) || s.is(GRAVEL) || s.is(CLAY) || s.is(SNOW_BLOCK)
                || s.is(SOUL_SOIL) || s.is(SOUL_SAND) || s.is(BASALT) || s.is(BLACKSTONE);
    }
}
