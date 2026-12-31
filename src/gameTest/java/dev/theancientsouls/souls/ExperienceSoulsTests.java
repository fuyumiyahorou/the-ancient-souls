package dev.theancientsouls.souls;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.CareSession;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ExperienceSoulsTests {
    @GameTest(template = "empty", batch = "xp_growth")
    public static void xpRemainderSurvivesLogoutAndStacksWithKill(GameTestHelper test) {
        var first = CareSession.join(test);
        try {
            PlayerState.setSouls(first, 0);
            first.giveExperiencePoints(1);
        } finally { CareSession.leave(first); }
        var p = CareSession.join(test, first.getGameProfile());
        try {
            var victim = net.minecraft.world.entity.EntityType.ZOMBIE.create(p.level());
            victim.setPos(p.position().add(0, 8, 0));
            var defeat = new net.neoforged.neoforge.event.entity.living.LivingDeathEvent(
                    victim, p.damageSources().playerAttack(p));
            Souls.onDeath(defeat);
            Souls.onDeath(defeat);
            var drops = p.serverLevel().getEntitiesOfClass(SoulOrb.class,
                    net.minecraft.world.phys.AABB.ofSize(victim.position(), 2, 2, 2));
            int reward = dev.theancientsouls.balance.Rules.server().enemySouls();
            test.assertTrue(drops.size() == 1 && drops.getFirst().saveWithoutId(new net.minecraft.nbt.CompoundTag())
                    .getInt("SoulValue") == reward, "duplicate or missing kill reward");
            p.giveExperiencePoints(1);
            ExperienceSouls.settle(p, p);
            test.assertTrue(PlayerState.souls(p) == 1, "remainder lost or kill paid twice");
            drops.getFirst().setPos(p.position().add(0, .6, 0));
            for (int i = 0; i < 12 && !drops.getFirst().isRemoved(); i++) drops.getFirst().tick();
            test.assertTrue(PlayerState.souls(p) == 1 + reward, "independent soul orb not paid");
        } finally { CareSession.leave(p); }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "xp_growth")
    public static void awardedPointsOnly(GameTestHelper test) {
        var p = CareSession.join(test);
        try {
            PlayerState.setSouls(p, 0);
            p.giveExperiencePoints(11);
            ExperienceSouls.settle(p, p);
            test.assertTrue(PlayerState.souls(p) == 5, "wrong half rate or level-up counted twice");
            p.giveExperiencePoints(-1);
            p.giveExperiencePoints(0);
            p.giveExperienceLevels(1);
            var cancelled = new PlayerXpEvent.XpChange(p, 10);
            ExperienceSouls.points(cancelled);
            cancelled.setCanceled(true);
            var adjusted = new PlayerXpEvent.XpChange(p, 10);
            ExperienceSouls.points(adjusted);
            adjusted.setAmount(1);
            ExperienceSouls.settle(p, p);
            ExperienceSouls.settle(p, p);
            test.assertTrue(PlayerState.souls(p) == 6, "remainder, late cancellation or mutation lost");
            p.giveExperiencePoints(1);
            p.giveExperiencePoints(1);
            ExperienceSouls.settle(p, p);
            test.assertTrue(PlayerState.souls(p) == 7, "tiny awards failed to accumulate");
            PlayerState.setSouls(p, Integer.MAX_VALUE - 1);
            p.giveExperiencePoints(12);
            ExperienceSouls.settle(p, p);
            test.assertTrue(PlayerState.souls(p) == Integer.MAX_VALUE, "soul overflow");
        } finally { CareSession.leave(p); }
        test.succeed();
    }
}
