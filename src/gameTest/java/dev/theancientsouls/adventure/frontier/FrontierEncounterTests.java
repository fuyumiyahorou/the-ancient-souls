package dev.theancientsouls.adventure.frontier;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.Trauma;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FrontierEncounterTests {
    @GameTest(template="site",batch="frontier_posts")
    public static void guardsByStageAndRole(GameTestHelper t) {
        var level=t.getLevel();
        var center=t.absolutePos(new BlockPos(8,5,8));
        Set<UUID> ids=new HashSet<>();
        Set<EntityType<?>> captains=new HashSet<>();
        for (int kind=0;kind<6;kind++) for (int stage:new int[]{0,1,2,3,5}) {
            var site=new FrontierSite(center,kind,stage,37L+stage);
            for (int i=0;i<6;i++) {
                var pos=center.offset((i%3-1)*4,0,i<3 ? -2 : 2);
                level.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),2);
                FrontierEncounter.guard(level,site,pos,i);
                var guards=level.getEntitiesOfClass(Mob.class,new AABB(pos),m->m.getTags().contains(FrontierWatch.POST));
                String label="kind "+kind+" stage "+stage+" post "+i;
                boolean present=i==2 ? stage>=1 : i!=4 || stage>=3;
                t.assertTrue(guards.size()==(present ? 1 : 0),"wrong count "+label);
                if (!present) continue;
                var guard=guards.getFirst();
                try {
                    t.assertTrue(ids.add(guard.getUUID()) && guard.getRestrictCenter().equals(pos)
                            && guard.isPersistenceRequired() && !guard.canPickUpLoot() && !guard.isVehicle(),"unstable "+label);
                    if (i==5) {
                        captains.add(guard.getType());
                        t.assertTrue(guard.hasCustomName(),"unnamed captain "+label);
                    }
                    if (i==1 || i==2)
                        t.assertTrue(guard.getMainHandItem().getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem
                                && !Equipment.broken(guard.getMainHandItem()),"missing ranged weapon "+label);
                    if (guard instanceof Raider raider)
                        t.assertTrue(!raider.canJoinRaid() && !raider.isPatrolLeader(),"raid recruitment "+label);
                    if (guard instanceof AbstractSkeleton || guard instanceof Zombie) {
                        var hood=guard.getItemBySlot(EquipmentSlot.HEAD);
                        t.assertTrue(!hood.isEmpty() && !hood.isDamageableItem(),"sun cover "+label);
                    }
                    for (var slot:EquipmentSlot.values())
                        t.assertTrue(!GearPolicy.disabled(guard.getItemBySlot(slot)),"disabled equipment "+label);
                } finally { guard.discard(); }
            }
        }
        t.assertTrue(captains.size()==6,"captains share a roster");
        t.succeed();
    }

    @GameTest(template="site",batch="frontier_posts")
    public static void sentrySurvivesReload(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(8,5,8));
        level.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),2);
        FrontierEncounter.guard(level,new FrontierSite(pos,0,0,622L),pos,1);
        var guards=level.getEntitiesOfClass(Mob.class,new AABB(pos),m->m.getTags().contains(FrontierWatch.POST));
        t.assertTrue(guards.size()==1,"missing lookout");
        var original=guards.getFirst();
        var saved=original.saveWithoutId(new CompoundTag());
        original.discard();
        var copy=EntityType.PILLAGER.create(level);
        copy.load(saved);
        FrontierWatch.join(new EntityJoinLevelEvent(copy,level,true));
        t.assertTrue(copy.getUUID().equals(original.getUUID()) && copy.getRestrictCenter().equals(pos)
                && copy.isPersistenceRequired() && !copy.canJoinRaid(),"lost post on reload");
        var village=EntityType.VILLAGER.create(level);
        village.moveTo(pos.east(1),0,0);
        copy.setTarget(village);
        t.assertTrue(copy.getTarget()==null,"recruited against villager");
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(pos.east(15).getBottomCenter());
        copy.setTarget(player);
        t.assertTrue(copy.getTarget()==null,"left post to chase a traveller");
        player.setPos(pos.west(2).getBottomCenter());
        copy.setTarget(player);
        t.assertTrue(copy.getTarget()==player,"ignored local intruder");
        t.assertTrue(level.getEntitiesOfClass(Mob.class,new AABB(pos),m->m.getTags().contains(FrontierWatch.POST)).isEmpty(),
                "load callback respawned a sentry");
        t.succeed();
    }

    @GameTest(template="site",batch="frontier_posts")
    public static void sealedChestsAndSupplies(GameTestHelper t) {
        var level=t.getLevel();
        var center=t.absolutePos(new BlockPos(8,5,8));
        Item[] prize={Items.ARROW,Items.AMETHYST_SHARD,Materials.SINEW.get(),Items.PRISMARINE_SHARD,
                Items.COMPASS,Materials.BRONZE_INGOT.get()};
        Set<String> tables=new HashSet<>();
        for (int kind=0;kind<6;kind++) {
            var site=new FrontierSite(center,kind,kind,center.asLong());
            for (int i=0;i<3;i++) {
                var pos=center.offset((i-1)*3,0,2*kind-4);
                level.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),2);
                FrontierEncounter.loot(level,site,pos,i);
                var chest=(ChestBlockEntity)level.getBlockEntity(pos);
                t.assertTrue(chest!=null && chest.getLootTable()!=null && chest.getLootTableSeed()!=0
                        && chest.getBlockState().getValue(ChestBlock.FACING)==Direction.SOUTH,"unsealed or wrong facing");
                var key=chest.getLootTable();
                tables.add(key.location().getPath());
                var data=chest.saveWithFullMetadata(level.registryAccess());
                var restored=(ChestBlockEntity)BlockEntity.loadStatic(pos,chest.getBlockState(),data,level.registryAccess());
                level.removeBlockEntity(pos);
                level.setBlockEntity(restored);
                FrontierEncounter.loot(level,new FrontierSite(center,kind,5,0L),pos,i);
                t.assertTrue(level.getBlockEntity(pos)==restored && key.equals(restored.getLootTable())
                        && restored.getLootTableSeed()==chest.getLootTableSeed(),"cache rerolled on reload");
                restored.unpackLootTable(null);
                t.assertTrue(!restored.isEmpty() && restored.getLootTable()==null,"empty loot "+key);
                if (i==0) {
                    boolean water=false;
                    for (int slot=0;slot<restored.getContainerSize();slot++)
                        water|=BuiltInRegistries.ITEM.getKey(restored.getItem(slot).getItem()).getPath().equals("clean_water");
                    t.assertTrue(water && restored.countItem(Trauma.BANDAGE.get())==2
                            && restored.countItem(Equipment.FIELD_PATCH.get())==1,"entrance lacks water, care or repair");
                } else if (i==1) {
                    t.assertTrue((restored.countItem(Items.LAPIS_LAZULI)>0)==(kind>=2),"wrong side-room tier");
                } else t.assertTrue(restored.countItem(prize[kind])>0,"wrong themed reward "+kind);
                restored.clearContent();
                FrontierEncounter.loot(level,site,pos,i);
                t.assertTrue(level.getBlockEntity(pos)==restored && restored.getLootTable()==null && restored.isEmpty(),
                        "spent chest restocked");
            }
        }
        t.assertTrue(tables.size()==9,"missing tier or theme table");
        t.succeed();
    }
}
