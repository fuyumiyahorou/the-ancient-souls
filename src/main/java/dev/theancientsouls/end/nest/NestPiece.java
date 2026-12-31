package dev.theancientsouls.end.nest;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/** A shallow bowl of scoured end stone surrounded by hooked, fractured obsidian spires. */
final class NestPiece extends StructurePiece {
    final BlockPos center;
    final boolean ancient;

    private static BoundingBox bounds(BlockPos pos,boolean ancient) {
        int r=ancient?16:10;
        return BoundingBox.fromCorners(pos.offset(-r,-9,-r),pos.offset(r,15,r));
    }

    NestPiece(BlockPos center,boolean ancient) {
        super(VoidNests.PIECE.get(),0,bounds(center,ancient));
        this.center=center.immutable();
        this.ancient=ancient;
    }
    NestPiece(StructurePieceSerializationContext ctx,CompoundTag tag) {
        super(VoidNests.PIECE.get(),tag);
        center=BlockPos.of(tag.getLong("Roost"));
        ancient=tag.getBoolean("Ancient");
        if (!VoidNests.outer(center) || !bounds(center,ancient).equals(boundingBox))
            throw new IllegalArgumentException("Corrupt void nest bounds");
    }
    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext ctx,CompoundTag tag) {
        tag.putLong("Roost",center.asLong());
        tag.putBoolean("Ancient",ancient);
    }

    @Override public void postProcess(WorldGenLevel level,StructureManager manager,ChunkGenerator gen,
                                      RandomSource random,BoundingBox box,ChunkPos chunkPos,BlockPos original) {
        if (!(level instanceof WorldGenRegion region) || !region.getCenter().equals(chunkPos)
                || region.getLevel().dimension()!=Level.END || !VoidNests.outer(center)) return;
        var chunk=region.getChunk(chunkPos.x,chunkPos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(VoidNests.SITE.get())!=null) return;
        int x0=Math.max(Math.max(box.minX(),boundingBox.minX()),chunkPos.getMinBlockX());
        int x1=Math.min(Math.min(box.maxX(),boundingBox.maxX()),chunkPos.getMaxBlockX());
        int z0=Math.max(Math.max(box.minZ(),boundingBox.minZ()),chunkPos.getMinBlockZ());
        int z1=Math.min(Math.min(box.maxZ(),boundingBox.maxZ()),chunkPos.getMaxBlockZ());
        if (x0>x1 || z0>z1 || box.minY()>boundingBox.minY() || box.maxY()<boundingBox.maxY()
                || !level.ensureCanWrite(new BlockPos(x0,center.getY(),z0))
                || !level.ensureCanWrite(new BlockPos(x1,center.getY(),z1))) return;
        for (var at:chunk.getBlockEntitiesPos()) if (boundingBox.isInside(at)) return;
        carve(level,x0,x1,z0,z1);
        var marker=new CompoundTag();
        marker.putLong("Roost",center.asLong());
        marker.putBoolean("Ancient",ancient);
        chunk.setData(VoidNests.SITE.get(),marker);
    }

    void carve(WorldGenLevel level,int x0,int x1,int z0,int z1) {
        int radius=ancient?16:10;
        long seed=level.getSeed()^center.asLong();
        for (int x=x0;x<=x1;x++) for (int z=z0;z<=z1;z++) {
            int dx=x-center.getX(),dz=z-center.getZ();
            double distance=Math.sqrt(dx*dx+dz*dz);
            if (distance>radius+.4) continue;
            long hash=net.minecraft.world.level.levelgen.RandomSupport.mixStafford13(seed^BlockPos.asLong(dx,0,dz));
            int axis=Math.min(Math.abs(dx),Math.abs(dz));
            // Four broad breaks in the rim lead to the unobstructed landing. Crystals
            // grow on the inner ledges. The larger nest has two tiers of broken teeth.
            double angle=Math.atan2(dz,dx);
            int count=ancient?12:8;
            double sector=(angle/(Math.PI*2))*count+.5;
            int tooth=Math.floorMod((int)Math.floor(sector+.5),count);
            int height=(ancient?11:7)+Math.floorMod(seed+tooth*3L,ancient?5:4);
            double arc=Math.abs(sector-Math.floor(sector+.5))*2*Math.PI*distance/count;
            int top=axis<2?-1:Math.clamp((int)Math.floor((distance-radius*.62)*.68),-1,3);
            boolean geode=top>=0 && distance<radius-2 && arc>1.7 && (hash&3)==0;
            boolean facet=distance<radius*.58 && Math.abs(distance-(ancient?6:4))<.48;
            for (int y=-9;y<=15;y++) {
                var pos=center.offset(dx,y,dz);
                var existing=level.getBlockState(pos);
                if (y<-1 && !existing.isAir() && !existing.is(Blocks.CHORUS_PLANT) && !existing.is(Blocks.CHORUS_FLOWER)) continue;
                Block state;
                if (y>top) {
                    // The upper third hooks back towards the bowl. Keep the tapered tip
                    // narrow but continuous at the grid's diagonal and cardinal edges.
                    double t=(double)y/height;
                    double spine=radius-1.55-Math.max(0,t-.52)*(ancient?7:5);
                    double width=2.3-1.48*t;
                    if (axis>=2 && y<=height && arc<=width && Math.abs(distance-spine)<=width) {
                        state=y>=height-1 || arc<.65 && y%4==0 ? Blocks.CRYING_OBSIDIAN : Blocks.OBSIDIAN;
                    } else if (geode && y==top+1) state=Blocks.AMETHYST_BLOCK;
                    else if (geode && y==top+2 && (hash&4)==0) state=Blocks.AMETHYST_CLUSTER;
                    else state=Blocks.AIR;
                }
                else if (y<top-2 && y<0) state=Blocks.END_STONE;
                else if (distance<2) state=ancient ? Blocks.CRYING_OBSIDIAN : Blocks.OBSIDIAN;
                else if (facet) state=axis==0?Blocks.SEA_LANTERN:Blocks.AMETHYST_BLOCK;
                else if (top>=0 && distance>radius-3 && arc<2.3) state=Blocks.OBSIDIAN;
                else if (axis==1 || top>=0 || (hash&7)==0) state=(hash&4)==0 ? Blocks.PURPUR_BLOCK : Blocks.PURPUR_PILLAR;
                else state=(hash&1)==0 ? Blocks.END_STONE : Blocks.END_STONE_BRICKS;
                // Short paired lights frame each opening without narrowing the landing strip.
                if (axis==2 && Math.max(Math.abs(dx),Math.abs(dz))==radius-1 && y>=0 && y<=2)
                    state=y==2?Blocks.SEA_LANTERN:Blocks.PURPUR_PILLAR;
                if (!existing.is(state)) level.setBlock(pos,state.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }
}
