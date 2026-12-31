package dev.theancientsouls.end.city;

import dev.theancientsouls.end.army.EndLegion;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.levelgen.Heightmap;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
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


final class PalacePiece extends StructurePiece {
    final PalaceSite site;

    PalacePiece(PalaceSite site) {
        super(EndPalace.PIECE.get(),0,site.bounds());
        this.site=site;
    }

    PalacePiece(StructurePieceSerializationContext context,CompoundTag tag) {
        super(EndPalace.PIECE.get(),tag);
        site=PalaceSite.read(tag);
        if (site==null || !site.bounds().equals(boundingBox)) throw new IllegalArgumentException("Invalid End district");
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
                || region.getLevel().dimension()!=Level.END) return;
        var clip=slice(requested,pos);
        if (clip==null || !level.ensureCanWrite(new BlockPos(clip.minX(),clip.minY(),clip.minZ()))
                || !level.ensureCanWrite(new BlockPos(clip.maxX(),clip.maxY(),clip.maxZ()))) return;
        var chunk=region.getChunk(pos.x,pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(EndPalace.SITE.get())!=null) return;
        new PalacePlan(site).draw(clip,new Writer(level,site));
        chunk.setData(EndPalace.SITE.get(),site.write(new CompoundTag()));
    }

    record Writer(WorldGenLevel level,PalaceSite site) implements PalacePlan.Sink {
        @Override public void put(BlockPos pos,Block block) {
            var old=level.getBlockState(pos);
            if (old.is(block) || old.hasBlockEntity() || old.is(Blocks.BEDROCK)) return;
            level.setBlock(pos,block.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }

        @Override public void store(BlockPos pos,int bay) {
            if (level.getBlockEntity(pos)!=null) return;
            put(pos,Blocks.BARREL);
            if (!(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) return;
            var rng=RandomSource.create(site.seed()^pos.asLong());
            ItemStack cargo=switch(bay) {
                case 0 -> new ItemStack(Items.PAPER,2+rng.nextInt(3));
                case 1 -> new ItemStack(Items.COMPASS);
                case 2 -> new ItemStack(Items.IRON_INGOT,2+rng.nextInt(3));
                case 3 -> new ItemStack(Items.SPECTRAL_ARROW,4+rng.nextInt(4));
                case 4 -> new ItemStack(Items.STRING,2+rng.nextInt(4));
                default -> new ItemStack(Items.AMETHYST_SHARD,2+rng.nextInt(3));
            };
            barrel.setItem(0,cargo);
            barrel.setItem(1,new ItemStack(Items.POPPED_CHORUS_FRUIT,1+rng.nextInt(2+site.stage())));
            if (bay==0 || bay>=4) barrel.setItem(2,chronicle(bay));
            barrel.setChanged();
        }

        @Override public void guard(BlockPos pos,boolean construct) {
            if (site.kind()==PalaceSite.CITY) {
                int height=level.getHeight(Heightmap.Types.WORLD_SURFACE_WG,pos.getX(),pos.getZ());
                if (height<pos.getY()-5 || height>pos.getY()+11) return;
                pos=pos.atY(height);
            }
            if (!level.getBlockState(pos.below()).isSolid() || !level.getBlockState(pos).isAir()
                    || !level.getBlockState(pos.above()).isAir() || !level.getBlockState(pos.above(2)).isAir()) return;
            var mob=EndLegion.create(level,pos,construct?"end_construct":"end_soldier");
            if (mob!=null) level.addFreshEntityWithPassengers(mob);
        }
    }

    static ItemStack chronicle(int bay) {
        String route=bay==0?"palace":bay==4?"harbor":"settlement";
        String key="book."+MOD_ID+".fleet.";
        var book=new ItemStack(Items.WRITTEN_BOOK);
        var pages=List.of(Filterable.<Component>passThrough(Component.translatable(key+route+".entry")),
                Filterable.<Component>passThrough(Component.translatable(key+(bay==5?"exodus":"oath"))),
                Filterable.<Component>passThrough(Component.translatable(key+route+".end")));
        book.set(DataComponents.WRITTEN_BOOK_CONTENT,new WrittenBookContent(Filterable.passThrough("VII / "+(bay+1)),
                "VII",2,pages,true));
        book.set(DataComponents.ITEM_NAME,Component.translatable(key+route));
        return book;
    }
}
