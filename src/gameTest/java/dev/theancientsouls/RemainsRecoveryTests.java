package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class RemainsRecoveryTests {
    private static final BlockPos START = new BlockPos(2, 1, 2);

    // Model a failed player-file replace: the operation log reached disk but
    // the next login reads the previous complete player snapshot. The actual
    // logout, NBT file round trip and login event run through the server.
    private record Checkpoint(ListTag inventory, int selected, CompoundTag persisted) {
        Checkpoint(ServerPlayer p) {
            this(p.getInventory().save(new ListTag()), p.getInventory().selected,
                    p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).copy());
        }

        void restore(ServerPlayer p) {
            p.getInventory().load(inventory);
            p.getInventory().selected = selected;
            p.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted.copy());
        }
    }

    private static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        var server = test.getLevel().getServer();
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var p = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, p, cookie);
        return p;
    }

    private static void leave(ServerPlayer p) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static ServerPlayer relog(GameTestHelper test, ServerPlayer p) {
        leave(p);
        return join(test, p.getGameProfile());
    }

    private static ServerPlayer prepare(GameTestHelper test) {
        UUID id = UUID.randomUUID();
        test.setBlock(START.below(), Blocks.STONE);
        var p = join(test, new GameProfile(id, "log-" + id.toString().substring(0, 8)));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(START).getBottomCenter());
        p.getInventory().selected = 4;
        p.getInventory().setItem(4, Equipment.create("sword", "steel"));
        p.getInventory().setItem(40, new ItemStack(Items.COAL, 17));
        PlayerState.setSouls(p, 23);
        p.kill();
        p.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        var clone = p.connection.player;
        clone.setPos(test.absolutePos(START).getBottomCenter());
        clone.getInventory().selected = 2;
        clone.getInventory().setItem(2, new ItemStack(Items.BREAD, 6));
        PlayerState.setSouls(clone, 7);
        PlayerState.setSkill(clone, "attack", 9);
        return clone;
    }

    private static void command(ServerPlayer p, String args) {
        p.serverLevel().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), "remains " + args);
    }

    private static ListTag records(ServerPlayer p) {
        return p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getList(TheAncientSouls.MOD_ID + ":remains", Tag.TAG_COMPOUND);
    }

    private static void assertSwap(GameTestHelper test, ServerPlayer p, Checkpoint old) {
        var grave = records(p).getCompound(0);
        test.assertTrue(records(p).size() == 1 && grave.getInt("Revision") == 1
                        && grave.getInt("Selected") == 2 && old.inventory.equals(grave.get("Items"))
                        && grave.getInt("Souls") == 0 && PlayerState.souls(p) == 30
                        && p.getInventory().selected == 4 && p.getOffhandItem().getCount() == 17
                        && ItemStack.matches(p.getMainHandItem(), Equipment.create("sword", "steel"))
                        && PlayerState.skill(p, "attack") == 9,
                "claim did not restore both sides exactly once");
    }

    @GameTest(template = "empty")
    public static void interruptedSwapAndRepeatedLogin(GameTestHelper test) {
        var p = prepare(test);
        var before = new Checkpoint(p);
        command(p, "swap 1 0");
        assertSwap(test, p, before);
        before.restore(p);
        var loaded = relog(test, p);
        assertSwap(test, loaded, before);
        var again = relog(test, loaded);
        command(again, "swap 1 0");
        assertSwap(test, again, before);
        leave(again);
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void replayOnlyUnsavedTail(GameTestHelper test) {
        var p = prepare(test);
        var before = new Checkpoint(p);
        command(p, "swap 1 0");
        assertSwap(test, p, before);
        var afterSwap = new Checkpoint(p);
        test.runAfterDelay(14, () -> {
            command(p, "gather 1 1");
            test.assertTrue(records(p).isEmpty() && p.getInventory().countItem(Items.BREAD) == 6, "gather failed");
            var result = p.getInventory().save(new ListTag());
            afterSwap.restore(p);
            var loaded = relog(test, p);
            test.assertTrue(records(loaded).isEmpty() && PlayerState.souls(loaded) == 30
                    && result.equals(loaded.getInventory().save(new ListTag())), "lost or duplicated unsaved tail");
            var again = relog(test, loaded);
            test.assertTrue(records(again).isEmpty() && PlayerState.souls(again) == 30
                    && result.equals(again.getInventory().save(new ListTag())), "replayed completed claim");
            test.assertEntityNotPresent(EntityType.ARMOR_STAND);
            leave(again);
            test.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void divergentCheckpointKeepsBothSides(GameTestHelper test) {
        var p = prepare(test);
        var before = new Checkpoint(p);
        command(p, "swap 1 0");
        assertSwap(test, p, before);
        before.restore(p);
        p.getInventory().setItem(8, new ItemStack(Items.DIAMOND, 3));
        var intact = records(p).copy();
        var loaded = relog(test, p);
        test.assertTrue(intact.equals(records(loaded)) && PlayerState.souls(loaded) == 7
                        && loaded.getInventory().countItem(Items.BREAD) == 6
                        && loaded.getInventory().countItem(Items.DIAMOND) == 3,
                "stale claim overwrote a changed inventory");
        loaded.getInventory().setItem(8, ItemStack.EMPTY);
        var again = relog(test, loaded);
        test.assertTrue(intact.equals(records(again)) && PlayerState.souls(again) == 7
                        && before.inventory.equals(again.getInventory().save(new ListTag())),
                "returning to the original inventory revived an abandoned request");
        leave(again);
        test.succeed();
    }
}
