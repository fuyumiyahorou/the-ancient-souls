package dev.theancientsouls.ecology;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Server-only spawn policy. Existing entities keep their saved traits across successful or failed reloads. */
@EventBusSubscriber(modid = MOD_ID)
public final class EliteConfig {
    private static final Logger LOG = LogUtils.getLogger();
    static final ResourceLocation PATH = ResourceLocation.fromNamespaceAndPath(MOD_ID, "elites/defaults.json");
    private static final int MAX_BYTES = 16384;
    private static volatile EliteRules active = EliteRules.DEFAULTS;
    private static String problem = "";

    private EliteConfig() {}
    public static EliteRules current() { return active; }
    public static String problem() { return problem; }

    private static EliteRules read(List<Resource> layers) {
        var result = EliteRules.DEFAULTS;
        for (var layer : layers) {
            String at = EliteRules.brief(layer.sourcePackId()) + " / " + PATH;
            try (var stream = layer.open()) {
                byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) throw new IllegalArgumentException(at + " exceeds " + MAX_BYTES + " bytes");
                String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                result = EliteRules.decode(at, json, result);
            } catch (IOException failure) {
                throw new IllegalArgumentException(at + ": " + EliteRules.brief(failure.getMessage()), failure);
            }
        }
        return result;
    }

    static final class LastGood extends SavedData {
        static final Factory<LastGood> FACTORY = new Factory<>(LastGood::new, LastGood::load);
        private EliteRules rules = EliteRules.DEFAULTS;

        static LastGood load(CompoundTag tag, HolderLookup.Provider access) {
            var data = new LastGood();
            try {
                data.rules = EliteRules.decode("saved elites", tag.getString("rules"), EliteRules.DEFAULTS);
            } catch (IllegalArgumentException failure) {
                LOG.warn("[{}] Invalid saved elite settings. {}", MOD_ID, failure.getMessage());
            }
            return data;
        }

        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
            tag.putString("rules", rules.encode());
            return tag;
        }

        EliteRules rules() { return rules; }

        String reload(List<Resource> layers) {
            try {
                EliteRules next = read(layers);
                if (!rules.equals(next)) {
                    rules = next;
                    setDirty();
                }
                return "";
            } catch (IllegalArgumentException failure) {
                return failure.getMessage();
            }
        }
    }

    private static void apply(MinecraftServer server) {
        var data = server.overworld().getDataStorage().computeIfAbsent(LastGood.FACTORY, MOD_ID + "_elites");
        problem = data.reload(server.getResourceManager().getResourceStack(PATH));
        active = data.rules();
        if (!problem.isEmpty()) LOG.warn("[{}] Keeping this world's last valid elite rules. {}", MOD_ID, problem);
        LOG.info("[{}] Elite rules applied. Fallback={} {}", MOD_ID, !problem.isEmpty(), active.encode());
    }

    @SubscribeEvent public static void start(ServerStartingEvent event) { apply(event.getServer()); }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        active = EliteRules.DEFAULTS;
        problem = "";
    }

    @SubscribeEvent public static void sync(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) apply(event.getPlayerList().getServer());
        if (!problem.isEmpty()) event.getRelevantPlayers().filter(p -> p.hasPermissions(2))
                .forEach(p -> p.sendSystemMessage(Component.translatable("elite." + MOD_ID + ".invalid", problem)));
    }

    @SubscribeEvent public static void command(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("taselites").requires(s -> s.hasPermission(2)).executes(ctx -> {
            if (!problem.isEmpty())
                ctx.getSource().sendFailure(Component.translatable("elite." + MOD_ID + ".invalid", problem));
            ctx.getSource().sendSuccess(() -> Component.literal(active.encode()), false);
            return problem.isEmpty() ? 1 : 0;
        }));
    }
}
