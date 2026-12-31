package dev.theancientsouls.ecology;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import dev.theancientsouls.ecology.Elites.Kind;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.world.entity.MobSpawnType;

/** Only ordinary hostile mobs use this table. A roll is in [0,1000). */
public record EliteRules(int affixPerMille, int frenzyPerMille, int championPerMille, int secondAffixPerMille,
                         List<Kind> affixes, List<MobSpawnType> sources) {
    private static final Map<String, Kind> AFFIXES = Map.of("vampire", Kind.VAMPIRE, "webber", Kind.WEBBER,
            "regenerator", Kind.REGENERATOR);
    private static final Map<String, MobSpawnType> SOURCES = Map.of("natural", MobSpawnType.NATURAL,
            "patrol", MobSpawnType.PATROL, "chunk_generation", MobSpawnType.CHUNK_GENERATION);
    public static final EliteRules DEFAULTS = new EliteRules(30, 5, 5, 0,
            List.of(Kind.VAMPIRE, Kind.WEBBER, Kind.REGENERATOR), List.of(MobSpawnType.NATURAL));

    public EliteRules {
        check("affix_per_mille", affixPerMille);
        check("frenzy_per_mille", frenzyPerMille);
        check("champion_per_mille", championPerMille);
        check("second_affix_per_mille", secondAffixPerMille);
        if (affixPerMille + frenzyPerMille + championPerMille > 1000)
            throw new IllegalArgumentException("affix_per_mille + frenzy_per_mille + champion_per_mille exceeds 1000");
        affixes = List.copyOf(affixes);
        sources = List.copyOf(sources);
        if (affixes.isEmpty() || !AFFIXES.values().containsAll(affixes) || new HashSet<>(affixes).size() != affixes.size())
            throw new IllegalArgumentException("affixes must contain one to three different affixes");
        if (secondAffixPerMille > 0 && affixes.size() < 2)
            throw new IllegalArgumentException("second_affix_per_mille requires two distinct affixes");
        if (!SOURCES.values().containsAll(sources) || new HashSet<>(sources).size() != sources.size())
            throw new IllegalArgumentException("invalid or duplicate sources");
    }

    private static void check(String field, int value) {
        if (value < 0 || value > 1000) throw new IllegalArgumentException(field + " outside 0..1000");
    }

    static boolean supports(MobSpawnType source) {
        return SOURCES.containsValue(source);
    }

    Kind classify(int roll) {
        // Split the affix interval in order, preserving the original seed sequence at default values.
        if (roll < affixPerMille) return affixes.get(roll * affixes.size() / affixPerMille);
        if (roll < affixPerMille + frenzyPerMille) return Kind.FRENZY;
        if (roll < affixPerMille + frenzyPerMille + championPerMille) return Kind.CHAMPION;
        return Kind.NORMAL;
    }

    Kind primary(int roll, net.minecraft.util.RandomSource random) {
        if (roll >= affixPerMille) return classify(roll);
        // Retain the original two-entry pack's seed sequence, including its split middle bucket.
        if (affixes.size() == 2 && roll * 2 + 1 == affixPerMille && random.nextBoolean()) return affixes.get(1);
        // A narrow custom interval (even 1 per mille) must still reach every member of a three-entry pool.
        if (affixes.size() == 3 && affixPerMille % 3 != 0) return affixes.get(random.nextInt(3));
        return classify(roll);
    }

    Kind secondary(Kind first, net.minecraft.util.RandomSource random) {
        if (secondAffixPerMille == 0 || !affixes.contains(first)
                || random.nextInt(1000) >= secondAffixPerMille) return Kind.NORMAL;
        int index = affixes.indexOf(first);
        int offset = affixes.size() == 2 ? 1 : 1 + random.nextInt(2);
        return affixes.get((index + offset) % affixes.size());
    }

    public String encode() {
        JsonObject root = new JsonObject();
        root.addProperty("affix_per_mille", affixPerMille);
        root.addProperty("frenzy_per_mille", frenzyPerMille);
        root.addProperty("champion_per_mille", championPerMille);
        root.addProperty("second_affix_per_mille", secondAffixPerMille);
        root.add("affixes", names(affixes));
        root.add("sources", names(sources));
        return root.toString();
    }

    private static JsonArray names(List<? extends Enum<?>> values) {
        var names = new JsonArray();
        for (var value : values) names.add(value.name().toLowerCase(Locale.ROOT));
        return names;
    }

    /** Partial layers merge by field, lists replace in full. Reject duplicates before building a JSON tree. */
    public static EliteRules decode(String source, String json, EliteRules base) {
        var seen = new HashSet<String>();
        int affix = base.affixPerMille, frenzy = base.frenzyPerMille, champion = base.championPerMille;
        int second = base.secondAffixPerMille;
        var pool = base.affixes;
        var allowed = base.sources;
        String path = "$";
        try (var in = new JsonReader(new StringReader(json))) {
            in.beginObject();
            if (!in.hasNext()) throw new IllegalArgumentException("empty rules");
            while (in.hasNext()) {
                String key = in.nextName();
                path = "$." + key;
                if (!seen.add(key)) throw new IllegalArgumentException("duplicate field");
                switch (key) {
                    case "affix_per_mille" -> affix = integer(in);
                    case "frenzy_per_mille" -> frenzy = integer(in);
                    case "champion_per_mille" -> champion = integer(in);
                    case "second_affix_per_mille" -> second = integer(in);
                    case "affixes" -> pool = list(in, AFFIXES);
                    case "sources" -> allowed = list(in, SOURCES);
                    default -> throw new IllegalArgumentException("unknown field");
                }
            }
            in.endObject();
            path = "$";
            if (in.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException("trailing content");
            return new EliteRules(affix, frenzy, champion, second, pool, allowed);
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            throw new IllegalArgumentException(brief(source) + " " + brief(path) + ": " + brief(e.getMessage()), e);
        }
    }

    private static int integer(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.NUMBER) throw new IllegalArgumentException("expected integer 0..1000");
        return Integer.parseInt(in.nextString());
    }

    private static <T> List<T> list(JsonReader in, Map<String, T> valid) throws IOException {
        var result = new ArrayList<T>();
        in.beginArray();
        while (in.hasNext()) {
            if (in.peek() != JsonToken.STRING) throw new IllegalArgumentException("expected a name");
            String name = in.nextString();
            T item = valid.get(name);
            if (item == null || result.contains(item)) throw new IllegalArgumentException("unknown or duplicate " + name);
            result.add(item);
        }
        in.endArray();
        return result;
    }

    static String brief(String text) {
        if (text == null) return "?";
        if (text.length() > 140) text = text.substring(0, 70) + "..." + text.substring(text.length() - 67);
        return text.replaceAll("[\\p{Cntrl}§]", "?");
    }
}
