package dev.theancientsouls.souls;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SoulCollectorBenchmarkTests {
    private static final int WARMUPS = 24;

    private static ServerPlayer join(ServerLevel world, Vec3 pos) {
        var profile = new GameProfile(UUID.randomUUID(), "tap-" + UUID.randomUUID().toString().substring(0, 8));
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var player = new ServerPlayer(world.getServer(), world, profile, cookie.clientInformation());
        world.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(pos);
        return player;
    }

    @GameTest(template = "empty", batch = "soul_collector_benchmark")
    public static void compareCollectors(GameTestHelper test) {
        var world = test.getLevel();
        var center = test.absolutePos(new BlockPos(2, 1, 2));
        var at = new Vec3((center.getX() & ~15) + 8, center.getY() + 48, (center.getZ() & ~15) + 8);
        var players = new ArrayList<ServerPlayer>();
        try {
            for (int i = 0; i < 24; i++)
                players.add(join(world, at.add(i % 6 * 2 - 5, 0, i / 6 * 2 - 3)));
            // Run this benchmark in isolation. Extra players change the cost of a direct search.
            var nearby = world.players().stream().filter(p -> p.distanceToSqr(at) < 32 * 32).toList();
            test.assertTrue(nearby.size() == 24 && nearby.containsAll(players) && world.players().size() == 24,
                    "unexpected collector in benchmark or section-search fallback");
            var tie = new SoulOrb(Souls.ORB.get(), world);
            tie.setPos(at);
            var first = tie.nearestInSections(world);
            test.assertTrue(first != null && first.distanceToSqr(tie) == 2 && tie.nearestCollector(world) == first,
                    "four-way tie changed pickup owner");
            PlayerState.setSouls(first, Integer.MAX_VALUE);
            test.assertTrue(tie.nearestCollector(world) != first && tie.nearestCollector(world) == tie.nearestInSections(world),
                    "full balance changed tie resolution");
            players.getFirst().setGameMode(GameType.SPECTATOR);
            measure(test, at, "crowd");
            measure(test, at.add(0, 12, 0), "idle");
        } finally {
            for (var player : players) {
                player.disconnect();
                world.getServer().getPlayerList().remove(player);
            }
        }
        test.succeed();
    }

    private static void measure(GameTestHelper test, Vec3 at, String scene) {
        var world = test.getLevel();
        var orbs = new SoulOrb[64];
        var expected = new ServerPlayer[orbs.length];
        for (int i = 0; i < orbs.length; i++) {
            var orb = new SoulOrb(Souls.ORB.get(), world);
            orb.setPos(at.add(i % 8 * 2 - 7.125, 0, i / 8 * 2 - 7.25));
            orbs[i] = orb;
            expected[i] = orb.nearestInSections(world);
            test.assertTrue((expected[i] == null) == scene.equals("idle"), "incorrect fixture distance");
        }
        var output = new ServerPlayer[4096];
        var oldTimes = new long[10];
        var newTimes = new long[10];
        for (int round = -WARMUPS; round < oldTimes.length; round++) {
            for (int pass = 0; pass < 2; pass++) {
                boolean baseline = pass == (round & 1);
                long start = System.nanoTime();
                for (int i = 0; i < output.length; i++) {
                    var orb = orbs[i % orbs.length];
                    output[i] = baseline ? orb.nearestInSections(world) : orb.nearestCollector(world);
                }
                long duration = System.nanoTime() - start;
                if (round >= 0) (baseline ? oldTimes : newTimes)[round] = duration;
                for (int i = 0; i < output.length; i++)
                    test.assertTrue(output[i] == expected[i % orbs.length], "collector mismatch");
            }
        }
        LogUtils.getLogger().info("Soul collector A/B: scene={} players=24 worldPlayers={} searches=4096 warmups={} old_ns={} new_ns={}",
                scene, world.players().size(), WARMUPS, Arrays.toString(oldTimes), Arrays.toString(newTimes));
    }
}
