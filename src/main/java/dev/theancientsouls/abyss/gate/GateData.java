package dev.theancientsouls.abyss.gate;

import dev.theancientsouls.abyss.AbyssRewards;
import dev.theancientsouls.abyss.AbyssSite;
import dev.theancientsouls.expedition.SoulSeals;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.abyss.AbyssSite.SPACING;
import static dev.theancientsouls.abyss.AbyssSite.region;

/** Authoritative city history lives in the overworld. Dormant cities own no tickets, timers or entities. */
final class GateData extends SavedData {
    static final String KEY=MOD_ID+"_abyss_gates";
    private static final Factory<GateData> FACTORY=new Factory<>(GateData::new,GateData::load);
    static final long FINISHED=(1L<<55)-1;
    final AbyssRewards rewards=new AbyssRewards();
    private static final long LIMIT=117_001L*117_001L;
    final Map<Long,City> cities=new LinkedHashMap<>();
    private final Map<Long,City> regions=new HashMap<>();
    // Only the history above is durable. An interrupted attempt starts afresh from the last victory.
    final LinkedHashMap<UUID,Passage> trips=new LinkedHashMap<>();
    final Map<Long,Encounter> current=new HashMap<>();
    private long next;
    boolean visited;

    static GateData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY,KEY);
    }

    static final class City {
        final AbyssGates.Door door;
        final long number;
        final BlockPos origin;
        final java.util.Set<UUID> guests=new java.util.HashSet<>();
        final java.util.Set<UUID> hosts=new java.util.HashSet<>();
        boolean legacy;
        int mask,won;
        // The main campaign remains 0/1/2. Additional hero victories never
        // regress the core gate, alter the original door, or re-arm the fragment.
        int defeated;
        long built;

        private City(AbyssGates.Door door,long number) {
            this.door=door;
            this.number=number;
            origin=origin(number);
        }

        long key() { return door.anchor().asLong(); }
        BlockPos entry() { return origin.offset(0,0,-64); }
        BlockPos exit() { return origin.offset(0,0,-70); }
        BlockPos court() { return origin.north(16); }
        BlockPos altar() { return court().east(31); }
        BlockPos arena() { return won==0?court():origin.south(48); }
        boolean available(int hero) {
            return ready() && won>0 && hero>=0 && hero<8 && (defeated & (1<<hero))==0;
        }
        int nextHero(int previous) {
            for (int i=1;i<=8;i++) {
                int candidate=(previous+i)&7;
                if (available(candidate)) return candidate;
            }
            return -1;
        }
        boolean open() { return mask==7; }
        boolean ready() { return open() && built==FINISHED; }
        boolean filled(int slot) { return (mask & (1<<slot))!=0; }

        boolean footprint(BlockPos pos) {
            return Math.abs(pos.getX()-origin.getX())<=39 && Math.abs(pos.getZ()-origin.getZ())<=87;
        }

        boolean inside(BlockPos pos) {
            return footprint(pos) && (won>0 || pos.getZ()<=origin.getZ()+14);
        }

        boolean fits(ServerLevel level) {
            // All 5 x 11 full chunks, including the outside edges of the outermost blocks.
            var border=level.getWorldBorder();
            return level.dimension()==AbyssGates.ABYSS
                    && level.isInWorldBounds(origin.offset(-40,-6,-88))
                    && level.isInWorldBounds(origin.offset(39,18,87))
                    && border.getMinX()<=origin.getX()-40 && border.getMaxX()>=origin.getX()+40
                    && border.getMinZ()<=origin.getZ()-88 && border.getMaxZ()>=origin.getZ()+88;
        }

        int nextPiece() { return Long.numberOfTrailingZeros(~built); }

        ChunkPos piece(int i) {
            var base=new ChunkPos(origin);
            return new ChunkPos(base.x+i%5-2,base.z+i/5-5);
        }
    }

    // A compact outward spiral. Each slot fits inside the world limit including the full arena.
    static BlockPos origin(long n) {
        if (n==0) return AbyssSite.center(BlockPos.ZERO);
        int ring=(int)Math.ceil((Math.sqrt(n+1)-1)/2);
        int edge=2*ring;
        int distance=(int)(n-(long)(edge-1)*(edge-1));
        int x=switch (distance/edge) {
            case 0 -> ring;
            case 1 -> ring-distance%edge;
            case 2 -> -ring;
            default -> -ring+distance%edge;
        };
        int z=switch (distance/edge) {
            case 0 -> -ring+distance%edge;
            case 1 -> ring;
            case 2 -> ring-distance%edge;
            default -> -ring;
        };
        return AbyssSite.center(new BlockPos(x*SPACING,0,z*SPACING));
    }

    City at(BlockPos pos) { return regions.get(region(pos)); }

    City remember(AbyssGates.Door door) {
        if (door==null || !door.valid()) return null;
        var previous=cities.get(door.anchor().asLong());
        if (previous!=null) return previous;
        if (next>=LIMIT) return null;
        var city=new City(door,next++);
        cities.put(city.key(),city);
        regions.put(region(city.origin),city);
        setDirty();
        return city;
    }

    static int seal(ItemStack item) {
        if (item.isEmpty()) return -1;
        if (item.is(SoulSeals.forDimension(Level.OVERWORLD))) return 0;
        if (item.is(SoulSeals.forDimension(Level.NETHER))) return 1;
        if (item.is(SoulSeals.forDimension(Level.END))) return 2;
        return -1;
    }

    void admit(City city,UUID id,boolean host) {
        if (cities.get(city.key())!=city || !city.guests.add(id)) return;
        if (host) city.hosts.add(id);
        setDirty();
    }

    enum Result { WRONG, FILLED, INSERTED, OPENED }
    Result insert(City city,int slot,ItemStack stack) {
        if (slot<0 || slot>2 || cities.get(city.key())!=city) return Result.WRONG;
        if (city.filled(slot)) return Result.FILLED;
        if (seal(stack)!=slot) return Result.WRONG;
        // Single server-thread transaction. A second click observes the bit before it can debit a seal.
        city.mask|=1<<slot;
        stack.shrink(1);
        setDirty();
        return city.open()?Result.OPENED:Result.INSERTED;
    }

    boolean advance(City city,int expected) {
        return victory(city,expected,expected==0?city.door.hero():8);
    }

    boolean victory(City city,int expected,int kind) {
        if (cities.get(city.key())!=city || !city.ready() || city.won!=expected) return false;
        if (kind==8) {
            if (expected!=1) return false;
            city.won=2;
        } else {
            if (expected==0) {
                if (kind!=city.door.hero()) return false;
                city.won=1;
            } else if (!city.available(kind)) return false;
            city.defeated|=1<<kind;
        }
        setDirty();
        return true;
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        rewards.save(tag);
        tag.putBoolean("FirstEntry",visited);
        tag.putLong("Next",next);
        var records=new ListTag();
        for (var city:cities.values()) {
            var entry=new CompoundTag();
            entry.putLong("Anchor",city.key());
            entry.putInt("Front",city.door.front().get2DDataValue());
            entry.putInt("Hero",city.door.hero());
            entry.putLong("Region",city.number);
            entry.putInt("Seals",city.mask);
            entry.putBoolean("Legacy",city.legacy);
            var members=new ListTag();
            for (var id:city.guests) members.add(new net.minecraft.nbt.IntArrayTag(net.minecraft.core.UUIDUtil.uuidToIntArray(id)));
            entry.put("Guests",members);
            var hosts=new ListTag();
            for (var id:city.hosts) hosts.add(new net.minecraft.nbt.IntArrayTag(net.minecraft.core.UUIDUtil.uuidToIntArray(id)));
            entry.put("Hosts",hosts);
            entry.putLong("Prepared",city.built);
            entry.putInt("Won",city.won);
            entry.putInt("DefeatedHeroes",city.defeated);
            records.add(entry);
        }
        tag.put("Cities",records);
        return tag;
    }

    static GateData load(CompoundTag root,HolderLookup.Provider registries) {
        var data=new GateData();
        data.rewards.load(root);
        data.visited=root.getBoolean("FirstEntry");
        data.next=Math.clamp(root.getLong("Next"),0L,LIMIT);
        var records=root.getList("Cities",Tag.TAG_COMPOUND);
        for (int i=0;i<records.size();i++) {
            var entry=records.getCompound(i);
            int dir=entry.getInt("Front"),hero=entry.getInt("Hero");
            long region=entry.getLong("Region");
            if (!entry.contains("Anchor",Tag.TAG_LONG) || !entry.contains("Region",Tag.TAG_LONG)
                    || dir<0 || dir>3 || region<0 || region>=LIMIT) continue;
            var door=new AbyssGates.Door(BlockPos.of(entry.getLong("Anchor")),Direction.from2DDataValue(dir),hero);
            if (!door.valid() || data.cities.containsKey(door.anchor().asLong())) continue;
            var city=new City(door,region);
            if (data.regions.containsKey(region(city.origin))) continue;
            city.mask=entry.getInt("Seals");
            city.legacy=city.open() && (!entry.contains("Guests") || entry.getBoolean("Legacy"));
            for (var member:entry.getList("Guests",Tag.TAG_INT_ARRAY)) {
                var words=((net.minecraft.nbt.IntArrayTag)member).getAsIntArray();
                if (words.length==4) city.guests.add(net.minecraft.core.UUIDUtil.uuidFromIntArray(words));
            }
            for (var member:entry.getList("Hosts",Tag.TAG_INT_ARRAY)) {
                var words=((net.minecraft.nbt.IntArrayTag)member).getAsIntArray();
                if (words.length==4) {
                    var id=net.minecraft.core.UUIDUtil.uuidFromIntArray(words);
                    if (city.guests.contains(id)) city.hosts.add(id);
                }
            }
            city.built=entry.getLong("Prepared");
            city.won=entry.getInt("Won");
            // 0.54.6 stored only the two campaign phases. Its first victor has
            // already been paid, including in cities where the fragment is gone.
            if (city.won>0) city.defeated=(entry.getInt("DefeatedHeroes") & 255) | (1<<hero);
            if (city.mask<0 || city.mask>7 || city.built<0 || city.built>FINISHED || city.won<0 || city.won>2
                    || !city.open() && city.built!=0 || city.won>0 && !city.ready()) continue;
            data.next=Math.max(data.next,region+1);
            data.cities.put(city.key(),city);
            data.regions.put(region(city.origin),city);
        }
        return data;
    }
}
