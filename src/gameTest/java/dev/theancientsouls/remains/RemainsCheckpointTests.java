package dev.theancientsouls.remains;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RemainsCheckpointTests {
    private static final BlockPos ORIGIN = new BlockPos(2, 1, 2);

    static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        var server = test.getLevel().getServer();
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }

    static void leave(ServerPlayer p) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    static ServerPlayer relog(GameTestHelper test, ServerPlayer p) {
        leave(p);
        return join(test, p.getGameProfile());
    }

    static ServerPlayer respawn(GameTestHelper test, ServerPlayer p) {
        p.kill();
        p.connection.handleClientCommand(new ServerboundClientCommandPacket(
                ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        var clone = p.connection.player;
        clone.setPos(test.absolutePos(ORIGIN).getBottomCenter());
        return clone;
    }

    private static ServerPlayer prepare(GameTestHelper test) {
        test.setBlock(ORIGIN.below(), Blocks.STONE);
        var id = UUID.randomUUID();
        var p = join(test, new GameProfile(id, "wal-" + id.toString().substring(0, 8)));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(ORIGIN).getBottomCenter());
        p.getInventory().setItem(5, new ItemStack(Items.EMERALD, 7));
        PlayerState.setSouls(p, 19);
        var clone = respawn(test, p);
        PlayerState.setSouls(clone, 4);
        return clone;
    }

    static ListTag graves(ServerPlayer p) {
        return Remains.persisted(p).getList(TheAncientSouls.MOD_ID + ":remains", Tag.TAG_COMPOUND);
    }

    private static void command(ServerPlayer p, String action) {
        command(p, action, 0);
    }

    static void command(ServerPlayer p, String action, int revision) {
        p.serverLevel().getServer().getCommands().performPrefixedCommand(
                p.createCommandSourceStack(), "remains " + action + " 1 " + revision);
    }

    @GameTest(template = "empty")
    public static void unreadableJournalCannotBeReplacedByNextClaim(GameTestHelper test) {
        var p = prepare(test);
        try {
            var original = graves(p).copy();
            test.assertTrue(ExchangeLog.prepare(p, graves(p).getCompound(0), -2), "could not stage gather");
            var file = test.getLevel().getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR)
                    .resolve(p.getStringUUID() + ".tas-remains");
            var good = Files.readAllBytes(file);
            var root = NbtIo.readCompressed(file, NbtAccounter.create(256 * 1024));
            var newer = root.copy();
            newer.putInt("Version", 2);
            var malformed = root.copy();
            malformed.getList("Operations", Tag.TAG_COMPOUND).getCompound(0).remove("Check");
            var foreign = root.copy();
            foreign.putUUID("Player", UUID.randomUUID());
            for (var damaged : List.of(newer, malformed, foreign)) {
                NbtIo.writeCompressed(damaged, file);
                var bytes = Files.readAllBytes(file);
                command(p, "swap");
                test.assertTrue(Arrays.equals(bytes, Files.readAllBytes(file)) && graves(p).equals(original)
                        && PlayerState.souls(p) == 4 && p.getInventory().isEmpty(), "replaced an unverified journal");
            }
            Files.write(file, good);
            p = relog(test, p);
            test.assertTrue(graves(p).isEmpty() && PlayerState.souls(p) == 23
                    && p.getInventory().getItem(0).getCount() == 7 && p.getInventory().countItem(Items.EMERALD) == 7,
                    "restored journal did not replay the original gather");
        } catch (IOException failure) {
            throw new AssertionError("cannot stage test journal", failure);
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void oldLoginCannotRetireNewSessionClaim(GameTestHelper test) {
        var previous = prepare(test);
        var p = relog(test, previous);
        try {
            test.assertTrue(ExchangeLog.prepare(p, graves(p).getCompound(0), -2), "missing new session request");
            // A late callback still has the same UUID and file name, but a different player instance.
            ExchangeLog.advance(previous);
            Remains.resume(new PlayerEvent.PlayerLoggedInEvent(previous));
            p = relog(test, p);
            test.assertTrue(graves(p).isEmpty() && PlayerState.souls(p) == 23
                    && p.getInventory().countItem(Items.EMERALD) == 7, "retired another session's request");
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "site")
    public static void crossChunkReplayKeepsForeignMarker(GameTestHelper test) {
        // Keep both platforms in the 24-block test site, with the owner just west of a chunk boundary.
        var start = test.absolutePos(new BlockPos(3, 5, 10));
        var boundary = start.east((-start.getX()) & 15);
        var world = test.getLevel();
        world.setBlockAndUpdate(boundary.below(), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(boundary.east().below(), Blocks.STONE.defaultBlockState());
        var p = prepare(test);
        var other = prepare(test);
        try {
            var a = graves(p).getCompound(0);
            var b = graves(other).getCompound(0);
            world.getEntity(a.getUUID("Marker")).discard();
            world.getEntity(b.getUUID("Marker")).discard();
            a.remove("Marker");
            b.remove("Marker");
            a.putLong("Position", boundary.asLong());
            b.putLong("Position", boundary.east().asLong());
            p.setPos(boundary.west().getBottomCenter());
            other.setPos(boundary.east().getBottomCenter());
            other.tickCount = 20;
            Remains.tick(new PlayerTickEvent.Post(other));
            var neighbor = world.getEntity(b.getUUID("Marker"));
            var neighborRecord = b.copy();
            // Restore a stale reference to the wrong owner's live entity section.
            a.putUUID("Marker", neighbor.getUUID());
            Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(
                    p, InteractionHand.MAIN_HAND, neighbor, Vec3.ZERO));
            test.assertTrue(graves(p).size() == 1 && p.getInventory().isEmpty() && PlayerState.souls(p) == 4,
                    "foreign stand triggered a claim");
            p.tickCount = 20;
            Remains.tick(new PlayerTickEvent.Post(p));
            test.assertTrue(!neighbor.isRemoved() && !a.getUUID("Marker").equals(neighbor.getUUID()),
                    "placement adopted or removed the neighbor");
            world.getEntity(a.getUUID("Marker")).discard();
            a.putUUID("Marker", neighbor.getUUID());
            var section = neighbor.saveWithoutId(new CompoundTag());
            neighbor.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            test.assertTrue(ExchangeLog.prepare(p, a, -2), "could not stage cross-chunk request");
            p = relog(test, p);
            String retired = TheAncientSouls.MOD_ID + ":remains_retired";
            test.assertTrue(graves(p).isEmpty() && Remains.persisted(p).contains(retired)
                    && PlayerState.souls(p) == 23 && p.getInventory().countItem(Items.EMERALD) == 7,
                    "replay did not defer unloaded marker cleanup");
            var loaded = EntityType.ARMOR_STAND.create(world);
            loaded.load(section);
            test.assertTrue(world.addFreshEntity(loaded), "unable to reload neighboring entity");
            p.tickCount = 20;
            Remains.tick(new PlayerTickEvent.Post(p));
            test.assertTrue(!loaded.isRemoved() && !Remains.persisted(p).contains(retired)
                    && neighborRecord.equals(graves(other).getCompound(0)) && PlayerState.souls(other) == 4
                    && other.getInventory().isEmpty(), "delayed cleanup touched another owner");
            command(other, "gather");
            test.assertTrue(loaded.isRemoved() && graves(other).isEmpty() && PlayerState.souls(other) == 23
                    && other.getInventory().countItem(Items.EMERALD) == 7, "neighbor lost independent recovery");
        } finally {
            leave(other);
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void reverseChainAtSoulLimitSurvivesRollback(GameTestHelper test) {
        var p = prepare(test);
        try {
            var grave = graves(p).getCompound(0);
            var first = grave.getList("Items", Tag.TAG_COMPOUND).copy();
            int firstSelected = grave.getInt("Selected");
            var inv = p.getInventory();
            inv.selected = 6;
            inv.setItem(6, new ItemStack(Items.BREAD, 9));
            inv.setItem(40, new ItemStack(Items.TORCH, 15));
            var second = inv.save(new ListTag());
            var pack = new ItemStack(Accessories.TRAVEL_PACK.get());
            pack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
                    List.of(ItemStack.EMPTY, new ItemStack(Items.DIAMOND, 11))));
            var worn = new CompoundTag();
            worn.put("back", pack.save(p.registryAccess()));
            Accessories.replace(p, worn);

            PlayerState.setSouls(p, Integer.MAX_VALUE - 18);
            var before = grave.copy();
            command(p, "swap");
            command(p, "gather");
            test.assertTrue(before.equals(grave) && ExchangeLog.pending(p).isEmpty()
                    && PlayerState.souls(p) == Integer.MAX_VALUE - 18 && second.equals(inv.save(new ListTag()))
                    && worn.equals(Accessories.saved(p)), "overflow partially committed");
            PlayerState.setSouls(p, Integer.MAX_VALUE - 19);
            var checkpoint = Remains.persisted(p).copy();
            for (int rev = 0; rev < 3; rev++) {
                // Expire this player's cooldown only. A stale command must still fail on revision.
                p.getPersistentData().remove(TheAncientSouls.MOD_ID + ":swapped");
                if (rev > 0) command(p, "swap", rev - 1);
                test.assertTrue(grave.getInt("Revision") == rev, "old revision swapped again");
                command(p, "swap", rev);
                boolean reverse = rev == 1;
                test.assertTrue(grave.getInt("Revision") == rev + 1 && grave.getInt("Souls") == 0
                        && PlayerState.souls(p) == Integer.MAX_VALUE
                        && (reverse ? second : first).equals(inv.save(new ListTag()))
                        && (reverse ? first : second).equals(grave.get("Items"))
                        && inv.selected == (reverse ? 6 : firstSelected)
                        && grave.getInt("Selected") == (reverse ? firstSelected : 6)
                        && (reverse ? worn : new CompoundTag()).equals(Accessories.saved(p))
                        && (reverse ? new CompoundTag() : worn).equals(grave.getCompound("Accessories")),
                        "reverse swap changed slots, cargo or souls at step " + rev);
            }
            var expected = grave.copy();
            // All three requests reached disk. Only the pre-swap player checkpoint survived.
            inv.load(second);
            inv.selected = 6;
            p.getPersistentData().put(Player.PERSISTED_NBT_TAG, checkpoint);
            for (int login = 0; login < 2; login++) {
                p = relog(test, p);
                test.assertTrue(graves(p).size() == 1 && expected.equals(graves(p).getCompound(0))
                        && first.equals(p.getInventory().save(new ListTag())) && p.getInventory().selected == firstSelected
                        && Accessories.saved(p).isEmpty() && PlayerState.souls(p) == Integer.MAX_VALUE,
                        "reverse chain diverged or replayed twice on login " + login);
            }
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void craftingInputsSurviveWithoutResult(GameTestHelper test) {
        test.setBlock(ORIGIN.below(), Blocks.STONE);
        var id = UUID.randomUUID();
        var source = join(test, new GameProfile(id, "grid-" + id.toString().substring(0, 8)));
        source.setGameMode(GameType.SURVIVAL);
        source.setPos(test.absolutePos(ORIGIN).getBottomCenter());
        source.getInventory().clearContent();
        var grid = source.inventoryMenu.getCraftSlots();
        for (int i=0; i<4; i++) grid.setItem(i, new ItemStack(Items.OAK_PLANKS,i+1));
        test.assertTrue(source.inventoryMenu.getSlot(0).getItem().is(Items.CRAFTING_TABLE),"missing output preview");
        var clone = respawn(test,source);
        test.assertTrue(grid.isEmpty() && graves(clone).size()==1, "craft-only death did not transfer inputs");
        var p = relog(test, clone);
        p.setPos(test.absolutePos(ORIGIN).getBottomCenter());
        test.assertTrue(MemorialPage.read(p,0).entries().getFirst().items()==10, "wrong grid count after login");
        command(p, "swap");
        test.runAfterDelay(14, () -> {
            try {
                var grave = graves(p).getCompound(0);
                var marker = test.getLevel().getEntity(grave.getUUID("Marker"));
                Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(p, InteractionHand.MAIN_HAND, marker, Vec3.ZERO));
                var menu = p.containerMenu;
                for (int i=3; i>=0; i--) {
                    int slot = Remains.FIRST_CRAFT+i;
                    test.assertTrue(menu.getSlot(slot).getItem().getCount()==i+1 && menu.clickMenuButton(p,slot)
                            && !menu.clickMenuButton(p,slot), "craft input claim "+i);
                }
                test.assertTrue(graves(p).isEmpty() && p.getInventory().countItem(Items.OAK_PLANKS)==10
                        && p.getInventory().countItem(Items.CRAFTING_TABLE)==0, "duplicated preview or lost ingredients");
            } finally { leave(p); }
            test.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void rebuiltMarkerDoesNotInvalidateClaim(GameTestHelper test) {
        var p = prepare(test);
        try {
            var grave = graves(p).getCompound(0);
            var original = grave.getUUID("Marker");
            test.getLevel().getEntity(original).discard();
            grave.remove("Marker");
            p.tickCount = 20;
            Remains.tick(new PlayerTickEvent.Post(p));
            test.assertTrue(grave.hasUUID("Marker") && !original.equals(grave.getUUID("Marker"))
                    && ExchangeLog.prepare(p, grave, -2), "could not stage claim on rebuilt marker");
            var entry = ExchangeLog.pending(p).getFirst();
            var moved = grave.copy();
            moved.putLong("Position", test.absolutePos(ORIGIN.east()).asLong());
            test.assertTrue(!ExchangeLog.matches(p, moved, entry), "replay ignored a changed position");
            // The log reached disk, but the checkpoint still has the previous
            // UUID. All slots, coordinates, revision and both balances agree.
            grave.putUUID("Marker", original);
            p = relog(test, p);
            test.assertTrue(graves(p).isEmpty() && PlayerState.souls(p) == 23
                    && p.getInventory().countItem(Items.EMERALD) == 7, "marker change lost the pending recovery");
            p = relog(test, p);
            command(p, "gather");
            test.assertTrue(graves(p).isEmpty() && PlayerState.souls(p) == 23
                    && p.getInventory().countItem(Items.EMERALD) == 7, "committed claim replayed twice");
        } finally { leave(p); }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void staleEntitySectionAfterSavedClaim(GameTestHelper test) {
        var p = prepare(test);
        var marker = test.getLevel().getEntity(graves(p).getCompound(0).getUUID("Marker"));
        var section = marker.saveWithoutId(new CompoundTag());
        command(p, "gather");
        var loaded = relog(test, p);
        test.assertTrue(marker.isRemoved() && graves(loaded).isEmpty() && PlayerState.souls(loaded) == 23,
                "player checkpoint did not commit");
        // A later death at the same location must stay distinct from the old
        // stand in the stale section, even though both have the same owner.
        var owner = respawn(test, loaded);
        var current = test.getLevel().getEntity(graves(owner).getCompound(0).getUUID("Marker"));
        var stale = EntityType.ARMOR_STAND.create(test.getLevel());
        stale.load(section);
        test.assertTrue(test.getLevel().addFreshEntity(stale), "could not restore stale entity section");
        Remains.reconcileMarker(new PlayerEvent.StartTracking(owner, current));
        Remains.reconcileMarker(new PlayerEvent.StartTracking(owner, stale));
        test.runAfterDelay(10, () -> {
            try {
                var record = graves(owner).getCompound(0);
                test.assertTrue(stale.isRemoved() && !current.isRemoved() && record.getInt("Id") == 2
                        && record.getInt("Souls") == 23 && PlayerState.souls(owner) == 0
                        && current.getUUID().equals(record.getUUID("Marker")), "reconciled the wrong marker");
            } finally { leave(owner); }
            test.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void previewTransfersRequireCommittedClaim(GameTestHelper test) {
        var p = prepare(test);
        p.getInventory().setItem(3, new ItemStack(Items.DIAMOND, 6));
        command(p, "swap");
        test.runAfterDelay(14, () -> {
            try {
                var grave = graves(p).getCompound(0);
                var marker = test.getLevel().getEntity(grave.getUUID("Marker"));
                Remains.interact(new PlayerInteractEvent.EntityInteractSpecific(p, InteractionHand.MAIN_HAND, marker, Vec3.ZERO));
                var menu = p.containerMenu;
                test.assertTrue(menu != p.inventoryMenu && menu.quickMoveStack(p, 3).isEmpty()
                        && p.getInventory().countItem(Items.DIAMOND) == 0 && menu.getSlot(3).hasItem(),
                        "a preview stack was materialized outside recovery");
                menu.setCarried(new ItemStack(Items.STICK));
                test.assertTrue(!menu.clickMenuButton(p, 3) && grave.getInt("Revision") == 1
                        && menu.getSlot(3).hasItem(), "blocked claim reported success");
                menu.setCarried(ItemStack.EMPTY);
                menu.clicked(3, 0, ClickType.QUICK_MOVE, p);
                test.assertTrue(!menu.clickMenuButton(p, 3) && graves(p).isEmpty()
                        && p.getInventory().countItem(Items.DIAMOND) == 6
                        && p.getInventory().countItem(Items.EMERALD) == 7 && PlayerState.souls(p) == 23,
                        "duplicate claim changed slots or souls");
            } finally { leave(p); }
            test.succeed();
        });
    }
}
