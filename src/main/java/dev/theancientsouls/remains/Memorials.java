package dev.theancientsouls.remains;

import io.netty.buffer.ByteBuf;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;

/** Owner-only summary requests. Neither direction carries a player id or an inventory. */
public final class Memorials {
    private Memorials() {}

    private record Query(int sequence, int page) implements CustomPacketPayload {
        static final Type<Query> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "memorial_query"));
        @Override public Type<Query> type() { return TYPE; }
    }

    private record Result(int sequence, MemorialPage page) implements CustomPacketPayload {
        static final Type<Result> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "memorial_page"));
        @Override public Type<Result> type() { return TYPE; }
    }

    private static final StreamCodec<ByteBuf, MemorialPage.Entry> ENTRY_CODEC = StreamCodec.of((buf, row) -> {
        VAR_INT.encode(buf, row.id());
        ByteBufCodecs.STRING_UTF8.encode(buf, row.dimension());
        buf.writeBoolean(row.position() != null);
        if (row.position() != null) BlockPos.STREAM_CODEC.encode(buf, row.position());
        buf.writeByte(row.logout() ? 2 : row.exchanged() ? 1 : 0);
        VAR_INT.encode(buf, row.souls());
        VAR_INT.encode(buf, row.items());
        VAR_INT.encode(buf, row.accessories());
        buf.writeBoolean(row.entrance() != null);
        if (row.entrance() != null) BlockPos.STREAM_CODEC.encode(buf, row.entrance());
    }, buf -> new MemorialPage.Entry(VAR_INT.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf),
            buf.readBoolean() ? BlockPos.STREAM_CODEC.decode(buf) : null, switch (buf.readUnsignedByte()) {
                case 0 -> MemorialPage.State.PENDING;
                case 1 -> MemorialPage.State.EXCHANGED;
                case 2 -> MemorialPage.State.LOGOUT;
                default -> throw new IllegalArgumentException("Unknown memorial state");
            },
            VAR_INT.decode(buf), VAR_INT.decode(buf), VAR_INT.decode(buf),
            buf.readBoolean() ? BlockPos.STREAM_CODEC.decode(buf) : null));

    static final StreamCodec<ByteBuf, MemorialPage> PAGE_CODEC = StreamCodec.composite(
            VAR_INT, MemorialPage::page, VAR_INT, MemorialPage::total,
            ENTRY_CODEC.apply(ByteBufCodecs.list(MemorialPage.PAGE_SIZE)), MemorialPage::entries, MemorialPage::new);

    // Network handlers and the drain both run on the server thread. Keep just the most recent click
    // per live player instance; a respawn or reconnect must not inherit an outstanding query.
    // Entity.equals compares numeric entity ids, which can be reused by the respawn clone.
    private static final Map<ServerPlayer, Query> PENDING = new IdentityHashMap<>();

    public static void register(IEventBus bus) {
        bus.addListener(Memorials::network);
        NeoForge.EVENT_BUS.addListener(Memorials::drain);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> PENDING.clear());
    }

    private static void network(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToServer(Query.TYPE, StreamCodec.composite(
                VAR_INT, Query::sequence, VAR_INT, Query::page, Query::new), (query, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player && dev.theancientsouls.core.StateSync.owner(ctx,player))
                PENDING.put(player, query);
        });
        registrar.playToClient(Result.TYPE, StreamCodec.composite(
                VAR_INT, Result::sequence, PAGE_CODEC, Result::page, Result::new),
                (result, ctx) -> Client.receive(result, ctx));
    }

    private static void drain(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() % 4 != 0 || PENDING.isEmpty()) return;
        var pending = PENDING.entrySet().iterator();
        while (pending.hasNext()) {
            var entry = pending.next();
            var player = entry.getKey();
            var query = entry.getValue();
            pending.remove();
            if (player.hasDisconnected() || server.getPlayerList().getPlayer(player.getUUID()) != player) continue;
            PacketDistributor.sendToPlayer(player, new Result(query.sequence(), MemorialPage.read(player, query.page())));
        }
    }

    /** Opens the journal from the current client screen. */
    public static void request() { Client.open(); }

    static void request(int page) { Client.send(page); }

    // Keep client references out of common class initialization and never cache a player or a page.
    private static final class Client {
        private static int sequence;

        static void open() {
            var mc = Minecraft.getInstance();
            if (mc.player == null || mc.getConnection() == null) return;
            if (!(mc.screen instanceof MemorialScreen)) mc.setScreen(new MemorialScreen(mc.screen));
            send(0);
        }

        static void send(int page) {
            var mc = Minecraft.getInstance();
            if (mc.player != null && mc.getConnection() != null && mc.screen instanceof MemorialScreen)
                PacketDistributor.sendToServer(new Query(++sequence, page));
        }

        static void receive(Result result, IPayloadContext ctx) {
            var mc = Minecraft.getInstance();
            if (result.sequence() == sequence && mc.player != null && mc.getConnection() == ctx.listener()
                    && mc.player == ctx.player() && mc.screen instanceof MemorialScreen screen)
                screen.accept(result.page());
        }
    }
}
