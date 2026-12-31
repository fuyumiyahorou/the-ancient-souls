package dev.theancientsouls.remains;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RemainsSafetyTests {
    private static final BlockPos ORIGIN = new BlockPos(8, 5, 8);
    private static final String GRAVES = TheAncientSouls.MOD_ID + ":remains";
    private static final String COOLDOWN = TheAncientSouls.MOD_ID + ":swapped";

    private static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        var server = test.getLevel().getServer();
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    private static ServerPlayer prepare(GameTestHelper test) {
        var id = UUID.randomUUID();
        var player = join(test, new GameProfile(id, "safe-" + id.toString().substring(0, 8)));
        player.setGameMode(GameType.SURVIVAL);
        test.setBlock(ORIGIN.below(), Blocks.STONE);
        player.setPos(test.absolutePos(ORIGIN).getBottomCenter());
        return player;
    }

    private static void leave(ServerPlayer p) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static ListTag graves(ServerPlayer p) {
        return Remains.persisted(p).getList(GRAVES, Tag.TAG_COMPOUND);
    }

    private static ServerPlayer die(GameTestHelper test, ServerPlayer p, int coins) {
        int size = graves(p).size();
        PlayerState.setSouls(p, coins);
        p.kill();
        p.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        var respawn = p.connection.player;
        respawn.setPos(test.absolutePos(ORIGIN).getBottomCenter());
        test.assertTrue(respawn.isAlive() && respawn.getInventory().isEmpty() && PlayerState.souls(respawn) == 0
                && graves(respawn).size() == size + 1, "invalid death snapshot");
        return respawn;
    }

    private static void gather(ServerPlayer p, int id) {
        p.serverLevel().getServer().getCommands().performPrefixedCommand(
                p.createCommandSourceStack(), "remains gather " + id + " 0");
    }

    private static void refresh(ServerPlayer p) {
        p.tickCount = 20;
        Remains.tick(new PlayerTickEvent.Post(p));
    }

    @GameTest(template = "site")
    public static void adjacentRemainsAndClockRollback(GameTestHelper test) {
        var p = prepare(test);
        try {
            test.setBlock(ORIGIN.below().east(), Blocks.STONE);
            p.getInventory().setItem(6, new ItemStack(Items.IRON_INGOT, 7));
            p = die(test, p, 20);
            p.getInventory().setItem(8, new ItemStack(Items.BREAD, 4));
            p = die(test, p, 5);
            var a = graves(p).getCompound(0);
            var b = graves(p).getCompound(1);
            var first = test.getLevel().getEntity(a.getUUID("Marker"));
            var second = test.getLevel().getEntity(b.getUUID("Marker"));
            test.assertTrue(first != null && second != null && first.blockPosition().equals(test.absolutePos(ORIGIN))
                    && second.blockPosition().equals(test.absolutePos(ORIGIN.east())), "overlapping markers despite free footing");
            gather(p, 2);
            gather(p, 1);
            test.assertTrue(second.isRemoved() && !first.isRemoved() && PlayerState.souls(p) == 5
                    && p.getInventory().countItem(Items.BREAD) == 4, "normal cooldown was bypassed");
            // Only the saved player timestamp is advanced. No shared level clocks are changed.
            p.getPersistentData().putLong(COOLDOWN, test.getLevel().getGameTime() + 24000);
            gather(p, 1);
            test.assertTrue(graves(p).isEmpty() && first.isRemoved() && p.getInventory().countItem(Items.IRON_INGOT) == 7
                    && p.getInventory().countItem(Items.BREAD) == 4 && PlayerState.souls(p) == 25, "stale cooldown blocked recovery");
            System.out.println("TAS_REMAINS_SAFE overlap=separate cooldown=honored rollback=cleared souls=25");
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "site")
    public static void replayBeforeMarkerLoad(GameTestHelper test) {
        var p = prepare(test);
        try {
            p.getInventory().setItem(3, new ItemStack(Items.AMETHYST_SHARD, 7));
            p = die(test, p, 9);
            var grave = graves(p).getCompound(0);
            var stand = test.getLevel().getEntity(grave.getUUID("Marker"));
            var stored = stand.saveWithoutId(new CompoundTag());
            stand.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            // The request reached disk before the inventory commit. The entity section
            // will be loaded after the player's login/replay, as in a cold world.
            test.assertTrue(test.getLevel().getEntity(stand.getUUID()) == null && ExchangeLog.prepare(p, grave, -2),
                    "could not stage interrupted transaction");
            var profile = p.getGameProfile();
            leave(p);
            p = join(test, profile);
            test.assertTrue(graves(p).isEmpty() && PlayerState.souls(p) == 9
                    && p.getInventory().countItem(Items.AMETHYST_SHARD) == 7, "recovery did not apply at login");
            var loaded = EntityType.ARMOR_STAND.create(test.getLevel());
            loaded.load(stored);
            test.assertTrue(test.getLevel().addFreshEntity(loaded) && loaded.getUUID().equals(stand.getUUID()),
                    "could not restore delayed marker");
            var neighbor = EntityType.ARMOR_STAND.create(test.getLevel());
            neighbor.setPos(loaded.position());
            neighbor.addTag(GRAVES);
            test.assertTrue(test.getLevel().addFreshEntity(neighbor), "missing unrelated marker");
            refresh(p);
            refresh(p);
            test.assertTrue(loaded.isRemoved() && !neighbor.isRemoved() && !Remains.persisted(p).contains(GRAVES + "_retired")
                    && PlayerState.souls(p) == 9 && p.getInventory().countItem(Items.AMETHYST_SHARD) == 7,
                    "orphan survived late entity load or neighbor was discarded");
            neighbor.discard();
            System.out.println("TAS_REMAINS_SAFE replay=once late_marker=removed neighbor=intact");
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "site")
    public static void stalePreviewAfterPartialSwap(GameTestHelper test) {
        var owner = prepare(test);
        owner.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 2));
        var p = die(test, owner, 20);
        p.getInventory().setItem(3, new ItemStack(Items.EMERALD, 3));
        p.getInventory().setItem(8, new ItemStack(Items.BREAD, 5));
        var commands = test.getLevel().getServer().getCommands();
        commands.performPrefixedCommand(p.createCommandSourceStack(), "remains swap 1 0");
        var grave = graves(p).getCompound(0);
        test.assertTrue(grave.getInt("Revision") == 1 && PlayerState.souls(p) == 20, "initial swap failed");
        test.runAfterDelay(14, () -> {
            try {
                var marker = p.serverLevel().getEntity(grave.getUUID("Marker"));
                Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(p, InteractionHand.MAIN_HAND, marker, Vec3.ZERO));
                var preview = p.containerMenu;
                test.assertTrue(preview != p.inventoryMenu && preview.clickMenuButton(p, 3)
                        && grave.getInt("Revision") == 2 && p.getInventory().countItem(Items.EMERALD) == 3,
                        "missing partial claim");
                p.closeContainer();
                commands.performPrefixedCommand(p.createCommandSourceStack(), "remains swap 1 1");
                test.assertTrue(grave.getInt("Revision") == 2, "outdated command exchanged items");
                commands.performPrefixedCommand(p.createCommandSourceStack(), "remains swap 1 2");
                var previous = new net.minecraft.world.entity.player.Inventory(p);
                previous.load(grave.getList("Items", Tag.TAG_COMPOUND));
                test.assertTrue(grave.getInt("Revision") == 3 && !preview.clickMenuButton(p, 8)
                        && p.getInventory().countItem(Items.BREAD) == 5 && previous.countItem(Items.BREAD) == 0
                        && previous.countItem(Items.DIAMOND) == 2 && previous.countItem(Items.EMERALD) == 3
                        && p.getInventory().countItem(Items.EMERALD) == 0 && PlayerState.souls(p) == 20,
                        "old menu applied after swapping a partially collected snapshot");
                System.out.println("TAS_REMAINS_SAFE partial=ok reverse=ok stale_preview=denied");
            } finally { leave(p); }
            test.succeed();
        });
    }

    @GameTest(template = "site")
    public static void firstSafeTickAfterVoidDeath(GameTestHelper test) {
        var p = prepare(test);
        try {
            var level = test.getLevel();
            var pos = test.absolutePos(ORIGIN);
            p.getInventory().setItem(3, new ItemStack(Items.DIAMOND, 4));
            p.setPos(pos.getX() + .5, level.getMinBuildHeight() - 80, pos.getZ() + .5);
            p = die(test, p, 13);
            test.assertTrue(!graves(p).getCompound(0).contains("Position"), "void invented a foothold");
            var profile = p.getGameProfile();
            leave(p);
            p = join(test, profile);
            p.setPos(pos.getBottomCenter());
            p.setOnGround(true);
            var grave = graves(p).getCompound(0);
            p.tickCount = 1;
            test.setBlock(ORIGIN.below(), Blocks.FROSTED_ICE);
            Remains.tick(new PlayerTickEvent.Post(p));
            test.assertTrue(!grave.contains("Position"), "temporary ice accepted");
            test.setBlock(ORIGIN.below(), Blocks.TNT);
            ++p.tickCount;
            Remains.tick(new PlayerTickEvent.Post(p));
            test.assertTrue(!grave.contains("Position"), "TNT accepted");
            test.setBlock(ORIGIN.below(), Blocks.STONE);
            ++p.tickCount;
            Remains.tick(new PlayerTickEvent.Post(p));
            test.assertTrue(grave.hasUUID("Marker") && grave.getLong("Position") == pos.asLong(),
                    "missed the first safe tick between periodic checks");
            var marker = grave.getUUID("Marker");
            leave(p);
            p = join(test, profile);
            p.setPos(pos.getBottomCenter());
            refresh(p);
            test.assertTrue(marker.equals(graves(p).getCompound(0).getUUID("Marker")), "marker duplicated on login");
            gather(p, 1);
            gather(p, 1);
            test.assertTrue(PlayerState.souls(p) == 13 && p.getInventory().countItem(Items.DIAMOND) == 4
                    && graves(p).isEmpty() && level.getEntity(marker) == null, "void snapshot not settled exactly once");
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "site")
    public static void avoidWaterloggedAndUnstableFooting(GameTestHelper test) {
        var p = prepare(test);
        try {
            var level = test.getLevel();
            var pos = test.absolutePos(ORIGIN);
            var slab = Blocks.OAK_SLAB.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.SlabBlock.TYPE, net.minecraft.world.level.block.state.properties.SlabType.TOP)
                    .setValue(net.minecraft.world.level.block.SlabBlock.WATERLOGGED, true);
            test.setBlock(ORIGIN.below(), slab);
            test.setBlock(ORIGIN.below().east(), Blocks.STONE);
            p = die(test, p, 4);
            var grave = graves(p).getCompound(0);
            test.assertTrue(grave.getLong("Position") == pos.east().asLong(), "waterlogged top slab was selected");
            var old = grave.getUUID("Marker");
            test.setBlock(ORIGIN.below().east(), Blocks.TNT);
            test.setBlock(ORIGIN.below(), Blocks.STONE);
            refresh(p);
            test.assertTrue(grave.getLong("Position") == pos.asLong() && level.getEntity(grave.getUUID("Marker")) != null,
                    "marker not moved after footing became unsafe");
            gather(p, 1);
            test.assertTrue(PlayerState.souls(p) == 4 && level.getEntity(old) == null && graves(p).isEmpty(),
                    "orphan or duplicate after relocation");
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "site")
    public static void deferredMarkerStaysWithItsOwnerAndDimension(GameTestHelper test) {
        var p = prepare(test);
        try {
            p = die(test, p, 12);
            var grave = graves(p).getCompound(0);
            test.getLevel().getEntity(grave.getUUID("Marker")).discard();
            grave.remove("Marker");
            grave.remove("Position");
            p.setOnGround(true);
            grave.putUUID("Owner", UUID.randomUUID());
            refresh(p);
            test.assertTrue(!grave.contains("Position") && !grave.contains("Marker"), "foreign record placed");
            grave.putUUID("Owner", p.getUUID());
            grave.putString("Dimension", Level.NETHER.location().toString());
            refresh(p);
            gather(p, 1);
            test.assertTrue(!grave.contains("Position") && !grave.contains("Marker")
                    && PlayerState.souls(p) == 0, "wrong dimension recovered deferred grave");
            grave.putString("Dimension", Level.OVERWORLD.location().toString());
            refresh(p);
            test.assertTrue(grave.hasUUID("Marker") && grave.getLong("Position") == test.absolutePos(ORIGIN).asLong(),
                    "missing marker after stepping on safe ground");
            gather(p, 1);
            test.assertTrue(PlayerState.souls(p) == 12 && graves(p).isEmpty(), "deferred grave did not recover");
            System.out.println("TAS_REMAINS_SAFE deferred=ok foreign=denied dimension=denied");
        } finally { leave(p); }
        test.succeed();
    }
}
