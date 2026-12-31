package dev.theancientsouls.adventure.frontier;

import dev.theancientsouls.adventure.cache.CachePlacement;
import dev.theancientsouls.curse.host.CursedHost;
import dev.theancientsouls.ecology.Cairnguard;
import dev.theancientsouls.ecology.RockBeast;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.Vindicator;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.event.EventHooks;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The generating chunk owns its posts and unopened chests. No visit or load callback creates either. */
public final class FrontierEncounter {
    private static final List<String> TREASURES=List.of("span","belfry","loom","tide","signal","labyrinth");

    private FrontierEncounter() {}

    private static boolean local(WorldGenLevel world,BlockPos pos) {
        return (!(world instanceof WorldGenRegion region) || region.getCenter().equals(new ChunkPos(pos)))
                && !world.isOutsideBuildHeight(pos) && world.ensureCanWrite(pos);
    }

    static ResourceKey<LootTable> table(FrontierSite site,int index) {
        String id=switch(index) {
            case 0 -> "supplies";
            case 1 -> site.stage()>=2 ? "stock" : "cache";
            case 2 -> TREASURES.get(site.kind());
            default -> throw new IllegalArgumentException("Unknown frontier chest "+index);
        };
        return ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.fromNamespaceAndPath(MOD_ID,"chests/frontier/"+id));
    }

    public static void loot(WorldGenLevel world,FrontierSite site,BlockPos pos,int index) {
        if (!local(world,pos) || !world.isEmptyBlock(pos) || !world.isEmptyBlock(pos.above())) return;
        var block=Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,Direction.SOUTH);
        if (!world.setBlock(pos,block,Block.UPDATE_CLIENTS) || !(world.getBlockEntity(pos) instanceof ChestBlockEntity chest)) return;
        chest.setLootTable(table(site,index),CachePlacement.seed(site.seed()^pos.asLong()));
        chest.setChanged();
    }

    // Entrance, lookout, optional flank, inner guard, optional reserve and commander.
    private static EntityType<? extends Mob> type(int kind,int index) {
        return switch(kind) {
            case 0 -> index==1 || index==2 ? EntityType.PILLAGER : EntityType.VINDICATOR;
            case 1 -> switch(index) {
                case 1 -> EntityType.SKELETON;
                case 2 -> EntityType.STRAY;
                case 3 -> CursedHost.Kind.FERAL_WOLF.type();
                case 5 -> CursedHost.Kind.BOUND_ARMOR.type();
                default -> CursedHost.Kind.BLOOD_THRALL.type();
            };
            case 2 -> switch(index) {
                case 1,2 -> EntityType.BOGGED;
                case 3 -> EntityType.CAVE_SPIDER;
                default -> EntityType.SPIDER;
            };
            case 3 -> switch(index) {
                case 1 -> EntityType.STRAY;
                case 2 -> EntityType.SKELETON;
                case 5 -> EntityType.WITCH;
                default -> EntityType.DROWNED;
            };
            case 4 -> index==5 ? Cairnguard.TYPE.get() : index==2 ? EntityType.STRAY : EntityType.SKELETON;
            case 5 -> index==5 || index==4 ? RockBeast.TYPE.get() : index==3 ? EntityType.SPIDER : EntityType.SKELETON;
            default -> throw new IllegalArgumentException("Unknown frontier kind "+kind);
        };
    }

    public static void guard(WorldGenLevel world,FrontierSite site,BlockPos pos,int index) {
        // Stored stages are zero-based. The flank opens at II, the reserve at IV.
        if (index<0 || index>5 || index==2 && site.stage()<1 || index==4 && site.stage()<3
                || world.getDifficulty()==Difficulty.PEACEFUL || !local(world,pos)
                || !world.isEmptyBlock(pos) || !world.isEmptyBlock(pos.above())) return;
        var mob=type(site.kind(),index).create(world.getLevel());
        if (mob==null) return;
        // Keep identity independent of which neighbouring chunks completed first.
        String id=FrontierWatch.POST+"/"+site.seed()+"/"+site.center().asLong()+"/"+site.kind()+"/"+index;
        mob.setUUID(UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)));
        mob.moveTo(pos.getBottomCenter(),0,0);
        mob.getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        EventHooks.finalizeMobSpawn(mob,world,world.getCurrentDifficultyAt(pos),MobSpawnType.STRUCTURE,
                mob instanceof Zombie ? new Zombie.ZombieGroupData(false,false)
                : mob instanceof Spider ? new Spider.SpiderEffectsGroupData() : null);
        if (mob.isSpawnCancelled()) return;
        // A random spider jockey would bypass the garrison count and the equipment policy.
        mob.ejectPassengers();
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        if (mob instanceof Raider raider) {
            raider.setCanJoinRaid(false);
            raider.setPatrolLeader(false);
        }
        if (mob instanceof Zombie zombie) {
            zombie.setCanBreakDoors(false);
            var leader=ResourceLocation.withDefaultNamespace("leader_zombie_bonus");
            zombie.getAttribute(Attributes.MAX_HEALTH).removeModifier(leader);
            var reinforcements=zombie.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE);
            reinforcements.removeModifier(leader);
            reinforcements.setBaseValue(0);
        }
        if (mob instanceof CursedHost) CursedHost.setHome(mob,pos);
        if (index==5) {
            mob.setCustomName(Component.translatable("frontier."+MOD_ID+".chief."+site.kind()));
            if (mob instanceof Spider) {
                mob.getAttribute(Attributes.SCALE).setBaseValue(1.35);
                mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(28);
                mob.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(4);
            }
        }
        equip(mob,site,index);
        mob.setHealth(mob.getMaxHealth());
        mob.addTag(FrontierWatch.POST);
        mob.getPersistentData().putLong(FrontierWatch.POST,pos.asLong());
        world.addFreshEntity(mob);
    }

    private static ItemStack kit(String core) {
        return Equipment.assemble(Fittings.core(core),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
    }

    // Protochunk arrivals skip fresh-spawn gear conversion. Issue legal parts before the first save.
    private static void equip(Mob mob,FrontierSite site,int index) {
        for (var slot:EquipmentSlot.values()) {
            if (slot==EquipmentSlot.BODY) continue;
            if (!(mob instanceof Cairnguard && slot.getType()==EquipmentSlot.Type.HAND))
                mob.setItemSlot(slot,ItemStack.EMPTY);
            mob.setDropChance(slot,0);
        }
        if (mob instanceof AbstractSkeleton || mob instanceof Zombie) {
            var hood=kit("leather_helmet");
            hood.set(DataComponents.UNBREAKABLE,new Unbreakable(false));
            mob.setItemSlot(EquipmentSlot.HEAD,hood);
        }
        String metal=site.stage()>=2 ? "bronze" : "copper";
        if (mob instanceof Vindicator) {
            mob.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(1);
            mob.setItemSlot(EquipmentSlot.MAINHAND,Equipment.create(index==5 ? "axe" : "dagger",metal));
        } else if (mob.getType()==EntityType.PILLAGER) {
            mob.setItemSlot(EquipmentSlot.MAINHAND,kit("crossbow"));
        } else if (mob instanceof AbstractSkeleton && !(mob instanceof Cairnguard)) {
            mob.setItemSlot(EquipmentSlot.MAINHAND,index==1 || index==2 ? kit("bow")
                    : Equipment.create(site.kind()==5 ? "pickaxe" : "spear",metal));
        } else if (mob instanceof Zombie && index==3) {
            mob.setItemSlot(EquipmentSlot.MAINHAND,Equipment.create("spear",metal));
        }
    }
}
