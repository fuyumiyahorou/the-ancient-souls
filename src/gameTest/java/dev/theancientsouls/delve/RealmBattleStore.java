package dev.theancientsouls.delve;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;

/** Restore the untouched game-test world after exercising the legacy and new codecs together. */
public final class RealmBattleStore implements AutoCloseable {
    private final ServerLevel level;
    private final DelveProgress previous;

    public RealmBattleStore(ServerLevel level,BlockPos center) {
        this.level = level;
        previous = DelveProgress.get(level);
        var tag = new CompoundTag();
        var sites = new ListTag();
        var entry = new CompoundTag();
        entry.putLong("Center",center.asLong());
        entry.putInt("Cleared",0x3F);
        sites.add(entry);
        tag.put("Sites",sites);
        load(tag);
    }

    private void load(CompoundTag data) {
        level.getDataStorage().set(DelveProgress.KEY,DelveProgress.load(data,level.registryAccess()));
    }

    public void reload() {
        load(DelveProgress.get(level).save(new CompoundTag(),level.registryAccess()));
    }

    public void expire(BlockPos center,int kind) {
        var saved=DelveProgress.get(level).save(new CompoundTag(),level.registryAccess());
        for (var value:saved.getList("Sites",net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            var site=(CompoundTag)value;
            if (site.getLong("Center")==center.asLong() && site.getInt("Realm")==kind) site.remove("ReadyAt");
        }
        load(saved);
    }

    @Override public void close() { level.getDataStorage().set(DelveProgress.KEY,previous); }
}
