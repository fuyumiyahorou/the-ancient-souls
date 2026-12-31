package dev.theancientsouls.ecology;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.souls.Souls;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DenChiefTests {
    @GameTest(template = "site", batch = "den_chief")
    public static void oldAndNewCopperbackRewards(GameTestHelper test) {
        var level = test.getLevel();
        var floor = test.absolutePos(new BlockPos(3, 1, 3));
        var wild = RockBeast.TYPE.get().create(level);
        var legacy = wild.saveWithoutId(new CompoundTag());
        legacy.putLong("GuardDen", floor.asLong());
        legacy.putFloat("Health", 17F);
        var old = RockBeast.TYPE.get().create(level);
        old.load(legacy);
        test.assertTrue(!wild.denChief() && old.denChief() && !old.hasCustomName()
                && old.getHealth() == 17 && old.getMaxHealth() == wild.getMaxHealth(), "legacy guard modified on load");
        var first = RockBeast.TYPE.get().create(level);
        first.leadDen(floor);
        first.setHealth(13);
        var chief = RockBeast.TYPE.get().create(level);
        chief.load(first.saveWithoutId(new CompoundTag()));
        chief.load(chief.saveWithoutId(new CompoundTag()));
        test.assertTrue(chief.denChief() && chief.getRestrictCenter().equals(floor)
                && chief.hasCustomName() && chief.getMaxHealth() == 40 && chief.getHealth() == 13
                && !chief.getPersistentData().getBoolean(MOD_ID + ":boss"), "den identity or health replayed");
        var rules = Rules.server();
        test.assertTrue(rules.bossSouls() > rules.eliteSouls(), "default reward tiers collapsed");
        for (var beast : new RockBeast[]{wild, old, chief}) {
            beast.setPos(floor.above().getBottomCenter());
            test.assertTrue(level.addFreshEntity(beast), "could not insert resident");
            var source = level.damageSources().fellOutOfWorld();
            beast.hurt(source, 1000);
            beast.die(source);
            beast.discard();
            var orb = test.findOneEntity(Souls.ORB.get());
            int expected = beast == wild ? rules.eliteSouls() : rules.bossSouls();
            test.assertTrue(orb.saveWithoutId(new CompoundTag()).getInt("SoulValue") == expected,
                    "wrong or repeated den reward, expected " + expected);
            orb.discard();
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "den_chief")
    public static void optionalAffixBoundary(GameTestHelper test) {
        var rules = EliteRules.decode("sample", """
                {"affix_per_mille":40,"second_affix_per_mille":250,"affixes":["vampire","webber"],
                 "sources":["natural","patrol"]}
                """, EliteRules.DEFAULTS);
        String both = MOD_ID + ":elite_vampire_webber";
        test.assertTrue(EliteRules.DEFAULTS.secondAffixPerMille() == 0, "unexpected default second roll");
        // Seeds produce (primary, secondary) = (7,249) and (37,250) in the ordinary spawn path.
        for (int seed : new int[]{64017, 44809}) {
            var mob = EntityType.SKELETON.create(test.getLevel());
            mob.getRandom().setSeed(seed);
            Elites.roll(mob, MobSpawnType.NATURAL, rules);
            test.assertTrue(mob.getPersistentData().getBoolean(Elites.ELITE)
                    && mob.getPersistentData().getBoolean(both) == (seed == 64017), "wrong second-affix boundary " + seed);
            var restored = EntityType.SKELETON.create(test.getLevel());
            restored.load(mob.saveWithoutId(new CompoundTag()));
            Elites.roll(restored, MobSpawnType.NATURAL, EliteRules.DEFAULTS);
            test.assertTrue(restored.getPersistentData().getBoolean(both) == (seed == 64017),
                    "removing optional pack changed an existing mob");
        }
        test.succeed();
    }
}
