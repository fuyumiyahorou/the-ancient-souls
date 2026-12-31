package dev.theancientsouls.expedition;

import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class WorldPressure {
    static final String KEY = MOD_ID + "_world_pressure";
    private static final String TEXT = "pressure." + MOD_ID + ".";
    private record Milestone(int adventure, int bosses) {}
    private static final Milestone[] MILESTONES = {
            new Milestone(0,0), new Milestone(15,0), new Milestone(32,1),
            new Milestone(50,3), new Milestone(60,6), new Milestone(65,10)
    };
    private static final int LAST_STAGE = MILESTONES.length - 1;
    private record Snapshot(double points, double adventure, int bosses, int stage, String hint) {}
    private static final Snapshot EMPTY = new Snapshot(0,0,0,0,"nether");
    private static final ConcurrentHashMap<MinecraftServer,Snapshot> LIVE = new ConcurrentHashMap<>();

    private WorldPressure() {}

    /** Fixed 0.44.0 bands. Future tuning of the live gates must not change migrated unlocks. */
    static int stageFor(double points) {
        return points >= 50 ? 3 : points >= 32 ? 2 : points >= 15 ? 1 : 0;
    }

    static int stageFor(double adventure, int bosses) {
        int reached = 0;
        while (reached < LAST_STAGE && adventure >= threshold(reached + 1)
                && bosses >= requiredBosses(reached + 1)) reached++;
        return reached;
    }

    private static Milestone milestone(int stage) {
        if (stage < 0 || stage > LAST_STAGE) throw new IllegalArgumentException("Invalid expedition stage");
        return MILESTONES[stage];
    }

    public static int threshold(int stage) { return milestone(stage).adventure; }
    public static int requiredBosses(int zeroBasedStage) { return milestone(zeroBasedStage).bosses; }

    // Share the command's immutable publication. Inspecting it never advances time or broadcasts.
    static PressureView.Progress overview(ServerLevel level) {
        var current = LIVE.get(level.getServer());
        return current == null ? null : display(current);
    }

    private static PressureView.Progress display(Snapshot current) {
        var hint = current.stage == LAST_STAGE ? PressureView.Hint.COMPLETE
                : current.bosses < requiredBosses(current.stage + 1) ? PressureView.Hint.HUNT
                : switch (current.hint) {
                    case "nether" -> PressureView.Hint.NETHER;
                    case "end" -> PressureView.Hint.END;
                    case "hunt" -> PressureView.Hint.HUNT;
                    default -> throw new IllegalStateException("Unknown pressure advice");
                };
        // Never round a near miss up to an unlock. Only the displayed precision leaves the server.
        return new PressureView.Progress((int)Math.floor(current.points*100),
                (int)Math.floor(current.adventure*100),current.bosses,current.stage,hint);
    }

    static PressureData data(ServerLevel level) {
        var server = level.getServer();
        if (!server.isSameThread()) throw new IllegalStateException("World pressure requires the server thread");
        return server.overworld().getDataStorage().computeIfAbsent(PressureData.FACTORY, KEY);
    }

    private static void publish(ServerLevel level, PressureData progress, boolean announce) {
        var server = level.getServer();
        var snapshot = new Snapshot(progress.points(),progress.adventurePoints(),progress.bossCount(),
                progress.stage(),progress.hint());
        var old = LIVE.put(server,snapshot);
        if (announce && old != null && snapshot.stage > old.stage) {
            var view = display(snapshot);
            for (int i=old.stage+1; i<=snapshot.stage; i++)
                server.getPlayerList().broadcastSystemMessage(Component.translatable(TEXT+"milestone",
                        Component.translatable(TEXT+"unlock."+i),view.pointsText(),
                        view.adventureText(),view.bossCount()),false);
        }
    }

    static void refresh(ServerLevel level) {
        publish(level,data(level),false);
    }

    /** No world, player or SavedData reads on generation threads. */
    public static int generationStage(ServerLevel level) {
        return LIVE.getOrDefault(level.getServer(),EMPTY).stage;
    }

    public static double points(ServerLevel level) {
        return LIVE.getOrDefault(level.getServer(),EMPTY).points;
    }

    public static double adventurePoints(ServerLevel level) {
        return LIVE.getOrDefault(level.getServer(),EMPTY).adventure;
    }

    /** Server-thread lookup in the shared first-kill ledger, including migrated entries. */
    public static boolean hasSlain(ServerLevel level,String id) { return data(level).hasSlain(id); }

    public static int bossCount(ServerLevel level) {
        return LIVE.getOrDefault(level.getServer(),EMPTY).bosses;
    }

    public static int stage(ServerLevel level) {
        return generationStage(level);
    }

    public static boolean record(ServerLevel level, String category, String id, int tier) {
        if (!level.getServer().isSameThread() || !BossIdentities.mainWorld(level.dimension())) return false;
        var progress = data(level);
        if (!progress.record(category,id,tier)) return false;
        publish(level,progress,true);
        return true;
    }

    @SubscribeEvent
    public static void loaded(LevelEvent.Load event) {
        // Published before spawn preparation starts any generation workers.
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD
                && level.getServer().isSameThread()) {
            var progress = data(level);
            progress.sample(level.getGameTime(), false);
            publish(level, progress, false);
        }
    }

    static void tickOnline(MinecraftServer server) {
        var level = server.overworld();
        var progress = data(level);
        var players = server.getPlayerList().getPlayers();
        // This is one server clock, independent of dimension, game mode and party size.
        boolean online = false;
        for (int i = 0; i < players.size(); i++) {
            var player = players.get(i);
            if (!(player instanceof FakePlayer) && player.connection != null && !player.hasDisconnected()
                    && player.connection.getConnection().isConnected()) {
                online = true;
                break;
            }
        }
        progress.sample(level.getGameTime(), online);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        tickOnline(server);
        if (server.getTickCount() % 20 == 0) publish(server.overworld(),data(server.overworld()),true);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        LIVE.remove(event.getServer());
    }

    static boolean mayExplore(ServerPlayer player) {
        var server=player.serverLevel().getServer();
        return server.isSameThread() && !(player instanceof FakePlayer)
                && !player.isCreative() && !player.isSpectator() && player.isAlive() && !player.isRemoved()
                && !player.hasDisconnected() && server.getPlayerList().getPlayer(player.getUUID())==player;
    }

    @SubscribeEvent
    public static void enter(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !mayExplore(player)
                || player.level().dimension() != event.getTo() || event.getFrom() == event.getTo()) return;
        var level = player.serverLevel();
        var progress = data(level);
        if (progress.visit(event.getTo())) publish(level,progress,true);
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("taspressure").executes(context -> {
            var source = context.getSource();
            var level = source.getLevel();
            var current = overview(level);
            if (current == null) {
                source.sendFailure(Component.translatable("ui."+MOD_ID+".pressure.waiting"));
                return 0;
            }
            var hint = current.stage() == LAST_STAGE ? current.hint().message()
                    : Component.translatable(TEXT+"next",threshold(current.stage()+1),
                            requiredBosses(current.stage()+1),current.hint().message());
            source.sendSuccess(() -> Component.translatable(TEXT+"status",current.pointsText(),
                    current.adventureText(),current.bossCount(),hint),false);
            for (int i=1; i<=current.stage(); i++) {
                var location = Component.translatable(TEXT+"unlock."+i);
                source.sendSuccess(() -> Component.translatable(TEXT+"available",location),false);
            }
            return 1;
        }));
    }
}
