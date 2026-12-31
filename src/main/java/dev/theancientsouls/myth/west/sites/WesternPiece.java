package dev.theancientsouls.myth.west.sites;

import dev.theancientsouls.equipment.Equipment;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.neoforge.event.EventHooks;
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


final class WesternPiece extends StructurePiece {
    final WesternSite site;

    WesternPiece(WesternSite site) {
        super(WesternSites.PIECE.get(),0,site.bounds());
        this.site=site;
    }

    WesternPiece(StructurePieceSerializationContext context,CompoundTag tag) {
        super(WesternSites.PIECE.get(),tag);
        site=WesternSite.read(tag);
        if (site==null || !site.bounds().equals(boundingBox)) throw new IllegalArgumentException("Invalid western domain");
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
                || region.getLevel().dimension()!=(site.id().equals("cerberus")?Level.NETHER:Level.OVERWORLD)) return;
        var clip=slice(requested,pos);
        if (clip==null || !level.ensureCanWrite(new BlockPos(clip.minX(),clip.minY(),clip.minZ()))
                || !level.ensureCanWrite(new BlockPos(clip.maxX(),clip.maxY(),clip.maxZ()))) return;
        var chunk=region.getChunk(pos.x,pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(WesternSites.SITE.get())!=null) return;
        // Individual columns preserve pre-existing block entities; a deep spawner never suppresses an entire slice.
        new WesternPlan(site).draw(clip,new Writer(level,site));
        chunk.setData(WesternSites.SITE.get(),site.write(new CompoundTag()));
    }

    record Writer(WorldGenLevel level,WesternSite site) implements WesternPlan.Sink {
        @Override public void put(BlockPos pos,Block block) {
            var old=level.getBlockState(pos);
            if (old.is(block) || old.hasBlockEntity() && !old.is(Blocks.BEE_NEST) || old.is(Blocks.BEDROCK)) return;
            level.setBlock(pos,block.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }

        @Override public void store(BlockPos pos,boolean workshop) {
            if (level.getBlockEntity(pos)!=null) return;
            put(pos,Blocks.BARREL);
            if (!(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) return;
            var random=RandomSource.create(site.seed()^pos.asLong());
            var prize=switch(site.id()) {
                case "cyclops" -> Items.RAW_IRON;
                case "medusa" -> Items.LAPIS_LAZULI;
                case "minotaur" -> Items.LEATHER;
                case "kraken" -> Items.PRISMARINE_CRYSTALS;
                default -> Items.NETHER_WART;
            };
            barrel.setItem(0,new ItemStack(prize,2+random.nextInt(4)));
            barrel.setItem(1,workshop?Equipment.guard(site.stage()>=3?"steel":"iron"):
                    new ItemStack(Items.GOLD_INGOT,1+random.nextInt(2)));
            barrel.setItem(2,new ItemStack(Items.STRING,2+site.stage()));
            barrel.setChanged();
        }

        @Override public void escort(BlockPos pos) {
            Mob mob=switch(site.id()) {
                case "kraken" -> EntityType.DROWNED.create(level.getLevel());
                case "cerberus" -> EntityType.MAGMA_CUBE.create(level.getLevel());
                default -> EntityType.HUSK.create(level.getLevel());
            };
            if (mob==null) return;
            mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,null);
            if (mob.isSpawnCancelled()) return;
            if (mob instanceof net.minecraft.world.entity.monster.Slime slime) slime.setSize(2,true);
            if (mob instanceof net.minecraft.world.entity.monster.Zombie zombie) zombie.setBaby(false);
            for (var slot:EquipmentSlot.values()) mob.setItemSlot(slot,ItemStack.EMPTY);
            mob.setPersistenceRequired();
            mob.setCanPickUpLoot(false);
            level.addFreshEntityWithPassengers(mob);
        }
    }
}
