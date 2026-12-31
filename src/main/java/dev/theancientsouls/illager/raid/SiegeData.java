package dev.theancientsouls.illager.raid;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.BossEvent;
import net.minecraft.world.level.saveddata.SavedData;

/** The entity save owns health and equipment. Missing UUIDs are sleeping chunks, never casualties. */
final class SiegeData extends SavedData {
    static final String KEY=MOD_ID+"_village_sieges";
    private static final Factory<SiegeData> FACTORY=new Factory<>(SiegeData::new,SiegeData::load);
    static final int WARNING=600, COOLDOWN=7*24000, SEPARATION=112;
    // One immediate attempt and 15 more over 30 seconds of simulated village time.
    static final int MAX_MUSTERS=16, RETRY_TICKS=40;
    final Map<UUID,Battle> active=new HashMap<>();
    private final Map<Long,Long> cooldown=new HashMap<>();

    static SiegeData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,KEY);
    }

    enum Outcome { NONE, VICTORY, LOST, DISMISSED }

    static final class Battle {
        final UUID id;
        final BlockPos center;
        final boolean natural;
        final Set<UUID> villagers=new HashSet<>(),army=new HashSet<>(),heroes=new HashSet<>();
        final ServerBossEvent bar=new ServerBossEvent(Component.empty(),BossEvent.BossBarColor.RED,
                BossEvent.BossBarOverlay.PROGRESS);
        int warning,command=-1;
        @Nullable UUID leader;
        @Nullable BlockPos rally,last;
        int failedMusters,retry;

        Battle(UUID id,BlockPos center,boolean natural) {
            this.id=id;
            this.center=center.immutable();
            this.natural=natural;
            warning=natural ? WARNING : 0;
        }

        boolean deployed() { return leader!=null; }

        void deploy(int command,BlockPos rally,UUID leader,Set<UUID> members) {
            if (deployed() || warning!=0 || command<0 || command>4 || !members.contains(leader))
                throw new IllegalStateException("Invalid siege muster");
            this.command=command;
            this.rally=rally.immutable();
            this.leader=leader;
            failedMusters=retry=0;
            last=this.rally;
            army.addAll(members);
        }

        boolean nearby(BlockPos pos) {
            return center.distSqr(pos)<SEPARATION*SEPARATION;
        }

        CompoundTag save() {
            var tag=new CompoundTag();
            tag.putUUID("Id",id);
            tag.putLong("Center",center.asLong());
            tag.putBoolean("Natural",natural);
            tag.putInt("Warning",warning);
            tag.put("Village",uuids(villagers));
            if (deployed()) {
                tag.putInt("Command",command);
                tag.putUUID("Leader",leader);
                tag.putLong("Rally",rally.asLong());
                tag.putLong("Last",last.asLong());
                tag.put("Army",uuids(army));
                tag.put("Heroes",uuids(heroes));
            } else {
                tag.putInt("FailedMusters",failedMusters);
                tag.putInt("Retry",retry);
            }
            return tag;
        }

        @Nullable static Battle load(CompoundTag tag) {
            if (!tag.hasUUID("Id") || !tag.contains("Center",Tag.TAG_LONG)) return null;
            var battle=new Battle(tag.getUUID("Id"),BlockPos.of(tag.getLong("Center")),tag.getBoolean("Natural"));
            battle.warning=Math.clamp(tag.getInt("Warning"),0,WARNING);
            readUuids(tag,"Village",battle.villagers);
            if (battle.villagers.isEmpty()) return null;
            if (tag.contains("Leader") || tag.contains("Army") || tag.contains("Rally")) {
                int command=tag.getInt("Command");
                if (!tag.hasUUID("Leader") || !tag.contains("Rally",Tag.TAG_LONG)
                        || command<0 || command>4 || battle.warning!=0) return null;
                readUuids(tag,"Army",battle.army);
                var leader=tag.getUUID("Leader");
                if (!battle.army.contains(leader)) return null;
                battle.deploy(command,BlockPos.of(tag.getLong("Rally")),leader,Set.of(leader));
                if (tag.contains("Last",Tag.TAG_LONG)) battle.last=BlockPos.of(tag.getLong("Last"));
                readUuids(tag,"Heroes",battle.heroes);
            } else if (battle.warning==0) {
                battle.failedMusters=Math.clamp(tag.getInt("FailedMusters"),0,MAX_MUSTERS-1);
                battle.retry=Math.clamp(tag.getInt("Retry"),0,RETRY_TICKS);
            }
            return battle;
        }
    }

    private static ListTag uuids(Set<UUID> ids) {
        var list=new ListTag();
        ids.forEach(id->list.add(NbtUtils.createUUID(id)));
        return list;
    }

    private static void readUuids(CompoundTag tag,String key,Set<UUID> ids) {
        for (var id:tag.getList(key,Tag.TAG_INT_ARRAY))
            if (id instanceof net.minecraft.nbt.IntArrayTag ints && ints.size()==4) ids.add(NbtUtils.loadUUID(id));
    }

    boolean available(BlockPos center,boolean natural,long now) {
        for (var b:active.values()) if (b.nearby(center)) return false;
        if (natural) for (var entry:cooldown.entrySet())
            if (now<entry.getValue() && center.distSqr(BlockPos.of(entry.getKey()))<SEPARATION*SEPARATION) return false;
        return true;
    }

    @Nullable Battle begin(BlockPos center,boolean natural,long now,Set<UUID> villagers) {
        if (villagers.isEmpty() || !available(center,natural,now)) return null;
        var b=new Battle(UUID.randomUUID(),center,natural);
        b.villagers.addAll(villagers);
        active.put(b.id,b);
        if (natural) cooldown.put(center.asLong(),now+COOLDOWN);
        setDirty();
        return b;
    }

    void expire(long now) {
        if (cooldown.values().removeIf(until->until<=now)) setDirty();
    }

    /** The first confirmed terminal casualty wins the race. Subsequent events cannot reverse it. */
    Outcome casualty(Battle b,UUID id) {
        if (active.get(b.id)!=b) return Outcome.NONE;
        if (id.equals(b.leader)) return finish(b,Outcome.VICTORY);
        if (b.villagers.remove(id)) {
            setDirty();
            if (b.villagers.isEmpty()) return finish(b,b.deployed() ? Outcome.LOST : Outcome.DISMISSED);
        } else if (b.army.remove(id)) setDirty();
        return Outcome.NONE;
    }

    Outcome finish(Battle b,Outcome outcome) {
        if (!active.remove(b.id,b)) return Outcome.NONE;
        b.bar.removeAllPlayers();
        setDirty();
        return outcome;
    }

    static SiegeData load(CompoundTag tag, HolderLookup.Provider access) {
        var data=new SiegeData();
        var sieges=tag.getList("Sieges",Tag.TAG_COMPOUND);
        for (int i=0;i<sieges.size();i++) {
            var battle=Battle.load(sieges.getCompound(i));
            if (battle!=null) data.active.putIfAbsent(battle.id,battle);
        }
        var delays=tag.getList("Cooldown",Tag.TAG_COMPOUND);
        for (int i=0;i<delays.size();i++) {
            var entry=delays.getCompound(i);
            if (entry.contains("Center",Tag.TAG_LONG) && entry.contains("Until",Tag.TAG_LONG))
                data.cooldown.put(entry.getLong("Center"),entry.getLong("Until"));
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
        var sieges=new ListTag();
        active.values().forEach(b->sieges.add(b.save()));
        tag.put("Sieges",sieges);
        var delays=new ListTag();
        cooldown.forEach((center,until)->{
            var entry=new CompoundTag();
            entry.putLong("Center",center);
            entry.putLong("Until",until);
            delays.add(entry);
        });
        tag.put("Cooldown",delays);
        return tag;
    }
}
