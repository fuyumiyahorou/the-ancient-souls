package dev.theancientsouls.core;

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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

final class Survivor extends ServerPlayer implements AutoCloseable {
    final EmbeddedChannel channel;
    Survivor(GameTestHelper t,GameProfile profile) {
        super(t.getLevel().getServer(),t.getLevel(),profile,ClientInformation.createDefault());
        var conn=new Connection(PacketFlow.SERVERBOUND);
        channel=new EmbeddedChannel(conn);
        NetworkRegistry.configureMockConnection(conn);
        var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        serverLevel().getServer().getPlayerList().placeNewPlayer(conn,this,cookie);
        setGameMode(GameType.SURVIVAL);
        setPos(t.absolutePos(new BlockPos(2,1,2)).getBottomCenter());
    }
    Survivor(GameTestHelper t) {
        this(t,new GameProfile(UUID.randomUUID(),"PotentialTest"));
        getInventory().clearContent();
    }
    void eatStack(GameTestHelper t,ItemStack food) {
        getFoodData().setFoodLevel(4);
        setItemInHand(InteractionHand.MAIN_HAND,food);
        startUsingItem(InteractionHand.MAIN_HAND);
        t.assertTrue(isUsingItem(),"could not eat "+food);
        completeUsingItem();
    }
    @Override public void close() {
        var current=connection.player;
        current.disconnect();
        current.serverLevel().getServer().getPlayerList().remove(current);
        channel.finishAndReleaseAll();
    }
}
