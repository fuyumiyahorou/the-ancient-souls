package dev.theancientsouls.events;

import com.mojang.logging.LogUtils;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.entity.TheEndPortalBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import dev.theancientsouls.expedition.WorldPressure;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Server-thread scheduler. A window changes natural encounter selection, never owns a chunk or a mob. */
@EventBusSubscriber(modid = MOD_ID)
public final class WorldEvents {
    static final String KEY = MOD_ID + "_world_events";
    private static final TagKey<Biome> RIME = TagKey.create(Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "rime_ore"));
    private static final String PREFIX = "event." + MOD_ID + ".";
    private static volatile EventRules rules = EventRules.DEFAULTS;
    private static String problem = "";

    private record Notice(long id, String kind, String phase) {}
    private static final Map<ServerPlayer, Notice> NOTICES = new WeakHashMap<>();

    private WorldEvents() {}

    public record Window(long id, EventKind kind, BlockPos center, int radius, long start, long end) {
        public Window { center = center.immutable(); }
        public boolean contains(BlockPos pos) {
            double dx = (double) pos.getX() - center.getX(), dz = (double) pos.getZ() - center.getZ();
            return dx * dx + dz * dz <= (double) radius * radius;
        }
    }

    public static EventRules rules() { return rules; }
    public static boolean bloodMoon(ServerLevel level) { return BloodMoon.active(level); }

    static EventData data(ServerLevel level) {
        var server = level.getServer();
        if (!server.isSameThread()) throw new IllegalStateException("World event ledger requires the server thread");
        return server.overworld().getDataStorage().computeIfAbsent(EventData.FACTORY, KEY);
    }

    private static long clock(ServerLevel level) { return level.getServer().overworld().getGameTime(); }

    static boolean enabled(ServerLevel level) {
        return rules.enabled() && level.getDifficulty() != Difficulty.PEACEFUL
                && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING);
    }

    private static boolean permits(ServerLevel level, EventKind kind) {
        return level.dimension() == kind.dimension() && enabled(level)
                && WorldPressure.stage(level) >= kind.stage() && (kind != EventKind.HUNT || level.isNight());
    }

    static boolean eligible(ServerPlayer p) {
        return p.isAlive() && !p.isRemoved() && !p.isSpectator() && !p.isCreative()
                && !(p instanceof FakePlayer) && p.connection != null && !p.hasDisconnected()
                && p.serverLevel().getServer().getPlayerList().getPlayer(p.getUUID()) == p;
    }

    /** Includes the warning, and stops immediately even between scheduler pulses. */
    @Nullable public static Window current(ServerLevel level) {
        if (!rules.enabled() || !level.getServer().isSameThread()) return null;
        var ledger = data(level);
        var window = ledger.window;
        if (window == null || !permits(level, window.kind())) return null;
        long now = clock(level);
        return now >= ledger.warned && now < window.end() ? window : null;
    }

    @Nullable public static Window active(ServerLevel level, BlockPos pos) {
        Window window = current(level);
        return window != null && clock(level) >= window.start() && window.contains(pos) ? window : null;
    }

    /** Site predicate only. Natural spawn rules still own darkness, density and ground checks. */
    public static boolean habitat(ServerLevel level, BlockPos pos, EventKind kind) {
        if (level.dimension() != kind.dimension() || !level.getServer().isSameThread()
                || !level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null
                || level.isCloseToVillage(pos, 2)) return false;
        var biome = level.getBiome(pos);
        return switch (kind) {
            case HUNT -> pos.getY() >= 96 && biome.is(RIME) && level.canSeeSky(pos);
            case TIDE -> biome.is(Biomes.NETHER_WASTES) || biome.is(Biomes.BASALT_DELTAS);
            case DRIFT -> (double) pos.getX() * pos.getX() + (double) pos.getZ() * pos.getZ() >= 1024 * 1024
                    && (biome.is(Biomes.END_HIGHLANDS) || biome.is(Biomes.END_MIDLANDS)
                        || biome.is(Biomes.SMALL_END_ISLANDS) || biome.is(Biomes.END_BARRENS)
                        || biome.is(dev.theancientsouls.end.islands.IslandBands.ALL))
                    && !nearGateway(level, pos);
        };
    }

    private static boolean nearGateway(ServerLevel level, BlockPos pos) {
        for (int x = (pos.getX() >> 4) - 1; x <= (pos.getX() >> 4) + 1; x++)
            for (int z = (pos.getZ() >> 4) - 1; z <= (pos.getZ() >> 4) + 1; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var block : chunk.getBlockEntities().values())
                    if (block instanceof TheEndPortalBlockEntity && block.getBlockPos().distSqr(pos) <= 256) return true;
            }
        return false;
    }

    /** Manual scheduling skips only the waiting period. It never overlaps another window. */
    public static boolean start(ServerLevel level, BlockPos center, EventKind kind) {
        var ledger = data(level);
        if (ledger.readOnly() || ledger.window != null || ledger.incident != null || ledger.serial == Long.MAX_VALUE
                || !permits(level, kind) || !habitat(level, center, kind)) return false;
        long now = clock(level);
        long first = now + rules.warning();
        ledger.warned = now;
        ledger.window = new Window(++ledger.serial, kind, center, rules.radius(), first, first + rules.duration());
        ledger.next = ledger.window.end() + rules.cooldown();
        ledger.claimed.clear();
        ledger.setDirty();
        announce(level.getServer());
        return true;
    }

    public static boolean stop(ServerLevel level) {
        var ledger = data(level);
        if (ledger.window == null && ledger.incident == null) return false;
        ledger.finish(clock(level));
        announce(level.getServer());
        return true;
    }

    /** Call only after checking actual contribution and space in the inventory or deferred queue. */
    public static boolean claim(ServerPlayer p, long id) {
        var level = p.serverLevel();
        if (!level.getServer().isSameThread() || !eligible(p)
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)) return false;
        var window = active(level, p.blockPosition());
        if (window == null || window.id() != id || EventBounty.received(p, id)) return false;
        var ledger = data(level);
        if (ledger.claimed.size() >= EventData.MAX_CLAIMS || !ledger.claimed.add(p.getUUID())) return false;
        ledger.setDirty();
        return true;
    }

    private static int remaining(Window window, long now) {
        long deadline = now < window.start() ? window.start() : window.end();
        return (int) Math.ceil(Math.max(0, deadline - now) / 20.0);
    }

    public static CompoundTag snapshot(ServerPlayer p) {
        var tag = new CompoundTag();
        var level = p.serverLevel();
        var window = current(level);
        if (window == null || !eligible(p)) return tag;
        long now = clock(level);
        tag.putString("kind", window.kind().id());
        tag.putBoolean("warning", now < window.start());
        tag.putInt("seconds", remaining(window, now));
        boolean inside=window.contains(p.blockPosition());
        tag.putBoolean("inside", inside);
        // The center can be another player's position. A dimension-wide warning does not
        // grant map coordinates. Only an in-person visit to this window grants its circle.
        var witnesses=data(level).witnesses;
        if (inside) witnesses.add(p.getUUID());
        if (witnesses.contains(p.getUUID())) {
            tag.putInt("centerX",window.center().getX());
            tag.putInt("centerZ",window.center().getZ());
            tag.putInt("radius",window.radius());
        }
        return tag;
    }

    static Component text(String key, Object... args) { return Component.translatable(PREFIX + key, args); }

    // Both schedulers use the same increasing ledger serial. Store only the last serial
    // for each phase so reconnects and pacing along the boundary cannot flood chat.
    private static boolean first(ServerPlayer player, long id, String phase) {
        var data = dev.theancientsouls.core.PlayerState.permanent(player);
        String key = "eventNotice." + phase;
        if (data.getLong(key) == id) return false;
        data.putLong(key, id);
        return true;
    }

    static void siegeResult(ServerPlayer player, long id, boolean won) {
        NOTICES.remove(player);
        if (first(player, id, "ended")) player.sendSystemMessage(text(won ? "siege.held" : "siege.broken"));
    }

    private static void leave(ServerPlayer player, String phase) {
        var old = NOTICES.remove(player);
        if (old != null && first(player, old.id(), phase))
            player.sendSystemMessage(text(phase, text(old.kind())));
    }

    static void announce(MinecraftServer server) {
        var site = data(server.overworld()).incident;
        for (var p : server.getPlayerList().getPlayers()) {
            if (!eligible(p)) {
                NOTICES.remove(p);
                continue;
            }
            long now = clock(p.serverLevel());
            var pos = p.blockPosition();
            if (site != null) {
                if (p.serverLevel().dimension() != Level.OVERWORLD || !site.contains(pos)) {
                    leave(p, "left");
                    continue;
                }
                boolean warning = now < site.start();
                String phase = warning ? "warning" : site.type() == Incidents.Type.SIEGE && !site.defending(pos)
                        ? "siege.return" : "active";
                var notice = new Notice(site.id(), site.type().id, phase);
                if (notice.equals(NOTICES.put(p, notice)) || !first(p, site.id(), phase)) continue;
                int left = (int) (((warning ? site.start() : site.end()) - now + 19) / 20);
                p.sendSystemMessage(text(phase, text(notice.kind()), left, text(notice.kind() + ".counter")));
                continue;
            }
            var window = current(p.serverLevel());
            if (window == null || !window.contains(pos)) {
                leave(p, window == null ? "ended" : "left");
                continue;
            }
            boolean warning = now < window.start();
            var next = new Notice(window.id(), window.kind().id(), warning ? "warning" : "active");
            if (next.equals(NOTICES.put(p, next)) || !first(p, next.id(), next.phase())) continue;
            if (warning) p.playNotifySound(switch (window.kind()) {
                case HUNT -> SoundEvents.WOLF_HOWL;
                case TIDE -> SoundEvents.BLAZE_AMBIENT;
                case DRIFT -> SoundEvents.ENDERMAN_AMBIENT;
            }, SoundSource.HOSTILE, .65f, .8f);
            p.sendSystemMessage(text(next.phase(), text(next.kind()), remaining(window, now), switch (window.kind()) {
                case DRIFT -> text("drift.counter", Component.keybind("key.sneak"));
                case TIDE -> text("tide.counter", Component.keybind("key.use"));
                case HUNT -> text("hunt.counter");
            }));
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) NOTICES.remove(p);
    }

    @SubscribeEvent public static void changed(PlayerEvent.PlayerChangedDimensionEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) leave(p, "left");
    }

    private static void retireInvalid(MinecraftServer server, EventData ledger) {
        if (ledger.incident!=null) Incidents.retire(server.overworld(),ledger);
        if (ledger.window == null) return;
        var level = server.getLevel(ledger.window.kind().dimension());
        if (level == null || current(level) == null || !level.isInWorldBounds(ledger.window.center())
                || !level.getWorldBorder().isWithinBounds(ledger.window.center()))
            ledger.finish(server.overworld().getGameTime());
    }

    static void step(MinecraftServer server) {
        var level = server.overworld();
        var ledger = data(level);
        long now = level.getGameTime();
        ledger.initialize(now);
        retireInvalid(server, ledger);
        if (ledger.hasPending())
            for (var player : server.getPlayerList().getPlayers()) EventBounty.flush(player);
        Incidents.step(level,ledger);
        if (!ledger.readOnly() && ledger.window == null && ledger.incident == null && now >= ledger.next && enabled(level)) {
            var players = server.getPlayerList().getPlayers();
            int size = players.size();
            for (int i = 0; i < size; i++) {
                var p = players.get((int)((ledger.serial % size + i) % size));
                if (!eligible(p)) continue;
                boolean localFirst=ledger.serial>0 && p.getRandom().nextBoolean();
                if (localFirst && Incidents.roll(p)) return;
                for (var kind : EventKind.values())
                    if (p.level().dimension() == kind.dimension() && start(p.serverLevel(), p.blockPosition(), kind))
                        return;
                if (!localFirst && Incidents.roll(p)) return;
            }
            // Skip a missed site without advancing the event sequence or allocating a chunk ticket.
            ledger.next = now + Math.min(1200, rules.cooldown());
            ledger.setDirty();
        }
        if (ledger.window != null || ledger.incident != null || !NOTICES.isEmpty()) announce(server);
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount() % 20 == 0) {
            step(server);
        } else {
            // A brief switch to peaceful or disabled spawning must retire the encounter for good.
            var ledger = data(server.overworld());
            if (ledger.window != null || ledger.incident!=null) {
                retireInvalid(server, ledger);
                if (ledger.window == null && ledger.incident == null && !NOTICES.isEmpty()) announce(server);
            }
        }
    }

    static void apply(MinecraftServer server, ResourceManager manager) {
        var ledger = data(server.overworld());
        try {
            var next = EventRules.read(manager);
            problem = "";
            if (!ledger.readOnly() && !next.equals(ledger.lastGood)) {
                ledger.lastGood = next;
                ledger.setDirty();
            }
        } catch (IllegalArgumentException e) {
            String detail = String.valueOf(e.getMessage()).replaceAll("[\\p{Cntrl}§]", "?");
            problem = detail.substring(0, Math.min(detail.length(), 240));
            LogUtils.getLogger().warn("Rejected world events configuration, keeping last valid rules. {}", problem);
        }
        if (ledger.readOnly()) problem = "Unsupported world event ledger version";
        rules = ledger.lastGood;
        ledger.initialize(server.overworld().getGameTime());
        retireInvalid(server, ledger);
        if (!NOTICES.isEmpty()) announce(server);
    }

    @SubscribeEvent public static void startup(ServerStartingEvent e) {
        apply(e.getServer(), e.getServer().getResourceManager());
    }

    @SubscribeEvent public static void reload(OnDatapackSyncEvent e) {
        if (e.getPlayer() == null) {
            var server = e.getPlayerList().getServer();
            apply(server, server.getResourceManager());
        }
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent e) {
        NOTICES.clear();
        rules = EventRules.DEFAULTS;
        problem = "";
    }

    private static int status(CommandSourceStack source) {
        var level = source.getLevel();
        var ledger = data(level);
        var window = ledger.window;
        long now = clock(level);
        if (!problem.isEmpty()) source.sendFailure(text("fallback", problem));
        source.sendSuccess(() -> Component.literal(EventRules.class.getSimpleName() + " " + rules.encode()), false);
        var incident=ledger.incident;
        if (incident!=null) {
            long remaining=(now<incident.start()?incident.start():incident.end())-now;
            source.sendSuccess(()->text("status",incident.id(),text(incident.type().id),
                    Level.OVERWORLD.location().toString(),incident.center().toShortString(),incident.radius(),
                    text(now<incident.start()?"pending":"running"),Math.max(0,remaining+19)/20,0),false);
        } else if (window == null) {
            source.sendSuccess(() -> text("idle", ledger.serial, Math.max(0, ledger.next - now)), false);
        } else {
            source.sendSuccess(() -> text("status", window.id(), text(window.kind().id()),
                    window.kind().dimension().location().toString(), window.center().toShortString(),
                    window.radius(), text(now < window.start() ? "pending" : "running"),
                    remaining(window, now), ledger.claimed.size()), false);
        }
        return 1;
    }

    @SubscribeEvent public static void commands(RegisterCommandsEvent e) {
        var command = Commands.literal("tasevent").requires(s -> s.hasPermission(2))
                .executes(c -> status(c.getSource()))
                .then(Commands.literal("status").executes(c -> status(c.getSource())))
                .then(Commands.literal("stop").executes(c -> {
                    if (stop(c.getSource().getLevel())) return status(c.getSource());
                    c.getSource().sendFailure(text("empty"));
                    return 0;
                }));
        for (var kind : EventKind.values())
            command.then(Commands.literal("start").then(Commands.literal(kind.id()).executes(c -> {
                var source = c.getSource();
                if (start(source.getLevel(), BlockPos.containing(source.getPosition()), kind)) return status(source);
                source.sendFailure(text("rejected",text(kind.id()),WorldPressure.threshold(kind.stage()),WorldPressure.requiredBosses(kind.stage())));
                return 0;
            })));
        for (var type:Incidents.Type.values())
            command.then(Commands.literal("start").then(Commands.literal(type.id).executes(c->{
                var source=c.getSource();
                if (Incidents.start(source.getPlayerOrException(),type)) return status(source);
                source.sendFailure(text("rejected",text(type.id),WorldPressure.threshold(type.stage),WorldPressure.requiredBosses(type.stage)));
                return 0;
            })));
        e.getDispatcher().register(command);
    }
}
