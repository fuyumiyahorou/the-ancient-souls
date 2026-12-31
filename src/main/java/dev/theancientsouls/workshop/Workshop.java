package dev.theancientsouls.workshop;

import com.mojang.logging.LogUtils;
import dev.theancientsouls.enchant.BookPlan;
import dev.theancientsouls.equipment.AnvilRepairs;
import io.netty.buffer.ByteBuf;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.ChestMenu;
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
public final class Workshop {
    private static final Logger LOG = LogUtils.getLogger();
    static final ResourceLocation PATH = ResourceLocation.fromNamespaceAndPath(MOD_ID,"workshop/defaults.json");
    private static final int MAX_BYTES = 32768;
    private static volatile Thread owner;
    static volatile WorkshopRules active = WorkshopRules.DEFAULTS;
    private static volatile View client = new View(WorkshopRules.DEFAULTS,false);
    private static String problem = "";
    private record View(WorkshopRules values, boolean fallback) {}

    private Workshop() {}
    public static WorkshopRules current() {
        return Thread.currentThread() == owner || net.neoforged.fml.loading.FMLEnvironment.dist
                == net.neoforged.api.distmarker.Dist.DEDICATED_SERVER ? active : client.values();
    }
    public static boolean clientFallback() { return client.fallback(); }
    public static String problem() { return problem; }
    public static void disconnect() { client = new View(WorkshopRules.DEFAULTS,false); }

    record Snapshot(String json, boolean fallback) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"workshop"));
        static final StreamCodec<ByteBuf,Snapshot> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(WorkshopCodec.MAX_SNAPSHOT),Snapshot::json,ByteBufCodecs.BOOL,Snapshot::fallback,Snapshot::new);
        WorkshopRules rules() { return WorkshopCodec.decode("server",json,WorkshopRules.DEFAULTS); }
        // Clients can receive the same rules again on /reload or failed pack fallback.
        // Match the server's identity semantics so a no-op cannot invalidate open previews.
        WorkshopRules resolve(WorkshopRules previous) {
            var next=rules();
            return previous.equals(next) ? previous : next;
        }
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        // Version 2 clients cannot interpret rune families and tier unlocks.
        event.registrar("3").playToClient(Snapshot.TYPE,Snapshot.CODEC,
                (packet,ctx) -> {
                    if (dev.theancientsouls.core.StateSync.current(ctx))
                        client = new View(packet.resolve(client.values()),packet.fallback());
                });
    }

    // Each layer is partial. Starting from defaults on every load also clears removed overrides.
    private static WorkshopRules read(MinecraftServer server, List<Resource> layers) {
        WorkshopRules result = WorkshopRules.DEFAULTS;
        for (Resource layer : layers) {
            String at = layer.sourcePackId()+" / "+PATH;
            try (var stream = layer.open()) {
                byte[] bytes = stream.readNBytes(MAX_BYTES+1);
                if (bytes.length>MAX_BYTES) throw new IllegalArgumentException(at+" exceeds "+MAX_BYTES+" bytes");
                String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                result = WorkshopCodec.decode(at,json,result);
                validate(server,at,result);
            } catch (IOException failure) {
                throw new IllegalArgumentException(at+" : "+failure.getMessage(),failure);
            }
        }
        return result;
    }

    private static void validate(MinecraftServer server, String source, WorkshopRules rules) {
        var registry = server.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        for (var entry : rules.runes().entrySet()) {
            String key = entry.getKey();
            if (!registry.containsKey(ResourceLocation.parse(key)))
                throw new IllegalArgumentException(source+" $.runes."+key+" unknown enchantment");
            // An unlisted enchantment implicitly owns a standard elbow with its own ID.
            // Require it to opt into the group before another member can redefine that shape.
            String family = entry.getValue().family();
            if (!rules.runes().containsKey(family) && registry.containsKey(ResourceLocation.parse(family)))
                throw new IllegalArgumentException(source+" $.runes."+key+".family configure "+family+" first");
        }
    }

    private static boolean isWorkshop(ChestMenu menu) {
        var id = BuiltInRegistries.MENU.getKey(menu.getType());
        return id != null && MOD_ID.equals(id.getNamespace()) && switch (id.getPath()) {
            case "assembly_table", "enchantment_ledger", "rune_table", "rune_grindstone" -> true;
            default -> false;
        };
    }

    // Stored once per world. In particular, a bad pack at startup cannot inherit another world's prices.
    static final class LastGood extends SavedData {
        private static final Factory<LastGood> FACTORY = new Factory<>(LastGood::new,LastGood::load);
        private WorkshopRules rules = WorkshopRules.DEFAULTS;

        static LastGood load(CompoundTag tag, HolderLookup.Provider access) {
            var data = new LastGood();
            try {
                // 0.23/0.24 saved 36 resolved keys with no per-field provenance. Fill missing keys
                // from today's defaults but keep every stored value, including ember_steel level 18.
                String saved = tag.getString("rules");
                data.rules = WorkshopCodec.decode("saved workshop",saved,WorkshopRules.DEFAULTS);
                if (!WorkshopCodec.encode(data.rules).equals(saved)) data.setDirty();
            } catch (IllegalArgumentException failure) {
                LOG.warn("[{}] Invalid saved settings. {}",MOD_ID,failure.getMessage());
            }
            return data;
        }
        @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
            tag.putString("rules",WorkshopCodec.encode(rules));
            return tag;
        }

        Reload reload(MinecraftServer server, List<Resource> layers) {
            try {
                var next = read(server,layers);
                if (!rules.equals(next)) {
                    rules = next;
                    setDirty();
                }
                return new Reload(rules,"");
            } catch (IllegalArgumentException failure) {
                // No layer from a rejected stack can leak into the last successful snapshot.
                try {
                    validate(server,"saved workshop",rules);
                    return new Reload(rules,failure.getMessage());
                } catch (IllegalArgumentException removed) {
                    LOG.warn("[{}] {}. Using defaults.",MOD_ID,removed.getMessage());
                    return new Reload(WorkshopRules.DEFAULTS,failure.getMessage());
                }
            }
        }
    }

    record Reload(WorkshopRules rules, String problem) {}

    private static void apply(MinecraftServer server) {
        var old = server.overworld().getDataStorage().computeIfAbsent(LastGood.FACTORY,MOD_ID+"_workshop");
        var result = old.reload(server,server.getResourceManager().getResourceStack(PATH));
        WorkshopRules next = result.rules();
        problem = result.problem();
        if (!problem.isEmpty()) LOG.warn("[{}] Workshop rejected. {}",MOD_ID,problem);
        if (!active.equals(next)) {
            for (var p : server.getPlayerList().getPlayers()) {
                if (p.containerMenu instanceof dev.theancientsouls.remains.StationInputs
                        || p.containerMenu instanceof ChestMenu chest && isWorkshop(chest)
                        || p.containerMenu instanceof AnvilMenu m && (BookPlan.accepts(m.getSlot(0).getItem(),m.getSlot(1).getItem())
                            || AnvilRepairs.accepts(m.getSlot(0).getItem()))) {
                    // Close before swapping rules so each menu returns only its real inputs.
                    p.closeContainer();
                    p.displayClientMessage(Component.translatable("workshop."+MOD_ID+".closed"),false);
                }
            }
        }
        if (!next.equals(active)) {
            active = next;
            server.getPlayerList().getPlayers().forEach(dev.theancientsouls.equipment.EquippedRunes::refresh);
        }
        LOG.info("[{}] Workshop applied. Fallback={} {}", MOD_ID,!problem.isEmpty(),summary());
    }

    private static String summary() {
        var runes = active.runes().values();
        long advanced = runes.stream().filter(r -> r.tier().equals("advanced")).count();
        long pinnacle = runes.stream().filter(r -> r.tier().equals("pinnacle")).count();
        return "materials="+active.materials().size()+", weights="+active.weights().size()+", runes="+runes.size()
                +", standard="+(runes.size()-advanced-pinnacle)+", advanced="+advanced+", pinnacle="+pinnacle;
    }

    @SubscribeEvent public static void start(ServerStartingEvent event) {
        owner = Thread.currentThread();
        apply(event.getServer());
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        active = WorkshopRules.DEFAULTS;
        owner = null;
        problem = "";
    }

    @SubscribeEvent public static void sync(OnDatapackSyncEvent event) {
        if (event.getPlayer()==null) apply(event.getPlayerList().getServer());
        var message = new Snapshot(WorkshopCodec.encode(active),!problem.isEmpty());
        event.getRelevantPlayers().forEach(p -> {
            if (p instanceof FakePlayer || !p.connection.hasChannel(Snapshot.TYPE)) return;
            PacketDistributor.sendToPlayer(p,message);
            if (!problem.isEmpty() && p.hasPermissions(2))
                p.sendSystemMessage(Component.translatable("workshop."+MOD_ID+".invalid",problem));
        });
    }

    @SubscribeEvent public static void command(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("tasworkshop").requires(s -> s.hasPermission(2)).executes(ctx -> {
            if (!problem.isEmpty())
                ctx.getSource().sendFailure(Component.translatable("workshop."+MOD_ID+".invalid",problem));
            ctx.getSource().sendSuccess(() -> Component.literal(summary()),false);
            return problem.isEmpty() ? 1 : 0;
        }).then(Commands.literal("rune").then(Commands.argument("id",ResourceLocationArgument.id())
                .suggests((ctx,builder) -> SharedSuggestionProvider.suggestResource(
                        active.runes().keySet().stream().sorted().map(ResourceLocation::parse),builder))
                .executes(ctx -> {
                    var source = ctx.getSource();
                    if (!problem.isEmpty())
                        source.sendFailure(Component.translatable("workshop."+MOD_ID+".invalid",problem));
                    String id = ResourceLocationArgument.getId(ctx,"id").toString();
                    var rune = active.runes().get(id);
                    if (rune==null) {
                        source.sendFailure(Component.translatable("workshop."+MOD_ID+".unconfigured",id));
                        return 0;
                    }
                    source.sendSuccess(() -> Component.literal(id+" tier="+rune.tier()+", family="+rune.family()
                            +", shape="+rune.shape()+", cap="+rune.cap()),false);
                    return problem.isEmpty() ? 1 : 0;
                }))));
    }
}
