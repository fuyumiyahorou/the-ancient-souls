package dev.theancientsouls.remains;

import com.mojang.logging.LogUtils;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTagVisitor;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

/**
 * Bounded write-ahead log for a player's most recent claims. Only the player
 * save owns items and souls. A log entry can request the original operation
 * on an exact pre-image, never supply an item or specify a new balance.
 */
final class ExchangeLog {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String NEXT = "the_ancient_souls:remains_next";
    private static final int WINDOW = 64;
    private static final int LIMIT = 1024;

    private ExchangeLog() {}

    private static Path path(ServerPlayer player) {
        return player.serverLevel().getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR)
                .resolve(player.getStringUUID() + ".tas-remains");
    }

    private static long next(ServerPlayer player) {
        return Remains.persisted(player).getLong(NEXT);
    }

    static void advance(ServerPlayer player) {
        Remains.persisted(player).putLong(NEXT, next(player) + 1);
    }

    // Retire a divergent branch with the player checkpoint. Returning to the
    // same spot with the same items later must not revive an old request.
    static void abandon(ServerPlayer player, List<CompoundTag> entries) {
        long last = entries.getLast().getLong("Step");
        long step = next(player);
        if (last >= step && last - step < LIMIT && last < Long.MAX_VALUE)
            Remains.persisted(player).putLong(NEXT, last + 1);
    }

    private static byte[] fingerprint(ServerPlayer player, CompoundTag grave, int action, boolean omitMarker) {
        CompoundTag before = new CompoundTag();
        before.putUUID("Player", player.getUUID());
        before.putString("Dimension", player.level().dimension().location().toString());
        before.putLong("Step", next(player));
        before.putInt("Action", action);
        // The stand can be rebuilt between a player checkpoint and a claim.
        // Its random entity UUID is not part of either side of the transaction.
        // Keep the exact position, owner, revision, contents and all other fields.
        if (omitMarker && grave.contains("Marker")) {
            var record = new CompoundTag();
            for (String key : grave.getAllKeys()) if (!key.equals("Marker")) record.put(key, grave.get(key));
            before.put("Grave", record);
        } else before.put("Grave", grave);
        before.putInt("Souls", PlayerState.souls(player));
        before.put("Inventory", player.getInventory().save(new ListTag()));
        // Preserve old fingerprints when neither side had accessory slots.
        var worn = Accessories.saved(player);
        if (!worn.isEmpty()) before.put("Accessories",worn);
        before.putInt("Selected", player.getInventory().selected);
        // The visitor sorts compound keys, including nested item components.
        String snbt = new StringTagVisitor().visit(before);
        try {
            return MessageDigest.getInstance("SHA-256").digest(snbt.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static boolean matches(ServerPlayer player, CompoundTag grave, CompoundTag entry) {
        return entry.contains("Step", Tag.TAG_LONG) && entry.getLong("Step") == next(player)
                && entry.contains("Id", Tag.TAG_INT) && entry.getInt("Id") == grave.getInt("Id")
                && entry.contains("Action", Tag.TAG_INT)
                && MessageDigest.isEqual(entry.getByteArray("Check"),
                        fingerprint(player, grave, entry.getInt("Action"), entry.getBoolean("OmitMarker")));
    }

    private static boolean validEntries(ListTag entries) {
        if (entries.size() > LIMIT || !entries.isEmpty() && entries.getElementType() != Tag.TAG_COMPOUND) return false;
        long previous = -1;
        for (int i = 0; i < entries.size(); i++) {
            var entry = entries.getCompound(i);
            if (!entry.contains("Step", Tag.TAG_LONG) || entry.getLong("Step") <= previous
                    || !entry.contains("Id", Tag.TAG_INT) || !entry.contains("Action", Tag.TAG_INT)
                    || entry.getByteArray("Check").length != 32) return false;
            previous = entry.getLong("Step");
        }
        return true;
    }

    // Only absence starts a new journal. A failed read, a newer format or a
    // different owner must never let prepare() overwrite an uncommitted prefix.
    @Nullable
    private static ListTag read(Path file, ServerPlayer player) {
        try {
            var root = NbtIo.readCompressed(file, NbtAccounter.create(2 * 1024 * 1024));
            if (root.contains("Version", Tag.TAG_INT) && root.getInt("Version") == 1
                    && root.hasUUID("Player") && root.getUUID("Player").equals(player.getUUID())
                    && root.get("Operations") instanceof ListTag entries && validEntries(entries)) return entries;
            LOGGER.warn("Unrecognized remains log {}. Leaving it intact.", file);
        } catch (NoSuchFileException missing) {
            return new ListTag();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Cannot read {}. Keeping both sides of the saved inventory transaction.", file, e);
        }
        return null;
    }

    // PlayerList.load prefers level.dat for an integrated host, even when the separate
    // player file is newer. Only a complete, readable checkpoint for this UUID can
    // retire journal entries. An autosave event alone does not prove publication.
    private static long checkpoint(ServerPlayer player) {
        var server = player.serverLevel().getServer();
        boolean host = server.isSingleplayerOwner(player.getGameProfile());
        Path saved = host ? server.getWorldPath(LevelResource.LEVEL_DATA_FILE)
                : path(player).resolveSibling(player.getStringUUID() + ".dat");
        try {
            CompoundTag root = NbtIo.readCompressed(saved, NbtAccounter.create(16L * 1024 * 1024));
            CompoundTag owner = host ? root.getCompound("Data").getCompound("Player") : root;
            if (!owner.hasUUID("UUID") || !owner.getUUID("UUID").equals(player.getUUID())) return 0;
            var persisted = owner.getCompound("NeoForgeData").getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
            if (!persisted.contains(NEXT, Tag.TAG_LONG)) return 0;
            long savedStep = persisted.getLong(NEXT);
            return savedStep >= 0 && savedStep <= next(player) ? savedStep : 0;
        } catch (NoSuchFileException firstSavePending) {
            return 0;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not verify remains checkpoint {}. Keeping the journal.", saved, e);
            return 0;
        }
    }

    static boolean prepare(ServerPlayer player, CompoundTag grave, int action) {
        Path file = path(player);
        ListTag entries = read(file, player);
        if (entries == null) return false;
        long step = next(player);
        if (step < 0 || step == Long.MAX_VALUE) return false;
        // Drop any abandoned branch on the next deliberate interaction.
        entries.removeIf(tag -> ((CompoundTag) tag).getLong("Step") >= step);
        if (!entries.isEmpty() && entries.size() % WINDOW == 0) {
            long saved = checkpoint(player);
            entries.removeIf(tag -> ((CompoundTag) tag).getLong("Step") < saved);
            if (entries.size() >= LIMIT) {
                LOGGER.error("No verified player checkpoint for {} remains operations by {}. Keeping all requests.",
                        LIMIT, player.getUUID());
                return false;
            }
        }
        var entry = new CompoundTag();
        entry.putLong("Step", step);
        entry.putInt("Id", grave.getInt("Id"));
        entry.putInt("Action", action);
        // Per-entry discriminator so an existing v1 log can contain both formats.
        entry.putBoolean("OmitMarker", true);
        entry.putByteArray("Check", fingerprint(player, grave, action, true));
        entries.add(entry);
        var root = new CompoundTag();
        root.putInt("Version", 1);
        root.putUUID("Player", player.getUUID());
        root.put("Operations", entries);
        // NbtIo's path overload uses SYNC. Publish in the same directory before
        // changing either side. A torn temporary file is never read on login.
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            NbtIo.writeCompressed(root, temp);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | SecurityException e) {
            LOGGER.error("Could not commit claim for player {}. No items or souls moved.", player.getUUID(), e);
            return false;
        }
    }

    static List<CompoundTag> pending(ServerPlayer player) {
        Path file = path(player);
        ListTag entries = read(file, player);
        if (entries == null || entries.isEmpty()) return List.of();
        var result = new ArrayList<CompoundTag>();
        long step = next(player);
        for (int i = 0; i < entries.size(); ++i) {
            var entry = entries.getCompound(i);
            if (entry.getLong("Step") >= step) result.add(entry);
        }
        // Only an actual subsequent load proves the owner tag in level.dat
        // (or a dedicated server's player file) already contains the commit.
        if (result.isEmpty()) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException | SecurityException e) {
                LOGGER.warn("Could not retire completed claim log {}", file, e);
            }
        }
        return result;
    }
}
