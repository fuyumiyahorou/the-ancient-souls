package dev.theancientsouls.abyss.city;

import dev.theancientsouls.equipment.Equipment;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.StairBlock;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;


final class ArchivePiece extends StructurePiece {
    final ArchiveSite site;

    ArchivePiece(ArchiveSite site) {
        super(AncientCities.ARCHIVE.get(),0,site.bounds());
        this.site=site;
    }

    ArchivePiece(StructurePieceSerializationContext context,CompoundTag tag) {
        super(AncientCities.ARCHIVE.get(),tag);
        site=ArchiveSite.read(tag);
        if (site==null || !site.bounds().equals(boundingBox)) throw new IllegalArgumentException("Invalid city archive");
    }

    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context,CompoundTag tag) {
        site.write(tag);
    }

    @Nullable BoundingBox slice(BoundingBox box,ChunkPos pos) {
        int x0=Math.max(pos.getMinBlockX(),Math.max(box.minX(),boundingBox.minX()));
        int x1=Math.min(pos.getMaxBlockX(),Math.min(box.maxX(),boundingBox.maxX()));
        int z0=Math.max(pos.getMinBlockZ(),Math.max(box.minZ(),boundingBox.minZ()));
        int z1=Math.min(pos.getMaxBlockZ(),Math.min(box.maxZ(),boundingBox.maxZ()));
        if (x1<x0 || z1<z0 || box.minY()>boundingBox.minY() || box.maxY()<boundingBox.maxY()) return null;
        return new BoundingBox(x0,boundingBox.minY(),z0,x1,boundingBox.maxY(),z1);
    }

    @Override public void postProcess(WorldGenLevel level,StructureManager manager,ChunkGenerator generator,
            RandomSource random,BoundingBox requested,ChunkPos pos,BlockPos origin) {
        if (!(level instanceof WorldGenRegion region) || !region.getCenter().equals(pos)
                || region.getLevel().dimension()!=Level.OVERWORLD) return;
        var clip=slice(requested,pos);
        if (clip==null || !level.ensureCanWrite(new BlockPos(clip.minX(),clip.minY(),clip.minZ()))
                || !level.ensureCanWrite(new BlockPos(clip.maxX(),clip.maxY(),clip.maxZ()))) return;
        var chunk=region.getChunk(pos.x,pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(AncientCities.SITE.get())!=null) return;
        new ArchivePlan(site).draw(clip,new Writer(level,site));
        chunk.setData(AncientCities.SITE.get(),site.write(new CompoundTag()));
    }

    record Writer(WorldGenLevel level,ArchiveSite site) implements ArchivePlan.Sink {
        @Override public void put(BlockPos pos,Block block) {
            var old=level.getBlockState(pos);
            if (pos.getY()==site.anchor().getY()-1 && !old.isAir()) return;
            if (old.is(block) || old.hasBlockEntity() || old.is(Blocks.BEDROCK) || old.is(Blocks.REINFORCED_DEEPSLATE)) return;
            var state=block.defaultBlockState();
            if (block==Blocks.SCULK_SHRIEKER) state=state.setValue(SculkShriekerBlock.CAN_SUMMON,true);
            if (block==Blocks.DEEPSLATE_TILE_STAIRS)
                state=state.setValue(StairBlock.FACING,site.front().getOpposite());
            level.setBlock(pos,state,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }

        @Override public void store(BlockPos pos,int chapter) {
            if (level.getBlockEntity(pos)!=null) return;
            put(pos,Blocks.BARREL);
            if (!(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) return;
            var random=RandomSource.create(site.seed()^pos.asLong());
            barrel.setItem(0,Chronicles.book(site,chapter));
            barrel.setItem(1,switch(chapter) {
                case 0 -> Equipment.guard("steel");
                case 1 -> new ItemStack(Items.ECHO_SHARD);
                case 2 -> new ItemStack(Items.AMETHYST_SHARD,2+random.nextInt(3));
                default -> new ItemStack(Items.GRAY_WOOL,4+random.nextInt(5));
            });
            barrel.setItem(2,new ItemStack(random.nextBoolean()?Items.IRON_INGOT:Items.LEATHER,1+random.nextInt(3)));
            barrel.setChanged();
        }
    }
}
