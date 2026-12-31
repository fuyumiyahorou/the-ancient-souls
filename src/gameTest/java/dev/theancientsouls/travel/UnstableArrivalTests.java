package dev.theancientsouls.travel;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class UnstableArrivalTests {
    private static WaystoneMenu open(ServerPlayer p, BlockPos stone) {
        p.setPos(stone.south(2).getBottomCenter());
        Travel.interact(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, stone,
            new BlockHitResult(stone.getCenter().relative(Direction.SOUTH, .5), Direction.SOUTH, stone, false)));
        return (WaystoneMenu)p.containerMenu;
    }

    private static int button(WaystoneMenu menu, int slot) {
        return menu.getSlot(20).getItem().get(DataComponents.CUSTOM_DATA).copyTag().getInt("revision") << 5 | slot;
    }

    @GameTest(template = "empty")
    public static void recheckSupportAfterPayment(GameTestHelper test) {
        var world = test.getLevel();
        var server = world.getServer();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "trip-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, world, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.setNoGravity(true);
        player.setExperienceLevels(4);
        PlayerState.setSouls(player, 16);
        var base = test.absolutePos(BlockPos.ZERO);
        var to = new BlockPos((base.getX() & ~15) + 10, world.getMaxBuildHeight() - 2, (base.getZ() & ~15) + 8);
        var from = to.west(6).below(6);
        var landing = to.north();
        var support = landing.below(3);
        int[] charges = {0};
        Consumer<PlayerXpEvent.LevelChange> hook = event -> {
            if (event.getEntity() == player && ++charges[0] == 1) world.removeBlock(support, false);
        };
        NeoForge.EVENT_BUS.addListener(PlayerXpEvent.LevelChange.class, hook);
        try {
            world.setBlockAndUpdate(from, Travel.WAYSTONE.get().defaultBlockState());
            world.setBlockAndUpdate(to, Travel.WAYSTONE.get().defaultBlockState());
            world.setBlockAndUpdate(to.above(), Blocks.STONE.defaultBlockState());
            world.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
            world.setBlockAndUpdate(landing.below(2), Blocks.GRAVEL.defaultBlockState());
            world.setBlockAndUpdate(landing.below(), Blocks.SAND.defaultBlockState());
            open(player, to);
            var other = test.makeMockPlayer(GameType.SURVIVAL);
            for (int i = 0; i < 3; i++) {
                if (i == 2) world.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
                player.getAttribute(Attributes.SCALE).setBaseValue(i == 0 ? 1.4 : 1);
                var menu = open(player, from);
                menu.clickMenuButton(player, button(menu, 0));
                int confirm = button(menu, 22);
                test.assertTrue(!menu.clickMenuButton(other, confirm), "other player could confirm quote");
                menu.clickMenuButton(player, confirm);
                menu.clickMenuButton(player, confirm);
                test.assertTrue(charges[0] == i && player.blockPosition().equals(i == 2 ? landing : from.south(2))
                    && player.experienceLevel == (i == 2 ? 3 : 4) && PlayerState.souls(player) == 16,
                    "height, collapsing column or restored landing failed at step " + i);
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(hook);
            player.disconnect();
            server.getPlayerList().remove(player);
            for (var pos : List.of(from, to, to.above(), landing.below(), landing.below(2), support))
                world.removeBlock(pos, false);
        }
        test.succeed();
    }
}
