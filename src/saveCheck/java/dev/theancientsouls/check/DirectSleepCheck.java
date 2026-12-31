package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.souls.Souls;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Test just the bed controls and the normal sleep timer, with no upgrade purchase. */
final class DirectSleepCheck {
    private static int stage, ticks;
    private static long began;
    private static CompletableFuture<Void> work;
    private static final String SKILL = "souls.the_ancient_souls.title";
    private static final String SLEEP = "souls.the_ancient_souls.direct_sleep";
    private static final String WAKE = "multiplayer.stopSleeping";

    private static void server(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        work = server.submit(() -> action.accept(server.getPlayerList().getPlayer(id)));
    }

    private static Button find(Minecraft mc, String key) {
        var label = Component.translatable(key).getString();
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.visible && b.active && b.getMessage().getString().equals(label)).findFirst().orElse(null);
    }

    static boolean tick(Minecraft mc) {
        expect(++ticks < 300, "direct sleep stage " + stage);
        if (work != null) {
            if (!work.isDone()) return false;
            work.join();
            work = null;
        }
        switch (stage) {
            case 0 -> {
                if (mc.screen != null || mc.player.tickCount < 20) return false;
                server(mc, player -> {
                    expect(SaveCheck.WORLD_LABEL.equals(player.serverLevel().getServer().getWorldData().getLevelName()),
                            "foreign sleep fixture");
                    PlayerState.setSouls(player, 97);
                    SleepCheck.begin(player);
                    began = player.level().getGameTime();
                    // Simulate the outstanding hold of a recently closed skills screen.
                    Souls.handleIntent(player, 0, 0);
                    expect(Souls.choosing(player), "missing initial hold");
                });
            }
            case 1 -> {
                if (!(mc.screen instanceof InBedChatScreen bed) || !mc.player.isSleeping()) return false;
                var skill = find(mc, SKILL);
                var direct = find(mc, SLEEP);
                var wake = find(mc, WAKE);
                expect(skill != null && direct != null && wake != null && skill.getX() + skill.getWidth() <= direct.getX()
                        && direct.getY() + direct.getHeight() <= wake.getY(), "missing or overlapping bed controls");
                int x = direct.getX() + direct.getWidth() / 2, y = direct.getY() + direct.getHeight() / 2;
                expect(bed.mouseClicked(x, y, 0), "direct sleep click rejected");
                bed.mouseReleased(x, y, 0);
                expect(mc.screen == bed && find(mc, SKILL) == null && find(mc, SLEEP) == null
                        && find(mc, WAKE) == wake, "bed actions did not collapse");
                ticks = 0;
            }
            case 2 -> {
                if (ticks < 12) return false;
                expect(mc.screen instanceof InBedChatScreen && find(mc, WAKE) != null, "vanilla wake removed");
                var chat = mc.screen.children().stream().filter(EditBox.class::isInstance)
                        .map(EditBox.class::cast).findFirst().orElseThrow();
                expect(mc.screen.charTyped('k', 0) && chat.getValue().equals("k"), "chat lost focus");
                chat.setValue("");
                server(mc, player -> expect(player.isSleeping() && !player.serverLevel().isDay()
                        && !Souls.choosing(player), "forced day or held sleep"));
            }
            case 3 -> {
                if (mc.player.isSleeping()) return false;
                server(mc, player -> {
                    long elapsed = player.level().getGameTime() - began;
                    expect(player.serverLevel().isDay() && !player.isSleeping() && elapsed >= 100,
                            "vanilla sleep timer bypassed " + elapsed);
                    expect(PlayerState.souls(player) == 97 && PlayerState.skill(player, "attack") == 1,
                            "direct sleep spent souls");
                    System.out.println("TAS_DIRECT_SLEEP_OK chat=true wake=true held=false souls=97 elapsed=" + elapsed);
                });
            }
            default -> { return true; }
        }
        stage++;
        return false;
    }
}
