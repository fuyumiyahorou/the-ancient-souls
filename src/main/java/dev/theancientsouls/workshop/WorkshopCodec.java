package dev.theancientsouls.workshop;

import com.google.gson.Gson;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import static dev.theancientsouls.workshop.WorkshopRules.*;

/** Strict partial patches. A snapshot on disk and over the network always includes every field. */
public final class WorkshopCodec {
    private static final Gson JSON = new Gson();
    private static final Set<String> PIECES = Set.of("line","square","hook","elbow","fork","step","cross");
    private static final Set<String> TIERS = Set.of("standard","advanced","pinnacle");
    // Lock both the tier variants and their ordinary roots, including the three legacy realm books.
    private static final Set<String> FIXED = DEFAULTS.runes().entrySet().stream()
            .filter(entry -> !entry.getValue().tier().equals("standard"))
            .flatMap(entry -> java.util.stream.Stream.of(entry.getKey(),entry.getValue().family()))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    // Canonical IDs and all other snapshot fields are ASCII. NBT's writeUTF uses an unsigned short.
    static final int MAX_SNAPSHOT = 65535;
    private WorkshopCodec() {}

    public static String encode(WorkshopRules rules) {
        var weights = new TreeMap<String,Map<String,Integer>>();
        rules.weights().forEach((name,row) -> weights.put(name,new TreeMap<>(row)));
        var root = new TreeMap<String,Object>();
        root.put("materials",new TreeMap<>(rules.materials()));
        root.put("weights",weights);
        root.put("runes",new TreeMap<>(rules.runes()));
        String json = JSON.toJson(root);
        if (json.length()>MAX_SNAPSHOT) throw new IllegalArgumentException("workshop snapshot too large");
        return json;
    }

    private interface Entry { void read(String key) throws IOException; }
    private static void object(JsonReader in, Entry reader) throws IOException {
        var keys = new HashSet<String>();
        in.beginObject();
        if (!in.hasNext()) throw new IllegalArgumentException("empty object");
        while (in.hasNext()) {
            String key = in.nextName();
            if (!keys.add(key)) throw new IllegalArgumentException("duplicate key");
            reader.read(key);
        }
        in.endObject();
    }

    private static int number(JsonReader in,int low,int high) throws IOException {
        if (in.peek() != JsonToken.NUMBER) throw new IllegalArgumentException("expected integer");
        int value = Integer.parseInt(in.nextString());
        if (value < low || value > high) throw new IllegalArgumentException("expected "+low+".."+high);
        return value;
    }

    private static String id(String value) {
        var key = ResourceLocation.tryParse(value);
        if (value.length()>128 || key==null || key.getPath().isEmpty() || !key.toString().equals(value))
            throw new IllegalArgumentException("expected complete resource ID of at most 128 characters");
        return value;
    }

    private static String text(JsonReader in) throws IOException {
        if (in.peek()!=JsonToken.STRING) throw new IllegalArgumentException("expected string");
        return in.nextString();
    }

    /** Parse the entire layer before binding shapes. JSON member order must not affect an override. */
    private static void runes(JsonReader in,Map<String,Rune> entries) throws IOException {
        var explicit = new HashSet<String>();
        var inherited = new TreeMap<String,String>();
        entries.values().forEach(r -> inherited.put(r.family(),r.shape()));
        object(in, name -> {
            id(name);
            entries.putIfAbsent(name,new Rune("",0,"standard",name));
            if (entries.size()>MAX_RUNES) throw new IllegalArgumentException("too many runes (max "+MAX_RUNES+")");
            object(in, field -> {
                var old = entries.get(name);
                entries.put(name,switch (field) {
                    case "shape" -> {
                        String shape = text(in);
                        if (!PIECES.contains(shape)) throw new IllegalArgumentException("unknown shape");
                        explicit.add(name);
                        yield new Rune(shape,old.cap(),old.tier(),old.family());
                    }
                    case "cap" -> new Rune(old.shape(),number(in,1,127),old.tier(),old.family());
                    case "tier" -> {
                        String tier = text(in);
                        if (!TIERS.contains(tier)) throw new IllegalArgumentException("unknown tier");
                        yield new Rune(old.shape(),old.cap(),tier,old.family());
                    }
                    case "family" -> new Rune(old.shape(),old.cap(),old.tier(),id(text(in)));
                    default -> throw new IllegalArgumentException("unknown rune property");
                });
            });
            var next = entries.get(name);
            if (next.cap()==0) throw new IllegalArgumentException("new rune needs cap");
            var builtIn = DEFAULTS.runes().get(name);
            if (FIXED.contains(name) && (!next.tier().equals(builtIn.tier()) || !next.family().equals(builtIn.family())))
                throw new IllegalArgumentException("protected tier or family");
        });
        var shapes = new TreeMap<String,String>();
        var tiers = new HashSet<String>();
        for (var entry : entries.entrySet()) {
            var key = entry.getKey();
            var rune = entry.getValue();
            if (!tiers.add(rune.family()+"#"+rune.tier()))
                throw new IllegalArgumentException("duplicate "+rune.tier()+" in "+rune.family()+" ("+key+")");
            if (explicit.contains(key)) {
                var prior = shapes.putIfAbsent(rune.family(),rune.shape());
                if (prior!=null && !prior.equals(rune.shape()))
                    throw new IllegalArgumentException("conflicting shapes in "+rune.family()+" ("+key+")");
            }
        }
        // Prefer this layer, then the lower layer's family shape. If a new group is formed
        // solely from existing entries, their original shapes must agree without an override.
        inherited.forEach(shapes::putIfAbsent);
        var moved = new TreeMap<String,String>();
        for (var rune : entries.values()) {
            if (shapes.containsKey(rune.family()) || rune.shape().isEmpty()) continue;
            var prior = moved.putIfAbsent(rune.family(),rune.shape());
            if (prior!=null && !prior.equals(rune.shape()))
                throw new IllegalArgumentException("conflicting inherited shapes in "+rune.family());
        }
        shapes.putAll(moved);
        entries.replaceAll((name,rune) -> {
            String shape = shapes.get(rune.family());
            if (shape==null) throw new IllegalArgumentException(name+" needs shape");
            return shape.equals(rune.shape()) ? rune : new Rune(shape,rune.cap(),rune.tier(),rune.family());
        });
    }

    public static WorkshopRules decode(String source,String json,WorkshopRules base) {
        if (json == null || base == null) throw new IllegalArgumentException(source+" $ missing data");
        if (json.length()>MAX_SNAPSHOT) throw new IllegalArgumentException(source+" $ snapshot too large");
        var materials = new TreeMap<>(base.materials());
        var weights = new TreeMap<>(base.weights());
        var runes = new TreeMap<>(base.runes());
        var in = new JsonReader(new StringReader(json));
        try {
            object(in, group -> {
                switch (group) {
                    case "materials" -> object(in, id -> {
                        if (!materials.containsKey(id)) throw new IllegalArgumentException("unknown material");
                        object(in, field -> {
                            Material m = materials.get(id);
                            materials.put(id,switch (field) {
                                case "level" -> new Material(number(in,1,32),m.width(),m.height());
                                case "width" -> new Material(m.level(),number(in,3,5),m.height());
                                case "height" -> new Material(m.level(),m.width(),number(in,3,5));
                                default -> throw new IllegalArgumentException("unknown material property");
                            });
                        });
                    });
                    case "weights" -> object(in, id -> {
                        if (!weights.containsKey(id)) throw new IllegalArgumentException("unknown template");
                        var row = new TreeMap<>(weights.get(id));
                        object(in, field -> {
                            if (!row.containsKey(field)) throw new IllegalArgumentException("unknown slot");
                            row.put(field,number(in,1,100));
                        });
                        if (row.values().stream().mapToInt(Integer::intValue).sum() != 100)
                            throw new IllegalArgumentException("weights must sum to 100");
                        weights.put(id,row);
                    });
                    case "runes" -> runes(in,runes);
                    default -> throw new IllegalArgumentException("unknown group");
                }
            });
            if (in.peek()!=JsonToken.END_DOCUMENT) throw new IllegalArgumentException("trailing data");
            return new WorkshopRules(materials,weights,runes);
        } catch (IOException | IllegalArgumentException | IllegalStateException failure) {
            String message = source+" "+in.getPath()+" "+failure.getMessage();
            throw new IllegalArgumentException(message.substring(0,Math.min(350,message.length())).replaceAll("[\\p{Cntrl}§]","?"),failure);
        }
    }
}
