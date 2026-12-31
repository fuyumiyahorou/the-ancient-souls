package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.remains.Remains;
import dev.theancientsouls.souls.Souls;
import dev.theancientsouls.travel.Travel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class RecoveryTests {
    private static final BlockPos START = new BlockPos(2, 1, 2);

    private static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        var server = test.getLevel().getServer();
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(START).getBottomCenter());
        return player;
    }

    private static ServerPlayer survivor(GameTestHelper test) {
        test.setBlock(START.below(), Blocks.STONE);
        UUID id = UUID.randomUUID();
        return join(test, new GameProfile(id, "tas-" + id.toString().substring(0, 8)));
    }

    private static void leave(ServerPlayer player) {
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    private static ListTag records(ServerPlayer p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getList(TheAncientSouls.MOD_ID + ":remains", Tag.TAG_COMPOUND);
    }

    private static ServerPlayer die(GameTestHelper test, ServerPlayer player) {
        int old = records(player).size();
        player.kill();
        test.assertTrue(!player.isAlive() && player.getInventory().isEmpty()
                && player.containerMenu.getCarried().isEmpty() && PlayerState.souls(player) == 0, "death left assets behind");
        player.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        var clone = player.connection.player;
        test.assertTrue(clone != player && clone.isAlive() && clone.getInventory().isEmpty()
                && PlayerState.souls(clone) == 0 && records(clone).size() == old + 1, "bad respawn snapshot");
        clone.setPos(test.absolutePos(START).getBottomCenter());
        return clone;
    }

    private static void command(ServerPlayer p, String args) {
        p.serverLevel().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "remains " + args);
    }

    private static void click(ServerPlayer p, CompoundTag record) {
        var marker = p.serverLevel().getEntity(record.getUUID("Marker"));
        Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(p, InteractionHand.MAIN_HAND, marker, Vec3.ZERO));
    }

    private static void activate(GameTestHelper test, ServerPlayer player, BlockPos at) {
        test.setBlock(at, Travel.WAYSTONE.get());
        var pos = test.absolutePos(at);
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        Travel.interact(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, pos, hit));
        player.closeContainer();
    }

    @GameTest(template = "empty")
    public static void oldestFirst(GameTestHelper test) {
        consecutiveDeaths(test, 1);
    }

    @GameTest(template = "empty")
    public static void newestFirst(GameTestHelper test) {
        consecutiveDeaths(test, 2);
    }

    private static void consecutiveDeaths(GameTestHelper test, int first) {
        var visitor = survivor(test);
        activate(test, visitor, START.east());
        PlayerState.setSouls(visitor, 7);
        var visitorState = PlayerState.permanent(visitor).copy();
        var a = survivor(test);
        activate(test, a, START.east());
        activate(test, a, START.west());
        a.getInventory().setItem(5, new ItemStack(Items.EMERALD, 11));
        PlayerState.setSouls(a, 20);
        var b = die(test, a);
        activate(test, b, START.south());
        PlayerState.setSkill(b, "attack", 8);
        PlayerState.setPerk(b, "attack", 2);
        b.getInventory().setItem(8, new ItemStack(Items.DIAMOND, 6));
        PlayerState.setSouls(b, 5);
        var p = die(test, b);
        var network = PlayerState.permanent(p).getCompound("waystones").copy();
        test.assertTrue(network.getCompound("minecraft:overworld").size() == 3, "lost discovery on death");
        test.assertEntityNotPresent(Souls.ORB.get());
        var original = records(p).copy();
        click(visitor, records(p).getCompound(0));
        test.assertTrue(visitor.getInventory().isEmpty() && PlayerState.permanent(visitor).equals(visitorState)
                && records(p).equals(original), "visitor looted owner");
        test.assertTrue(!Milestone.MEMORIAL.done(visitor), "unauthorized memorial click completed recovery guidance");
        leave(visitor);
        leave(p);
        var rejoined = join(test, p.getGameProfile());
        test.assertTrue(records(rejoined).equals(original), "snapshots lost on relog");
        test.assertTrue(!Milestone.MEMORIAL.done(rejoined), "unclaimed memorial completed recovery guidance");
        command(rejoined, "swap " + first + " 0");
        int second = 3 - first;
        test.assertTrue(records(rejoined).size() == 1 && records(rejoined).getCompound(0).getInt("Id") == second
                && PlayerState.souls(rejoined) == (first == 1 ? 20 : 5), "wrong first recovery");
        test.assertTrue(Milestone.MEMORIAL.done(rejoined), "successful memorial swap did not complete recovery guidance");
        test.runAfterDelay(14, () -> {
            command(rejoined, "swap " + first + " 0");
            command(rejoined, "swap " + second + " 0");
            test.assertTrue(PlayerState.souls(rejoined) == 25 && PlayerState.skill(rejoined, "attack") == 8
                    && PlayerState.perk(rejoined, "attack") == 2 && network.equals(PlayerState.permanent(rejoined).get("waystones")),
                    "balance or permanent progress changed");
            test.runAfterDelay(14, () -> {
                command(rejoined, "swap " + second + " 0");
                test.assertTrue(records(rejoined).getCompound(0).getInt("Revision") == 1, "stale revision applied");
                command(rejoined, "gather " + second + " 1");
                var inv = rejoined.getInventory();
                test.assertTrue(records(rejoined).isEmpty() && inv.countItem(Items.EMERALD) == 11
                        && inv.countItem(Items.DIAMOND) == 6 && PlayerState.souls(rejoined) == 25, "duplicated or lost assets");
                test.assertEntityNotPresent(EntityType.ARMOR_STAND);
                leave(rejoined);
                test.succeed();
            });
        });
    }

    @GameTest(template = "empty")
    public static void fullSwapWithCursor(GameTestHelper test) {
        var a = survivor(test);
        var before = a.getInventory();
        before.selected = 4;
        for (int i = 0; i < 36; i++) before.setItem(i, new ItemStack(Items.COAL, i + 1));
        before.setItem(4, Equipment.create("sword", "steel"));
        before.setItem(38, new ItemStack(Items.ELYTRA));
        before.setItem(40, new ItemStack(Items.TORCH, 3));
        ListTag old = before.save(new ListTag());
        a.inventoryMenu.setCarried(new ItemStack(Items.AMETHYST_SHARD, 9));
        var p = die(test, a);
        test.assertTrue(!Milestone.MEMORIAL.done(p), "unclaimed full memorial completed guidance");
        var live = p.getInventory();
        for (int i = 0; i < 36; i++) live.setItem(i, new ItemStack(Items.DIRT, 64));
        ListTag backup = live.save(new ListTag());
        var grave = records(p).getCompound(0);
        p.inventoryMenu.setCarried(new ItemStack(Items.STICK));
        click(p, grave);
        test.assertTrue(p.inventoryMenu.getCarried().is(Items.STICK) && live.save(new ListTag()).equals(backup), "cursor overwritten");
        test.assertTrue(!Milestone.MEMORIAL.done(p), "cursor-blocked memorial exchange completed guidance");
        p.inventoryMenu.setCarried(ItemStack.EMPTY);
        click(p, grave);
        test.assertTrue(live.selected == 4 && live.save(new ListTag()).equals(old) && grave.get("Items").equals(backup),
                "full swap lost slot data");
        test.assertTrue(Milestone.MEMORIAL.done(p), "full memorial exchange did not complete guidance");
        test.assertEntityNotPresent(EntityType.ITEM);
        test.runAfterDelay(14, () -> {
            p.getEnderChestInventory().setItem(0, live.removeItemNoUpdate(2));
            click(p, grave);
            var menu = p.containerMenu;
            test.assertTrue(menu != p.inventoryMenu && menu.getSlot(41).getItem().getCount() == 9, "missing carried stack");
            menu.clicked(41, 0, ClickType.PICKUP, p);
            menu.clicked(41, 0, ClickType.PICKUP, p);
            test.assertTrue(menu.getCarried().isEmpty() && live.countItem(Items.AMETHYST_SHARD) == 9, "cursor duplicated");
            p.closeContainer();
            leave(p);
            var again = join(test, p.getGameProfile());
            click(again, records(again).getCompound(0));
            test.assertTrue(again.containerMenu != again.inventoryMenu && !again.containerMenu.getSlot(41).hasItem()
                    && again.containerMenu.getSlot(0).getItem().getCount() == 64
                    && again.getInventory().countItem(Items.AMETHYST_SHARD) == 9, "partial claim reverted on login");
            test.assertTrue(Milestone.MEMORIAL.done(again), "memorial guidance did not survive login");
            again.closeContainer();
            leave(again);
            test.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void unsafeGround(GameTestHelper test) {
        var a = survivor(test);
        test.setBlock(START.below(), Blocks.MAGMA_BLOCK);
        test.setBlock(START, Blocks.LAVA);
        test.setBlock(START.east().below(), Blocks.STONE);
        PlayerState.setSouls(a, 6);
        var p = die(test, a);
        var grave = records(p).getCompound(0);
        var safe = BlockPos.of(grave.getLong("Position"));
        test.assertTrue(!safe.equals(test.absolutePos(START)) && test.getLevel().isEmptyBlock(safe)
                && test.getLevel().isEmptyBlock(safe.above()), "unsafe lava marker");
        p.setPos(safe.getBottomCenter());
        p.setOnGround(true);
        Remains.tick(new PlayerTickEvent.Post(p));
        p.setPos(safe.getX(), test.getLevel().getMinBuildHeight() - 80, safe.getZ());
        PlayerState.setSouls(p, 8);
        var clone = die(test, p);
        test.assertTrue(records(clone).getCompound(1).getLong("Position") == safe.asLong(), "void lost safe fallback");
        leave(clone);
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void dimensionAndOwnership(GameTestHelper test) {
        var a = survivor(test);
        PlayerState.setSouls(a, 19);
        var p = die(test, a);
        var at = p.position();
        var grave = records(p).getCompound(0);
        grave.putUUID("Owner", UUID.randomUUID());
        command(p, "swap 1 0");
        grave.putUUID("Owner", p.getUUID());
        p.setPos(at.add(0, 7, 0));
        command(p, "swap 1 0");
        var nether = test.getLevel().getServer().getLevel(Level.NETHER);
        p.teleportTo(nether, at.x, at.y, at.z, 0, 0);
        test.assertTrue(p.level() == nether, "dimension change failed");
        command(p, "swap 1 0");
        test.assertTrue(records(p).size() == 1 && PlayerState.souls(p) == 0, "owner/range/dimension bypass");
        p.teleportTo(test.getLevel(), at.x, at.y, at.z, 0, 0);
        command(p, "swap 1 0");
        test.assertTrue(records(p).isEmpty() && PlayerState.souls(p) == 19, "recovery failed on return");
        leave(p);
        test.succeed();
    }
}
