package dev.theancientsouls.golden.court;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.golden.trade.PiglinTrade;
import dev.theancientsouls.golden.trade.PiglinTrade.Role;
import dev.theancientsouls.golden.tribe.Garrison;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.neoforged.neoforge.event.EventHooks;

/** Only called for this worker's centre chunk. Guards and sealed barrels are written exactly once. */
record CourtWorld(WorldGenLevel level) implements CourtLayout.Sink {
    @Override public void block(BlockPos pos,BlockState state) {
        if (state.isAir() && level.getBlockState(pos).isAir()) return;
        level.setBlock(pos,state,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    @Override public void supplies(BlockPos pos,String district,long seed) {
        block(pos,Blocks.BARREL.defaultBlockState());
        if (level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel) {
            var id=ResourceLocation.fromNamespaceAndPath(MOD_ID,"chests/golden_court/"+district);
            var named=new ItemStack(Items.BARREL);
            named.set(DataComponents.CUSTOM_NAME,Component.translatable("court."+MOD_ID+"."+district));
            barrel.applyComponentsFromItemStack(named);
            barrel.setLootTable(ResourceKey.create(Registries.LOOT_TABLE,id),RandomSupport.mixStafford13(pos.asLong()^seed));
        }
    }

    // Stored entities skip GearPolicy's fresh join conversion. Build each legal kit before
    // serializing the protochunk, including removal of random vanilla armor from finalizeSpawn.
    private static ItemStack kit(Item original) {
        var core=GearPolicy.replacement(new ItemStack(original));
        var grip=new ItemStack(Items.STICK);
        var binding=new ItemStack(Items.STRING);
        return original==Items.GOLDEN_SWORD
                ? EquipmentTemplate.SWORD.assemble(List.of(core,grip,Equipment.guard("gold"),binding))
                : Equipment.assemble(core,grip,binding);
    }

    @Override public void station(BlockPos pos,Role role,boolean ranged,float yaw) {
        boolean royal=role==Role.ROYAL;
        Mob mob=royal ? EntityType.PIGLIN_BRUTE.create(level.getLevel()) : EntityType.PIGLIN.create(level.getLevel());
        if (mob==null) return;
        mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,yaw,0);
        EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,null);
        if (mob.isSpawnCancelled()) return;
        if (mob instanceof Piglin piglin) {
            piglin.setBaby(false);
            PiglinTrade.assign(piglin,role,0);
            Garrison.post(piglin,pos);
        }
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        mob.setCustomName(Component.translatable("court."+MOD_ID+(royal ? ".guard" :
                role==Role.COURT ? ".merchant" : ".watch")));
        for (var slot:EquipmentSlot.values()) {
            if (slot==EquipmentSlot.BODY) continue;
            mob.setItemSlot(slot,switch(slot) {
                case MAINHAND -> role==Role.COURT ? new ItemStack(Items.GOLD_INGOT) :
                        kit(royal ? Items.GOLDEN_AXE : ranged ? Items.CROSSBOW : Items.GOLDEN_SWORD);
                case HEAD -> kit(Items.GOLDEN_HELMET);
                case CHEST -> royal ? kit(Items.GOLDEN_CHESTPLATE) : ItemStack.EMPTY;
                default -> ItemStack.EMPTY;
            });
            mob.setDropChance(slot,0);
        }
        level.addFreshEntityWithPassengers(mob);
    }
}
