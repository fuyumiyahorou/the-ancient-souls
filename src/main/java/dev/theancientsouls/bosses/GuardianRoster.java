package dev.theancientsouls.bosses;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A guardian can leave its altar's chunk. Remember its home without forcing that chunk to load. */
final class GuardianRoster extends SavedData {
    private record Watch(BlockPos home, long deadline) {}
    private static final Factory<GuardianRoster> FACTORY = new Factory<>(GuardianRoster::new, GuardianRoster::load);
    private final Map<UUID, Watch> active = new HashMap<>();

    static GuardianRoster get(ServerLevel world) {
        return world.getDataStorage().computeIfAbsent(FACTORY, MOD_ID + "_guardians");
    }

    void remember(ServerLevel world, Mob mob) {
        var watch = new Watch(GuardianCombat.origin(mob).immutable(), GuardianCombat.expiresAt(world, mob));
        if (!watch.equals(active.put(mob.getUUID(), watch))) setDirty();
    }

    void forget(Mob mob) {
        if (active.remove(mob.getUUID()) != null) setDirty();
    }

    boolean occupied(ServerLevel world, BlockPos ground) {
        boolean busy = false;
        var area = new AABB(ground).inflate(64);
        // Sweep on attempts only. Entity lookup by UUID never loads a chunk.
        for (var it = active.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            var entity = world.getEntity(entry.getKey());
            boolean stale = entity == null ? world.getGameTime() >= entry.getValue().deadline()
                    : !(entity instanceof Mob mob && mob.isAlive() && GuardianIdentity.isGuardian(mob))
                        || GuardianCombat.expired(world, mob);
            if (stale) {
                it.remove();
                setDirty();
            } else if (area.contains(entry.getValue().home().getCenter())) busy = true;
        }
        return busy;
    }

    static GuardianRoster load(CompoundTag tag, HolderLookup.Provider access) {
        var roster = new GuardianRoster();
        for (Tag raw : tag.getList("Watches", Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) raw;
            if (item.hasUUID("Guardian") && item.contains("Home", Tag.TAG_LONG) && item.contains("Deadline", Tag.TAG_LONG))
                roster.active.put(item.getUUID("Guardian"), new Watch(BlockPos.of(item.getLong("Home")), item.getLong("Deadline")));
        }
        return roster;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
        var watches = new ListTag();
        active.forEach((id, watch) -> {
            var item = new CompoundTag();
            item.putUUID("Guardian", id);
            item.putLong("Home", watch.home().asLong());
            item.putLong("Deadline", watch.deadline());
            watches.add(item);
        });
        tag.put("Watches", watches);
        return tag;
    }
}
