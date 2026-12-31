package dev.theancientsouls.exploration;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkDataEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.landmarks.FrontierRuin.*;

/** Only records physical, tagged barrels observed on the server. Indexed per dimension and chunk. */
@EventBusSubscriber(modid = MOD_ID)
public final class SiteDirectory extends SavedData {
    static final String TOMB = "snow_tomb", RUIN = "wayfarer_ruin";
    private static final List<String> KINDS = List.of(TOMB, RUIN, CITY, CROSSING);
    static final int RANGE = 1024;
    private static final Factory<SiteDirectory> FACTORY = new Factory<>(SiteDirectory::new, SiteDirectory::load);
    private final Long2ObjectOpenHashMap<List<Site>> entries = new Long2ObjectOpenHashMap<>();
    // A second, transient index lets a search visit only nonempty chunks in at most
    // 9 x 9 regions. Keep the existing per-site long arrays as the only save format.
    private static final int REGION_SHIFT = 4;
    private final Long2ObjectOpenHashMap<LongOpenHashSet> regions = new Long2ObjectOpenHashMap<>();
    private final Map<Villager, Miss> misses = new WeakHashMap<>();
    private record Miss(BlockPos origin, long tick) {}

    private static long region(long chunk) {
        return ChunkPos.asLong(ChunkPos.getX(chunk) >> REGION_SHIFT, ChunkPos.getZ(chunk) >> REGION_SHIFT);
    }

    private void put(long chunk, List<Site> sites) {
        if (entries.put(chunk, sites) == null)
            regions.computeIfAbsent(region(chunk), k -> new LongOpenHashSet()).add(chunk);
    }

    record Site(BlockPos pos, String kind) {
        boolean tomb() { return kind.equals(TOMB); }
        long distance(BlockPos origin) {
            long dx = pos.getX() - (long)origin.getX(), dz = pos.getZ() - (long)origin.getZ();
            return dx * dx + dz * dz;
        }
    }

    static SiteDirectory get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, MOD_ID + "_sites");
    }

    static SiteDirectory load(CompoundTag data, HolderLookup.Provider access) {
        var index = new SiteDirectory();
        for (String type : KINDS) {
            for (long packed : data.getLongArray(type)) {
                var pos = BlockPos.of(packed);
                long chunk = ChunkPos.asLong(pos);
                var sites = index.entries.get(chunk);
                if (sites == null) {
                    sites = new ArrayList<>();
                    index.put(chunk, sites);
                }
                sites.add(new Site(pos, type));
            }
        }
        return index;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
        var byKind = new java.util.HashMap<String, LongArrayList>();
        for (String kind : KINDS) byKind.put(kind, new LongArrayList());
        for (var sites : entries.values()) for (var site : sites)
            byKind.get(site.kind()).add(site.pos().asLong());
        byKind.forEach((kind, list) -> tag.putLongArray(kind, list.toLongArray()));
        return tag;
    }

    @SubscribeEvent
    public static void loadChunk(ChunkEvent.Load event) { observe(event, false); }

    @SubscribeEvent
    public static void unloadChunk(ChunkEvent.Unload event) { observe(event, false); }

    @SubscribeEvent
    public static void saveChunk(ChunkDataEvent.Save event) { observe(event, true); }

    // Load can fire before FULL. Only inspect block entities already attached to
    // this chunk. In particular, do not call Level#getBlockEntity or unpack loot.
    private static void observe(ChunkEvent event, boolean saving) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || (level.dimension() != Level.OVERWORLD && level.dimension() != Level.END)
                || !level.getServer().isSameThread() || !(event.getChunk() instanceof LevelChunk chunk)) return;
        var index = get(level);
        if (!saving || index.entries.containsKey(chunk.getPos().toLong())) index.refresh(chunk);
    }

    static String kind(BlockEntity block) {
        if (!(block instanceof BarrelBlockEntity barrel) || barrel.isRemoved()
                || !barrel.getBlockState().is(Blocks.BARREL)) return null;
        var tag = barrel.getPersistentData();
        if (tag.contains(MARK)) {
            String id = tag.getString(MARK);
            if (!tag.contains(ANCHOR, net.minecraft.nbt.Tag.TAG_LONG)
                    || tag.getLong(ANCHOR) != barrel.getBlockPos().asLong()) return null;
            return CITY.equals(id) || CROSSING.equals(id) ? id : null;
        }
        if (TOMB.equals(tag.getString(MOD_ID + ":shrine"))) return TOMB;
        return tag.getBoolean(MOD_ID + ":wayfarer_cache") ? RUIN : null;
    }

    private static boolean matches(Level level, String kind) {
        return CROSSING.equals(kind) ? level.dimension() == Level.END
                : level.dimension() == Level.OVERWORLD && KINDS.contains(kind);
    }

    void refresh(LevelChunk chunk) {
        long key = chunk.getPos().toLong();
        List<Site> updated = null;
        for (var block : chunk.getBlockEntities().values()) {
            String type = kind(block);
            if (type == null || !matches(chunk.getLevel(), type)) continue;
            if (updated == null) updated = new ArrayList<>();
            updated.add(new Site(block.getBlockPos().immutable(), type));
        }
        if (updated == null) {
            if (entries.remove(key) == null) return;
            var group = regions.get(region(key));
            group.remove(key);
            if (group.isEmpty()) regions.remove(region(key));
        } else {
            if (updated.equals(entries.get(key))) return;
            put(key, updated);
        }
        misses.clear();
        setDirty();
    }

    boolean valid(ServerLevel level, BlockPos pos, String type) {
        if (!matches(level, type) || !level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk != null) return type.equals(kind(chunk.getBlockEntities().get(pos)));
        var sites = entries.get(ChunkPos.asLong(pos));
        return sites != null && sites.contains(new Site(pos, type));
    }

    // A missing chart is cheap to ask for again. Discovering a new barrel clears
    // this short-lived cache immediately, even during a second player's visit.
    Site findOnVisit(ServerLevel level, Villager seller) {
        var pos = seller.blockPosition();
        long now = level.getGameTime();
        var miss = misses.get(seller);
        if (miss != null && miss.origin.equals(pos) && now >= miss.tick && now - miss.tick < 20) return null;
        var found = find(level, pos, RANGE);
        if (found == null) misses.put(seller, new Miss(pos.immutable(), now));
        else misses.remove(seller);
        return found;
    }

    // Late block-entity promotions near a trader are discovered at listing time.
    // A full-radius lookup probes up to 289 local chunks and the indexed distant
    // chunks only. getChunkNow never requests terrain generation or a ticket.
    Site find(ServerLevel level, BlockPos origin, int range) {
        return find(level, origin, range, null);
    }

    Site find(ServerLevel level, BlockPos origin, int range, String kind) {
        if (kind != null && !matches(level, kind)) return null;
        int radius = Math.clamp(range, 0, RANGE);
        int chunks = (radius + 15) >> 4;
        var start = new ChunkPos(origin);
        int near = Math.min(8, chunks);
        for (int dx = -near; dx <= near; dx++) for (int dz = -near; dz <= near; dz++) {
            var chunk = level.getChunkSource().getChunkNow(start.x + dx, start.z + dz);
            if (chunk != null) refresh(chunk);
        }
        // Take a snapshot of the keys before checking remote chunks. Refreshing
        // the last stale entry in a region also removes the region itself.
        var keys = new LongArrayList();
        for (int rx = (start.x - chunks) >> REGION_SHIFT; rx <= (start.x + chunks) >> REGION_SHIFT; rx++) {
            for (int rz = (start.z - chunks) >> REGION_SHIFT; rz <= (start.z + chunks) >> REGION_SHIFT; rz++) {
                var group = regions.get(ChunkPos.asLong(rx, rz));
                if (group != null) keys.addAll(group);
            }
        }
        var order = Comparator.comparing(Site::tomb).reversed()
                .thenComparingLong((Site s) -> s.distance(origin)).thenComparing(Site::pos);
        Site best = null;
        for (int i = 0; i < keys.size(); i++) {
            long key = keys.getLong(i);
            int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
            int away = Math.max(Math.abs(x - start.x), Math.abs(z - start.z));
            if (away > chunks) continue;
            if (away > near) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk != null) refresh(chunk);
            }
            var sites = entries.get(key);
            if (sites == null) continue;
            for (var site : sites) {
                if (!matches(level, site.kind()) || kind != null && !kind.equals(site.kind())) continue;
                long d = site.distance(origin);
                if (d >= 48 * 48 && d <= radius * radius && level.isInWorldBounds(site.pos())
                        && level.getWorldBorder().isWithinBounds(site.pos())
                        && (best == null || order.compare(site, best) < 0)) best = site;
            }
        }
        return best;
    }
}
