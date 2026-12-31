import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * JDK 21. From the project root, after the test client exits:
 * java tools/CheckDens.java build/save-check/saves/tas-bench-<timestamp> [--spacing]
 * --spacing also checks large snow tombs and writes diagnostics to stderr only.
 * Read one disposable Overworld, never create files or open a region for writing.
 */
public final class CheckDens {
    private static final String DEN = "the_ancient_souls:rock_den";
    private static final int MIN_TOMB_SPACING = 48; // DungeonSpacing excludes two chunks in each direction.
    private static final Set<String> KEYS = Set.of("Data", "LevelName", "Status", "xPos", "zPos", "sections",
            "block_entities", "id", "NeoForgeData", "the_ancient_souls:shrine", "the_ancient_souls:cairnguard_pending",
            "Y", "block_states", "palette", "data", "Name", "Properties", "occupied", "block_ticks", "i", "t", "x", "y", "z");
    private record Pos(int x, int y, int z) {}
    private final Map<Pos,Boolean> dens = new LinkedHashMap<>();
    private final Map<Pos,List<Integer>> ticks = new LinkedHashMap<>();
    private final boolean spacing;
    private final List<Pos> tombs = new ArrayList<>();
    private int full, partial;

    private CheckDens(boolean spacing) { this.spacing=spacing; }

    private static void require(boolean ok, String why) throws IOException {
        if (!ok) throw new IOException(why);
    }

    public static void main(String[] args) throws IOException {
        require(args.length==1 || args.length==2 && "--spacing".equals(args[1]),
                "Expected one test world directory in build/save-check/saves or build/smoke-client/saves [--spacing]");
        Path build = Path.of(".").toRealPath().resolve("build");
        Path world = Path.of(args[0]).toAbsolutePath().normalize();
        String name = world.getFileName().toString();
        boolean smoke = name.matches("tas-smoke-[0-9]+");
        Path saves = build.resolve(smoke ? "smoke-client/saves" : "save-check/saves");
        require(saves.equals(world.getParent()) && (smoke || name.matches("tas-(bench|opening|explore|ui|fixture)-[0-9]+")),
                "Refusing a non-test world");
        Path regions = world.resolve("region");
        require(regions.toRealPath().equals(regions), "Linked region directory not supported");
        // A shared, read-only lock also prevents observing a half-saved region.
        try (var lockFile = FileChannel.open(world.resolve("session.lock"), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
             var lock = lockFile.tryLock(0, Long.MAX_VALUE, true)) {
            require(lock!=null, "Exit the test client first");
            try (var input = Files.newInputStream(world.resolve("level.dat"), LinkOption.NOFOLLOW_LINKS)) {
                var meta = root(new GZIPInputStream(input));
                String expected = smoke ? "TAS smoke" : "TAS disposable upgrade fixture";
                require(expected.equals(meta.child("Data").get("LevelName")), "Not a TAS test world");
            }
            var check = new CheckDens(args.length==2);
            try (var files = Files.list(regions)) {
                for (var region : files.filter(p -> p.getFileName().toString().matches("r\\.-?[0-9]+\\.-?[0-9]+\\.mca")).sorted().toList()) {
                    require(region.toRealPath().equals(region), "Linked region file not supported");
                    check.region(region);
                }
            }
            check.report(name);
            if (check.spacing) check.reportSpacing(name);
        }
    }

    private void region(Path file) throws IOException {
        try (var input = new RandomAccessFile(file.toFile(), "r")) {
            if (input.length()==0) return; // Allocated region without any chunks yet.
            require(input.length()>=8192, "Truncated region header in "+file.getFileName());
            var offsets = new int[1024];
            for (int i=0;i<1024;i++) offsets[i]=input.readInt();
            for (int entry : offsets) {
                if (entry==0) continue;
                input.seek((entry>>>8) * 4096L);
                int length=input.readInt()-1;
                int compression=input.readUnsignedByte();
                require(length>0 && length<=(entry & 255)*4096-5, "Bad region record in "+file.getFileName());
                byte[] bytes=new byte[length];
                input.readFully(bytes);
                var raw=new ByteArrayInputStream(bytes);
                try (var packed=switch(compression) {
                    case 1 -> new GZIPInputStream(raw);
                    case 2 -> new InflaterInputStream(raw);
                    case 3 -> raw;
                    default -> throw new IOException("Unsupported compression or external chunk "+compression);
                }) {
                    chunk(root(packed));
                }
            }
        }
    }

    private void chunk(Tag chunk) throws IOException {
        if (!"minecraft:full".equals(chunk.get("Status"))) { partial++; return; }
        full++;
        int x=chunk.integer("xPos")*16, z=chunk.integer("zPos")*16;
        var barrels = chunk.list("block_entities").stream().filter(b -> "minecraft:barrel".equals(b.get("id"))).toList();
        for (var barrel : barrels) {
            var data = barrel.child("NeoForgeData");
            if (data == null || !"snow_tomb".equals(data.get("the_ancient_souls:shrine"))) continue;
            int bx=barrel.integer("x"), bz=barrel.integer("z");
            if (bx!=x+8 || bz!=z+3) continue;
            int by=barrel.integer("y");
            if (spacing) {
                // Small surface shrines can randomly land at the same offset. TombWatch
                // removes the guard flag on entry, so also recognise the underground layout.
                var tomb=new Pos(bx,by,bz);
                if (!data.containsKey("the_ancient_souls:cairnguard_pending") && !hasTombFixtures(chunk,tomb)) continue;
                tombs.add(tomb);
            }
            System.err.printf("shrine=%d,%d,%d barrels=%d pending=%s%n",
                    bx,by,bz,barrels.size(),data.getOrDefault("the_ancient_souls:cairnguard_pending",0));
        }
        for (var section : chunk.list("sections")) {
            if (!section.containsKey("block_states")) continue;
            var states=section.child("block_states");
            var palette=states.list("palette");
            if (palette.stream().noneMatch(t -> DEN.equals(t.get("Name")))) continue;
            int y=section.integer("Y")*16;
            int bits=Math.max(4, Integer.SIZE-Integer.numberOfLeadingZeros(palette.size()-1));
            int perWord=64/bits, mask=(1<<bits)-1;
            long[] words=(long[]) states.get("data");
            require(palette.size()==1 || (words!=null && words.length==Math.ceilDiv(4096,perWord)), "Invalid packed section");
            // Java Edition 1.21.1 uses non-straddling words, x fastest then z then y.
            for (int n=0;n<4096;n++) {
                int code=palette.size()==1 ? 0 : (int)(words[n/perWord] >>> (n%perWord*bits)) & mask;
                var state=palette.get(code);
                if (!DEN.equals(state.get("Name"))) continue;
                var pos=new Pos(x+(n&15), y+(n>>>8), z+((n>>>4)&15));
                boolean occupied="true".equals(state.child("Properties").get("occupied"));
                require(dens.put(pos,occupied)==null, "Duplicate den "+pos);
            }
        }
        for (var tick : chunk.list("block_ticks")) {
            if (!DEN.equals(tick.get("i"))) continue;
            var pos=new Pos(tick.integer("x"),tick.integer("y"),tick.integer("z"));
            ticks.computeIfAbsent(pos,p -> new ArrayList<>()).add(tick.integer("t"));
        }
    }

    private static boolean hasTombFixtures(Tag chunk, Pos tomb) {
        for (var entity : chunk.list("block_entities")) {
            boolean barrel="minecraft:barrel".equals(entity.get("id"));
            if (!barrel && !"minecraft:dispenser".equals(entity.get("id"))) continue;
            if (entity.integer("y")!=tomb.y) continue;
            int dx=entity.integer("x")-tomb.x, dz=entity.integer("z")-tomb.z;
            if (barrel ? (dx==-5 && dz==6 || dx==5 && dz==11) : dx==6 && dz==8) return true;
        }
        return false;
    }

    private void reportSpacing(String name) throws IOException {
        tombs.sort(Comparator.comparingInt(Pos::x));
        double minimum=Double.POSITIVE_INFINITY;
        int violations=0;
        for (int i=0;i<tombs.size();i++) {
            var a=tombs.get(i);
            for (int j=i+1;j<tombs.size();j++) {
                var b=tombs.get(j);
                int dx=b.x-a.x;
                if (dx>=Math.max(minimum,MIN_TOMB_SPACING)) break;
                double distance=Math.hypot(dx,b.z-a.z);
                minimum=Math.min(minimum,distance);
                if (distance>=MIN_TOMB_SPACING) continue;
                violations++;
                System.err.printf(Locale.ROOT,"tomb_pair=(%d,%d),(%d,%d) distance_xz=%.2f%n",a.x,a.z,b.x,b.z,distance);
            }
        }
        System.err.printf("spacing world=%s tombs=%d min_xz=%s required=%d violations=%d result=%s%n",name,tombs.size(),
                tombs.size()<2 ? "NA" : String.format(Locale.ROOT,"%.2f",minimum),MIN_TOMB_SPACING,violations,
                tombs.size()<2 ? "INSUFFICIENT" : violations==0 ? "PASS" : "FAIL");
        require(violations==0,"Large snow tombs are too close");
    }

    private void report(String name) throws IOException {
        require(full>0, "No fully generated chunks");
        int missing=0, duplicates=0, stale=0;
        System.out.println("x,y,z,occupied,scheduled_count,delay_ticks");
        for (var p : dens.keySet()) {
            var queue=ticks.getOrDefault(p,List.of());
            if (queue.isEmpty()) missing++;
            if (queue.size()>1) duplicates++;
            System.out.printf("%d,%d,%d,%b,%d,%s%n",p.x,p.y,p.z,dens.get(p),queue.size(),
                    queue.isEmpty() ? "" : queue.getFirst());
        }
        for (var p : ticks.keySet()) if (!dens.containsKey(p)) {
            stale++;
            System.err.println("Tick with no den at "+p+" (possible recent removal)");
        }
        System.out.printf("world=%s full=%d partial_skipped=%d dens=%d missing=%d duplicate=%d stale=%d%n",
                name,full,partial,dens.size(),missing,duplicates,stale);
        require(missing+duplicates+stale==0, "Den positions and scheduled ticks differ");
    }

    // Only retain the 1.21.1 NBT fields used above. Ignore unrelated trees and arrays.
    private static final class Tag extends HashMap<String,Object> {
        int integer(String key) { return (int)get(key); }
        Tag child(String key) { return (Tag)get(key); }
        @SuppressWarnings("unchecked")
        List<Tag> list(String key) { return (List<Tag>)getOrDefault(key,List.of()); }
    }
    private static Tag root(InputStream source) throws IOException {
        var in=new DataInputStream(new BufferedInputStream(source));
        require(in.readUnsignedByte()==10, "Expected NBT compound");
        in.readUTF();
        return (Tag)read(in,10,true,0);
    }
    private static Object read(DataInputStream in,int type,boolean keep,int depth) throws IOException {
        require(depth<128,"NBT depth limit");
        switch(type) {
            case 1: return (int)in.readByte();
            case 2: in.skipNBytes(2); break;
            case 3: return in.readInt();
            case 4,6: in.skipNBytes(8); break;
            case 5: in.skipNBytes(4); break;
            case 8: return in.readUTF();
            case 10:
                var tag=keep ? new Tag() : null;
                for(int child;(child=in.readUnsignedByte())!=0;) {
                    String key=in.readUTF();
                    boolean want=keep && KEYS.contains(key);
                    Object value=read(in,child,want,depth+1);
                    if (want) tag.put(key,value);
                }
                return tag;
            case 7,9,11,12:
                int element=type==9 ? in.readUnsignedByte() : 0;
                int count=in.readInt();
                require(count>=0 && count<=16777216,"Invalid NBT length");
                if (type==9) {
                    var list=keep ? new ArrayList<>() : null;
                    for(int n=0;n<count;n++) {
                        Object value=read(in,element,keep,depth+1);
                        if (keep) list.add(value);
                    }
                    return list;
                }
                if (type==12 && keep) {
                    require(count<=4096,"Invalid block data length");
                    long[] words=new long[count];
                    for(int n=0;n<count;n++) words[n]=in.readLong();
                    return words;
                }
                in.skipNBytes((long)count*(type==7 ? 1 : type==11 ? 4 : 8));
                break;
            default: throw new IOException("Unknown NBT type "+type);
        }
        return null;
    }
}
