package dev.theancientsouls.world;

import net.minecraft.nbt.CompoundTag;

/** Normal days follow the sun. A replayed date must also earn a full day of server time. */
public record CalendarQuota(String dayKey,String tickKey) {
    public boolean sameDay(CompoundTag tag,long day) {
        return tag.contains(dayKey) && tag.getLong(dayKey)==day;
    }

    public boolean available(CompoundTag tag,long day,long tick) {
        if (!tag.contains(dayKey)) return true;
        if (sameDay(tag,day)) return false;
        if (day>ceiling(tag)) return true;
        // Old order receipts had no tick. Anchor them on the first observed rewind.
        if (!tag.contains(tickKey)) tag.putLong(tickKey,tick);
        long previous=tag.getLong(tickKey);
        return previous>=0 && tick>=previous && tick-previous>=24000L;
    }

    private long ceiling(CompoundTag tag) {
        String key=dayKey+"_peak";
        return tag.contains(key) ? Math.max(tag.getLong(dayKey),tag.getLong(key)) : tag.getLong(dayKey);
    }

    public void record(CompoundTag tag,long day,long tick) {
        String key=dayKey+"_peak";
        if (tag.contains(dayKey) && day<ceiling(tag)) tag.putLong(key,ceiling(tag));
        else tag.remove(key);
        tag.putLong(dayKey,day);
        tag.putLong(tickKey,tick);
    }
}
