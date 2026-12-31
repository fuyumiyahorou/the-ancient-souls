package dev.theancientsouls.myth.west.sites;

import dev.theancientsouls.myth.west.beasts.WesternBoss;
import dev.theancientsouls.myth.MythAltars;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Per dimension, species and home. A living UUID owns a region through every unload. */
@EventBusSubscriber(modid=MOD_ID)
public final class WesternLedger extends SavedData {
    static final long RECOVERY=3L*24000;
    private static final long ACTIVE=-1,DEFEATED=Long.MAX_VALUE;
    private static final Factory<WesternLedger> FACTORY=new Factory<>(WesternLedger::new,WesternLedger::load);
    private final Map<Key,Entry> records=new HashMap<>();
    private record Entry(UUID owner,long until,long retry) {}
    private Key opening;

    record Key(String id,long position) {
        static Key of(String id,BlockPos home) {
            if (WesternSites.guardian(id)) return new Key(id,home.asLong());
            // All candidates for the same species in a 256 x 256 region share one respawn clock.
            return new Key(id,BlockPos.asLong(home.getX()&~255,0,home.getZ()&~255));
        }
    }

    static WesternLedger get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,MOD_ID+"_western_domains");
    }

    boolean available(Key key,long now) {
        var record=records.get(key);
        return record==null || record.until!=ACTIVE && (record.until==DEFEATED
                ? key.equals(opening) && now>=record.retry : record.until<=now);
    }

    boolean cleared(Key key) {
        var record=records.get(key);
        return record!=null && (record.until==DEFEATED || record.retry>0);
    }

    boolean active(Key key) {
        var record=records.get(key);
        return record!=null && record.until==ACTIVE;
    }

    boolean reserve(Key key,UUID owner,long now) {
        if (!available(key,now)) return false;
        var previous=records.get(key);
        records.put(key,new Entry(owner,ACTIVE,previous!=null && previous.until==DEFEATED
                ? Math.max(1,previous.retry):0));
        setDirty();
        return true;
    }

    boolean finish(Key key,UUID owner,long now,boolean killed) {
        var active=records.get(key);
        if (active==null || !active.owner.equals(owner) || active.until!=ACTIVE) return false;
        if (killed || active.retry>0) {
            long until=WesternSites.guardian(key.id)?DEFEATED:Math.min(Long.MAX_VALUE-RECOVERY-1,now)+RECOVERY;
            records.put(key,new Entry(owner,until,until!=DEFEATED?0:killed?now+MythAltars.COOLDOWN:active.retry));
        } else records.remove(key);
        setDirty();
        return true;
    }

    long ready(Key key) {
        var entry=records.get(key);
        return entry!=null && entry.until==DEFEATED ? entry.retry : -1;
    }

    boolean retry(Key key,long now,java.util.function.BooleanSupplier deploy) {
        if (opening!=null || ready(key)<0 || now<ready(key)) return false;
        opening=key;
        try { return deploy.getAsBoolean(); }
        finally { opening=null; }
    }

    public static boolean altar(ServerLevel level,BlockPos pos) {
        if (level.dimension()!=net.minecraft.world.level.Level.OVERWORLD
                && level.dimension()!=net.minecraft.world.level.Level.NETHER) return false;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk==null) return false;
        var site=WesternSite.read(chunk.getExistingDataOrNull(WesternSites.SITE.get()));
        if (site==null) return false;
        var floor=site.center().below(site.water()?4:1);
        if (pos.getY()!=floor.getY() || Math.abs(pos.getX()-floor.getX())>1 || Math.abs(pos.getZ()-floor.getZ())>1)
            return false;
        var ledger=get(level);
        long ready=ledger.ready(Key.of(site.id(),site.center()));
        return ledger.opening==null && ready>=0 && level.getGameTime()>=ready;
    }

    public static void challenge(PlayerInteractEvent.RightClickBlock event,ServerPlayer p) {
        var level=p.serverLevel();
        var chunk=level.getChunkAt(event.getPos());
        var site=WesternSite.read(chunk.getExistingDataOrNull(WesternSites.SITE.get()));
        if (site==null) return;
        var key=Key.of(site.id(),site.center());
        var ledger=get(level);
        long now=level.getGameTime();
        MythAltars.attempt(event,p,site.center().below(site.water()?4:1),ledger.ready(key),()->{
            if (!WesternEncounters.assembled(level,site) || !ledger.retry(key,now,
                    ()->WesternEncounters.spawn(level,site.center(),site.id(),true,now)!=null)) return false;
            WesternEncounters.started(p,key,now);
            return true;
        });
    }

    private static void close(Entity entity,boolean killed) {
        if (!(entity instanceof WesternBoss beast) || !(beast.level() instanceof ServerLevel level)
                || beast.home()==null || beast.guardian()!=WesternSites.guardian(beast.species())) return;
        get(level).finish(Key.of(beast.species(),beast.home()),beast.getUUID(),
                level.getServer().overworld().getGameTime(),killed);
    }

    @SubscribeEvent(receiveCanceled=true) public static void died(LivingDropsEvent event) {
        if (event.getEntity() instanceof WesternBoss beast && beast.isDeadOrDying() && beast.isAddedToLevel()) close(beast,true);
    }

    @SubscribeEvent public static void left(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof WesternBoss beast)) return;
        var reason=beast.getRemovalReason();
        if (reason==Entity.RemovalReason.KILLED || reason==Entity.RemovalReason.DISCARDED)
            close(beast,reason==Entity.RemovalReason.KILLED || beast.isDeadOrDying());
    }

    static WesternLedger load(CompoundTag tag,HolderLookup.Provider access) {
        var ledger=new WesternLedger();
        for (var value:tag.getList("Sites",Tag.TAG_COMPOUND)) {
            var entry=(CompoundTag)value;
            var id=entry.getString("Species");
            if (!WesternSites.open(id,5) || !entry.hasUUID("Owner") || !entry.contains("Position",Tag.TAG_LONG)
                    || !entry.contains("Until",Tag.TAG_LONG)) continue;
            long until=entry.getLong("Until");
            if (until<ACTIVE || until!=ACTIVE && WesternSites.guardian(id)!=(until==DEFEATED)) continue;
            long retry=WesternSites.guardian(id)?Math.max(0,entry.getLong("Rematch")):0;
            ledger.records.merge(Key.of(id,BlockPos.of(entry.getLong("Position"))),new Entry(entry.getUUID("Owner"),until,retry),
                    (a,b)->a.until==DEFEATED || b.until!=DEFEATED && (a.until==ACTIVE || a.until>=b.until)?a:b);
        }
        return ledger;
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider access) {
        var list=new ListTag();
        records.forEach((key,record)->{
            var entry=new CompoundTag();
            entry.putString("Species",key.id);
            entry.putLong("Position",key.position);
            entry.putUUID("Owner",record.owner);
            entry.putLong("Until",record.until);
            if (record.retry>0) entry.putLong("Rematch",record.retry);
            list.add(entry);
        });
        tag.put("Sites",list);
        return tag;
    }
}
