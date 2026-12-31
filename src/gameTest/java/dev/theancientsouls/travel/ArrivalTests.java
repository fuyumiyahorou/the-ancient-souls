package dev.theancientsouls.travel;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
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
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
public final class ArrivalTests {
    private static ServerPlayer join(ServerLevel level) {
        var server = level.getServer();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "trip-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.setNoGravity(true);
        player.setExperienceLevels(4);
        player.experienceProgress = .5f;
        PlayerState.setSouls(player, 23);
        PlayerState.setSkill(player, "attack", 5);
        return player;
    }

    private static void leave(ServerPlayer player) {
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    // Keep every possible landing and its collision margin in a loaded test chunk.
    private record Route(ServerLevel level, BlockPos from, BlockPos to) implements AutoCloseable {
        static Route create(GameTestHelper test, int y) {
            var base = test.absolutePos(BlockPos.ZERO);
            var from = new BlockPos((base.getX() & ~15) + 4, y, (base.getZ() & ~15) + 8);
            var to = from.east(6);
            var level = test.getLevel();
            for (var site : List.of(from, to)) level.setBlockAndUpdate(site, Travel.WAYSTONE.get().defaultBlockState());
            for (var stone : List.of(from.south(2).below(), to.north().below(), to.above()))
                level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
            return new Route(level, from, to);
        }

        @Override public void close() {
            for (var block : List.of(from, to, from.south(2).below(), to.north().below(), to.east().below(),
                    to.above(), to.north().above(2), from.north(4), to.south(2).below()))
                level.removeBlock(block, false);
        }

        ServerPlayer traveller() {
            var player = join(level);
            open(player, to);
            player.closeContainer();
            return player;
        }

        WaystoneMenu select(GameTestHelper test, ServerPlayer player) {
            var menu = open(player, from);
            send(player, menu, button(menu, 0));
            test.assertTrue(menu.getSlot(22).getItem().is(Items.LIME_DYE), "missing quote");
            return menu;
        }
    }

    private static WaystoneMenu open(ServerPlayer player, BlockPos stone) {
        player.setPos(stone.south(2).getBottomCenter());
        Travel.interact(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, stone,
                new BlockHitResult(stone.getCenter().relative(Direction.SOUTH, .5), Direction.SOUTH, stone, false)));
        if (player.containerMenu instanceof WaystoneMenu menu) return menu;
        throw new IllegalStateException("fixture could not reach stone at " + stone);
    }

    private static int button(WaystoneMenu menu, int slot) {
        return (menu.getSlot(20).getItem().get(DataComponents.CUSTOM_DATA).copyTag().getInt("revision") << 5) | slot;
    }

    private static void send(ServerPlayer player, WaystoneMenu menu, int request) {
        player.connection.handleContainerButtonClick(new ServerboundContainerButtonClickPacket(menu.containerId, request));
    }

    @GameTest(template = "empty", batch = "waystone_arrival")
    public static void quoteAndButtons(GameTestHelper test) {
        var origin = BlockPos.ZERO;
        test.assertTrue(Travel.cost(origin, origin.above(80)) == 1 && Travel.cost(origin, new BlockPos(600, 90, 800)) == 1
                && Travel.cost(origin, new BlockPos(601, -10, 800)) == 2 && Travel.cost(origin, origin.west(4000)) == 4
                && Travel.cost(origin, origin.west(4001)) == 5 && Travel.cost(origin, origin.west(12000)) == 5, "fare bands");
        try (var route = Route.create(test, 186)) {
            var p = route.traveller();
            try {
                var menu = open(p, route.from);
                int stale = button(menu, 22);
                send(p, menu, button(menu, 0));
                int confirm = button(menu, 22);
                send(p, menu, stale);
                p.connection.handleContainerClick(new ServerboundContainerClickPacket(menu.containerId, menu.getStateId(), 22,
                        0, ClickType.PICKUP, ItemStack.EMPTY, Int2ObjectMaps.emptyMap()));
                test.assertTrue(p.containerMenu == menu && p.experienceLevel == 4
                        && p.blockPosition().equals(route.from.south(2)), "stale or unversioned click travelled");
                send(p, menu, confirm);
                send(p, menu, confirm);
                test.assertTrue(p.blockPosition().equals(route.to.north()) && p.experienceLevel == 3
                        && p.experienceProgress == .5f && PlayerState.souls(p) == 23 && PlayerState.skill(p, "attack") == 5,
                        "expected one fare and no change to progress, souls or skills");
                System.out.println("TAS_ARRIVAL fare=ok stale=denied inventory_click=denied paid=once");
            } finally { leave(p); }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "waystone_arrival")
    public static void paymentHook(GameTestHelper test) {
        try (var route = Route.create(test, 194)) {
            var p = route.traveller();
            int[] requests = {0};
            Consumer<PlayerXpEvent.LevelChange> hook = event -> {
                if (event.getEntity() != p) return;
                test.assertTrue(event.getLevels() == -1 && p.blockPosition().equals(route.from.south(2)),
                        "payment hook ran after travelling or with wrong quote");
                var menu = (WaystoneMenu)p.containerMenu;
                int count = ++requests[0];
                test.assertTrue(!menu.clickMenuButton(p, button(menu, 22)), "reentrant confirmation");
                switch (count) {
                    case 1 -> event.setCanceled(true);
                    case 2 -> event.setLevels(-2);
                    case 3 -> route.level.removeBlock(route.to, false);
                    case 4 -> p.setPos(p.position().add(.25, 0, 0));
                    case 5 -> p.setExperienceLevels(6);
                    case 6 -> route.level.setBlockAndUpdate(route.to.north(), Blocks.STONE.defaultBlockState());
                }
            };
            NeoForge.EVENT_BUS.addListener(PlayerXpEvent.LevelChange.class, hook);
            try {
                for (int i = 1; i <= 7; ++i) {
                    var menu = route.select(test, p);
                    send(p, menu, button(menu, 22));
                    test.assertTrue(requests[0] == i && p.containerMenu == p.inventoryMenu && p.experienceProgress == .5f
                            && p.experienceLevel == (i == 5 ? 6 : i == 7 ? 3 : 4)
                            && p.blockPosition().equals(i == 7 ? route.to.north() : route.from.south(2)),
                            "unexpected commit after payment event " + i);
                    if (i == 3) route.level.setBlockAndUpdate(route.to, Travel.WAYSTONE.get().defaultBlockState());
                    if (i == 5) p.setExperienceLevels(4);
                    if (i == 6) route.level.removeBlock(route.to.north(), false);
                }
                System.out.println("TAS_ARRIVAL payment=once veto=ok repriced=denied changed_state=denied");
            } finally {
                NeoForge.EVENT_BUS.unregister(hook);
                route.level.removeBlock(route.to.north(), false);
                leave(p);
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "waystone_arrival")
    public static void occupiedAndScaledLandings(GameTestHelper test) {
        try (var route = Route.create(test, 202)) {
            var first = route.traveller();
            var second = route.traveller();
            var cow = EntityType.COW.create(route.level);
            try {
                var north = route.to.north();
                cow.setPos(north.getBottomCenter());
                test.assertTrue(route.level.addFreshEntity(cow), "no occupied landing");
                var occupied = route.select(test, first);
                send(first, occupied, button(occupied, 22));
                test.assertTrue(first.experienceLevel == 4 && first.blockPosition().equals(route.from.south(2)), "landed in mob");
                cow.discard();
                first.getAttribute(Attributes.SCALE).setBaseValue(1.4);
                route.level.setBlockAndUpdate(north.above(2), Blocks.POWDER_SNOW.defaultBlockState());
                var unsafe = route.select(test, first);
                send(first, unsafe, button(unsafe, 22));
                test.assertTrue(first.experienceLevel == 4 && first.blockPosition().equals(route.from.south(2)),
                        "head in powder snow");
                route.level.removeBlock(north.above(2), false);
                route.level.setBlockAndUpdate(route.to.east().below(), Blocks.STONE.defaultBlockState());
                var a = route.select(test, first);
                var b = route.select(test, second);
                send(first, a, button(a, 22));
                send(second, b, button(b, 22));
                test.assertTrue(first.blockPosition().equals(north) && second.blockPosition().equals(route.to.east())
                        && first.experienceLevel == 3 && second.experienceLevel == 3, "shared landing or wrong charges");
                System.out.println("TAS_ARRIVAL mob=denied tall_player=protected players=2 landings=2");
            } finally {
                if (cow.isAlive()) cow.discard();
                leave(first);
                leave(second);
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "waystone_arrival")
    public static void interleavedConfirmations(GameTestHelper test) {
        try (var route = Route.create(test, 226)) {
            var first = route.traveller();
            var second = route.traveller();
            try {
                route.level.setBlockAndUpdate(route.to.east().below(), Blocks.STONE.defaultBlockState());
                var a = route.select(test, first);
                var b = route.select(test, second);
                // The second request lands while the first charge is still
                // being approved. The first player hasn't moved yet.
                Consumer<PlayerXpEvent.LevelChange> hook = event -> {
                    if (event.getEntity() == first) send(second, b, button(b, 22));
                };
                NeoForge.EVENT_BUS.addListener(PlayerXpEvent.LevelChange.class, hook);
                try {
                    send(first, a, button(a, 22));
                } finally { NeoForge.EVENT_BUS.unregister(hook); }
                test.assertTrue(first.blockPosition().equals(route.to.north()) && second.blockPosition().equals(route.to.east())
                        && first.experienceLevel == 3 && second.experienceLevel == 3,
                        "interleaved confirmations lost the original landing");
                System.out.println("TAS_ARRIVAL nested=2 reserved=2 charges=2");
            } finally {
                leave(first);
                leave(second);
            }
        }
        test.succeed();
    }

    private static ServerPlayer die(ServerPlayer player, int souls) {
        PlayerState.setSouls(player, souls);
        player.kill();
        player.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        return player.connection.player;
    }

    private static void recover(GameTestHelper test, Route route, ServerPlayer player, int record, int expectedSouls) {
        var pos = record == 1 ? route.from : route.to;
        player.setPos(pos.south(2).getBottomCenter());
        route.level.getServer().getCommands().performPrefixedCommand(player.createCommandSourceStack(), "remains swap " + record + " 0");
        test.assertTrue(PlayerState.souls(player) == expectedSouls && Travel.active(player, route.from)
                && Travel.active(player, route.to) && Travel.active(player, route.from.north(4)),
                "lost activation after recovering remains " + record);
    }

    private static void recoveryOrder(GameTestHelper test, int height, int first) {
        var route = Route.create(test, height);
        route.level.setBlockAndUpdate(route.to.south(2).below(), Blocks.STONE.defaultBlockState());
        route.level.setBlockAndUpdate(route.from.north(4), Travel.WAYSTONE.get().defaultBlockState());
        var p = route.traveller();
        open(p, route.from);
        p.closeContainer();
        var once = die(p, 7);
        open(once, route.from.north(4));
        once.closeContainer();
        once.setPos(route.to.south(2).getBottomCenter());
        var twice = die(once, 11);
        recover(test, route, twice, first, first == 1 ? 7 : 11);
        test.runAfterDelay(14, () -> {
            try {
                recover(test, route, twice, 3 - first, 18);
                System.out.println("TAS_ARRIVAL deaths=2 first=" + first + " stones=3 souls=18");
            } finally {
                leave(twice);
                route.close();
            }
            test.succeed();
        });
    }

    @GameTest(template = "empty", batch = "waystone_arrival")
    public static void oldRemainsFirst(GameTestHelper test) { recoveryOrder(test, 210, 1); }

    @GameTest(template = "empty", batch = "waystone_arrival")
    public static void newRemainsFirst(GameTestHelper test) { recoveryOrder(test, 218, 2); }
}
