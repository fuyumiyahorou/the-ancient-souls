package dev.theancientsouls.balance;

import com.mojang.logging.LogUtils;
import dev.theancientsouls.enchant.BookPlan;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Read only the committed resource manager. A failed vanilla reload never publishes staged values. */
@EventBusSubscriber(modid = MOD_ID)
public final class Balance {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation PATH = ResourceLocation.fromNamespaceAndPath(MOD_ID,"balance/defaults.json");
    private static final int MAX_BYTES = 16384;
    private static volatile Rules active = Rules.DEFAULTS;
    private static volatile View client = new View(Rules.DEFAULTS,false);
    private static String problem = "";
    private record View(Rules values, boolean fallback) {}

    private Balance() {}
    static Rules active() { return active; }
    static Rules remote() { return client.values(); }
    public static boolean clientFallback() { return client.fallback(); }
    public static String problem() { return problem; }
    static void disconnect() { client = new View(Rules.DEFAULTS,false); }

    private record Snapshot(String json, boolean fallback) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"balance"));
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Snapshot.TYPE,
                net.minecraft.network.codec.StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(2048),Snapshot::json,ByteBufCodecs.BOOL,Snapshot::fallback,Snapshot::new),
                (packet,ctx) -> {
                    if (dev.theancientsouls.core.StateSync.current(ctx))
                        client = new View(RuleCodec.decode("server",packet.json(),Rules.DEFAULTS),packet.fallback());
                });
    }

    // Each layer is partial. Starting from defaults on every load also clears removed overrides.
    static Rules read(ResourceManager resources) {
        Rules result = Rules.DEFAULTS;
        List<Resource> layers = resources.getResourceStack(PATH);
        for (Resource layer : layers) {
            String at = layer.sourcePackId()+" / "+PATH;
            try (var stream = layer.open()) {
                byte[] bytes = stream.readNBytes(MAX_BYTES+1);
                if (bytes.length>MAX_BYTES) throw new IllegalArgumentException(at+" exceeds "+MAX_BYTES+" bytes");
                String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                result = RuleCodec.decode(at,json,result);
            } catch (IOException failure) {
                throw new IllegalArgumentException(at+" : "+failure.getMessage(),failure);
            }
        }
        return result;
    }

    // Stored once per world. In particular, a bad pack at startup cannot inherit another world's prices.
    private static final class LastGood extends SavedData {
        private static final Factory<LastGood> FACTORY = new Factory<>(LastGood::new,LastGood::load);
        private Rules rules = Rules.DEFAULTS;

        private static LastGood load(CompoundTag tag, HolderLookup.Provider access) {
            var data = new LastGood();
            try {
                data.rules = RuleCodec.decode("saved balance",tag.getString("rules"),Rules.DEFAULTS);
            } catch (IllegalArgumentException failure) {
                LOG.warn("[{}] Invalid saved settings. {}",MOD_ID,failure.getMessage());
            }
            return data;
        }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
            tag.putString("rules",RuleCodec.encode(rules));
            return tag;
        }
    }

    private static void apply(MinecraftServer server) {
        var old = server.overworld().getDataStorage().computeIfAbsent(LastGood.FACTORY,MOD_ID+"_balance");
        Rules next;
        try {
            next = read(server.getResourceManager());
            problem = "";
            if (!old.rules.equals(next)) {
                old.rules = next;
                old.setDirty();
            }
        } catch (IllegalArgumentException failure) {
            problem = failure.getMessage();
            LOG.warn("[{}] Balance rejected. Keeping this world's last valid rules. {}",MOD_ID,problem);
            next = old.rules;
        }
        if (active.anvilPercent() != next.anvilPercent()) {
            for (var p : server.getPlayerList().getPlayers()) {
                if (p.containerMenu instanceof AnvilMenu m && BookPlan.accepts(m.getSlot(0).getItem(),m.getSlot(1).getItem())) {
                    // Vanilla returns both real inputs. The virtual result is never taken.
                    p.closeContainer();
                    p.displayClientMessage(Component.translatable("balance."+MOD_ID+".anvil_closed"),false);
                }
            }
        }
        if (!next.equals(active)) active = next;
        LOG.info("[{}] Balance applied. Fallback={} {}", MOD_ID,!problem.isEmpty(),RuleCodec.encode(active));
    }

    @SubscribeEvent public static void start(ServerStartingEvent event) { apply(event.getServer()); }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        active = Rules.DEFAULTS;
        problem = "";
    }

    @SubscribeEvent public static void sync(OnDatapackSyncEvent event) {
        if (event.getPlayer()==null) apply(event.getPlayerList().getServer());
        var message = new Snapshot(RuleCodec.encode(active),!problem.isEmpty());
        event.getRelevantPlayers().forEach(p -> {
            if (p instanceof FakePlayer || !p.connection.hasChannel(Snapshot.TYPE)) return;
            PacketDistributor.sendToPlayer(p,message);
            if (!problem.isEmpty() && p.hasPermissions(2))
                p.sendSystemMessage(Component.translatable("balance."+MOD_ID+".invalid",problem));
        });
    }

    @SubscribeEvent public static void command(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("tasrules").requires(s -> s.hasPermission(2)).executes(ctx -> {
            if (!problem.isEmpty())
                ctx.getSource().sendFailure(Component.translatable("balance."+MOD_ID+".invalid",problem));
            ctx.getSource().sendSuccess(() -> Component.literal(RuleCodec.encode(active)),false);
            return problem.isEmpty() ? 1 : 0;
        }));
    }
}
