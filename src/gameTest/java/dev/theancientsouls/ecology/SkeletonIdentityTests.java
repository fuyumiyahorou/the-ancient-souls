package dev.theancientsouls.ecology;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.souls.SoulOrb;
import dev.theancientsouls.souls.Souls;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class SkeletonIdentityTests {
    private static final String KIND = MOD_ID + ":elite_kind";
    private static final String STARS = MOD_ID + ":stars";
    private static final String CHECKED = MOD_ID + ":elite_checked";
    private static final EliteRules FORCE = EliteRules.decode("test", """
            {"affix_per_mille":1000,"frenzy_per_mille":0,"champion_per_mille":0,
             "second_affix_per_mille":1000,"affixes":["vampire","webber"]}
            """, EliteRules.DEFAULTS);

    private static Mob reload(GameTestHelper t, Mob mob) {
        var saved = mob.saveWithoutId(new CompoundTag());
        var copy = (Mob)mob.getType().create(t.getLevel());
        copy.load(saved);
        mob.discard();
        Elites.roll(copy, MobSpawnType.NATURAL, FORCE);
        t.assertTrue(t.getLevel().addFreshEntity(copy) && copy.getUUID().equals(mob.getUUID()), "reload lost entity");
        for (var slot : EquipmentSlot.values())
            t.assertTrue(ItemStack.matches(copy.getItemBySlot(slot), mob.getItemBySlot(slot)), "replaced gear " + slot);
        return copy;
    }

    private static Stray freeze(GameTestHelper t, long seed, Elites.Kind kind) {
        return freeze(t,seed,kind,false);
    }

    private static Stray freeze(GameTestHelper t, long seed, Elites.Kind kind, boolean cleanse) {
        var w = t.getLevel();
        var pos = t.absolutePos(new BlockPos(8,4,8));
        var initial = EntityType.SKELETON.create(w);
        initial.setPos(pos.getBottomCenter());
        initial.getRandom().setSeed(seed);
        EventHooks.finalizeMobSpawn(initial,w,w.getCurrentDifficultyAt(pos),MobSpawnType.NATURAL,null);
        boolean elite = kind != Elites.Kind.NORMAL;
        String expected = elite ? kind.name() : "";
        t.assertTrue(w.addFreshEntity(initial) && initial.getPersistentData().getString(KIND).equals(expected)
                && GearPolicy.generated(initial.getMainHandItem()), "unexpected initial roll " + kind);
        if (elite) initial.setHealth(initial.getMaxHealth()-5);
        if (cleanse) t.assertTrue(initial.removeEffect(MobEffects.FIRE_RESISTANCE), "missing pre-conversion fire resistance");
        var bow = initial.getMainHandItem().copy();
        var core = Equipment.parts(bow).getFirst();
        boolean champion = kind == Elites.Kind.CHAMPION;
        t.assertTrue(champion ? core.is(Fittings.core("frost_iron_bow").getItem())
                        || core.is(Fittings.core("ember_steel_bow").getItem())
                : core.is(Fittings.core(elite ? "steel_bow" : "bow").getItem()), "wrong bow pool " + kind);
        var saved = initial.saveWithoutId(new CompoundTag());
        // Resume the final tick of vanilla powder-snow conversion, including the NeoForge hook.
        saved.putInt("StrayConversionTime",0);
        initial.discard();
        var skeleton = EntityType.SKELETON.create(w);
        skeleton.load(saved);
        t.assertTrue(w.addFreshEntity(skeleton) && skeleton.isFreezeConverting(), "conversion not resumed");
        skeleton.setIsInPowderSnow(true);
        skeleton.tick();
        var strays = w.getEntitiesOfClass(Stray.class,new AABB(pos).inflate(2));
        t.assertTrue(skeleton.isRemoved() && strays.size()==1,"conversion replaced the wrong entity");
        var stray = strays.getFirst();
        for (int pass=0; pass<3; pass++) {
            if (pass>0) stray=(Stray)reload(t,stray);
            var data = stray.getPersistentData();
            t.assertTrue(data.getBoolean(CHECKED) && data.getBoolean(Elites.ELITE)==elite
                    && expected.equals(data.getString(KIND)) && !GuardianIdentity.isGuardian(stray)
                    && data.getInt(STARS)==(champion?5:0) && !data.contains(MOD_ID+":elite_vampire_webber")
                    && java.util.Objects.equals(initial.getCustomName(),stray.getCustomName()),
                    "lost or rerolled " + kind + " pass=" + pass);
            t.assertTrue(stray.getMaxHealth()==initial.getMaxHealth() && stray.getHealth()==initial.getHealth(),
                    "health " + kind + " pass=" + pass + " actual=" + stray.getHealth() + "/" + stray.getMaxHealth());
            t.assertTrue(stray.getAttributeValue(Attributes.MOVEMENT_SPEED)==initial.getAttributeValue(Attributes.MOVEMENT_SPEED),
                    "speed " + kind + " pass=" + pass + " actual=" + stray.getAttributeValue(Attributes.MOVEMENT_SPEED));
            var resistance = stray.getEffect(MobEffects.DAMAGE_RESISTANCE);
            var fire = stray.getEffect(MobEffects.FIRE_RESISTANCE);
            t.assertTrue((champion ? resistance!=null && resistance.isInfiniteDuration() : resistance==null)
                    && (kind==Elites.Kind.FRENZY && !cleanse ? fire!=null && fire.isInfiniteDuration() : fire==null),
                    "effects " + kind + " pass=" + pass + " cleansed=" + cleanse + " actual=" + stray.getActiveEffects());
            t.assertTrue(ItemStack.matches(bow,stray.getMainHandItem())
                    && stray.saveWithoutId(new CompoundTag()).getList("HandDropChances",Tag.TAG_FLOAT)
                        .getFloat(0)==(elite?.25F:.1F), "gear or drop chance changed " + kind);
        }
        return stray;
    }

    private static void shoot(GameTestHelper t, AbstractSkeleton archer) {
        var target = EntityType.COW.create(t.getLevel());
        target.setPos(archer.position().add(0,0,5));
        archer.setTarget(target);
        t.assertTrue(archer.goalSelector.getAvailableGoals().stream()
                .filter(g -> g.getGoal() instanceof RangedBowAttackGoal<?> && g.getGoal().canUse()).count()==1,
                "missing or duplicate ranged goal");
        archer.performRangedAttack(target,1);
        var arrows = t.getLevel().getEntitiesOfClass(AbstractArrow.class,archer.getBoundingBox().inflate(2),
                arrow -> arrow.getOwner()==archer);
        t.assertTrue(arrows.size()==1,"did not shoot exactly one arrow");
        arrows.getFirst().discard();
    }

    @GameTest(template="site", batch="skeleton_freeze")
    public static void ordinaryAndEnhancedSkeletonsRetainTheirOwnRoll(GameTestHelper t) {
        try (var pressure = new dev.theancientsouls.expedition.DelveBattlePressure(t.getLevel())) {
            ordinaryAndEnhancedSkeletonsRetainTheirOwnRollAtBasePressure(t);
        }
    }

    private static void ordinaryAndEnhancedSkeletonsRetainTheirOwnRollAtBasePressure(GameTestHelper t) {
        // First nextInt(1000) results are 360, 3, 20 and 33 respectively.
        var plain = freeze(t,0,Elites.Kind.NORMAL);
        shoot(t,plain);
        plain.discard();
        var vampire = freeze(t,33,Elites.Kind.VAMPIRE);
        shoot(t,vampire);
        var victim = EntityType.COW.create(t.getLevel());
        float before = vampire.getHealth();
        t.assertTrue(victim.hurt(t.getLevel().damageSources().mobAttack(vampire),5)
                && vampire.getHealth()==before+1.5f, "lost or duplicated drain");
        vampire.discard();
        var regenerator = freeze(t,65,Elites.Kind.REGENERATOR);
        float injured = regenerator.getHealth();
        Elites.regenerate(regenerator, t.getLevel().getGameTime() + 100);
        t.assertTrue(regenerator.getHealth() == injured + 1, "regeneration lost on conversion");
        regenerator.discard();
        var frenzy = freeze(t,121,Elites.Kind.FRENZY);
        shoot(t,frenzy);
        frenzy.discard();
        freeze(t,121,Elites.Kind.FRENZY,true).discard();
        t.succeed();
    }

    @GameTest(template="site", batch="skeleton_freeze")
    public static void underwaterConversionsKeepChampion(GameTestHelper t) {
        var w = t.getLevel();
        var pos = t.absolutePos(new BlockPos(8,4,8));
        Mob mob = EntityType.HUSK.create(w);
        mob.setPos(pos.getBottomCenter());
        mob.getRandom().setSeed(31465);
        EventHooks.finalizeMobSpawn(mob, w, w.getCurrentDifficultyAt(pos), MobSpawnType.NATURAL, null);
        t.assertTrue(w.addFreshEntity(mob) && mob.getPersistentData().getInt(STARS) == 5, "missing husk champion");
        mob.setHealth(9);
        for (var expected : java.util.List.of(EntityType.ZOMBIE, EntityType.DROWNED)) {
            var saved = mob.saveWithoutId(new CompoundTag());
            saved.putInt("DrownedConversionTime", 0);
            mob.discard();
            var before = (Mob)mob.getType().create(w);
            before.load(saved);
            t.assertTrue(w.addFreshEntity(before), "could not start underwater conversion");
            before.tick();
            var found = w.getEntitiesOfClass(Mob.class, new AABB(pos).inflate(2), e -> e.getType() == expected);
            t.assertTrue(before.isRemoved() && found.size() == 1, "missing underwater conversion " + expected);
            mob = reload(t, found.getFirst());
            var resistance = mob.getEffect(MobEffects.DAMAGE_RESISTANCE);
            t.assertTrue(mob.getPersistentData().getInt(STARS) == 5 && mob.getHealth() == 9
                    && Elites.Kind.CHAMPION.name().equals(mob.getPersistentData().getString(KIND))
                    && resistance != null && resistance.isInfiniteDuration(), "champion was rerolled " + expected);
        }
        mob.discard();
        t.succeed();
    }

    @GameTest(template="site", batch="skeleton_freeze")
    public static void frozenChampionKeepsStarsAndSettlesOnce(GameTestHelper t) {
        // Natural roll 38, then four zeroes for the four additional stars.
        var champion = freeze(t,31465,Elites.Kind.CHAMPION);
        shoot(t,champion);
        var w = t.getLevel();
        var area = champion.getBoundingBox().inflate(3);
        var cause = w.damageSources().playerAttack(t.makeMockPlayer(GameType.SURVIVAL));
        t.assertTrue(champion.hurt(cause,1000) && champion.isDeadOrDying(),"champion survived");
        var loaded = EntityType.STRAY.create(w);
        loaded.load(champion.saveWithoutId(new CompoundTag()));
        var replay = new LivingDropsEvent(loaded,cause,new ArrayList<>(),true);
        Elites.championDrop(replay);
        Souls.onDeath(new LivingDeathEvent(loaded,cause));
        var books = w.getEntitiesOfClass(ItemEntity.class,area,item -> item.getItem().is(Items.ENCHANTED_BOOK));
        var souls = w.getEntitiesOfClass(SoulOrb.class,area);
        t.assertTrue(replay.getDrops().isEmpty() && books.size()==1 && books.getFirst().getItem().getCount()==1
                && souls.size()==1 && souls.getFirst().saveWithoutId(new CompoundTag()).getInt("SoulValue")==Rules.server().eliteSouls(),
                "lost or repeated champion rewards");
        t.succeed();
    }

    @GameTest(template="site", batch="skeleton_guard_roles")
    public static void sentryAndBossStayMeleeAndSkipAffixes(GameTestHelper t) {
        try (var pressure = new dev.theancientsouls.expedition.DelveBattlePressure(t.getLevel())) {
            sentryAndBossStayMeleeAndSkipAffixesAtBasePressure(t);
        }
    }

    private static void sentryAndBossStayMeleeAndSkipAffixesAtBasePressure(GameTestHelper t) {
        var w = t.getLevel();
        var pos = t.absolutePos(new BlockPos(8,4,8));
        w.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),2);
        t.assertTrue(Cairnguard.guardTomb(w,pos),"missing independent sentry");
        var player = new FakePlayer(w,new GameProfile(UUID.randomUUID(),"tas-watch"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(pos.south(3).getBottomCenter());
        var sentry = w.getEntitiesOfClass(Cairnguard.class,new AABB(pos)).getFirst();
        var boss = Bosses.createGuardian(w,pos.east(4).below(),player);
        t.assertTrue(boss!=null && GuardianIdentity.isGuardian(boss),"missing snow guardian");
        for (var original : List.<Mob>of(sentry,boss)) {
            boolean isBoss = original==boss;
            var loaded = reload(t,reload(t,original));
            var data = loaded.getPersistentData();
            var sword = Equipment.parts(loaded.getMainHandItem());
            var metals = isBoss ? List.of("steel","frost_iron","ember_steel") : List.of("iron");
            t.assertTrue(!sword.isEmpty() && metals.stream().anyMatch(metal ->
                    sword.getFirst().is(Equipment.parts(Equipment.create("sword",metal)).getFirst().getItem())),
                    "wrong melee material pool");
            if (isBoss) {
                var plate = Equipment.parts(loaded.getItemBySlot(EquipmentSlot.HEAD)).getFirst();
                t.assertTrue(plate.is(Fittings.core("frost_iron_helmet").getItem())
                        || plate.is(Fittings.core("ember_steel_helmet").getItem()), "wrong boss armor pool");
            }
            t.assertTrue(!data.contains(KIND) && !data.contains(CHECKED) && !data.contains(STARS)
                    && data.getBoolean(Elites.ELITE)!=isBoss && GuardianIdentity.isGuardian(loaded)==isBoss
                    && loaded.getMaxHealth()==(isBoss?60:32) && GearPolicy.generated(loaded.getMainHandItem())==isBoss
                    && (isBoss ? loaded.getOffhandItem().isEmpty() : Equipment.isEquipment(loaded.getOffhandItem())),
                    "sentry/boss identity or kit crossed");
            var goals=loaded.goalSelector.getAvailableGoals();
            t.assertTrue(goals.stream().filter(g -> g.getGoal() instanceof MeleeAttackGoal).count()==1
                    && goals.stream().noneMatch(g -> g.getGoal() instanceof RangedBowAttackGoal<?>),
                    "duplicated or changed melee goal");
            var cow = EntityType.COW.create(w);
            cow.setPos(loaded.position().add(0,0,1));
            t.assertTrue(loaded.doHurtTarget(cow) && cow.getHealth()<cow.getMaxHealth(),"lost melee damage");
            loaded.discard();
        }
        t.succeed();
    }
}
