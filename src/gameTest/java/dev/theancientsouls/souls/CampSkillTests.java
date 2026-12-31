package dev.theancientsouls.souls;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.Visitor;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CampSkillTests {
    @GameTest(template = "site", batch = "camp_skills")
    public static void litFireRadiusDamageAndQuotedPurchase(GameTestHelper test) {
        var level = test.getLevel();
        var fire = test.absolutePos(new BlockPos(8, 4, 8));
        var edge = fire.getBottomCenter().add(3, 3, 4);
        var lit = Blocks.CAMPFIRE.defaultBlockState();
        var dimension = level.dimension().location();
        try (var visitor = new Visitor(level, "camp-learner")) {
            var player = visitor.p;
            player.setPos(edge);
            int skill = Souls.encode(false, 0, 2), fee = Souls.price(false, 2);
            int passive = Souls.encode(true, 0, 1), cost = Souls.price(true, 1);
            var request = new Souls.CampIntent(dimension, fire, skill, fee);
            PlayerState.setSouls(player, fee + cost);
            level.setBlockAndUpdate(fire, lit);
            test.assertTrue(fire.equals(CampRest.find(player)), "fire missing at 3-4-5 boundary");
            Souls.camp(player, new Souls.CampIntent(Level.NETHER.location(), fire, skill, fee));
            Souls.camp(player, new Souls.CampIntent(dimension, fire, skill, fee - 1));
            player.setPos(edge.add(.01, 0, 0));
            Souls.camp(player, request);
            player.setPos(edge.add(0, 1, 0));
            Souls.camp(player, request);
            player.setPos(edge);
            player.setGameMode(GameType.SPECTATOR);
            Souls.camp(player, request);
            player.setGameMode(GameType.SURVIVAL);
            level.setBlockAndUpdate(fire, lit.setValue(CampfireBlock.LIT, false));
            Souls.camp(player, request);
            test.assertTrue(CampRest.find(player) == null && PlayerState.souls(player) == fee + cost,
                    "invalid dimension, price, distance, spectator or doused fire accepted");

            level.setBlockAndUpdate(fire, lit);
            CampRest.hurt(new LivingDamageEvent.Post(player, new DamageContainer(level.damageSources().generic(), 2)));
            Souls.camp(player, request);
            test.assertTrue(CampRest.recovering(player) && PlayerState.souls(player) == fee + cost,
                    "recent damage did not interrupt camp rest");
            PlayerState.vitals(player).putLong("camp_last_hit", level.getGameTime() - 99);
            Souls.camp(player, request);
            test.assertTrue(PlayerState.souls(player) == fee + cost, "rest ended a tick early");
            PlayerState.vitals(player).putLong("camp_last_hit", level.getGameTime() - 100);
            Souls.camp(player, request);
            Souls.camp(player, request);
            test.assertTrue(PlayerState.skill(player, "attack") == 2 && PlayerState.souls(player) == cost
                    && !player.getPersistentData().contains(Souls.PANEL), "wrong charge or sleep panel opened");
            level.setBlockAndUpdate(fire, Blocks.SOUL_CAMPFIRE.defaultBlockState());
            Souls.camp(player, new Souls.CampIntent(dimension, fire, passive, cost));
            test.assertTrue(PlayerState.perk(player, "attack") == 1 && PlayerState.souls(player) == 0
                    && CampfireBlock.isLitCampfire(level.getBlockState(fire)), "soul fire purchase failed");
        }
        test.succeed();
    }
}
