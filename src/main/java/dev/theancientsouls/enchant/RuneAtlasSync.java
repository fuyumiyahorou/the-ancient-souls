package dev.theancientsouls.enchant;

import dev.theancientsouls.realms.RealmRunes;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;

/** Read-only knowledge snapshot. The request identifies a live ledger, never a player or a rune. */
public final class RuneAtlasSync {
    private RuneAtlasSync() {}

    private record Query(int window, int revision, int knowledge, int serial) implements CustomPacketPayload {
        static final Type<Query> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"atlas_query"));
        @Override public Type<Query> type() { return TYPE; }
    }

    // Server thread only. A newer request supersedes any outstanding request for this instance.
    private record Pending(Ledger menu, ServerGamePacketListenerImpl connection, Query query) {}
    private static final Map<ServerPlayer,Pending> PENDING=new IdentityHashMap<>();

    private record Known(int window, int revision, int serial, List<String> ids) implements CustomPacketPayload {
        static final Type<Known> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"atlas_known"));
        @Override public Type<Known> type() { return TYPE; }
    }

    public static void register(IEventBus bus) {
        bus.addListener(RuneAtlasSync::network);
        NeoForge.EVENT_BUS.addListener(RuneAtlasSync::drain);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> PENDING.clear());
    }

    private static void network(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Query.TYPE,StreamCodec.composite(
                VAR_INT,Query::window,VAR_INT,Query::revision,VAR_INT,Query::knowledge,
                VAR_INT,Query::serial,Query::new),RuneAtlasSync::read);
        registrar.playToClient(Known.TYPE,StreamCodec.composite(
                VAR_INT,Known::window,VAR_INT,Known::revision,VAR_INT,Known::serial,
                ByteBufCodecs.stringUtf8(128).apply(ByteBufCodecs.list(WorkshopRules.MAX_RUNES)),Known::ids,Known::new),
                (reply,ctx) -> Client.receive(reply,ctx));
    }

    private static void read(Query query, IPayloadContext ctx) {
        if (!(ctx.player() instanceof ServerPlayer player) || player instanceof FakePlayer || !dev.theancientsouls.core.StateSync.owner(ctx,player)
                || !(player.containerMenu instanceof Ledger ledger) || !matches(ledger,query)) return;
        PENDING.put(player,new Pending(ledger,player.connection,query));
    }

    private static boolean matches(Ledger menu,Query query) {
        return menu.containerId==query.window() && menu.revision()==query.revision()
                && menu.knowledgeVersion()==query.knowledge();
    }

    private static void drain(ServerTickEvent.Post event) {
        var server=event.getServer();
        if (PENDING.isEmpty() || server.getTickCount()%4!=0) return;
        var entries=PENDING.entrySet().iterator();
        while (entries.hasNext()) {
            var entry=entries.next();
            var player=entry.getKey();
            var pending=entry.getValue();
            entries.remove();
            if (player.connection!=pending.connection() || player.hasDisconnected()
                    || server.getPlayerList().getPlayer(player.getUUID())!=player
                    || player.containerMenu!=pending.menu() || !matches(pending.menu(),pending.query())
                    || !pending.menu().stillValid(player)) continue;
            send(player,pending.query());
        }
    }

    private static void send(ServerPlayer player,Query query) {
        var registry=player.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var learned=Workshop.current().runes().entrySet().stream()
                .filter(row -> !RuneTiers.STANDARD.equals(row.getValue().tier()))
                .map(row -> row.getKey())
                .filter(id -> registry.getHolder(ResourceLocation.parse(id))
                        .filter(key -> RealmRunes.knows(player,key)).isPresent())
                .toList();
        PacketDistributor.sendToPlayer(player,new Known(query.window(),query.revision(),query.serial(),learned));
    }

    static void request(Ledger ledger,int serial) {
        PacketDistributor.sendToServer(new Query(ledger.containerId,ledger.revision(),ledger.knowledgeVersion(),serial));
    }

    private static final class Client {
        static void receive(Known reply, IPayloadContext ctx) {
            var mc=Minecraft.getInstance();
            if (mc.getConnection()!=ctx.listener() || mc.player==null || mc.player!=ctx.player()
                    || !(mc.screen instanceof LedgerScreen screen) || mc.player.containerMenu!=screen.getMenu()
                    || screen.getMenu().containerId!=reply.window() || screen.getMenu().revision()!=reply.revision()) return;
            screen.atlasReply(reply.serial(),reply.ids());
        }
    }
}
