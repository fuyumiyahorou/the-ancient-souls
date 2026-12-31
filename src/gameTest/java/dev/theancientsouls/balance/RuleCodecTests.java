package dev.theancientsouls.balance;

import com.google.gson.JsonParser;
import dev.theancientsouls.TheAncientSouls;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class RuleCodecTests {
    private static final String BATCH = "rule_codec";
    private static final String SOURCE = "test:balance/example.json";
    // Distinct from the default in every position. A missing default cannot silently pass.
    private static final Rules DIFFERENT = new Rules(7, 8, 9, 10, 11, 12, 13, 14, 15,
            16, 17, 18, 19, 20, 21, 22, 23, 24, 26);

    private static void rejects(GameTestHelper test, String path, String json) {
        try {
            RuleCodec.decode(SOURCE, json, DIFFERENT);
        } catch (IllegalArgumentException error) {
            test.assertTrue(error.getMessage().contains(SOURCE + " " + path + ":"),
                    "missing source or path " + path + " in " + error.getMessage());
            return;
        }
        test.fail("invalid rules accepted at " + path + " in " + json);
    }

    @GameTest(template="empty", batch=BATCH)
    public static void packagedSnapshotContainsEveryDefault(GameTestHelper test) {
        var location = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "balance/defaults.json");
        var resources = test.getLevel().getServer().getResourceManager();
        try (var input = resources.getResourceOrThrow(location).open()) {
            var content = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            var loaded = RuleCodec.decode(location.toString(), content, DIFFERENT);
            test.assertTrue(loaded.equals(Rules.DEFAULTS), "shipped rules incomplete or differ from built-in defaults");
            var compact = RuleCodec.encode(loaded);
            test.assertTrue(!compact.contains("\n") && !compact.contains(" "), "network snapshot is not compact");
            test.assertTrue(JsonParser.parseString(content).equals(JsonParser.parseString(compact)),
                    "serialized field names differ from packaged rules");
            test.assertTrue(RuleCodec.decode(SOURCE, RuleCodec.encode(DIFFERENT), Rules.DEFAULTS).equals(DIFFERENT),
                    "non-default values must round-trip in all fields");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        test.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void successiveOverridesRetainEarlierValues(GameTestHelper test) {
        var first = RuleCodec.decode(SOURCE, """
                {"water":{"seconds":6, "infection_percent":100}, "souls":{"boss":278}, "stamina":{"heavy_cost":3}}
                """, Rules.DEFAULTS);
        var second = RuleCodec.decode(SOURCE, """
                {"anvil":{"cost_percent":50}, "water":{"infection_percent":0}, "skills":{"perk_base":4}}
                """, first);
        var expected = new Rules(1, 4, 16, 278, 10, 4, 1000, 5, 50, 4, 6, 25, 0, 25, 3, 25, 6, 12, 20);
        test.assertTrue(second.equals(expected), "overrides lost data or ignored later values");
        test.assertTrue(first.infectionPercent() == 100 && first.perkBase() == 60 && first.anvilPercent() == 100,
                "applying an override mutated the original rules");
        var earlier = RuleCodec.encode(second);
        try {
            RuleCodec.decode(SOURCE, "{\"souls\":{\"elite\":101},\"anvil\":{\"cost_percent\":0}}", second);
            test.fail("partial override escaped validation");
        } catch (IllegalArgumentException expectedFailure) {
            test.assertTrue(RuleCodec.encode(second).equals(earlier), "invalid override changed previous snapshot");
        }
        test.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void rejectDuplicateUnknownAndEmptyKeys(GameTestHelper test) {
        rejects(test, "$", "{}");
        rejects(test, "$.water", "{\"water\":{}}");
        rejects(test, "$.magic", "{\"magic\":{\"amount\":7}}");
        rejects(test, "$.travel.max_fares", "{\"travel\":{\"max_fares\":5}}");
        rejects(test, "$.skills", "{\"skills\":{\"skill_base\":4},\"skills\":{\"perk_base\":6}}");
        rejects(test, "$.water.seconds", "{\"water\":{\"seconds\":3,\"seconds\":7}}");
        rejects(test, "$.water.seconds", "{\"water\":{\"seconds\":3,\"\\u0073econds\":3}}");
        try {
            RuleCodec.decode(SOURCE, "{\"water\":{\"x\\n" + "y".repeat(16384) + "\":1}}", DIFFERENT);
            test.fail("unknown long field was accepted");
        } catch (IllegalArgumentException error) {
            String message = error.getMessage();
            test.assertTrue(message.startsWith(SOURCE + " $.water.x") && message.length() < 400
                            && !message.contains("\n") && message.contains("unknown field"),
                    "oversized diagnostic did not retain a safe, recognizable path");
        }
        test.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void onlyLiteralIntegersAreValid(GameTestHelper test) {
        for (var invalid : List.of("true", "null", "{}", "[]", "\"2\"", "2e0", "2.0", "1.9", "NaN", "+1",
                "01", "1_1", "4294967298", "18446744073709551617")) {
            rejects(test, "$.souls.animal", "{\"souls\":{\"animal\":" + invalid + "}}");
        }
        rejects(test, "$", "null");
        rejects(test, "$", "[]");
        rejects(test, "$.water", "{\"water\":null}");
        rejects(test, "$.water", "{\"water\":[7]}");
        rejects(test, "$.water.seconds", "{\"water\":{\"seconds\":}}");
        rejects(test, "$", "{'souls':{'enemy':1}}");
        rejects(test, "$", "{\"water\":{\"seconds\":1}}{}");
        rejects(test, "$", "{\"water\":{\"seconds\":1}} /* invalid */");
        test.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void inclusiveBoundsRejectBothNeighbors(GameTestHelper test) {
        var minima = new Rules(1,1,1,1,1,1,1,1,1,1,1,0,0,0,1,1,1,1,1);
        var maxima = new Rules(10000,10000,10000,10000,10000,10000,1000000,100,1000,
                20,3600,100,100,100,90,100,100,100,1200);
        for (var edge : List.of(minima, maxima)) {
            var text = RuleCodec.encode(edge);
            test.assertTrue(RuleCodec.decode(SOURCE, text, DIFFERENT).equals(edge), "inclusive bound rejected");
            int increment = edge == minima ? -1 : 1;
            var groups = JsonParser.parseString(text).getAsJsonObject();
            int checked = 0;
            for (String group : groups.keySet()) {
                var entries = groups.getAsJsonObject(group);
                for (String name : entries.keySet()) {
                    int invalid = entries.get(name).getAsInt() + increment;
                    rejects(test, "$." + group + "." + name,
                            "{\"" + group + "\":{\"" + name + "\":" + invalid + "}}");
                    checked++;
                }
            }
            test.assertTrue(checked == 19, "expected all 19 fields to have range checks");
        }
        test.succeed();
    }
}
