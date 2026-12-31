package dev.theancientsouls.events;

import com.mojang.logging.LogUtils;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

/** One overworld ledger. Only deadlines, immutable site data and reward receipts survive reloads. */
final class EventData extends SavedData {
    static final Factory<EventData> FACTORY = new Factory<>(EventData::new, EventData::load);
    private static final int VERSION = 1;
    static final int MAX_CLAIMS = 4096;
    private static final int MAX_PENDING = 16384, MAX_PER_PLAYER = 64;
    private record Receipt(EventKind kind, EventRules.Reward reward) {}
    private final Map<UUID, LinkedHashMap<Long, Receipt>> pending = new HashMap<>();
    private int pendingCount;

    long serial;
    long next = -1;
    long warned;
    WorldEvents.Window window;
    // Absolute overworld days, not day-of-year. A restart never repeats an announcement.
    long moonWarning = Long.MIN_VALUE, moonStart = Long.MIN_VALUE;
    Incidents.Site incident;
    long deserted = -1;
    final Set<UUID> claimed = new HashSet<>();
    // Transient UI indexes only. Damage on each event mob and the receipt ledger remain authoritative.
    final Set<UUID> witnesses = new HashSet<>();
    final Map<UUID,Set<net.minecraft.world.entity.Mob>> hits=new HashMap<>();
    final Set<UUID> full=new HashSet<>();

    void mark(UUID player,net.minecraft.world.entity.Mob mob) {
        hits.computeIfAbsent(player,key->java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>())).add(mob);
    }
    EventRules lastGood = EventRules.DEFAULTS;
    private CompoundTag unsupported;

    boolean readOnly() { return unsupported != null; }

    boolean hasPending() { return pendingCount > 0; }

    int pending(UUID owner) {
        var queue = pending.get(owner);
        return queue == null ? 0 : queue.size();
    }

    java.util.List<EventBounty.Due> outstanding(net.minecraft.server.level.ServerPlayer player) {
        var queue=pending.get(player.getUUID());
        if (queue==null) return java.util.List.of();
        var result=new java.util.ArrayList<EventBounty.Due>(queue.size());
        for (var entry:queue.entrySet()) {
            if (EventBounty.received(player,entry.getKey())) continue;
            var receipt=entry.getValue();
            result.add(new EventBounty.Due(receipt.kind(),receipt.reward()));
        }
        return java.util.List.copyOf(result);
    }

    boolean queued(UUID owner,long id) {
        var queue=pending.get(owner);
        return queue!=null && queue.containsKey(id);
    }

    boolean canQueue(UUID owner, long id) {
        var queue = pending.get(owner);
        return !readOnly() && id > 0 && id <= serial && pendingCount < MAX_PENDING
                && (owner.getMostSignificantBits() != 0 || owner.getLeastSignificantBits() != 0)
                && (queue == null || queue.size() < MAX_PER_PLAYER && !queue.containsKey(id));
    }

    private void enqueue(UUID owner, long id, EventKind kind, EventRules.Reward reward) {
        if (!reward.allowed(kind)) throw new IllegalArgumentException("Event supply exceeds receipt stage");
        pending.computeIfAbsent(owner, key -> new LinkedHashMap<>()).put(id, new Receipt(kind,reward));
        pendingCount++;
    }

    void defer(UUID owner, long id, EventRules.Reward reward) {
        if (!canQueue(owner, id) || window == null || window.id() != id || !claimed.contains(owner))
            throw new IllegalStateException("Invalid deferred event receipt");
        enqueue(owner, id, window.kind(), reward);
        setDirty();
    }

    Map.Entry<Long, EventRules.Reward> firstPending(UUID owner) {
        var queue = pending.get(owner);
        if (queue == null) return null;
        var first = queue.firstEntry();
        return Map.entry(first.getKey(), first.getValue().reward());
    }

    void paid(UUID owner, long id) {
        var queue = pending.get(owner);
        if (queue == null || queue.remove(id) == null) return;
        if (queue.isEmpty()) pending.remove(owner);
        pendingCount--;
        setDirty();
    }

    private void loadPending(CompoundTag tag) {
        var list = tag.getList("Pending", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(list.size(), MAX_PENDING); i++) {
            var raw = list.getCompound(i);
            if (!raw.hasUUID("Owner") || !raw.contains("Id", Tag.TAG_LONG)
                    || !raw.contains("Item", Tag.TAG_STRING) || !raw.contains("Count", Tag.TAG_INT)) continue;
            UUID owner = raw.getUUID("Owner");
            long id = raw.getLong("Id");
            String item = raw.getString("Item");
            if (item.length() > 64 || !canQueue(owner, id) || id > tag.getLong("Serial")
                    || id == serial && tag.contains("Window") && !claimed.contains(owner)) continue;
            try {
                EventKind kind = raw.contains("Kind") ? EventKind.byId(raw.getString("Kind")) : null;
                if (window != null && id == window.id()) {
                    if (kind != null && kind != window.kind()) continue;
                    kind = window.kind();
                    if (!raw.contains("Kind")) setDirty();
                }
                enqueue(owner, id, kind, new EventRules.Reward(item, raw.getInt("Count")));
            } catch (IllegalArgumentException ignored) {
                // Inventory components are never read from saved rewards. Skip only the invalid receipt.
            }
        }
        if (list.size() != pendingCount) setDirty();
    }

    void initialize(long now) {
        if (readOnly()) return;
        // The largest legal cooldown plus the longest warning and encounter. A damaged deadline
        // must not leave the world waiting for Long.MAX_VALUE or schedule a second live window.
        if (next >= 0 && next - now <= 2_448_000) return;
        next = window != null ? window.end()+lastGood.cooldown()
                : incident != null ? incident.end()+lastGood.cooldown() : now+lastGood.grace();
        setDirty();
    }

    void finish(long now) {
        if (window == null && incident == null) return;
        long deadline=window!=null?window.end():incident.end();
        next = Math.max(next, Math.min(now, deadline) + lastGood.cooldown());
        window = null;
        incident = null;
        deserted = -1;
        warned = 0;
        claimed.clear();
        hits.clear();
        full.clear();
        witnesses.clear();
        setDirty();
    }

    static EventData load(CompoundTag tag, HolderLookup.Provider access) {
        var data = new EventData();
        if (tag.isEmpty()) return data;
        if (tag.getInt("Version") != VERSION) {
            // Never silently replace a future ledger or restart its event counter at one.
            data.unsupported = tag.copy();
            LogUtils.getLogger().warn("Unknown world event ledger version. Scheduling suspended.");
            return data;
        }
        try {
            data.lastGood = EventRules.decode(tag.getString("Rules"), EventRules.DEFAULTS);
        } catch (IllegalArgumentException e) {
            LogUtils.getLogger().warn("Invalid saved event rules, using defaults. {}", e.getMessage());
        }
        data.serial = Math.max(0, tag.getLong("Serial"));
        if (tag.contains("MoonWarning",Tag.TAG_LONG)) data.moonWarning=tag.getLong("MoonWarning");
        if (tag.contains("MoonStart",Tag.TAG_LONG)) data.moonStart=tag.getLong("MoonStart");
        if (tag.contains("Next", Tag.TAG_LONG)) data.next = Math.max(-1, tag.getLong("Next"));
        if (!tag.contains("Window")) {
            if (tag.contains("Incident")) Incidents.restore(data,tag.getCompound("Incident"));
            data.loadPending(tag);
            return data;
        }
        var raw = tag.getCompound("Window");
        try {
            long id = raw.getLong("Id");
            long serial = data.serial;
            data.serial = Math.max(serial, id);
            EventKind kind = EventKind.byId(raw.getString("Kind"));
            long start = raw.getLong("Start"), end = raw.getLong("End");
            long warning = raw.getLong("Warned");
            int radius = raw.getInt("Radius");
            if (id <= 0 || id != serial || data.next < end || !raw.contains("Center", Tag.TAG_LONG)
                    || !kind.dimension().location().toString().equals(raw.getString("Dimension"))
                    || radius < 24 || radius > 192 || !raw.contains("Warned", Tag.TAG_LONG)
                    || warning < 0 || start < warning || start - warning > 24000
                    || end <= start || end - start > 24000)
                throw new IllegalArgumentException("Invalid event identity, site or deadlines");
            if (!(raw.get("Claimed") instanceof ListTag claims) || claims.size() > MAX_CLAIMS)
                throw new IllegalArgumentException("Invalid event receipts");
            for (Tag entry : claims) {
                if (!(entry instanceof net.minecraft.nbt.IntArrayTag uuid) || uuid.size() != 4
                        || !data.claimed.add(NbtUtils.loadUUID(entry)))
                    throw new IllegalArgumentException("Invalid or duplicate event receipt");
            }
            data.window = new WorldEvents.Window(id, kind, BlockPos.of(raw.getLong("Center")), radius, start, end);
            data.warned = warning;
        } catch (IllegalArgumentException e) {
            // Incomplete receipts cannot be replayed safely. Retire this id and keep the cooldown.
            data.claimed.clear();
            data.setDirty();
            LogUtils.getLogger().warn("Discarded malformed world event {}. {}", data.serial, e.getMessage());
        }
        data.loadPending(tag);
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
        if (readOnly()) return unsupported.copy();
        tag.putInt("Version", VERSION);
        tag.putLong("Serial", serial);
        tag.putLong("Next", next);
        tag.putString("Rules", lastGood.encode());
        if (moonWarning!=Long.MIN_VALUE) tag.putLong("MoonWarning",moonWarning);
        if (moonStart!=Long.MIN_VALUE) tag.putLong("MoonStart",moonStart);
        if (incident!=null) tag.put("Incident",incident.save(deserted));
        else tag.remove("Incident");
        if (hasPending()) {
            var list = new ListTag();
            pending.forEach((owner, queue) -> queue.forEach((id, receipt) -> {
                var raw = new CompoundTag();
                raw.putUUID("Owner", owner);
                raw.putLong("Id", id);
                if (receipt.kind() != null) raw.putString("Kind", receipt.kind().id());
                var reward = receipt.reward();
                raw.putString("Item", reward.item());
                raw.putInt("Count", reward.count());
                list.add(raw);
            }));
            tag.put("Pending", list);
        } else tag.remove("Pending");
        if (window != null) {
            var raw = new CompoundTag();
            raw.putLong("Id", window.id());
            raw.putString("Kind", window.kind().id());
            raw.putString("Dimension", window.kind().dimension().location().toString());
            raw.putLong("Center", window.center().asLong());
            raw.putInt("Radius", window.radius());
            raw.putLong("Warned", warned);
            raw.putLong("Start", window.start());
            raw.putLong("End", window.end());
            var receipts = new ListTag();
            for (var uuid : claimed) receipts.add(NbtUtils.createUUID(uuid));
            raw.put("Claimed", receipts);
            tag.put("Window", raw);
        } else tag.remove("Window");
        return tag;
    }
}
