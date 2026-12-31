package dev.theancientsouls.combat;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class InjuredSprintTests {
    @GameTest(template = "empty")
    public static void disabledLegRejectsSprintBeforeDrain(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-legs"));
        player.setGameMode(GameType.SURVIVAL);
        var tick = new PlayerTickEvent.Post(player);
        for (String key : new String[]{"hp_left_leg", "hp_right_leg"}) {
            PlayerState.vitals(player).putFloat(key, 0);
            player.setSprinting(true);
            test.assertTrue(!Combat.sprintAllowed(player), "prediction allowed sprint with " + key);
            Combat.tick(tick);
            test.assertTrue(!player.isSprinting() && Combat.stamina(player) == 100, "blocked sprint cost stamina");
            PlayerState.vitals(player).putFloat(key, 1);
        }
        player.setSprinting(true);
        test.assertTrue(Combat.sprintAllowed(player), "treated legs still blocked sprint");
        float expected = Combat.afterSprintTick(player);
        Combat.tick(tick);
        test.assertTrue(player.isSprinting() && Combat.stamina(player) == expected && expected < 100,
            "treated legs did not resume ordinary sprint cost");
        test.succeed();
    }
}
