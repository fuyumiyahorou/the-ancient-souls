package dev.theancientsouls.remains;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import java.io.IOException;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.remains.RemainsCheckpointTests.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class JournalWindowTests {
    private static ListTag disk(ServerPlayer p) {
        var file = p.serverLevel().getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR)
                .resolve(p.getStringUUID() + ".tas-remains");
        try {
            return NbtIo.readCompressed(file, NbtAccounter.create(256 * 1024)).getList("Operations", Tag.TAG_COMPOUND);
        } catch (IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    @GameTest(template = "empty", batch = "journal_window")
    public static void sixtyFifthClaimRetainsUnsavedPrefixAndPrunesSavedPrefix(GameTestHelper test) {
        var at = new BlockPos(2, 1, 2);
        test.setBlock(at.below(), Blocks.STONE);
        var id = UUID.randomUUID();
        var p = join(test, new GameProfile(id, "log-" + id.toString().substring(0, 8)));
        try {
            p.setGameMode(GameType.SURVIVAL);
            p.setPos(test.absolutePos(at).getBottomCenter());
            p.getInventory().clearContent();
            p.getInventory().setItem(8, new ItemStack(Items.EMERALD, 7));
            PlayerState.setSouls(p, 19);
            p = respawn(test, p);
            p.getInventory().setItem(4, new ItemStack(Items.BREAD, 2));
            PlayerState.setSouls(p, 4);
            p = relog(test, p);
            var players = p.serverLevel().getServer().getPlayerList();
            for (int rev = 0; rev < 65; rev++) {
                p.getPersistentData().remove(TheAncientSouls.MOD_ID + ":swapped");
                command(p, "swap", rev);
                test.assertTrue(graves(p).getCompound(0).getInt("Revision") == rev + 1, "swap failed " + rev);
                if (rev == 63) test.assertTrue(disk(p).size() == 64, "lost the first window");
            }
            var pending = disk(p);
            test.assertTrue(pending.size() == 65 && pending.getCompound(0).getLong("Step") == 0
                    && pending.getCompound(64).getLong("Step") == 64, "uncommitted log rolled over");
            // Restore the actual pre-claim player file, leaving the newer log untouched.
            test.assertTrue(players.load(p).isPresent() && graves(p).getCompound(0).getInt("Revision") == 0
                    && p.getInventory().countItem(Items.BREAD) == 2 && PlayerState.souls(p) == 4, "checkpoint not loaded");
            p = relog(test, p);
            test.assertTrue(graves(p).getCompound(0).getInt("Revision") == 65
                    && p.getInventory().countItem(Items.EMERALD) == 7 && p.getInventory().countItem(Items.BREAD) == 0
                    && PlayerState.souls(p) == 23, "claim chain missing after reload");
            // Save without disconnecting, then approach the second window boundary.
            players.saveAll();
            for (int rev = 65; rev < 129; rev++) {
                p.getPersistentData().remove(TheAncientSouls.MOD_ID + ":swapped");
                command(p, "swap", rev);
            }
            pending = disk(p);
            test.assertTrue(pending.size() == 64 && pending.getCompound(0).getLong("Step") == 65
                    && pending.getCompound(63).getLong("Step") == 128, "did not prune exactly the verified prefix");
            test.assertTrue(players.load(p).isPresent(), "second checkpoint missing");
            for (int i = 0; i < 2; i++) {
                p = relog(test, p);
                test.assertTrue(graves(p).getCompound(0).getInt("Revision") == 129
                        && p.getInventory().countItem(Items.EMERALD) == 7 && PlayerState.souls(p) == 23,
                        "second window replay changed balances");
            }
            test.succeed();
        } finally { leave(p); }
    }
}
