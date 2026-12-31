package dev.theancientsouls.expedition;

import io.netty.buffer.ByteBuf;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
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

/** The same public projection as /taspressure. No dimension, player ID or world data in the query. */
public final class PressureView {
    public static final int LAST_STAGE = 5;

    private PressureView() {}

    public enum Hint {
        NETHER("nether"), END("end"), HUNT("hunt"), COMPLETE("complete");

        private final String key;
        Hint(String key) { this.key = key; }
        public Component message() { return Component.translatable("pressure."+MOD_ID+"."+key); }
    }

    /** The server's stage includes retained unlocks. Neither score alone determines it. */
    public record Progress(int hundredths, int adventureHundredths, int bossCount, int stage, Hint hint) {
        public Progress {
            if (hundredths < 0 || hundredths > 10_000 || adventureHundredths < 0
                    || adventureHundredths > hundredths || bossCount < 0
                    || stage < 0 || stage > LAST_STAGE || hint == null
                    || (stage == LAST_STAGE) != (hint == Hint.COMPLETE))
                throw new IllegalArgumentException("Invalid expedition progress");
        }

        public boolean unlocked(int index) {
            return index>=0 && index<=stage;
        }

        public boolean retainedUnlocks() {
            return adventureHundredths < 100 * WorldPressure.threshold(stage)
                    || bossCount < WorldPressure.requiredBosses(stage);
        }

        public String pointsText() { return format(hundredths); }
        public String adventureText() { return format(adventureHundredths); }

        private static String format(int hundredths) {
            int fraction = hundredths % 100;
            return hundredths / 100 + (fraction < 10 ? ".0" : ".") + fraction;
        }
    }

    private record Query(int sequence) implements CustomPacketPayload {
        static final Type<Query> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"pressure_query"));
        @Override public Type<Query> type() { return TYPE; }
    }

    private record Reply(int sequence, Progress progress) implements CustomPacketPayload {
        static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"pressure_reply"));
        @Override public Type<Reply> type() { return TYPE; }
    }

    static final StreamCodec<ByteBuf,Progress> PROGRESS_CODEC = StreamCodec.of((buf,progress) -> {
        VAR_INT.encode(buf,progress.hundredths());
        VAR_INT.encode(buf,progress.adventureHundredths());
        VAR_INT.encode(buf,progress.bossCount());
        buf.writeByte(progress.stage());
        buf.writeByte(progress.hint().ordinal());
    },buf -> {
        int value = VAR_INT.decode(buf), adventure = VAR_INT.decode(buf), bosses = VAR_INT.decode(buf);
        int stage = buf.readUnsignedByte(), hint = buf.readUnsignedByte();
        var hints = Hint.values();
        if (hint >= hints.length) throw new IllegalArgumentException("Invalid expedition hint");
        return new Progress(value,adventure,bosses,stage,hints[hint]);
    });

    // Default network handlers execute on the main thread. Coalesce rapid refresh clicks,
    // and never retain a request across a reconnect, respawn or server shutdown.
    private static final Map<ServerPlayer,Query> PENDING = new IdentityHashMap<>();

    public static void register(IEventBus bus) {
        bus.addListener(PressureView::network);
        NeoForge.EVENT_BUS.addListener(PressureView::reply);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> PENDING.clear());
    }

    private static void network(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToServer(Query.TYPE,StreamCodec.composite(VAR_INT,Query::sequence,Query::new),
                (query,ctx) -> {
                    if (ctx.player() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                            && dev.theancientsouls.core.StateSync.owner(ctx,player)) PENDING.put(player,query);
                });
        registrar.playToClient(Reply.TYPE,StreamCodec.composite(
                VAR_INT,Reply::sequence,PROGRESS_CODEC,Reply::progress,Reply::new),
                (reply,ctx) -> Client.receive(reply,ctx));
    }

    private static void reply(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (PENDING.isEmpty() || server.getTickCount() % 4 != 0) return;
        var progress = WorldPressure.overview(server.overworld());
        var iterator = PENDING.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var player = entry.getKey();
            int sequence = entry.getValue().sequence();
            iterator.remove();
            if (progress == null || !player.isAlive() || player.isRemoved() || player.hasDisconnected()
                    || server.getPlayerList().getPlayer(player.getUUID()) != player) continue;
            PacketDistributor.sendToPlayer(player,new Reply(sequence,progress));
        }
    }

    public static void request(int sequence) { PacketDistributor.sendToServer(new Query(sequence)); }

    private static final class Client {
        static void receive(Reply reply, IPayloadContext ctx) {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (mc.player != null && mc.player == ctx.player() && mc.getConnection() == ctx.listener()
                    && mc.screen instanceof dev.theancientsouls.clienthud.PressureScreen screen)
                screen.accept(reply.sequence(),reply.progress());
        }
    }
}
