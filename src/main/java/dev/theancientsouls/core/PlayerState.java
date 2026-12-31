package dev.theancientsouls.core;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.potential.Potential;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;

/**
 * Server-owned numeric attributes. Only the small public-to-owner fields here are
 * synced. Inventories, corpse records and discovered locations never enter HUD packets.
 */
public final class PlayerState {
    private static final String KEY = TheAncientSouls.MOD_ID;
    private PlayerState() {}

    private static CompoundTag child(CompoundTag parent, String name) {
        if (!parent.contains(name, Tag.TAG_COMPOUND)) parent.put(name, new CompoundTag());
        return parent.getCompound(name);
    }

    // NeoForge transfers PlayerPersisted through respawn, including End returns.
    public static CompoundTag permanent(Player player) {
        return child(child(player.getPersistentData(), Player.PERSISTED_NBT_TAG), KEY);
    }

    // Vital signs reset on death. A separate container prevents old injuries from returning.
    public static CompoundTag vitals(Player player) {
        return child(player.getPersistentData(), KEY + "_vitals");
    }

    public static int souls(Player p) { return permanent(p).getInt("souls"); }

    public static void setSouls(Player p, int value) {
        permanent(p).putInt("souls", Math.max(0, value));
    }

    public static void addSouls(Player p, int value) {
        if (value > 0) setSouls(p, (int) Math.min(Integer.MAX_VALUE, (long)souls(p) + value));
    }

    public static int skill(Player p, String id) {
        return Math.max(1, permanent(p).getInt("skill_" + id));
    }

    public static int perk(Player p, String id) {
        return Math.max(0, permanent(p).getInt("perk_" + id));
    }

    public static void setSkill(Player p, String id, int level) {
        permanent(p).putInt("skill_" + id, Math.max(1, level));
    }

    public static void setPerk(Player p, String id, int level) {
        permanent(p).putInt("perk_" + id, Math.max(0, level));
        if ("potential".equals(id) && p instanceof ServerPlayer owner) Potential.redeem(owner);
    }

    /** Derived on the server. On the client this is only the owner's last confirmed distribution. */
    public static int[] temporary(Player player) {
        if (!player.level().isClientSide()) return ArmorSets.temporary(player);
        int[] parts = player.getPersistentData().getIntArray(KEY + "_temporary");
        return parts.length == 6 ? parts : new int[6];
    }

    /** Current local event display only. Never copy the world ledger into character data. */
    public static CompoundTag event(Player player) {
        if (player instanceof ServerPlayer owner) return dev.theancientsouls.events.WorldEvents.snapshot(owner);
        return player.getPersistentData().getCompound(KEY + "_event");
    }

    /** An opaque save identity. A client with no owner snapshot must not open a disk cache. */
    @javax.annotation.Nullable
    public static java.util.UUID mapWorld(Player player) {
        if (player instanceof ServerPlayer owner) return MapIdentity.id(owner);
        var root = player.getPersistentData();
        return root.hasUUID(KEY + "_cartography") ? root.getUUID(KEY + "_cartography") : null;
    }

    static CompoundTag snapshot(Player player) {
        CompoundTag display = new CompoundTag();
        if (player instanceof ServerPlayer owner)
            display.putByte("ore_stage", (byte)dev.theancientsouls.expedition.WorldPressure.stage(owner.serverLevel()));
        CompoundTag growth = permanent(player);
        for (String id : growth.getAllKeys()) {
            if (id.equals("souls") || id.startsWith("skill_") || id.startsWith("perk_"))
                display.putInt(id, growth.getInt(id));
        }
        // Three fixed-size owner-only bit sets. The bestiary uses a separate request and delta channel. No inventories, positions or other players' tasks.
        if (growth.contains("guide", Tag.TAG_LONG)) display.putLong("guide", growth.getLong("guide"));
        if (growth.contains("guide_extra", Tag.TAG_LONG)) display.putLong("guide_extra", growth.getLong("guide_extra"));
        if (growth.contains("guide_phase2", Tag.TAG_LONG)) display.putLong("guide_phase2", growth.getLong("guide_phase2"));
        display.put("potential", Potential.snapshot(player));
        var event = event(player);
        if (!event.isEmpty()) display.put("event", event);
        var status = vitals(player).copy();
        // Only the derived bonus goes to the HUD. Reconciliation history stays on the server.
        int[] bonus = status.getIntArray("hp_temporary");
        display.putIntArray("temporary", bonus.length == 6 ? bonus : temporary(player));
        status.remove("hp_temporary");
        status.remove("hp_debt");
        display.put("vitals", status);
        return display;
    }

    static void receive(Player player, CompoundTag display) {
        if (!player.level().isClientSide()) return;
        if (display.hasUUID("mapWorld")) player.getPersistentData().putUUID(KEY + "_cartography",display.getUUID("mapWorld"));
        else player.getPersistentData().remove(KEY + "_cartography");
        display.remove("mapWorld");
        player.getPersistentData().put(KEY + "_vitals", display.getCompound("vitals"));
        display.remove("vitals");
        player.getPersistentData().putIntArray(KEY + "_temporary", display.getIntArray("temporary"));
        display.remove("temporary");
        player.getPersistentData().put(KEY + "_event", display.getCompound("event"));
        display.remove("event");
        child(player.getPersistentData(), Player.PERSISTED_NBT_TAG).put(KEY, display);
    }
}
