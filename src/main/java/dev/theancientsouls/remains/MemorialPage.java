package dev.theancientsouls.remains;

import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.cartography.MapMarkers;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** A read-only, owner-scoped summary of saved remains. No world or marker is loaded. */
public record MemorialPage(int page, int total, List<MemorialPage.Entry> entries) {
    public static final int PAGE_SIZE = 4;
    private static final String RECORDS = "the_ancient_souls:remains";
    private static final String ACCESSORIES = "Accessories";

    public MemorialPage {
        entries = List.copyOf(entries);
    }

    public enum State { PENDING, EXCHANGED, LOGOUT }

    public record Entry(int id, String dimension, @Nullable BlockPos position,
                        State state, int souls, int items, int accessories, @Nullable BlockPos entrance) {
        public Entry(int id, String dimension, @Nullable BlockPos position, State state,
                     int souls, int items, int accessories) {
            this(id, dimension, position, state, souls, items, accessories, null);
        }
        public Entry(int id, String dimension, @Nullable BlockPos position, boolean exchanged,
                     int souls, int items, int accessories) {
            this(id,dimension,position,exchanged ? State.EXCHANGED : State.PENDING,souls,items,accessories);
        }

        // Legacy callers use this to distinguish inspection from the initial whole-inventory swap.
        public boolean exchanged() { return state != State.PENDING; }
        public boolean logout() { return state == State.LOGOUT; }
    }

    public int pages() {
        return total == 0 ? 1 : 1 + (total - 1) / PAGE_SIZE;
    }

    static Component dimensionLabel(String id) {
        return switch (id) {
            case "minecraft:overworld" -> Component.translatable("memorial.the_ancient_souls.overworld");
            case "minecraft:the_nether" -> Component.translatable("memorial.the_ancient_souls.nether");
            case "minecraft:the_end" -> Component.translatable("memorial.the_ancient_souls.end");
            case "the_ancient_souls:abyss" -> Component.translatable("dimension.the_ancient_souls.abyss");
            default -> Component.literal(id);
        };
    }

    static Component entranceLabel(BlockPos entrance) {
        return Component.translatable("memorial.the_ancient_souls.entrance", entrance.toShortString());
    }

    @Nullable
    static BlockPos entrance(ServerPlayer player, CompoundTag grave) {
        if (!AbyssGates.ABYSS.location().toString().equals(grave.getString("Dimension"))) return null;
        var site = Remains.graveSite(grave);
        var abyss = player.serverLevel().getServer().getLevel(AbyssGates.ABYSS);
        return site == null || abyss == null ? null : AbyssGates.cityAnchor(abyss, site).orElse(null);
    }

    private static boolean owned(ServerPlayer player, CompoundTag grave) {
        return !grave.contains("Owner") || grave.hasUUID("Owner") && player.getUUID().equals(grave.getUUID("Owner"));
    }

    private static State state(CompoundTag grave) {
        return grave.getBoolean("Logout") ? State.LOGOUT
                : grave.getBoolean("Exchanged") ? State.EXCHANGED : State.PENDING;
    }

    /** Do not parse inventory stacks, resolve markers, migrate records or reveal a pending safe landing. */
    public static void appendMapMarkers(ServerPlayer player,List<MapMarkers.Mark> marks) {
        var saved = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        var records = saved.getList(RECORDS,Tag.TAG_COMPOUND);
        var level = player.serverLevel();
        String dimension = level.dimension().location().toString();
        int lower = Math.max(0,records.size()-MapMarkers.MAX_SCANNED_PER_SOURCE);
        for (int i=records.size()-1;i>=lower && marks.size()<MapMarkers.MAX_MARKS;i--) {
            var grave = records.getCompound(i);
            if (!owned(player,grave) || !dimension.equals(grave.getString("Dimension"))
                    || !grave.contains("Position",Tag.TAG_LONG)) continue;
            var pos = BlockPos.of(grave.getLong("Position"));
            if (!level.isInWorldBounds(pos) || !Remains.localSite(player, grave)
                    || !Remains.localPosition(player, pos)) continue;
            int kind = switch (state(grave)) {
                case PENDING -> 1;
                case EXCHANGED -> 2;
                case LOGOUT -> 3;
            };
            marks.add(new MapMarkers.Mark(pos.getX(),pos.getY(),pos.getZ(),kind,"",false));
        }
    }

    private static int items(ServerPlayer player, CompoundTag grave) {
        long count = 0;
        if (grave.get("Items") instanceof ListTag stored
                && (stored.isEmpty() || stored.getElementType() == Tag.TAG_COMPOUND)) {
            Inventory snapshot = new Inventory(player);
            snapshot.load(stored);
            for (int slot = 0; slot < snapshot.getContainerSize(); slot++)
                count += snapshot.getItem(slot).getCount();
        }
        if (grave.contains("Cursor", Tag.TAG_COMPOUND)) {
            ItemStack carried = ItemStack.parse(player.registryAccess(), grave.getCompound("Cursor"))
                .orElse(ItemStack.EMPTY);
            count += carried.getCount();
        }
        for (int i = 0; i < Remains.END_INPUTS - Remains.FIRST_CRAFT; i++) {
            String key = Remains.inputKey(i);
            if (grave.contains(key, Tag.TAG_COMPOUND))
                count += ItemStack.parse(player.registryAccess(), grave.getCompound(key))
                        .orElse(ItemStack.EMPTY).getCount();
        }
        return (int)Math.min(Integer.MAX_VALUE, count);
    }

    private static int accessories(ServerPlayer player, CompoundTag grave) {
        if (!grave.contains(ACCESSORIES)) return 0;
        if (!grave.contains(ACCESSORIES, Tag.TAG_COMPOUND)) return 0;
        var equipment = Accessories.decode(player, grave.getCompound(ACCESSORIES));
        if (equipment == null) return 0;
        int count = 0;
        for (ItemStack stack : equipment) if (!stack.isEmpty()) count++;
        return count;
    }

    public static MemorialPage read(ServerPlayer player, int requestedPage) {
        if (!player.getPersistentData().contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND))
            return new MemorialPage(0, 0, List.of());
        var saved = Remains.persisted(player);
        var records = saved.getList(RECORDS, Tag.TAG_COMPOUND);
        var newestFirst = new ArrayList<Integer>(records.size());
        for (int index = records.size() - 1; index >= 0; index--) {
            var grave = records.getCompound(index);
            if (!owned(player, grave) || !grave.contains("Dimension", Tag.TAG_STRING)) continue;
            String dimension = grave.getString("Dimension");
            if (dimension.isEmpty() || dimension.length() > 32767 || ResourceLocation.tryParse(dimension) == null)
                continue;
            newestFirst.add(index);
        }
        int total = newestFirst.size();
        int pages = total == 0 ? 1 : 1 + (total - 1) / PAGE_SIZE;
        int page = Math.clamp(requestedPage, 0, pages - 1);
        int from = page * PAGE_SIZE;
        int to = from + Math.min(PAGE_SIZE, total - from);
        var entries = new ArrayList<Entry>(to - from);
        for (int cursor = from; cursor < to; cursor++) {
            int index = newestFirst.get(cursor);
            var grave = records.getCompound(index);
            String dimension = grave.getString("Dimension");
            int id = grave.contains("Id", Tag.TAG_INT) && grave.getInt("Id") > 0
                ? grave.getInt("Id") : index + 1;
            BlockPos position = grave.contains("Position", Tag.TAG_LONG)
                ? BlockPos.of(grave.getLong("Position")) : null;
            entries.add(new Entry(id, dimension, position, state(grave),
                Math.max(0, grave.getInt("Souls")), items(player, grave), accessories(player, grave),
                entrance(player, grave)));
        }
        return new MemorialPage(page, total, entries);
    }
}
