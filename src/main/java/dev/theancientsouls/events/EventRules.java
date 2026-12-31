package dev.theancientsouls.events;

import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Immutable, per-save rules. Older supplies remain valid on packs and outstanding receipts. */
public record EventRules(boolean enabled, int grace, int cooldown, int warning, int duration, int radius,
                         double multiplier, double cap, Map<EventKind, Reward> rewards) {
    private static final ResourceLocation PATH = ResourceLocation.fromNamespaceAndPath(MOD_ID, "events/defaults.json");
    private static final Map<String, EventKind> SUPPLIES = Map.of(
            MOD_ID + ":echo_shard", EventKind.HUNT, MOD_ID + ":frost_flux", EventKind.TIDE,
            MOD_ID + ":ember_steel_ingot", EventKind.TIDE,
            MOD_ID + ":potential_crystal", EventKind.DRIFT);
    private static final Set<String> ALLOWED = Set.of("minecraft:leather", "minecraft:magma_cream",
            "minecraft:chorus_fruit", "minecraft:rabbit_hide", "minecraft:blaze_powder", "minecraft:ender_pearl",
            "minecraft:amethyst_shard", "minecraft:ghast_tear");
    public static final EventRules DEFAULTS = new EventRules(true, 72000, 48000, 1200, 6000, 96, 1.25, .20,
            Map.of(EventKind.HUNT, new Reward(MOD_ID + ":echo_shard", 1),
                   EventKind.TIDE, new Reward(MOD_ID + ":frost_flux", 2),
                   EventKind.DRIFT, new Reward(MOD_ID + ":potential_crystal", 1)));

    public record Reward(String item, int count) {
        public Reward {
            if (!ALLOWED.contains(item) && !SUPPLIES.containsKey(item))
                throw new IllegalArgumentException("Unsupported event supply " + item);
            check("count", count, 1, 8);
        }

        /** A historical receipt with no recoverable event kind can only attest a pre-tier supply. */
        boolean allowed(EventKind kind) {
            var tier = SUPPLIES.get(item);
            return tier == null || kind != null && tier.stage() <= kind.stage();
        }
    }

    public EventRules {
        check("grace", grace, 20, 2400000);
        check("cooldown", cooldown, 20, 2400000);
        check("warning", warning, 20, 24000);
        check("duration", duration, 20, 24000);
        check("radius", radius, 24, 192);
        check("multiplier", multiplier, 1, 2);
        check("cap", cap, .15, .20);
        rewards = Map.copyOf(rewards);
        for (var entry : rewards.entrySet()) {
            if (!entry.getValue().allowed(entry.getKey()))
                throw new IllegalArgumentException("Event supply above stage " + entry.getKey().id());
        }
        if (rewards.size() != EventKind.values().length) throw new IllegalArgumentException("Missing event reward");
    }

    private static void check(String field, double value, double min, double max) {
        if (!Double.isFinite(value) || value < min || value > max)
            throw new IllegalArgumentException(field + " outside " + min + ".." + max);
    }

    public ItemStack reward(EventKind kind) {
        var entry = rewards.get(kind);
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(entry.item)), entry.count);
    }

    static EventRules read(ResourceManager manager) {
        EventRules rules = DEFAULTS;
        for (var layer : manager.getResourceStack(PATH)) {
            try (var input = layer.open()) {
                byte[] bytes = input.readNBytes(16385);
                if (bytes.length > 16384) throw new IllegalArgumentException("Event rules exceed 16 KiB");
                rules = decode(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString(), rules);
            } catch (IOException | IllegalArgumentException e) {
                throw new IllegalArgumentException(layer.sourcePackId() + " / " + PATH + " " + e.getMessage(), e);
            }
        }
        return rules;
    }

    String encode() {
        var json = new JsonObject();
        json.addProperty("enabled", enabled);
        json.addProperty("grace", grace);
        json.addProperty("cooldown", cooldown);
        json.addProperty("warning", warning);
        json.addProperty("duration", duration);
        json.addProperty("radius", radius);
        json.addProperty("multiplier", multiplier);
        json.addProperty("cap", cap);
        var payouts = new JsonObject();
        for (var kind : EventKind.values()) {
            var reward = rewards.get(kind);
            var data = new JsonObject();
            data.addProperty("item", reward.item);
            data.addProperty("count", reward.count);
            payouts.add(kind.id(), data);
        }
        json.add("rewards", payouts);
        return json.toString();
    }

    private static String name(JsonReader in, Set<String> seen) throws IOException {
        String field = in.nextName();
        if (!seen.add(field)) throw new IllegalArgumentException("Duplicate field " + field);
        return field;
    }

    private static void require(JsonReader in, JsonToken type) throws IOException {
        if (in.peek() != type) throw new IllegalArgumentException("Expected " + type + " at " + in.getPath());
    }

    private static int integer(JsonReader in) throws IOException {
        require(in, JsonToken.NUMBER);
        return Integer.parseInt(in.nextString());
    }

    private static void rewards(JsonReader in, Map<EventKind, Reward> rewards) throws IOException {
        var seen = new HashSet<String>();
        in.beginObject();
        while (in.hasNext()) {
            var kind = EventKind.byId(name(in, seen));
            String item = rewards.get(kind).item;
            int count = rewards.get(kind).count;
            var fields = new HashSet<String>();
            in.beginObject();
            while (in.hasNext()) {
                switch (name(in, fields)) {
                    case "item" -> { require(in, JsonToken.STRING); item = in.nextString(); }
                    case "count" -> count = integer(in);
                    default -> throw new IllegalArgumentException("Unknown reward field at " + in.getPath());
                }
            }
            in.endObject();
            if (fields.isEmpty()) throw new IllegalArgumentException("Empty reward entry");
            rewards.put(kind, new Reward(item, count));
        }
        in.endObject();
        if (seen.isEmpty()) throw new IllegalArgumentException("Empty rewards");
    }

    /** Read each layer as a single transaction, rejecting repeated fields before merging. */
    public static EventRules decode(String json, EventRules base) {
        if (json == null || base == null) throw new IllegalArgumentException("Missing event rules");
        var rewards = new EnumMap<>(base.rewards);
        boolean enabled = base.enabled;
        int grace = base.grace, cooldown = base.cooldown, warning = base.warning, duration = base.duration;
        int radius = base.radius;
        double multiplier = base.multiplier, cap = base.cap;
        var seen = new HashSet<String>();
        try (var in = new JsonReader(new StringReader(json))) {
            in.beginObject();
            while (in.hasNext()) {
                switch (name(in, seen)) {
                    case "enabled" -> { require(in, JsonToken.BOOLEAN); enabled = in.nextBoolean(); }
                    case "grace" -> grace = integer(in);
                    case "cooldown" -> cooldown = integer(in);
                    case "warning" -> warning = integer(in);
                    case "duration" -> duration = integer(in);
                    case "radius" -> radius = integer(in);
                    case "multiplier" -> { require(in, JsonToken.NUMBER); multiplier = in.nextDouble(); }
                    case "cap" -> { require(in, JsonToken.NUMBER); cap = in.nextDouble(); }
                    case "rewards" -> rewards(in, rewards);
                    default -> throw new IllegalArgumentException("Unknown event rule at " + in.getPath());
                }
            }
            in.endObject();
            require(in, JsonToken.END_DOCUMENT);
            if (seen.isEmpty()) throw new IllegalArgumentException("Empty event configuration");
            return new EventRules(enabled, grace, cooldown, warning, duration, radius, multiplier, cap, rewards);
        } catch (IOException | IllegalStateException e) {
            throw new IllegalArgumentException("Invalid event rules " + e.getMessage(), e);
        }
    }
}
