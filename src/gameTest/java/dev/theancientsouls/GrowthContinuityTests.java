package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.souls.Souls;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class GrowthContinuityTests {
    private static final BlockPos START = new BlockPos(1, 1, 2);
    private static final int ATTACK = Souls.IDS.indexOf("attack");
    private static final int SKILL_COST = 130, PERK_COST = 60;
    private static final int BEFORE = 17, BUDGET = 435, AFTER = BUDGET - SKILL_COST - PERK_COST, RESERVE = 5;

    @GameTest(template = "empty", batch = "growth_continuity")
    public static void perkFirstAndOldestFirst(GameTestHelper test) {
        exercise(test, true);
    }

    @GameTest(template = "empty", batch = "growth_continuity")
    public static void skillFirstAndNewestFirst(GameTestHelper test) {
        exercise(test, false);
    }

    private static ServerPlayer join(GameTestHelper test, GameProfile profile) {
        var level = test.getLevel();
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(START).getBottomCenter());
        return player;
    }

    private static void leave(ServerPlayer player) {
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    private static ListTag graves(ServerPlayer player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG)
                .getList(TheAncientSouls.MOD_ID + ":remains", Tag.TAG_COMPOUND);
    }

    private static ServerPlayer respawn(GameTestHelper test, ServerPlayer player, int id, int souls) {
        player.kill();
        player.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
        var next = player.connection.player;
        next.setPos(test.absolutePos(START).getBottomCenter());
        test.assertTrue(next != player && next.isAlive() && next.getInventory().isEmpty()
                && !Souls.choosing(next) && PlayerState.souls(next) == 0 && graves(next).size() == id
                && graves(next).getCompound(id - 1).getInt("Souls") == souls, "wrong death balance " + id);
        test.assertEntityNotPresent(Souls.ORB.get());
        return next;
    }

    private static ItemStack sword(ItemStack grip) {
        var blade = Equipment.parts(Equipment.create("sword", "diamond")).getFirst();
        return EquipmentTemplate.SWORD.assemble(List.of(blade, grip, Equipment.guard("diamond"), new ItemStack(Items.STRING)));
    }

    private static void progress(GameTestHelper test, ServerPlayer player, int attack, int perk, int balance) {
        test.assertTrue(PlayerState.skill(player, "attack") == attack && PlayerState.perk(player, "attack") == perk
                && PlayerState.souls(player) == balance, "expected attack " + attack + ", perk " + perk + ", souls " + balance);
        var held = player.getMainHandItem();
        if (Equipment.isEquipment(held)) {
            test.assertTrue(Equipment.level(held) == 13 && Equipment.skillGap(player, held) == 13 - attack,
                    "sword proficiency followed the perk or the inventory snapshot");
        }
    }

    private static void exercise(GameTestHelper test, boolean perkFirst) {
        test.setBlock(START.below(), Blocks.STONE);
        var foot = test.absolutePos(START.east());
        var bed = Blocks.RED_BED.defaultBlockState();
        var head = foot.relative(bed.getValue(BedBlock.FACING));
        var level = test.getLevel();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlockAndUpdate(foot.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(head.below(), Blocks.STONE.defaultBlockState());
        level.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT), flags);
        level.setBlock(head, bed.setValue(BedBlock.PART, BedPart.HEAD), flags);

        var oldSword = sword(new ItemStack(Items.STICK));
        var newSword = sword(new ItemStack(Items.BAMBOO));
        test.assertTrue(Equipment.level(oldSword) == 13 && Equipment.level(newSword) == 13
                && !ItemStack.matches(oldSword, newSword), "need two distinct grade 13 swords");
        UUID id = UUID.randomUUID();
        var original = join(test, new GameProfile(id, "grow-" + id.toString().substring(0, 8)));
        original.getInventory().setItem(0, oldSword);
        PlayerState.setSkill(original, "attack", 12);
        PlayerState.setSouls(original, BEFORE);
        progress(test, original, 12, 0, BEFORE);
        var player = respawn(test, original, 1, BEFORE);
        player.getInventory().setItem(0, newSword);
        PlayerState.setSouls(player, BUDGET);
        var previous = graves(player).copy();
        progress(test, player, 12, 0, BUDGET);

        int first = Souls.encode(perkFirst, ATTACK, perkFirst ? 1 : 13);
        int second = Souls.encode(!perkFirst, ATTACK, perkFirst ? 13 : 1);
        player.startSleeping(head);
        Souls.handleIntent(player, 0);
        Souls.handleIntent(player, first);
        Souls.handleIntent(player, first);
        player.stopSleeping();
        Souls.handleIntent(player, second);
        progress(test, player, perkFirst ? 12 : 13, perkFirst ? 1 : 0, BUDGET - (perkFirst ? PERK_COST : SKILL_COST));

        player.startSleeping(head);
        Souls.handleIntent(player, 0);
        Souls.handleIntent(player, second);
        Souls.handleIntent(player, second);
        progress(test, player, 13, 1, AFTER);
        test.assertTrue(previous.equals(graves(player)), "sleep purchases modified a previous grave");
        var survivor = respawn(test, player, 2, AFTER);
        progress(test, survivor, 13, 1, 0);
        survivor.getInventory().setItem(0, new ItemStack(Items.EMERALD, 3));
        PlayerState.setSouls(survivor, RESERVE);
        int a = perkFirst ? 1 : 2, b = 3 - a;
        var before = graves(survivor).copy();
        var backup = survivor.getInventory().save(new ListTag());
        // Keep the third inventory occupied so both snapshots survive for reverse swaps.
        swap(test, survivor, a, 0, RESERVE + (a == 1 ? BEFORE : AFTER));
        test.runAfterDelay(14, () -> {
            int total = RESERVE + BEFORE + AFTER;
            swap(test, survivor, b, 0, total);
            var records = graves(survivor).copy();
            var held = survivor.getInventory().save(new ListTag());
            leave(survivor);
            var rejoined = join(test, survivor.getGameProfile());
            progress(test, rejoined, 13, 1, total);
            test.assertTrue(records.equals(graves(rejoined)) && held.equals(rejoined.getInventory().save(new ListTag())),
                    "login changed a completed exchange");
            test.runAfterDelay(14, () -> {
                swap(test, rejoined, b, 1, total);
                test.runAfterDelay(14, () -> {
                    try {
                        swap(test, rejoined, a, 1, total);
                        test.assertTrue(backup.equals(rejoined.getInventory().save(new ListTag())), "backup inventory changed");
                        for (int i = 0; i < 2; i++) {
                            var grave = graves(rejoined).getCompound(i);
                            test.assertTrue(grave.getInt("Souls") == 0 && grave.getInt("Revision") == 2
                                    && grave.get("Items").equals(before.getCompound(i).get("Items")),
                                    "reverse exchange changed snapshot " + i);
                        }
                    } finally {
                        leave(rejoined);
                    }
                    test.succeed();
                });
            });
        });
    }

    private static void swap(GameTestHelper test, ServerPlayer player, int id, int revision, int balance) {
        var grave = graves(player).getCompound(id - 1);
        var expected = grave.get("Items").copy();
        var outgoing = player.getInventory().save(new ListTag());
        var commands = player.serverLevel().getServer().getCommands();
        var source = player.createCommandSourceStack();
        String cmd = "remains swap " + id + " ";
        if (revision > 0) {
            commands.performPrefixedCommand(source, cmd + (revision - 1));
            test.assertTrue(outgoing.equals(player.getInventory().save(new ListTag())), "stale swap accepted after cooldown");
        }
        commands.performPrefixedCommand(source, cmd + revision);
        commands.performPrefixedCommand(source, cmd + revision);
        test.assertTrue(expected.equals(player.getInventory().save(new ListTag())) && outgoing.equals(grave.get("Items"))
                && grave.getInt("Souls") == 0 && grave.getInt("Revision") == revision + 1, "incorrect exchange " + id);
        progress(test, player, 13, 1, balance);
    }
}
