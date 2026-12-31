package dev.theancientsouls.expedition;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public class Visitor implements AutoCloseable {
    public final ServerPlayer p;
    final EmbeddedChannel channel;
    public Visitor(ServerLevel level,String name) {
        var profile=new GameProfile(UUID.randomUUID(),name);
        var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        var connection=new Connection(PacketFlow.SERVERBOUND);
        channel=new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        p=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection,p,cookie);
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
    }
    void move(ServerLevel level,BlockPos at) {
        p.teleportTo(level,at.getX()+.5,at.getY(),at.getZ()+.5,0,0);
        p.hasChangedDimension();
    }
    @Override public void close() {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
        channel.finishAndReleaseAll();
    }
}

