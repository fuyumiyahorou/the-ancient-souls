package dev.theancientsouls.souls;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.expedition.Visitor;
import dev.theancientsouls.food.MobFoodDrops;
import net.minecraft.tags.EnchantmentTags;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AnimalFoodTests {
    // Keep this matrix independent of the generated loot pools. The claimed nest positive case
    // runs in VoidNestTests, where the test owns an isolated End nest and its persistent claim.
    private record Harvest(String species,String cut,String material) {}
    private static final List<Harvest> WILD=List.of(
            new Harvest("siltjaw","reptile_meat","minecraft:leather"),
            new Harvest("rime_lurker","reptile_meat","minecraft:snowball"),
            new Harvest("cinderback","reptile_meat","minecraft:magma_cream"),
            new Harvest("tidecoil","reptile_meat",MOD_ID+":sinew"),
            new Harvest("cragplume","wild_fowl","minecraft:feather"),
            new Harvest("griffin","wild_fowl","minecraft:feather"),
            new Harvest("cockatrice","wild_fowl",MOD_ID+":cockatrice_iris"),
            new Harvest("star_skate","ray_fillet","minecraft:glow_ink_sac"),
            new Harvest("chimeskate","ray_fillet","minecraft:phantom_membrane"),
            new Harvest("redcrag_drake","drake_meat",MOD_ID+":redcrag_scale"),
            new Harvest("frostcrown_drake","drake_meat","minecraft:packed_ice"),
            new Harvest("thunderwing_drake","drake_meat","minecraft:amethyst_shard"),
            new Harvest("lava_dragon","drake_meat","minecraft:blaze_powder"),
            new Harvest("wyvern","drake_meat",MOD_ID+":wyvern_pinion"),
            new Harvest("grainweaver","bug_meat","minecraft:string"),
            new Harvest("mosslight","bug_meat","minecraft:string"),
            new Harvest("veinborer","bug_meat","minecraft:iron_nugget"),
            new Harvest("feral_wolf","game_meat",MOD_ID+":sinew"),
            new Harvest("rock_beast","game_meat",MOD_ID+":rock_shell"),
            new Harvest("pegasus","game_meat","minecraft:leather"));
    private static final Set<String> PLAYER_ONLY=Set.of("griffin","pegasus","cockatrice","wyvern","star_skate");
    private static final Set<String> CUTS=WILD.stream().map(Harvest::cut).collect(Collectors.toSet());

    private static Mob wild(GameTestHelper t,String species) {
        var type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID,species)).orElseThrow();
        var mob=(Mob)type.create(t.getLevel());
        mob.setBaby(false);
        mob.setPos(t.absolutePos(new BlockPos(2,2,2)).getBottomCenter());
        return mob;
    }

    private static ItemStack blade(GameTestHelper t,boolean hot) {
        var core=Equipment.parts(Equipment.create("sword","iron")).getFirst();
        if (hot) core.enchant(t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.FIRE_ASPECT),1);
        return EquipmentTemplate.SWORD.assemble(List.of(core,new ItemStack(Items.STICK),
                Equipment.guard("iron"),new ItemStack(Items.STRING)));
    }

    private static void equip(GameTestHelper t,Player player,boolean hot) {
        // NeoForge checks the gameplay enchantments, not just the tooltip. GearPolicy disables
        // vanilla swords, so fit Fire Aspect to the blade and verify the assembled hand stack.
        player.setItemInHand(InteractionHand.MAIN_HAND,blade(t,hot));
        var stack=player.getMainHandItem();
        var enchantments=t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var fire=enchantments.getHolderOrThrow(Enchantments.FIRE_ASPECT);
        int expected=hot?1:0;
        t.assertTrue(!stack.isEmpty() && fire.is(EnchantmentTags.SMELTS_LOOT)
                && stack.getTagEnchantments().getLevel(fire)==expected
                && stack.getAllEnchantments(enchantments.asLookup()).getLevel(fire)==expected,
                "invalid fire aspect fixture "+stack+" expected "+expected);
    }

    // Resolve a real death, not just a direct LootTable roll. Count only this victim's new drops
    // before any pickup/merging and remove only those entities from the shared game test world.
    private static List<ItemStack> defeat(GameTestHelper t,Mob mob,Player killer,boolean burn) {
        return defeat(t,mob,killer,killer,burn);
    }

    private static List<ItemStack> defeat(GameTestHelper t,Mob mob,Player killer,Player lastPlayer,boolean burn) {
        var level=t.getLevel();
        var box=new AABB(mob.blockPosition()).inflate(3);
        var prior=Set.copyOf(level.getEntitiesOfClass(ItemEntity.class,box));
        t.assertTrue(level.addFreshEntity(mob),"spawn rejected "+mob.getType());
        mob.tickCount=100;
        try {
            if (lastPlayer!=null) mob.setLastHurtByPlayer(lastPlayer);
            if (burn) {
                mob.igniteForSeconds(6);
                t.assertTrue(mob.isOnFire(),"burn fixture not burning");
            }
            var hit=killer==null?level.damageSources().fall():level.damageSources().playerAttack(killer);
            level.getRandomSequence(MobFoodDrops.SEQUENCE).setSeed(6L); // exercise eligible drops with food retained
            mob.setHealth(0);
            mob.die(hit);
            mob.die(hit);
            var drops=level.getEntitiesOfClass(ItemEntity.class,box,e->!prior.contains(e));
            var items=drops.stream().map(e->e.getItem().copy()).toList();
            drops.forEach(ItemEntity::discard);
            return items;
        } finally {
            mob.discard();
        }
    }

    private static int count(List<ItemStack> drops,String name) {
        var item=BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(name)).orElseThrow();
        return drops.stream().filter(stack->stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static void check(GameTestHelper t,List<ItemStack> drops,String species,String cut,boolean hot) {
        var meat=drops.stream().filter(stack->{
            var id=BuiltInRegistries.ITEM.getKey(stack.getItem());
            return MOD_ID.equals(id.getNamespace()) && CUTS.contains(id.getPath().replaceFirst("^cooked_",""));
        }).toList();
        String description=species+" expected "+(hot?"cooked ":"")+cut+" got "+drops;
        if (cut==null) t.assertTrue(meat.isEmpty(),description);
        else {
            int n=count(meat,MOD_ID+":"+(hot?"cooked_":"")+cut);
            t.assertTrue(meat.size()==1 && n>=1 && n<=2,description);
        }
    }

    @GameTest(template="empty",batch="animal_food")
    public static void adultCutsAndOriginalLoot(GameTestHelper t) {
        var hunter=t.makeMockPlayer(GameType.SURVIVAL);
        var tables=t.getLevel().getServer().reloadableRegistries();
        for (var row:WILD) {
            for (boolean hot:List.of(false,true)) {
                var mob=wild(t,row.species);
                t.assertTrue(tables.getLootTable(mob.getType().getDefaultLootTable())!=LootTable.EMPTY,"empty table "+row.species);
                equip(t,hunter,hot);
                var drops=defeat(t,mob,hunter,false);
                check(t,drops,row.species,row.cut,hot);
                int material=count(drops,row.material);
                t.assertTrue(material>0 && (!Set.of("cockatrice","wyvern").contains(row.species) || material==1),
                        "missing or duplicated original reward "+row+" "+drops);
            }
        }
        hunter.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
        check(t,defeat(t,wild(t,"griffin"),hunter,true),"burning griffin","wild_fowl",true);
        t.succeed();
    }

    @GameTest(template="empty",batch="animal_food")
    public static void environmentAndEmptyLoot(GameTestHelper t) {
        for (var row:WILD) {
            var drops=defeat(t,wild(t,row.species),null,false);
            check(t,drops,row.species,PLAYER_ONLY.contains(row.species)?null:row.cut,false);
            if (PLAYER_ONLY.contains(row.species)) t.assertTrue(count(drops,row.material)==0,"unearned "+row.material);
        }
        var hunter=t.makeMockPlayer(GameType.SURVIVAL);
        for (String id:List.of("cockatrice","wyvern","siltjaw")) {
            var mob=wild(t,id);
            var data=mob.saveWithoutId(new CompoundTag());
            data.putString("DeathLootTable","minecraft:empty");
            mob.readAdditionalSaveData(data);
            var drops=defeat(t,mob,hunter,false);
            check(t,drops,id+" empty loot override",null,false);
            if (!id.equals("siltjaw")) t.assertTrue(count(drops,MOD_ID+(id.equals("wyvern")?":wyvern_pinion":":cockatrice_iris"))==1,
                    "empty table suppressed independent code reward "+id);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="animal_food")
    public static void juvenilesOwnersAndExceptionalForms(GameTestHelper t) {
        var hunter=t.makeMockPlayer(GameType.SURVIVAL);
        var other=t.makeMockPlayer(GameType.SURVIVAL);
        for (String id:List.of("tidecoil","griffin","pegasus","cockatrice","wyvern",
                "redcrag_drake","frostcrown_drake","thunderwing_drake")) {
            var mob=wild(t,id);
            mob.setBaby(true);
            t.assertTrue(mob.isBaby(),"not a juvenile "+id);
            check(t,defeat(t,mob,hunter,false),id+" juvenile",null,false);
        }
        for (String id:List.of("griffin","pegasus","tamed_redcrag_drake","tamed_frostcrown_drake","tamed_thunderwing_drake")) {
            var mob=wild(t,id);
            var data=mob.saveWithoutId(new CompoundTag());
            data.putUUID("FlightOwner",other.getUUID());
            data.put("FlightSaddle",new ItemStack(Items.SADDLE).save(t.getLevel().registryAccess()));
            mob.readAdditionalSaveData(data);
            var drops=defeat(t,mob,hunter,false);
            check(t,drops,id+" owned",null,false);
            t.assertTrue(count(drops,"minecraft:saddle")==1 && count(drops,"minecraft:feather")==0
                    && count(drops,"minecraft:leather")==0,"owned harvest or lost saddle "+id+" "+drops);
        }
        for (String id:List.of("rock_beast","redcrag_drake")) {
            var mob=wild(t,id);
            var data=mob.saveWithoutId(new CompoundTag());
            if (id.equals("rock_beast")) data.putLong("GuardDen",mob.blockPosition().asLong());
            else data.putBoolean("DeepDen",true);
            mob.readAdditionalSaveData(data);
            check(t,defeat(t,mob,hunter,false),id+" den guardian",id.equals("rock_beast")?"game_meat":"drake_meat",false);
        }
        var outsider=wild(t,"void_dragon");
        t.assertTrue(t.getLevel().getServer().reloadableRegistries().getLootTable(outsider.getType().getDefaultLootTable())
                !=LootTable.EMPTY,"ordinary nest meat table missing");
        check(t,defeat(t,outsider,hunter,false),"unclaimed void dragon",null,false);
        t.succeed();
    }

    @GameTest(template="empty",batch="animal_food_servers")
    public static void fireUsesFinalDirectAttacker(GameTestHelper t) {
        try (var first=new Visitor(t.getLevel(),"GameFire");var second=new Visitor(t.getLevel(),"GameCold")) {
            equip(t,first.p,true);
            equip(t,second.p,false);
            second.p.setItemInHand(InteractionHand.OFF_HAND,blade(t,true));
            for (boolean hot:List.of(false,true)) {
                var mob=wild(t,"cockatrice");
                var drops=defeat(t,mob,hot?first.p:second.p,hot?second.p:first.p,false);
                check(t,drops,"two hunters","wild_fowl",hot);
                t.assertTrue(count(drops,MOD_ID+":cockatrice_iris")==1,"duplicate player credit "+drops);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="animal_food_rules")
    public static void noMobLootSuppressesBothSources(GameTestHelper t) {
        var level=t.getLevel();
        var loot=level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean previous=loot.get();
        try {
            loot.set(false,level.getServer());
            var hunter=t.makeMockPlayer(GameType.SURVIVAL);
            for (String id:List.of("cockatrice","wyvern","siltjaw","lava_dragon")) {
                var drops=defeat(t,wild(t,id),hunter,false);
                t.assertTrue(drops.isEmpty(),"doMobLoot=false paid "+id+" "+drops);
            }
        } finally {
            loot.set(previous,level.getServer());
        }
        t.succeed();
    }
}
