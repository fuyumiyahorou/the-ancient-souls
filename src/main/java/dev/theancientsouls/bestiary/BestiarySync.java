package dev.theancientsouls.bestiary;

import dev.theancientsouls.core.StateSync;
import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;

/** The request contains no player, unlock or reward fields. A query burst costs at most one
 * bounded snapshot every five ticks per connection. Incremental updates are absolute values. */
@EventBusSubscriber(modid=MOD_ID)
public final class BestiarySync {
    private BestiarySync() {}
    static final int LIMIT=512;
    private static final Map<ServerPlayer,Integer> PENDING=new IdentityHashMap<>();

    record Query(int token) implements CustomPacketPayload {
        static final Type<Query> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"bestiary_request"));
        @Override public Type<Query> type() { return TYPE; }
    }

    record Row(String id,int kills,int variants) implements CustomPacketPayload {
        static final Type<Row> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"bestiary_delta"));
        @Override public Type<Row> type() { return TYPE; }
    }
    record Snapshot(int token,List<Row> entries) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"bestiary_snapshot"));
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    static final StreamCodec<ByteBuf,Row> ROW=StreamCodec.composite(
            ByteBufCodecs.stringUtf8(80),Row::id, VAR_INT,Row::kills,ByteBufCodecs.BYTE,row->(byte)row.variants,
            (id,count,bits)->new Row(id,count,bits));
    static final StreamCodec<ByteBuf,List<Row>> ROWS=ROW.apply(ByteBufCodecs.list(LIMIT));

    public static void register(RegisterPayloadHandlersEvent event) {
        var channel=event.registrar("1");
        channel.playToServer(Query.TYPE,VAR_INT.map(Query::new,Query::token),(query,ctx)->{
            if (ctx.player() instanceof ServerPlayer p && dev.theancientsouls.core.StateSync.owner(ctx,p) && !(p instanceof FakePlayer))
                PENDING.put(p,query.token);
        });
        channel.playToClient(Snapshot.TYPE,StreamCodec.composite(VAR_INT,Snapshot::token,ROWS,Snapshot::entries,Snapshot::new),
                (packet,ctx)->{ if (StateSync.current(ctx)) accept(packet); });
        channel.playToClient(Row.TYPE,ROW,(row,ctx)->{ if (StateSync.current(ctx)) apply(row); });
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) { PENDING.clear(); }

    @SubscribeEvent public static void drain(ServerTickEvent.Post event) {
        var server=event.getServer();
        if (PENDING.isEmpty() || server.getTickCount()%5!=0) return;
        var cursor=PENDING.entrySet().iterator();
        while (cursor.hasNext()) {
            var pending=cursor.next();
            var p=pending.getKey();
            int token=pending.getValue();
            cursor.remove();
            if (p.hasDisconnected() || server.getPlayerList().getPlayer(p.getUUID())!=p) continue;
            PacketDistributor.sendToPlayer(p,new Snapshot(token,BestiaryLedger.snapshot(p)));
        }
    }

    static void send(ServerPlayer p,Row row) {
        if (p.connection!=null && p.connection.hasChannel(Row.TYPE)) PacketDistributor.sendToPlayer(p,row);
    }

    // Client thread only, including payload handlers. No client types are linked on a dedicated server.
    private static final Map<String,Row> DISPLAY=new HashMap<>();
    private static int serial;
    private static boolean ready;

    public static void clear() {
        DISPLAY.clear();
        ready=false;
        serial++;
    }

    public static void request() {
        clear();
        PacketDistributor.sendToServer(new Query(serial));
    }

    private static void accept(Snapshot packet) {
        if (packet.token!=serial) return;
        DISPLAY.clear();
        for (var row:packet.entries) apply(row);
        ready=true;
    }

    static void apply(Row row) {
        if (row.kills<=0 || (row.variants & ~63)!=0 || Bestiary.byId(row.id)==null) return;
        var prev=DISPLAY.get(row.id);
        if (prev==null || row.kills>=prev.kills) DISPLAY.put(row.id,row);
    }

    public static boolean ready() { return ready; }
    public static int kills(String id) { var row=DISPLAY.get(id); return row==null?0:row.kills; }
    public static int variants(String id) { var row=DISPLAY.get(id); return row==null?0:row.variants; }
}
