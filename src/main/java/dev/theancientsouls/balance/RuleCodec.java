package dev.theancientsouls.balance;

import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.function.ToIntFunction;

/** Read a single partial override or write a complete, deterministic snapshot. */
public final class RuleCodec {
    private RuleCodec() {}

    private enum Key {
        ANIMAL("souls", "animal", 1, 10000, Rules::animalSouls),
        ENEMY("souls", "enemy", 1, 10000, Rules::enemySouls),
        ELITE("souls", "elite", 1, 10000, Rules::eliteSouls),
        BOSS("souls", "boss", 1, 10000, Rules::bossSouls),
        SKILL("skills", "skill_base", 1, 10000, Rules::skillBase),
        PERK("skills", "perk_base", 1, 10000, Rules::perkBase),
        BLOCKS("travel", "blocks_per_level", 1, 1000000, Rules::blocksPerLevel),
        FARE("travel", "max_fare", 1, 100, Rules::maxFare),
        ANVIL("anvil", "cost_percent", 1, 1000, Rules::anvilPercent),
        DRINK("water", "per_drink", 1, 20, Rules::waterPerDrink),
        SECONDS("water", "seconds", 1, 3600, Rules::waterSeconds),
        THIRST("water", "thirst_percent", 0, 100, Rules::thirstPercent),
        INFECTION("water", "infection_percent", 0, 100, Rules::infectionPercent),
        PARASITES("water", "parasite_hit_percent", 0, 100, Rules::parasiteHitPercent),
        HEAVY("stamina", "heavy_cost", 1, 90, Rules::heavyCost),
        DODGE("stamina", "dodge_cost", 1, 100, Rules::dodgeCost),
        SPRINT("stamina", "sprint_per_second", 1, 100, Rules::sprintPerSecond),
        REGEN("stamina", "regen_per_second", 1, 100, Rules::regenPerSecond),
        DELAY("stamina", "regen_delay_ticks", 1, 1200, Rules::regenDelayTicks);

        final String group, name;
        final int min, max;
        final ToIntFunction<Rules> getter;

        Key(String group, String name, int min, int max, ToIntFunction<Rules> getter) {
            this.group = group;
            this.name = name;
            this.min = min;
            this.max = max;
            this.getter = getter;
        }

        int read(JsonReader in) throws IOException {
            if (in.peek() != JsonToken.NUMBER) throw new IllegalArgumentException("expected an integer");
            // nextInt also accepts quoted integers and floating-point forms such as 2.0.
            int value;
            try {
                value = Integer.parseInt(in.nextString());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("expected an integer in " + min + ".." + max, e);
            }
            check(value);
            return value;
        }

        void check(int value) {
            if (value < min || value > max)
                throw new IllegalArgumentException(group + "." + name + " = " + value + " outside " + min + ".." + max);
        }

        static Rules apply(Map<Key, Integer> entries, Rules base) {
            for (var key : KEYS) entries.putIfAbsent(key, key.getter.applyAsInt(base));
            return new Rules(entries.get(ANIMAL), entries.get(ENEMY), entries.get(ELITE), entries.get(BOSS),
                    entries.get(SKILL), entries.get(PERK), entries.get(BLOCKS), entries.get(FARE), entries.get(ANVIL),
                    entries.get(DRINK), entries.get(SECONDS), entries.get(THIRST), entries.get(INFECTION),
                    entries.get(PARASITES), entries.get(HEAVY), entries.get(DODGE), entries.get(SPRINT),
                    entries.get(REGEN), entries.get(DELAY));
        }
    }

    // Same order as the canonical Rules constructor, including for non-JSON callers.
    private static final Key[] KEYS = Key.values();
    private static final Map<String, Map<String, Key>> GROUPS = new HashMap<>();
    static {
        for (var key : KEYS)
            GROUPS.computeIfAbsent(key.group, g -> new HashMap<>()).put(key.name, key);
    }

    static void validate(int... values) {
        if (values == null || values.length != KEYS.length)
            throw new IllegalArgumentException("expected " + KEYS.length + " rule values");
        for (var key : KEYS) key.check(values[key.ordinal()]);
    }

    public static String encode(Rules rules) {
        var root = new JsonObject();
        for (var key : KEYS) {
            if (!root.has(key.group)) root.add(key.group, new JsonObject());
            root.getAsJsonObject(key.group).addProperty(key.name, key.getter.applyAsInt(rules));
        }
        return root.toString();
    }

    public static Rules decode(String source, String json, Rules base) {
        if (json == null || base == null)
            throw new IllegalArgumentException(brief(source) + " $: missing document or base rules");
        var groups = new HashSet<String>();
        var overrides = new EnumMap<Key, Integer>(Key.class);
        String path = "$";
        // Keep the reader in strict mode. A JSON tree would silently collapse repeated names.
        try (var in = new JsonReader(new StringReader(json))) {
            in.beginObject();
            if (!in.hasNext()) throw new IllegalArgumentException("empty rules");
            while (in.hasNext()) {
                String group = in.nextName();
                path = "$." + group;
                var fields = GROUPS.get(group);
                if (fields == null) throw new IllegalArgumentException("unknown group");
                if (!groups.add(group)) throw new IllegalArgumentException("duplicate group");
                in.beginObject();
                if (!in.hasNext()) throw new IllegalArgumentException("empty group");
                while (in.hasNext()) {
                    String name = in.nextName();
                    path = "$." + group + "." + name;
                    var key = fields.get(name);
                    if (key == null) throw new IllegalArgumentException("unknown field");
                    if (overrides.containsKey(key)) throw new IllegalArgumentException("duplicate field");
                    overrides.put(key, key.read(in));
                }
                in.endObject();
            }
            in.endObject();
            path = "$";
            if (in.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException("trailing content");
            return Key.apply(overrides, base);
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            throw new IllegalArgumentException(brief(source) + " " + brief(path) + ": " + brief(e.getMessage()), e);
        }
    }

    // Datapack names and syntax diagnostics can reach in-game chat. Keep the file and field visible.
    private static String brief(String text) {
        if (text == null) return "?";
        if (text.length() > 120) text = text.substring(0, 60) + "..." + text.substring(text.length() - 57);
        return text.replaceAll("[\\p{Cntrl}§]", "?");
    }
}
