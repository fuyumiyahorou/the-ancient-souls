package dev.theancientsouls.performance;

import dev.theancientsouls.TheAncientSouls;
import java.util.Locale;
import java.util.StringJoiner;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Read the existing server samples on demand. No extra server tick listener or network channel. */
@EventBusSubscriber(modid = TheAncientSouls.MOD_ID)
public final class Performance {
    private static final String[] CANDIDATES = {
        "ferritecore", "lithium", "modernfix", "embeddium", "sodium", "immediatelyfast", "entityculling", "moreculling"
    };

    private Performance() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("tasperf")
            .requires(Performance::allowed)
            .executes(ctx -> report(ctx.getSource())));
    }

    private static boolean allowed(CommandSourceStack source) {
        var player = source.getPlayer();
        return source.hasPermission(2) || player != null && source.getServer().isSingleplayerOwner(player.getGameProfile());
    }

    private static int report(CommandSourceStack source) {
        var server = source.getServer();
        Timings tick = Timings.from(server.getTickTimesNanos());
        source.sendSuccess(() -> tick.describe("server"), false);
        source.sendSuccess(() -> message("budget",
            String.format(Locale.ROOT, "%.2f", server.tickRateManager().nanosecondsPerTick() / 1e6), heap()), false);
        source.sendSuccess(() -> loaded(), false);
        return tick.count();
    }

    static Component message(String key, Object... args) {
        return Component.translatable("performance.the_ancient_souls." + key, args);
    }

    static Component heap() {
        Runtime runtime = Runtime.getRuntime();
        long used = runtime.totalMemory() - runtime.freeMemory();
        return message("heap", used >> 20, runtime.maxMemory() >> 20);
    }

    static Component loaded() {
        StringJoiner installed = new StringJoiner(", ");
        for (String id : CANDIDATES) {
            if (ModList.get().isLoaded(id)) installed.add(id);
        }
        return message("loaded", installed.length() == 0 ? message("none") : Component.literal(installed.toString()));
    }
}
