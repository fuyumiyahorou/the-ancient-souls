package dev.theancientsouls.golden.court;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

final class CourtPiece extends StructurePiece {
    private final CourtSite site;

    CourtPiece(CourtSite site) {
        super(GoldenCourt.PIECE.get(),0,site.bounds());
        this.site=site;
    }

    CourtPiece(StructurePieceSerializationContext context,CompoundTag tag) {
        super(GoldenCourt.PIECE.get(),tag);
        site=CourtSite.read(tag);
        if (site==null || !boundingBox.equals(site.bounds())) throw new IllegalArgumentException("Invalid court");
    }

    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context,CompoundTag tag) {
        site.write(tag);
    }

    @Nullable BoundingBox slice(BoundingBox requested,ChunkPos pos) {
        int x0=Math.max(Math.max(requested.minX(),boundingBox.minX()),pos.getMinBlockX());
        int x1=Math.min(Math.min(requested.maxX(),boundingBox.maxX()),pos.getMaxBlockX());
        int z0=Math.max(Math.max(requested.minZ(),boundingBox.minZ()),pos.getMinBlockZ());
        int z1=Math.min(Math.min(requested.maxZ(),boundingBox.maxZ()),pos.getMaxBlockZ());
        if (x0>x1 || z0>z1 || requested.minY()>boundingBox.minY() || requested.maxY()<boundingBox.maxY()) return null;
        var clip=new BoundingBox(x0,boundingBox.minY(),z0,x1,boundingBox.maxY(),z1);
        // Skip the wide empty regions to the sides of the long causeway.
        int u0=site.u(x0,z0),u1=site.u(x1,z1),v0=site.v(x0,z0),v1=site.v(x1,z1);
        if (Math.min(v0,v1)>CourtSite.GATE && (Math.min(u0,u1)>5 || Math.max(u0,u1)<-5)) return null;
        return clip;
    }

    @Override public void postProcess(WorldGenLevel level,StructureManager manager,ChunkGenerator generator,
            RandomSource random,BoundingBox requested,ChunkPos pos,BlockPos origin) {
        if (!(level instanceof WorldGenRegion region) || !region.getCenter().equals(pos)
                || region.getLevel().dimension()!=net.minecraft.world.level.Level.NETHER) return;
        var clip=slice(requested,pos);
        if (clip==null || !level.ensureCanWrite(new BlockPos(clip.minX(),clip.minY(),clip.minZ()))
                || !level.ensureCanWrite(new BlockPos(clip.maxX(),clip.maxY(),clip.maxZ()))) return;
        var chunk=region.getChunk(pos.x,pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(GoldenCourt.SITE.get())!=null
                || !chunk.getBlockEntitiesPos().isEmpty()) return;
        new CourtLayout(site,clip).build(level);
        chunk.setData(GoldenCourt.SITE.get(),site.write(new CompoundTag()));
    }
}
