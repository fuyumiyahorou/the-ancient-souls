package dev.theancientsouls.combat;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.balance.RuleCodec;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.souls.SkillPreview;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StaminaRuleTests {
    @GameTest(template = "empty", batch = "stamina_rules")
    public static void sprintLastTickAndRecovery(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-sprint"));
        player.setGameMode(GameType.SURVIVAL);
        player.setSprinting(true);
        PlayerState.vitals(player).putFloat("stamina", 6);
        var event = new PlayerTickEvent.Post(player);
        for (int i = 1; i <= 20; i++) {
            player.tickCount++;
            float predicted = Combat.afterSprintTick(player);
            Combat.tick(event);
            test.assertTrue(player.isSprinting() && Combat.stamina(player) == predicted,
                "sprint prediction diverged at tick " + i);
        }
        test.assertTrue(Combat.stamina(player) == 0, "six stamina should cover exactly twenty ticks");
        for (int i = 1; i < 20; i++) {
            player.tickCount++;
            Combat.tick(event);
            test.assertTrue(!player.isSprinting() && Combat.stamina(player) == 0, "exhaustion or recovery delay");
        }
        for (int i = 0; i < 20; i++) {
            player.tickCount++;
            Combat.tick(event);
        }
        test.assertTrue(Combat.stamina(player) == 12, "failed sprint extended delay or wrong recovery rate");
        PlayerState.vitals(player).putFloat("stamina", 99.9f);
        player.tickCount++;
        Combat.tick(event);
        test.assertTrue(PlayerState.vitals(player).getFloat("stamina") == 100, "recovery exceeded the cap");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "stamina_rules")
    public static void heavyRequiresTrainingBeforeSpending(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-heavy")) {
            void ready() { tickCount += 30; attackStrengthTicker = 60; }
        };
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 1)).getBottomCenter());
        player.setYRot(0);
        player.setXRot(16);
        player.setOnGround(true);
        var sword = Equipment.create("sword", "iron");
        player.setItemInHand(InteractionHand.MAIN_HAND, sword);
        sword.forEachModifier(EquipmentSlot.MAINHAND, (key, mod) -> player.getAttribute(key).addOrUpdateTransientModifier(mod));
        PlayerState.setSkill(player, "attack", Equipment.level(sword) - 1);
        test.assertTrue(SkillPreview.of(player, 0).changes().stream().noneMatch(c -> c.key().equals("heavy")),
                "locked strike offered for a price");
        var target = test.spawn(EntityType.COW, 2, 1, 3);
        float health = target.getHealth();
        player.ready();
        Combat.action(player, 0);
        test.assertTrue(target.getHealth() == health && Combat.stamina(player) == 100 && !sword.isDamaged()
                && Combat.cooldown(player,BattleSync.Timer.HEAVY)==0,"locked strike consumed resources");
        PlayerState.setSkill(player, "attack", Equipment.level(sword));
        var cost = SkillPreview.of(player, 0).changes().stream().filter(c -> c.key().equals("heavy"))
                .findFirst().orElseThrow();
        test.assertTrue(cost.before()==20 && cost.after()==20,"trained cost");
        PlayerState.vitals(player).putFloat("stamina", cost.before());
        Combat.action(player, 0);
        test.assertTrue(target.getHealth() < health && Combat.stamina(player) == 0, "real strike diverged from preview");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "stamina_rules")
    public static void minimumDodgeAndMaximumHeavy(GameTestHelper test) {
        var custom = RuleCodec.decode("stamina_limits", """
            {"stamina":{"dodge_cost":1,"heavy_cost":90}}
            """, Rules.DEFAULTS);
        test.assertTrue(Combat.dodgeCost(custom.dodgeCost(), 4) == 1 && Combat.dodgeCost(25, 4) == 21,
                "two bindings should reduce the cost without granting stamina");
        test.assertTrue(SkillEffects.heavyCost(custom, 99) == 100 && SkillEffects.heavyCost(custom, -1) == 90,
                "custom heavy + skill deficit should stay within the stamina bar");
        for (int rate = 1; rate <= 100; rate++) {
            float remaining = rate, recovered = 0;
            for (int i = 0; i < 20; i++) {
                remaining = Combat.perTick(remaining, -rate);
                recovered = Combat.perTick(recovered, rate);
            }
            test.assertTrue(remaining == 0 && recovered == rate, "fractional drift at rate " + rate);
        }
        test.succeed();
    }
}
