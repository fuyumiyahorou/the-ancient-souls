package dev.theancientsouls.illager.city;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.illager.army.IllagerArmy;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;


final class CityPiece extends StructurePiece {
    final CitySite site;

    CityPiece(CitySite site) {
        super(IllagerCity.PIECE.get(),0,site.bounds());
        this.site=site;
    }

    CityPiece(StructurePieceSerializationContext context,CompoundTag tag) {
        super(IllagerCity.PIECE.get(),tag);
        site=CitySite.read(tag);
        if (site==null || !site.bounds().equals(boundingBox)) throw new IllegalArgumentException("Invalid illager site");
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
                || chunk.getExistingDataOrNull(IllagerCity.SITE.get())!=null) return;
        // An unrelated deep dungeon must not suppress a surface district. Bee nests come from
        // tree decoration in this same fresh chunk and are cleared with the canopy.
        for (var at:chunk.getBlockEntitiesPos())
            if (clip.isInside(at) && !chunk.getBlockState(at).is(Blocks.BEE_NEST)) return;
        new CityPlan(site).draw(clip,new Writer(level,site));
        chunk.setData(IllagerCity.SITE.get(),site.write(new CompoundTag()));
    }

    record Writer(WorldGenLevel level,CitySite site) implements CityPlan.Sink {
        @Override public void put(BlockPos pos,BlockState state) {
            if (state.isAir() && level.getBlockState(pos).isAir()) return;
            level.setBlock(pos,state,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }

        @Override public void stock(BlockPos pos,int role) {
            if (level.getBlockEntity(pos)!=null) return;
            put(pos,Blocks.BARREL.defaultBlockState());
            if (!(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) return;
            // Roll now, never on opening the container or revisiting the structure.
            var random=RandomSource.create(site.seed()^pos.asLong());
            var prize=switch(role) {
                case CityPlan.FORGE -> Equipment.guard(site.stage()>=3?"steel":"iron");
                case CityPlan.RANGE -> new ItemStack(Items.ARROW,8+random.nextInt(10));
                case CityPlan.KENNEL -> new ItemStack(Items.LEATHER,3+random.nextInt(4));
                case CityPlan.LIBRARY -> new ItemStack(Items.LAPIS_LAZULI,4+random.nextInt(5));
                default -> new ItemStack(Items.IRON_INGOT,1+random.nextInt(3));
            };
            barrel.setItem(0,prize);
            barrel.setItem(1,new ItemStack(Items.BREAD,1+random.nextInt(3)));
            if (site.kind()>CitySite.POST) barrel.setItem(2,new ItemStack(Items.EMERALD,1+random.nextInt(site.stage())));
            barrel.setChanged();
        }

        @Override public void guard(BlockPos pos,IllagerArmy.Unit unit) {
            var mob=IllagerArmy.create(level,pos,unit);
            if (mob==null) return;
            CityGarrison.assign(mob,pos);
            level.addFreshEntityWithPassengers(mob);
        }
    }
}
