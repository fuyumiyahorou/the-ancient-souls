package dev.theancientsouls.souls;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.food.MobFoodDrops;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DropAuditTests {
    // Independent contract: do not infer coverage from which tables happened to load successfully.
    private static final String TABLES="""
            barkbeetle the_ancient_souls:beetle_grub
            blood_thrall minecraft:rotten_flesh
            bound_armor minecraft:iron_nugget
            bristleboar the_ancient_souls:boar_meat
            cairnguard minecraft:bone
            chimeskate minecraft:phantom_membrane
            cinderback minecraft:magma_cream
            cockatrice the_ancient_souls:wild_fowl
            cragplume minecraft:feather
            end_construct minecraft:purpur_block
            end_soldier minecraft:popped_chorus_fruit
            feral_wolf the_ancient_souls:sinew
            frostcrown_drake minecraft:packed_ice
            gnarled_treant the_ancient_souls:plant_fiber
            grainweaver minecraft:string
            griffin minecraft:feather
            lava_dragon minecraft:blaze_powder
            magma_behemoth minecraft:magma_cream
            mosslight minecraft:string
            pegasus minecraft:leather
            redcrag_drake the_ancient_souls:redcrag_scale
            reedstinger the_ancient_souls:stinger_tail
            reef_shark minecraft:cod
            rime_lurker minecraft:snowball
            river_piranha minecraft:salmon
            rock_beast the_ancient_souls:rock_shell
            siltjaw minecraft:leather
            snarebloom the_ancient_souls:snare_bud
            star_skate minecraft:glow_ink_sac
            sunfrill the_ancient_souls:frill_meat
            sunmane the_ancient_souls:game_meat
            thornhorn the_ancient_souls:hard_horn
            thunderwing_drake minecraft:amethyst_shard
            tidecoil the_ancient_souls:sinew
            veinborer minecraft:iron_nugget
            void_dragon the_ancient_souls:drake_meat
            wild_bone_dragon minecraft:bone
            wyvern the_ancient_souls:drake_meat
            """;
    private static final String CODE="""
            ancient_void_dragon ash_chief astral_devourer blackrock_chief bloodfang_chief bone_marshal
            cataclysm_drake cerberus chimera cyclops elemental_dragon_king
            end_monarch faceless_hero forge_colossus furnace_chief furnace_priest golden_sovereign
            grave_keeper hollow_knight hydra illager_archmage illager_captain illager_general
            illager_knight illager_tamer ironwall_general jiaolong kraken last_monarch
            leviathan medusa minotaur moon_wolf oathbound_knight pale_priest
            permafrost_drake phoenix redgold_chief siegebreaker soul_fragment star_chaser
            star_weaver stone_gaoler tempest_drake tide_regent undead_king vampire_lord
            veil_ray war_king white_tiger xuanwu
            zhulong
            """;
    private static final String NO_KILL_PRIZE="""
            grave_guard war_king_mirage field_javelin soul_orb mistkirin unicorn marshal_wyrm
            abyss_vanguard abyss_cantor tamed_redcrag_drake tamed_frostcrown_drake tamed_thunderwing_drake
            """;

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MOD_ID,path); }

    @GameTest(template="empty",batch="drops53")
    public static void entityRewardRegistry(GameTestHelper t) {
        Set<String> remaining=new HashSet<>();
        for (var key:BuiltInRegistries.ENTITY_TYPE.keySet()) if (key.getNamespace().equals(MOD_ID)) remaining.add(key.getPath());
        var level=t.getLevel();
        var registries=level.getServer().reloadableRegistries();
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        for (String row:TABLES.lines().toList()) {
            String[] entry=row.split(" ");
            String name=entry[0];
            t.assertTrue(remaining.remove(name),"missing or duplicate entity: "+name);
            var type=BuiltInRegistries.ENTITY_TYPE.getOptional(id(name)).orElseThrow();
            var table=registries.getLootTable(type.getDefaultLootTable());
            t.assertTrue(table!=LootTable.EMPTY,"missing entity loot: "+name);
            var mob=(Mob)type.create(level);
            mob.setBaby(false);
            var loot = new LootParams.Builder(level)
                    .withParameter(LootContextParams.THIS_ENTITY,mob)
                    .withParameter(LootContextParams.ORIGIN,mob.position())
                    .withParameter(LootContextParams.DAMAGE_SOURCE,level.damageSources().playerAttack(player))
                    .withParameter(LootContextParams.LAST_DAMAGE_PLAYER,player)
                    .withParameter(LootContextParams.ATTACKING_ENTITY,player)
                    .withParameter(LootContextParams.DIRECT_ATTACKING_ENTITY,player)
                    .create(LootContextParamSets.ENTITY);
            var expected=BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(entry[1])).orElseThrow();
            boolean seen=false;
            for(int seed=1;seed<=96 && !seen;seed++)
                seen=table.getRandomItems(loot,seed).stream().anyMatch(stack->stack.is(expected));
            t.assertTrue(seen,"no base material: "+name+" -> "+entry[1]);
        }
        for (String name:(CODE+NO_KILL_PRIZE).trim().split("\\s+")) {
            t.assertTrue(remaining.remove(name),"missing or duplicate exempt type: "+name);
            var type=BuiltInRegistries.ENTITY_TYPE.getOptional(id(name)).orElseThrow();
            t.assertTrue(registries.getLootTable(type.getDefaultLootTable())==LootTable.EMPTY,
                    "extra table may duplicate encounter or summon: "+name);
        }
        t.assertTrue(remaining.isEmpty(),"unaudited registry entries: "+remaining);
        t.succeed();
    }

    private static Mob spawn(GameTestHelper t, String path) {
        var type=BuiltInRegistries.ENTITY_TYPE.getOptional(id(path)).orElseThrow();
        return (Mob)type.create(t.getLevel());
    }

    private static AABB area(GameTestHelper t) {
        return new AABB(t.absolutePos(new BlockPos(2,2,2))).inflate(1.8);
    }

    private static int count(GameTestHelper t, String name) {
        var expected=BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(name)).orElseThrow();
        return t.getLevel().getEntitiesOfClass(ItemEntity.class,area(t)).stream()
                .map(ItemEntity::getItem).filter(s->s.is(expected)).mapToInt(ItemStack::getCount).sum();
    }

    private static int souls(GameTestHelper t) {
        return t.getLevel().getEntitiesOfClass(SoulOrb.class,area(t)).stream()
                .mapToInt(e->e.saveWithoutId(new CompoundTag()).getInt("SoulValue")).sum();
    }

    private static void defeat(GameTestHelper t,Mob mob,boolean burning) {
        var level=t.getLevel();
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        mob.setPos(t.absolutePos(new BlockPos(2,2,2)).getBottomCenter());
        t.assertTrue(level.addFreshEntity(mob),"fixture rejected "+mob.getType());
        mob.tickCount=100;
        mob.setLastHurtByPlayer(player);
        if (burning) mob.igniteForSeconds(6);
        mob.setHealth(0);
        var hit=level.damageSources().playerAttack(player);
        level.getRandomSequence(MobFoodDrops.SEQUENCE).setSeed(6L); // keep the original food and fire assertions
        mob.die(hit);
        mob.die(hit); // repeated death notifications must not pay twice
        mob.discard();
    }

    @GameTest(template="empty",batch="drops53")
    public static void predatorFoodsAndFire(GameTestHelper t) {
        for(String row:Arrays.asList("sunmane game_meat","reedstinger stinger_tail","snarebloom snare_bud",
                "bristleboar boar_meat","barkbeetle beetle_grub","sunfrill frill_meat")) {
            String[] entry=row.split(" ");
            String raw=MOD_ID+":"+entry[1],cooked=MOD_ID+":cooked_"+entry[1];
            defeat(t,spawn(t,entry[0]),false);
            int parts=count(t,raw);
            t.assertTrue(parts>=1 && parts<=2 && count(t,cooked)==0, "raw drop "+row);
            defeat(t,spawn(t,entry[0]),true);
            t.assertTrue(count(t,raw)==parts && count(t,cooked)>=1 && count(t,cooked)<=2,"cooked drop "+row);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="drops53")
    public static void mountsAndSummons(GameTestHelper t) {
        var base=area(t);
        var level=t.getLevel();
        int before=souls(t),exp=level.getEntitiesOfClass(ExperienceOrb.class,base).size();
        var owner=UUID.randomUUID();
        var mount=spawn(t,"griffin");
        var tag=mount.saveWithoutId(new CompoundTag());
        tag.putUUID("FlightOwner",owner);
        tag.put("FlightSaddle",new ItemStack(Items.SADDLE).save(level.registryAccess()));
        mount.readAdditionalSaveData(tag);
        defeat(t,mount,false);
        t.assertTrue(count(t,"minecraft:saddle")==1 && count(t,"minecraft:feather")==0
                && count(t,MOD_ID+":wild_fowl")==0,"must return saddle only");
        var guard=EntityType.SKELETON.create(level);
        guard.addTag(MOD_ID+":crypt_caster");
        guard.getPersistentData().putUUID(MOD_ID+":crypt_caster",owner);
        defeat(t,guard,false);
        for(String caster:Set.of("king_summoner","siege_caster")) {
            var vex=EntityType.VEX.create(level);
            vex.getPersistentData().putUUID(MOD_ID+":"+caster,owner);
            defeat(t,vex,false);
        }
        t.assertTrue(souls(t)==before && level.getEntitiesOfClass(ExperienceOrb.class,base).size()==exp
                && level.getEntitiesOfClass(ItemEntity.class,base).size()==1,"summons paid loot, XP or souls");
        var wild=spawn(t,"griffin");
        wild.setBaby(false);
        defeat(t,wild,false);
        int meat=count(t,MOD_ID+":wild_fowl");
        t.assertTrue(count(t,"minecraft:feather")==1 && count(t,"minecraft:saddle")==1
                && meat>=1 && meat<=2,"wild harvest blocked or doubled");
        t.succeed();
    }

    @GameTest(template="empty",batch="drops53_guardian")
    public static void guardianRespectsMobLoot(GameTestHelper t) {
        var level=t.getLevel();
        var loot=level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean previous=loot.get();
        int before=count(t,MOD_ID+":frost_plate");
        try {
            for (boolean enabled:new boolean[]{false,true}) {
                loot.set(enabled,level.getServer());
                var stray=EntityType.STRAY.create(level);
                stray.addTag(MOD_ID+":boss");
                defeat(t,stray,false);
                t.assertTrue(count(t,MOD_ID+":frost_plate")==before+(enabled?1:0),"guardian trophy with doMobLoot="+enabled);
            }
        } finally {
            loot.set(previous,level.getServer());
        }
        t.succeed();
    }
}
