package dev.theancientsouls.curse.tomb;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.curse.host.CursedHost;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;


final class CryptPiece extends StructurePiece {
    final CryptSite site;

    CryptPiece(CryptSite site) {
        super(CursedTombs.PIECE.get(),0,site.bounds());
        this.site=site;
    }

    CryptPiece(StructurePieceSerializationContext context,CompoundTag tag) {
        super(CursedTombs.PIECE.get(),tag);
        site=CryptSite.read(tag);
        if (site==null || !site.bounds().equals(boundingBox)) throw new IllegalArgumentException("Invalid crypt");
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
                || region.getLevel().dimension()!=(site.royal()?Level.NETHER:Level.OVERWORLD)) return;
        var clip=slice(requested,pos);
        if (clip==null || !level.ensureCanWrite(new BlockPos(clip.minX(),clip.minY(),clip.minZ()))
                || !level.ensureCanWrite(new BlockPos(clip.maxX(),clip.maxY(),clip.maxZ()))) return;
        var chunk=region.getChunk(pos.x,pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(CursedTombs.SITE.get())!=null) return;
        // The footprint is sparse. Never suppress a whole vault for a distant chest or a deep spawner.
        new CryptPlan(site).draw(clip,new Writer(level,site));
        chunk.setData(CursedTombs.SITE.get(),site.write(new CompoundTag()));
    }

    record Writer(WorldGenLevel level,CryptSite site) implements CryptPlan.Sink {
        @Override public void put(BlockPos pos,BlockState state) {
            var old=level.getBlockState(pos);
            if (old==state || old.hasBlockEntity() && !old.is(Blocks.BEE_NEST) || old.is(Blocks.BEDROCK)) return;
            level.setBlock(pos,state,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
        }

        @Override public void stock(BlockPos pos,int role) {
            if (level.getBlockEntity(pos)!=null) return;
            put(pos,Blocks.BARREL.defaultBlockState());
            if (!(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) return;
            // Roll now, never on opening the container or revisiting the structure.
            var random=RandomSource.create(site.seed()^pos.asLong());
            var prize=switch(role) {
                case 0 -> Equipment.guard(site.stage()>=3?"steel":"iron");
                case 1 -> new ItemStack(Items.BOOK,1+random.nextInt(3));
                default -> new ItemStack(Items.GOLD_INGOT,1+random.nextInt(2));
            };
            barrel.setItem(0,prize);
            var relic=switch(site.kind()) {
                case CryptSite.BLOOD -> Items.REDSTONE;
                case CryptSite.HAUNTED -> Items.IRON_NUGGET;
                case CryptSite.MOON -> Items.AMETHYST_SHARD;
                default -> Items.GHAST_TEAR;
            };
            barrel.setItem(1,new ItemStack(relic,site.royal()?1:2+random.nextInt(5)));
            barrel.setItem(2,new ItemStack(Items.TORCH,3+site.stage()+random.nextInt(3)));
            barrel.setChanged();
        }

        @Override public void guard(BlockPos pos,boolean archer) {
            Mob guard;
            if (site.royal()) {
                guard=archer?EntityType.SKELETON.create(level.getLevel()):EntityType.HUSK.create(level.getLevel());
                if (guard==null) return;
                guard.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
                EventHooks.finalizeMobSpawn(guard,level,level.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,null);
                if (guard.isSpawnCancelled()) return;
                for (var slot:EquipmentSlot.values()) guard.setItemSlot(slot,ItemStack.EMPTY);
                if (archer) {
                    var bow=Equipment.assemble(dev.theancientsouls.equipment.Fittings.core("bow"),
                            new ItemStack(Items.STICK),new ItemStack(Items.STRING));
                    guard.setItemSlot(EquipmentSlot.MAINHAND,bow);
                    guard.setDropChance(EquipmentSlot.MAINHAND,0);
                }
            } else guard=CursedHost.create(level,pos,site.guard());
            if (guard==null) return;
            guard.setPersistenceRequired();
            guard.setCanPickUpLoot(false);
            level.addFreshEntityWithPassengers(guard);
        }
    }
}
