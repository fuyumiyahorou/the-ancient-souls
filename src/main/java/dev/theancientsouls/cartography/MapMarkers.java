package dev.theancientsouls.cartography;

import dev.theancientsouls.abyss.AbyssSite;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.remains.MemorialPage;
import dev.theancientsouls.travel.Travel;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;

/** The sender cannot choose another owner, dimension, site or chunk. No terrain is requested. */
public final class MapMarkers {
    private MapMarkers() {}
    static final int PAGE_SIZE = 64;
    static final int MAX_PAGES = 64;
    public static final int MAX_MARKS = MAX_PAGES * PAGE_SIZE;
    public static final int MAX_SCANNED_PER_SOURCE = 4 * MAX_MARKS;
    private static final int MIN_INTERVAL = 20;
    private static final Map<ServerPlayer,Delivery> PENDING = new IdentityHashMap<>();

    /** Installed on the game thread during physical client setup, before any play connection. */
    record Bridge(BiConsumer<Page,IPayloadContext> receive,Runnable request,Supplier<MarkerIndex> visible) {}
    private static Bridge bridge;

    static void install(Bridge callbacks) {
        if (bridge != null) throw new IllegalStateException("Map callbacks already installed");
        bridge = callbacks;
    }

    /** 0 activated waystone, 1 pending swap, 2 remaining items, 3 logout overflow. */
    public record Mark(int x,int y,int z,int kind,String alias,boolean pinned) {
        public Mark {
            if (kind < 0 || kind > 3 || !Travel.validName(alias) || kind != 0 && (pinned || !alias.isEmpty())
                    || x < -30_000_000 || x >= 30_000_000 || z < -30_000_000 || z >= 30_000_000
                    || y < -2048 || y > 2047) throw new IllegalArgumentException("Invalid map marker");
        }
    }

    private record Query(int sequence) implements CustomPacketPayload {
        static final Type<Query> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"map_query"));
        @Override public Type<Query> type() { return TYPE; }
    }

    record Page(int sequence,ResourceLocation dimension,int index,boolean last,List<Mark> marks)
            implements CustomPacketPayload {
        static final Type<Page> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"map_marks"));
        Page {
            if (index < 0 || index >= MAX_PAGES || marks.size() > PAGE_SIZE
                    || !last && (marks.size() != PAGE_SIZE || index == MAX_PAGES-1))
                throw new IllegalArgumentException("Invalid map page");
            marks = List.copyOf(marks);
        }
        @Override public Type<Page> type() { return TYPE; }
    }

    private static final StreamCodec<ByteBuf,String> ALIAS = ByteBufCodecs.stringUtf8(16);
    private static final StreamCodec<ByteBuf,Mark> MARK = StreamCodec.of((buf,mark) -> {
        buf.writeLong(BlockPos.asLong(mark.x(),mark.y(),mark.z()));
        buf.writeByte(mark.kind());
        if (mark.kind() == 0) {
            ALIAS.encode(buf,mark.alias());
            buf.writeBoolean(mark.pinned());
        }
    },buf -> {
        BlockPos pos=BlockPos.of(buf.readLong());
        int kind=buf.readUnsignedByte();
        return new Mark(pos.getX(),pos.getY(),pos.getZ(),kind,kind==0 ? ALIAS.decode(buf) : "",
                kind==0 && buf.readBoolean());
    });
    static final StreamCodec<ByteBuf,Page> PAGE = StreamCodec.composite(
            VAR_INT,Page::sequence, ResourceLocation.STREAM_CODEC,Page::dimension, VAR_INT,Page::index,
            ByteBufCodecs.BOOL,Page::last,MARK.apply(ByteBufCodecs.list(PAGE_SIZE)),Page::marks,Page::new);

    public static void register(IEventBus bus) {
        bus.addListener(MapMarkers::network);
        NeoForge.EVENT_BUS.addListener(MapMarkers::send);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> forget(e.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> forget(e.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.Clone e) -> forget(e.getOriginal()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> PENDING.clear());
    }

    private static void forget(net.minecraft.world.entity.player.Player player) {
        if (player instanceof ServerPlayer owner) PENDING.remove(owner);
    }

    private static boolean eligible(ServerPlayer player) {
        return !(player instanceof FakePlayer) && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !player.isChangingDimension() && player.connection != null && player.connection.player == player
                && player.connection.isAcceptingMessages() && !player.hasDisconnected()
                && player.serverLevel().getServer().getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private static void network(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Query.TYPE,StreamCodec.composite(VAR_INT,Query::sequence,Query::new),(query,ctx) -> {
            if (ctx.player() instanceof ServerPlayer owner && dev.theancientsouls.core.StateSync.owner(ctx,owner) && eligible(owner))
                PENDING.computeIfAbsent(owner,p -> new Delivery()).queued = query;
        });
        registrar.playToClient(Page.TYPE,PAGE,(page,ctx) -> {
            if (bridge != null) bridge.receive().accept(page,ctx);
        });
    }

    static List<Mark> collect(ServerPlayer player) {
        if (!player.serverLevel().getServer().isSameThread()) throw new IllegalStateException("Off-thread map read");
        var marks = new ArrayList<Mark>();
        if (player.level().dimension()==AbyssGates.ABYSS) {
            MemorialPage.appendMapMarkers(player,marks);
            var site=player.blockPosition();
            marks.removeIf(m->!AbyssSite.same(site,new BlockPos(m.x(),m.y(),m.z())));
            return marks;
        }
        Travel.appendMapMarkers(player,marks);
        var graves = new ArrayList<Mark>();
        MemorialPage.appendMapMarkers(player,graves);
        // Both sources keep half when saturated. Lend unused slots without changing draw order.
        int keep = Math.min(marks.size(),MAX_MARKS-Math.min(MAX_MARKS/2,graves.size()));
        marks.subList(keep,marks.size()).clear();
        marks.addAll(graves.subList(0,Math.min(graves.size(),MAX_MARKS-keep)));
        return marks;
    }

    /** Freeze each response before splitting it. A simultaneous recovery cannot shift the page boundary. */
    static final class Delivery {
        private Query queued;
        private int cooldown, index, sequence;
        private ResourceLocation dimension;
        private BlockPos site;
        private List<Mark> snapshot;

        void begin(ServerPlayer player,int sequence) {
            this.sequence = sequence;
            dimension = player.level().dimension().location();
            site=player.level().dimension()==AbyssGates.ABYSS ? player.blockPosition() : null;
            snapshot = collect(player);
            index = 0;
            cooldown = MIN_INTERVAL;
        }

        Page next() {
            if (snapshot == null) return null;
            int from = index*PAGE_SIZE;
            int to = Math.min(snapshot.size(),from+PAGE_SIZE);
            var page = new Page(sequence,dimension,index++,to == snapshot.size(),snapshot.subList(from,to));
            if (page.last()) snapshot = null;
            return page;
        }
    }

    /** Main-thread handlers coalesce repeated opens. At most one page per tick and one read per second. */
    private static void send(ServerTickEvent.Post event) {
        var it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            var entry=it.next();
            var owner=entry.getKey();
            var delivery=entry.getValue();
            if (!eligible(owner) || owner.serverLevel().getServer() != event.getServer()
                    || delivery.dimension != null && !owner.level().dimension().location().equals(delivery.dimension)) {
                it.remove();
                continue;
            }
            if (delivery.cooldown > 0) delivery.cooldown--;
            if (delivery.queued != null && delivery.cooldown == 0) {
                delivery.begin(owner,delivery.queued.sequence());
                delivery.queued = null;
            }
            if (delivery.site!=null && !AbyssSite.same(delivery.site,owner.blockPosition()))
                delivery.snapshot=null;
            var page=delivery.next();
            if (page != null) PacketDistributor.sendToPlayer(owner,page);
            if (delivery.cooldown == 0 && delivery.queued == null && delivery.snapshot == null) it.remove();
        }
    }

    public static void request() {
        if (bridge != null) bridge.request().run();
    }

    public static List<Mark> visible() {
        return bridge == null ? List.of() : bridge.visible().get().all();
    }

    /** A single projected icon per layer and X/Z, retaining the first (newest grave) and stack count. */
    public record Icon(Mark mark,int count,Mark other) {}

    public static List<Icon> visible(int minX,int minZ,int maxX,int maxZ) {
        return bridge == null ? List.of() : bridge.visible().get().within(minX,minZ,maxX,maxZ);
    }

    static void query(int sequence) { PacketDistributor.sendToServer(new Query(sequence)); }
}
