package dev.theancientsouls.realms;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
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

/** Immutable after start creation. Different slices may be decorated concurrently or across restarts. */
public final class RealmPiece extends StructurePiece {
    private final RealmSite site;
    private final int rewardStage;
    private final boolean carved;

    RealmPiece(RealmSite site) {
        this(site,site.stage());
    }

    RealmPiece(RealmSite site,int rewardStage) {
        super(RealmStructure.PIECE.get(), 0, bounds(site));
        this.rewardStage=rewardStage;
        this.carved=true;
        this.site = site;
    }

    RealmPiece(StructurePieceSerializationContext context, CompoundTag tag) {
        super(RealmStructure.PIECE.get(), tag);
        site = readSite(tag);
        carved=tag.getBoolean("Carved");
        int frozen=tag.getInt("RewardStage");
        rewardStage=tag.getInt("LayoutVersion")==1 && frozen>=1 && frozen<=5 ? frozen : 0;
        if (site == null || !bounds(site).equals(boundingBox))
            throw new IllegalArgumentException("Invalid realm structure data");
    }

    public RealmSite site() { return site; }
    public BlockPos entrance() { return site.entrance(); }

    private static BoundingBox bounds(RealmSite site) {
        var c = site.center();
        int top = site.entrance().getY();
        if (!c.offset(-16, 0, -16).atY(top).equals(site.entrance()) || !validRise(site.kind(), top - c.getY()))
            throw new IllegalArgumentException("Invalid realm entrance " + site.entrance());
        return new BoundingBox(c.getX() - 28, c.getY() - (site.kind() == 1 ? 3 : 6), c.getZ() - 28,
                c.getX() + 28, top + 6, c.getZ() + 28);
    }

    private static boolean validRise(int kind, int rise) {
        return kind == 1 ? rise >= 8 && rise <= 128 : rise == 8;
    }

    @Nullable static RealmSite readSite(CompoundTag tag) {
        int kind = tag.getInt("Kind"), stage = tag.getInt("Stage");
        if (kind < 1 || kind > 3 || stage < kind || stage > 3 || !tag.contains("Center", Tag.TAG_LONG)
                || !tag.contains("LayoutSeed", Tag.TAG_LONG) || !tag.contains("EntryY", Tag.TAG_INT)) return null;
        var c = BlockPos.of(tag.getLong("Center"));
        int top = tag.getInt("EntryY");
        if (!validRise(kind, top - c.getY())) return null;
        return new RealmSite(c, kind, stage, tag.getLong("LayoutSeed"), c.offset(-16, 0, -16).atY(top));
    }

    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        writeSite(tag);
    }

    void writeSite(CompoundTag tag) {
        if (carved) tag.putBoolean("Carved",true);
        if (rewardStage>0) {
            tag.putInt("LayoutVersion",1);
            tag.putInt("RewardStage",rewardStage);
        }
        tag.putLong("Center", site.center().asLong());
        tag.putInt("Kind", site.kind());
        tag.putInt("Stage", site.stage());
        tag.putLong("LayoutSeed", site.seed());
        tag.putInt("EntryY", entrance().getY());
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
        if (!(level instanceof WorldGenRegion region) || region.getLevel().dimension() != site.dimension()
                || !region.getCenter().equals(pos)) return;
        var clip = slice(requested, pos);
        if (clip == null || !level.ensureCanWrite(new BlockPos(clip.minX(), clip.minY(), clip.minZ()))
                || !level.ensureCanWrite(new BlockPos(clip.maxX(), clip.maxY(), clip.maxZ()))) return;
        var chunk = region.getChunk(pos.x, pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(RealmStructure.SITE.get()) != null) return;
        RealmLayout.build(level,clip,site,rewardStage,carved);
        var tag = new CompoundTag();
        writeSite(tag);
        chunk.setData(RealmStructure.SITE.get(), tag);
    }
}
