package dev.theancientsouls.trauma;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public final class CareSession {
    private CareSession() {}

    public static ServerPlayer join(GameTestHelper test) {
        var id = UUID.randomUUID();
        var p = join(test, new GameProfile(id, "aid-" + id.toString().substring(0, 8)));
        p.getInventory().clearContent();
        return p;
    }

    public static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        var level = test.getLevel();
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var p = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection, p, cookie);
        test.setBlock(2, 0, 2, Blocks.STONE);
        p.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        p.setGameMode(GameType.SURVIVAL);
        return p;
    }

    public static void leave(ServerPlayer p) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }
}
