package dev.theancientsouls.delve;

import dev.theancientsouls.realms.RealmSite;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Each floor is a nibble: three wing seals and the arena. Only completed rooms survive restart. */
public final class DelveProgress extends SavedData {
    static final String KEY = MOD_ID + "_delves";
    private static final Factory<DelveProgress> FACTORY = new Factory<>(DelveProgress::new,DelveProgress::load);
    // Kind 0 identifies the original overworld delves. Each realm kind has a fixed dimension.
    private record SiteKey(BlockPos center,int kind) {}
    private final Map<SiteKey,Integer> completed = new HashMap<>();
    // Old third wings paid no material. Keep the second share on their still-unpaid bosses.
    private final Map<SiteKey,Integer> legacyDue = new HashMap<>();
    static final long COOLDOWN=24000;
    private final Map<SiteKey,long[]> readyAt=new HashMap<>();
    // Only a successful kill advances the persistent clock. An abandoned fight owns no new claim.
    private final Map<Room,Integer> rematches=new HashMap<>();

    // A partial pack never counts as a clear. An unload invalidates the whole remaining pack.
    // An old entity reloaded from disk has no matching runtime claim and retires before AI.
    private final Map<Room,List<UUID>> active = new HashMap<>();
    private final Map<UUID,Room> owners = new HashMap<>();

    record Room(SiteKey key,int rank,int floors,int wing,BlockPos center,@Nullable RealmSite realm) {
        Room(DelveSite site,int rank,int wing) {
            this(new SiteKey(site.center(),0),rank,site.stage(),wing,site.node(rank,wing).above(),null);
        }
        Room(RealmSite site,int wing) {
            this(new SiteKey(site.center(),site.kind()),1,1,wing,site.node(wing).above(),site);
        }
        int bossRank() { return realm == null ? rank : 3 + realm.kind(); }
        BlockPos floor() { return key.center.below((rank-1)*8); }
        boolean arena() { return wing == 3; }
    }

    public static DelveProgress get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,KEY);
    }

    public int mask(DelveSite site, int rank) {
        if (rank < 1 || rank > site.stage()) return 0;
        return mask(new SiteKey(site.center(),0),rank);
    }

    public int mask(RealmSite site) {
        return mask(new SiteKey(site.center(),site.kind()),1);
    }

    int mask(Room room) { return mask(room.key,room.rank); }

    private int mask(SiteKey key,int rank) {
        return (completed.getOrDefault(key,0) >>> (4 * (rank - 1))) & 15;
    }

    boolean unlocked(Room room) {
        int rank = room.rank;
        return rank >= 1 && rank <= room.floors && room.wing >= 0 && room.wing <= 3
                && (mask(room) & (1 << room.wing)) == 0;
    }

    boolean active(Room room) { return active.containsKey(room); }
    int bossRank(Room room) { return rematches.getOrDefault(room,room.bossRank()); }
    boolean replay(Room room) { return rematches.containsKey(room); }
    long remainingCooldown(Room room,long now) {
        var clocks=readyAt.get(room.key);
        return clocks==null ? 0 : Math.max(0,clocks[room.rank-1]-now);
    }
    int materialCount(Room room) {
        return room.arena() && (legacyDue.getOrDefault(room.key,0) & (1 << (room.rank-1))) != 0 ? 2 : 1;
    }
    int remaining(Room room,ServerLevel level) {
        int count=0;
        for (var id:active.getOrDefault(room,List.of()))
            if (level.getEntity(id) instanceof Mob mob && mob.isAlive() && room.equals(owner(mob))) count++;
        return count;
    }
    Room owner(Mob mob) {
        var room = owners.get(mob.getUUID());
        if (room == null) return null;
        var dimension = room.realm == null ? Level.OVERWORLD : room.realm.dimension();
        return dimension == mob.level().dimension() ? room : null;
    }

    boolean start(Room room, List<Mob> pack) {
        return unlocked(room) && claim(room,pack);
    }

    boolean rematch(Room room,DelveBoss boss,long now) {
        if (!room.arena() || (mask(room)&8)==0 || remainingCooldown(room,now)>0
                || boss.rank()<room.bossRank() || boss.rank()>(room.realm==null?3:room.bossRank())
                || !claim(room,List.of(boss))) return false;
        rematches.put(room,boss.rank());
        return true;
    }

    private boolean claim(Room room,List<Mob> pack) {
        if (active(room) || pack.isEmpty()) return false;
        var ids = pack.stream().map(Mob::getUUID).distinct().toList();
        if (ids.size() != pack.size() || ids.stream().anyMatch(owners::containsKey)) return false;
        active.put(room,new java.util.ArrayList<>(ids));
        for (var id : ids) owners.put(id,room);
        return true;
    }

    void release(Room room) {
        rematches.remove(room);
        var ids = active.remove(room);
        if (ids != null) for (var id : ids) owners.remove(id);
    }

    boolean defeat(Room room, Mob member) {
        if (!room.equals(owner(member)) || !unlocked(room) && !replay(room)) return false;
        owners.remove(member.getUUID());
        var ids = active.get(room);
        ids.remove(member.getUUID());
        if (!ids.isEmpty()) return false;
        active.remove(room);
        int flag = 1 << ((room.rank - 1) * 4 + room.wing);
        completed.merge(room.key,flag,(a,b) -> a | b);
        if (room.arena()) {
            rematches.remove(room);
            readyAt.computeIfAbsent(room.key,key->new long[3])[room.rank-1]=member.level().getGameTime()+COOLDOWN;
            legacyDue.computeIfPresent(room.key,(key,due)->due & ~(1 << (room.rank-1)));
        }
        setDirty();
        return true;
    }

    static DelveProgress load(CompoundTag tag, HolderLookup.Provider access) {
        var result = new DelveProgress();
        for (var element : tag.getList("Sites",Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag)element;
            if (!entry.contains("Center",Tag.TAG_LONG)) continue;
            int kind = entry.getInt("Realm");
            if (kind < 0 || kind > 3) continue;
            int bits = entry.getInt("Cleared");
            // Legacy prefix clears are a subset of independent room bits. Never drop a paid
            // boss bit because another floor is unfinished or a duplicate entry appears.
            int valid = bits & (kind == 0 ? 0xfff : 0xf);
            if (valid==0) continue;
            var key=new SiteKey(BlockPos.of(entry.getLong("Center")),kind);
            result.completed.merge(key,valid,(a,b)->a|b);
            long[] clocks=entry.getLongArray("ReadyAt");
            if (clocks.length==3) {
                long[] saved=result.readyAt.computeIfAbsent(key,k->new long[3]);
                for (int i=0;i<3;i++) saved[i]=Math.max(saved[i],clocks[i]);
            }
            int due=entry.contains("LegacyDue")?entry.getInt("LegacyDue"):7;
            for (int i=0;i<(kind==0?3:1);i++)
                if ((due & (1<<i))!=0 && ((valid >>> (4*i)) & 12)==4)
                    result.legacyDue.merge(key,1<<i,(a,b)->a|b);
        }
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
        var sites = new ListTag();
        completed.forEach((key,bits) -> {
            var entry = new CompoundTag();
            entry.putLong("Center",key.center.asLong());
            if (key.kind != 0) entry.putInt("Realm",key.kind);
            entry.putInt("Cleared",bits);
            entry.putInt("LegacyDue",legacyDue.getOrDefault(key,0));
            if (readyAt.containsKey(key)) entry.putLongArray("ReadyAt",readyAt.get(key).clone());
            sites.add(entry);
        });
        tag.put("Sites",sites);
        return tag;
    }
}
