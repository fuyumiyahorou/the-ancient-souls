package dev.theancientsouls.ecology;

import dev.theancientsouls.ecology.Elites.Kind;
import java.util.EnumSet;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RegeneratorTests {
    @GameTest(template = "site", batch = "regenerator", timeoutTicks = 240)
    public static void delayedRegrowthAfterSecondHit(GameTestHelper test) {
        var world = test.getLevel();
        var mob = EntityType.HUSK.create(world);
        mob.setPos(test.absolutePos(new net.minecraft.core.BlockPos(5, 4, 5)).getCenter());
        mob.setNoAi(true);
        mob.setNoGravity(true);
        mob.setPersistenceRequired();
        mob.getRandom().setSeed(65);
        Elites.roll(mob, MobSpawnType.NATURAL, EliteRules.DEFAULTS);
        test.assertTrue(world.addFreshEntity(mob) && mob.getPersistentData().getString(MOD_ID + ":elite_kind")
                .equals("REGENERATOR") && mob.hurt(world.damageSources().generic(), 5), "missing natural regenerator");
        test.runAfterDelay(60, () -> {
            test.assertTrue(mob.hurt(world.damageSources().generic(), 5), "follow-up damage rejected");
            float wounded = mob.getHealth();
            test.runAfterDelay(96, () -> test.assertTrue(mob.getHealth() == wounded, "damage failed to delay healing"));
            test.runAfterDelay(115, () -> test.assertTrue(mob.getHealth() == wounded + 1, "first recovery missed"));
            test.runAfterDelay(155, () -> {
                test.assertTrue(mob.getHealth() == wounded + 2, "recovery rate drift");
                test.succeed();
            });
        });
    }

    @GameTest(template = "empty", batch = "regenerator")
    public static void dualRegrowthAndReload(GameTestHelper test) {
        try (var pressure = new dev.theancientsouls.expedition.DelveBattlePressure(test.getLevel())) {
            dualRegrowthAndReloadAtBasePressure(test);
        }
    }

    private static void dualRegrowthAndReloadAtBasePressure(GameTestHelper test) {
        var level = test.getLevel();
        var table = EliteRules.decode("pair", """
                {"affixes":["regenerator","vampire"],"affix_per_mille":1000,
                 "frenzy_per_mille":0,"champion_per_mille":0,"second_affix_per_mille":1000}
                """, EliteRules.DEFAULTS);
        var initial = EntityType.SKELETON.create(level);
        Elites.roll(initial, MobSpawnType.NATURAL, table);
        initial.setHealth(10);
        var mob = EntityType.SKELETON.create(level);
        mob.load(initial.saveWithoutId(new CompoundTag()));
        Elites.roll(mob, MobSpawnType.NATURAL, EliteRules.DEFAULTS);
        var cow = EntityType.COW.create(level);
        mob.getRandom().setSeed(0);
        test.assertTrue(cow.hurt(level.damageSources().mobAttack(mob), 5)
                && mob.getHealth() == 11.5f && mob.getMaxHealth() == 30
                && !cow.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "drain interfered or third affix active");
        long now = level.getGameTime();
        Elites.regenerate(mob, now + 99);
        test.assertTrue(mob.getHealth() == 11.5f, "reload removed delay");
        Elites.regenerate(mob, now + 100);
        Elites.regenerate(mob, now + 100);
        Elites.regenerate(mob, now + 139);
        test.assertTrue(mob.getHealth() == 12.5f, "multiple heals in one interval");
        Elites.regenerate(mob, now + 1200);
        test.assertTrue(mob.getHealth() == 13.5f, "unloaded time paid retroactive heals");
        var narrow = EliteRules.decode("narrow", """
                {"affix_per_mille":1,"second_affix_per_mille":1000}
                """, EliteRules.DEFAULTS);
        var rng = RandomSource.create(17);
        var seen = EnumSet.noneOf(Kind.class);
        for (int i = 0; i < 64; i++) {
            var first = narrow.primary(0, rng);
            var second = narrow.secondary(first, rng);
            test.assertTrue(first != second && narrow.affixes().contains(second), "duplicate affix");
            seen.add(first);
        }
        test.assertTrue(seen.size() == 3 && EliteRules.decode("reload", narrow.encode(), table).equals(narrow),
                "narrow interval or save omitted an affix");
        test.succeed();
    }
}
