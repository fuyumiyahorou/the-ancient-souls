package dev.theancientsouls.infernal.fortress;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.equipment.GearPolicy;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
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
import net.neoforged.neoforge.event.EventHooks;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

final class FortressPiece extends StructurePiece {
    final FortressSite site;

    FortressPiece(FortressSite site) {
        super(InfernalFortress.PIECE.get(),0,site.bounds());
        this.site=site;
    }

    FortressPiece(StructurePieceSerializationContext context,CompoundTag tag) {
        super(InfernalFortress.PIECE.get(),tag);
        site=FortressSite.read(tag);
        if (site==null || !site.bounds().equals(boundingBox)) throw new IllegalArgumentException("Invalid infernal fortress");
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
                || region.getLevel().dimension()!=Level.NETHER) return;
        var clip=slice(requested,pos);
        if (clip==null || !level.ensureCanWrite(new BlockPos(clip.minX(),clip.minY(),clip.minZ()))
                || !level.ensureCanWrite(new BlockPos(clip.maxX(),clip.maxY(),clip.maxZ()))) return;
        var chunk=region.getChunk(pos.x,pos.z);
        if (chunk.isUpgrading() || !chunk.getPersistedStatus().isBefore(ChunkStatus.FEATURES)
                || chunk.getExistingDataOrNull(InfernalFortress.SITE.get())!=null
                || !chunk.getBlockEntitiesPos().isEmpty()) return;
        new FortressPlan(site).draw(clip,new Writer(level,site));
        chunk.setData(InfernalFortress.SITE.get(),site.write(new CompoundTag()));
    }

    record Writer(WorldGenLevel level,FortressSite site) implements FortressPlan.Sink {
        // Protochunk occupants first join as loadedFromDisk. Issue modular gear now, with
        // the same recycling marker as normal joins, and never serialize disabled templates.
        static void equip(Mob mob,int stage,boolean spear) {
            for (var slot:EquipmentSlot.values())
                if (GearPolicy.disabled(mob.getItemBySlot(slot))) mob.setItemSlot(slot,ItemStack.EMPTY);
            var weapon=Equipment.create(spear?"spear":"axe",stage>=4?"steel":"iron");
            CustomData.update(DataComponents.CUSTOM_DATA,weapon,tag->{
                tag.putBoolean(MOD_ID+":spawned",true);
                tag.putFloat(MOD_ID+":part_chance",.12f);
            });
            mob.setItemSlot(EquipmentSlot.MAINHAND,weapon);
            mob.setDropChance(EquipmentSlot.MAINHAND,0);
        }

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
                case FortressPlan.ARMORY -> Equipment.guard("steel");
                case FortressPlan.MAGAZINE -> new ItemStack(Items.SPECTRAL_ARROW,5+random.nextInt(8));
                case FortressPlan.INFIRMARY -> new ItemStack(Items.NETHER_WART,3+random.nextInt(4));
                default -> new ItemStack(Items.IRON_INGOT,2+random.nextInt(4));
            };
            barrel.setItem(0,prize);
            barrel.setItem(1,new ItemStack(Items.GOLD_NUGGET,site.stage()+random.nextInt(4)));
            barrel.setItem(2,new ItemStack(random.nextBoolean()?Items.LEATHER:Items.STRING,2+random.nextInt(3)));
            if (role==FortressPlan.ARMORY) barrel.setItem(3,Materials.FROST_FLUX.toStack(site.stage()>=4?2:1));
            barrel.setChanged();
        }

        @Override public void soldier(BlockPos pos,boolean blaze) {
            Mob mob=blaze?EntityType.BLAZE.create(level.getLevel()):EntityType.WITHER_SKELETON.create(level.getLevel());
            if (mob==null) return;
            mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,null);
            if (mob.isSpawnCancelled()) return;
            mob.setPersistenceRequired();
            mob.getPersistentData().putBoolean(MOD_ID+":legion",true);
            mob.setCanPickUpLoot(false);
            if (!blaze) equip(mob,site.stage(),Math.floorMod(pos.getZ()-site.center().getZ(),27)==2);
            mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue((blaze?20:26)+site.stage()*2);
            mob.setHealth(mob.getMaxHealth());
            // The protochunk owns its garrison. No visit, tick or war event rebuilds a lost unit.
            level.addFreshEntityWithPassengers(mob);
        }
    }
}
