package dev.theancientsouls.travel;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.abyss.gate.CityFixture;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WaystoneSessionTests {
    @GameTest(template = "empty", batch = "abyss_waystones")
    public static void abyssNetworkHonorsHomeAndBounds(GameTestHelper test) {
        var abyss = test.getLevel().getServer().getLevel(AbyssGates.ABYSS);
        test.assertTrue(abyss != null, "missing abyss");
        CityFixture.withCities(abyss, (first, second) -> {
            var profile = new GameProfile(UUID.randomUUID(), "stone-abyss");
            var player = new ServerPlayer(abyss.getServer(), abyss, profile,
                    CommonListenerCookie.createInitial(profile,false).clientInformation());
            var state = PlayerState.permanent(player);
            var sites = new CompoundTag();
            var network = new CompoundTag();
            network.put(AbyssGates.ABYSS.location().toString(), sites);
            state.put("waystones", network);
            for (var pos : new BlockPos[] {first, second, first.east(40)})
                sites.putLong(Long.toString(pos.asLong()), pos.asLong());
            player.setPos(first.getBottomCenter());
            test.assertTrue(!Travel.active(player, first), "unbound player gained city access");
            String home = TheAncientSouls.MOD_ID + ":abyss_city";
            state.putLong(home, new BlockPos(0,-32,0).asLong());
            test.assertTrue(Travel.active(player, first) && !Travel.active(player, second)
                    && !Travel.active(player, first.east(40)) && Travel.localSite(player, first.east(39)),
                    "network ignored arena or city boundaries");
            var marks = new ArrayList<MapMarkers.Mark>();
            Travel.appendMapMarkers(player, marks);
            test.assertTrue(marks.size() == 1 && marks.getFirst().x() == first.getX(), "foreign waystone leaked");
            player.setPos(second.getBottomCenter());
            test.assertTrue(!Travel.active(player, second), "changing position alone unlocked another network");
            state.putLong(home, new BlockPos(512,-32,0).asLong());
            test.assertTrue(Travel.active(player, second) && !Travel.active(player, first) && sites.size() == 3,
                    "changing cities corrupted saved activations");
        });
        test.succeed();
    }

    private static ServerPlayer join(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "quote-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.setNoGravity(true);
        player.setExperienceLevels(5);
        PlayerState.setSouls(player, 17);
        return player;
    }

    private static void leave(ServerPlayer player) {
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    private static WaystoneMenu open(ServerPlayer player, BlockPos stone) {
        player.setPos(stone.south(2).getBottomCenter());
        Travel.interact(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, stone,
                new BlockHitResult(stone.getCenter().relative(Direction.SOUTH, .5), Direction.SOUTH, stone, false)));
        return (WaystoneMenu) player.containerMenu;
    }

    private static ServerboundContainerButtonClickPacket button(WaystoneMenu menu, int slot) {
        var tag = menu.getSlot(20).getItem().get(DataComponents.CUSTOM_DATA).copyTag();
        return new ServerboundContainerButtonClickPacket(menu.containerId, tag.getInt("revision") << 5 | slot);
    }

    @GameTest(template = "empty", batch = "waystone_sessions")
    public static void reusedContainerId(GameTestHelper test) {
        var level = test.getLevel();
        var base = test.absolutePos(BlockPos.ZERO);
        var from = new BlockPos((base.getX() & ~15) + 4, 241, (base.getZ() & ~15) + 8);
        var to = from.east(6);
        var player = join(test);
        try {
            level.setBlockAndUpdate(from, Travel.WAYSTONE.get().defaultBlockState());
            level.setBlockAndUpdate(to, Travel.WAYSTONE.get().defaultBlockState());
            level.setBlockAndUpdate(to.north().below(), Blocks.STONE.defaultBlockState());
            open(player, to);
            var old = open(player, from);
            var select = button(old, 0);
            player.connection.handleContainerButtonClick(select);
            var confirm = button(old, 22);
            // Cycle the real vanilla IDs instead of constructing a synthetic request.
            for (int i = 0; i < 99; i++) open(player, from);
            var fresh = open(player, from);
            test.assertTrue(fresh.containerId == old.containerId, "vanilla ID did not wrap");
            player.connection.handleContainerButtonClick(select);
            test.assertTrue(fresh.getSlot(22).getItem().isEmpty(), "old selection affected new menu");
            player.connection.handleContainerButtonClick(button(fresh, 0));
            var current = button(fresh, 22);
            player.connection.handleContainerButtonClick(confirm);
            test.assertTrue(player.containerMenu == fresh && player.blockPosition().equals(from.south(2))
                    && player.experienceLevel == 5, "old confirmation spent a new quote");
            player.connection.handleContainerButtonClick(current);
            player.connection.handleContainerButtonClick(current);
            test.assertTrue(player.blockPosition().equals(to.north()) && player.experienceLevel == 4
                    && PlayerState.souls(player) == 17 && Milestone.TRAVEL.done(player), "fresh fare not settled once");
        } finally {
            leave(player);
            level.removeBlock(from, false);
            level.removeBlock(to, false);
            level.removeBlock(to.north().below(), false);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "waystone_sessions")
    public static void pendingTripLosesActivation(GameTestHelper test) {
        var level = test.getLevel();
        var cache = level.getChunkSource();
        var from = test.absolutePos(new BlockPos(2, 1, 2));
        var target = from.west(4096);
        var chunk = new ChunkPos(target);
        var player = join(test);
        try {
            test.assertTrue(!cache.hasChunk(chunk.x, chunk.z), "remote fixture already loaded");
            level.setBlockAndUpdate(from, Travel.WAYSTONE.get().defaultBlockState());
            open(player, from);
            var sites = PlayerState.permanent(player).getCompound("waystones")
                    .getCompound(level.dimension().location().toString());
            var key = Long.toString(target.asLong());
            // An old activation can exist while its entire region is unloaded.
            sites.putLong(key, target.asLong());
            var menu = open(player, from);
            player.connection.handleContainerButtonClick(button(menu, 0));
            var confirm = button(menu, 22);
            player.connection.handleContainerButtonClick(confirm);
            test.assertTrue(menu.getSlot(22).getItem().is(Items.CLOCK), "expected asynchronous travel");
            sites.remove(key);
            menu.resume(player);
            sites.putLong(key, target.asLong());
            menu.resume(player);
            player.connection.handleContainerButtonClick(confirm);
            test.assertTrue(player.containerMenu == player.inventoryMenu && player.blockPosition().equals(from.south(2))
                    && player.experienceLevel == 5 && PlayerState.souls(player) == 17 && !Milestone.TRAVEL.done(player),
                    "invalidated trip resumed or paid");
        } finally {
            leave(player);
            level.removeBlock(from, false);
        }
        // A retained FULL ticket would make this chunk visible before its normal timeout.
        test.runAfterDelay(8, () -> {
            test.assertTrue(!cache.hasChunk(chunk.x, chunk.z) && cache.getChunkNow(chunk.x, chunk.z) == null
                    && !level.areEntitiesLoaded(chunk.toLong()), "expired trip retained remote chunk");
            test.succeed();
        });
    }
}
