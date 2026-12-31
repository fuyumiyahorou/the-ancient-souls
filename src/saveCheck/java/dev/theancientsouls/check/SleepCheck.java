package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;

import static dev.theancientsouls.check.SaveCheck.*;

final class SleepCheck {
    private static int elapsed;
    private static CompletableFuture<Void> result;

    static void begin(ServerPlayer player) {
        var world = player.serverLevel();
        // The legacy skeleton is left in place. Sleep beyond its hostile-mob radius.
        var head = BASE.west(16);
        world.setDayTime(14_000);
        world.setBlockAndUpdate(head.below(), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(head.south().below(), Blocks.STONE.defaultBlockState());
        var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        world.setBlock(head.south(), bed.setValue(BedBlock.PART, BedPart.FOOT), 2);
        world.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD), 2);
        player.teleportTo(head.getX() + .5, head.getY() + .6, head.getZ() + .5);
        // isDay follows the sky brightness update on the next server tick.
        world.updateSkyBrightness();
        var sleep = player.startSleepInBed(head);
        expect(sleep.right().isPresent(), "bed " + sleep);
    }

    private static Button button(Minecraft mc, String key) {
        var find = Component.translatable("souls.the_ancient_souls." + key).getString();
        return mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(b -> b.getMessage().getString().contains(find)).findFirst()
            .orElseThrow(() -> new IllegalStateException("TAS_CHECK_FAIL missing button " + find));
    }

    static boolean tick(Minecraft mc) {
        if (elapsed == 0 && !(mc.screen instanceof InBedChatScreen)) return false;
        elapsed++;
        if (elapsed == 1) button(mc,"title").onPress();
        if (elapsed == 10) button(mc,"skill.defense").onPress();
        if (elapsed == 15) {
            var confirm = button(mc,"confirm");
            expect(confirm.active, "upgrade not available");
            confirm.onPress();
            // Repeat the same request before the updated skill level reaches the client.
            confirm.onPress();
        }
        if (elapsed == 125) {
            expect(mc.player.isSleeping() && mc.screen != null, "skill panel did not hold sleep");
            expect(PlayerState.skill(mc.player,"defense") == 2 && PlayerState.souls(mc.player) == 42, "stale HUD or duplicate spend");
            net.minecraft.client.Screenshot.grab(mc.gameDirectory, "skills.png", mc.getMainRenderTarget(), msg -> {});
            button(mc,"sleep").onPress();
        }
        if (elapsed < 150 || mc.player.isSleeping()) return false;
        if (result == null) {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            result = server.submit(() -> {
                var player = server.getPlayerList().getPlayer(id);
                expect(!player.isSleeping() && player.serverLevel().isDay(), "sleep did not complete");
                expect(PlayerState.skill(player,"defense")==2 && PlayerState.souls(player)==42,"server price");
                System.out.println("TAS_CHECK_SLEEP_OK duplicate upgrade rejected, slept through night, skill 2, 42 souls");
            });
        }
        if (!result.isDone()) return false;
        result.join();
        return true;
    }
}
