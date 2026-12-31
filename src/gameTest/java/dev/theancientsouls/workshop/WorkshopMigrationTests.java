package dev.theancientsouls.workshop;

import com.google.gson.JsonParser;
import dev.theancientsouls.workshop.WorkshopRules.Material;
import dev.theancientsouls.workshop.WorkshopRules.Rune;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.packs.resources.Resource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.workshop.WorkshopRules.DEFAULTS;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorkshopMigrationTests {
    private static final String BATCH = "workshop_migration";
    private static final Set<String> ADDED = Set.of("hardwood", "ebony", "violet_steel", "dark_steel",
        "white_gold", "red_gold", "violet_gold", "dark_gold", "royal", "regal", "sepulchral",
        "fur_lining", "mesh_lining", "adaptive_lining", "rock_shell", "flint_and_steel");

    private static Resource layer(Resource base, String json) {
        return new Resource(base.source(), () -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    // The 0.23/0.24 world tag stored a full, resolved table. Keep a non-default weight,
    // rune, metal grade and grid here so a reset to new defaults cannot pass this test.
    private static WorkshopRules legacy() {
        var rules = WorkshopCodec.decode("old pack", """
            {"materials":{"ember_steel":{"level":18},"iron":{"level":14,"width":5}},
             "weights":{"legacy_sword":{"blade":65,"tie":15}},
             "runes":{"minecraft:sharpness":{"shape":"cross","cap":12}}}
            """, DEFAULTS);
        var materials = new HashMap<>(rules.materials());
        materials.keySet().removeAll(ADDED);
        var weights = new HashMap<>(rules.weights());
        weights.remove("spear");
        weights.remove("dagger");
        weights.remove("flint_and_steel");
        return new WorkshopRules(materials,weights,rules.runes());
    }

    private static Workshop.LastGood load(GameTestHelper test, WorkshopRules rules) {
        var tag = new CompoundTag();
        tag.putString("rules",WorkshopCodec.encode(rules));
        return Workshop.LastGood.load(tag, test.getLevel().registryAccess());
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void builtInMaterialTablesMatch(GameTestHelper test) throws IOException {
        var file = test.getLevel().getServer().getResourceManager().getResource(Workshop.PATH).orElseThrow();
        try (var reader = file.openAsReader()) {
            test.assertTrue(JsonParser.parseReader(reader).equals(JsonParser.parseString(WorkshopCodec.encode(DEFAULTS))),
                "packaged workshop JSON and Java fallback diverged");
        }
        var materials = DEFAULTS.materials();
        test.assertTrue(materials.size() == 52 && DEFAULTS.weights().size() == 22 && DEFAULTS.runes().size() == 109
            && new Material(25,5,5).equals(materials.get("regal"))
            && new Material(25,5,5).equals(materials.get("sepulchral"))
            && new Material(25,5,5).equals(materials.get("royal")),
            "material expansion changed another workshop group");
        for (var key : List.of("frost_iron","ember_steel","violet_steel","dark_steel"))
            test.assertTrue(new Material(13,4,5).equals(materials.get(key)), "wrong steel " + key);
        for (var key : List.of("white_gold","red_gold","violet_gold","dark_gold"))
            test.assertTrue(new Material(22,5,5).equals(materials.get(key)), "wrong gold " + key);
        test.assertTrue(new Material(3,3,4).equals(materials.get("hardwood"))
            && new Material(6,4,4).equals(materials.get("ebony")), "wrong wood grades");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void migratedWorldRejectsAnInvalidLayerAtomically(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var base = server.getResourceManager().getResource(Workshop.PATH).orElseThrow();
        var prior = legacy();
        var saved = load(test,prior);
        test.assertTrue(prior.materials().size() == 36 && saved.isDirty(), "legacy save was not expanded");
        var good = layer(base, """
            {"materials":{"hardwood":{"level":17},"ember_steel":{"level":31}}}
            """);
        var bad = layer(base, """
            {"materials":{"iron":{"level":2}},"runes":{"missing:gone":{"shape":"hook","cap":1}}}
            """);
        var result = saved.reload(server,List.of(base,good,bad));
        var rules = result.rules();
        test.assertTrue(result.problem().contains("missing:gone") && rules.materials().size()==52
            && rules.materials().entrySet().containsAll(prior.materials().entrySet())
            && rules.runes().equals(prior.runes()) && rules.weights().entrySet().containsAll(prior.weights().entrySet())
            && rules.weights().size() == 22 && rules.weights().get("spear").equals(DEFAULTS.weights().get("spear"))
            && rules.weights().get("dagger").equals(DEFAULTS.weights().get("dagger")),
            "rejected reload did not restore all old values");
        for (var key : ADDED)
            test.assertTrue(DEFAULTS.materials().get(key).equals(rules.materials().get(key)), "partial leak " + key);
        var access = test.getLevel().registryAccess();
        var tag = saved.save(new CompoundTag(),access);
        var reloaded = Workshop.LastGood.load(tag,access);
        test.assertTrue(tag.getString("rules").equals(WorkshopCodec.encode(rules)) && !reloaded.isDirty()
            && reloaded.reload(server,List.of(bad)).equals(result), "repeated fallback changed the saved values");
        var clean = reloaded.reload(server,List.of(base));
        test.assertTrue(clean.problem().isEmpty() && clean.rules().equals(DEFAULTS)
            && reloaded.isDirty(), "old ember steel grade stuck after pack removal");
        var missing = WorkshopCodec.decode("old pack", """
            {"runes":{"missing:removed":{"shape":"line","cap":1}}}
            """, prior);
        var unavailable = load(test,missing).reload(server,List.of(bad));
        test.assertTrue(!unavailable.problem().isEmpty() && unavailable.rules().equals(DEFAULTS),
            "snapshot with removed enchantment partially applied");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void oldAndNewPacksComposeAndWithdraw(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var base = server.getResourceManager().getResource(Workshop.PATH).orElseThrow();
        var old = layer(base,WorkshopCodec.encode(legacy()));
        var patch = layer(base, """
            {"materials":{"ember_steel":{"width":3},"white_gold":{"level":29},"ebony":{"height":5}}}
            """);
        var saved = new Workshop.LastGood();
        var both = saved.reload(server,List.of(base,old,patch));
        test.assertTrue(both.problem().isEmpty()
            && new Material(18,3,5).equals(both.rules().materials().get("ember_steel"))
            && new Material(29,5,5).equals(both.rules().materials().get("white_gold"))
            && new Material(6,4,5).equals(both.rules().materials().get("ebony")),
            "explicit old level or new partial overrides lost");
        var broken = layer(base,"{\"materials\":{\"dark_gold\":{\"height\":6}}}");
        var rejected = saved.reload(server,List.of(base,broken));
        test.assertTrue(rejected.problem().contains("dark_gold") && rejected.rules().equals(both.rules()),
            "broken new layer modified last good values");
        var partial = saved.reload(server,List.of(patch));
        test.assertTrue(partial.problem().isEmpty()
            && new Material(13,3,5).equals(partial.rules().materials().get("ember_steel"))
            && partial.rules().weights().equals(DEFAULTS.weights()) && partial.rules().runes().equals(DEFAULTS.runes()),
            "withdrawn old pack leaked into a new layer");
        test.assertTrue(saved.reload(server,List.of()).rules().equals(DEFAULTS), "missing built-in pack fallback");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void workshopPacketCarriesAllMaterialsAndFallback(GameTestHelper test) {
        var rules = WorkshopCodec.decode("expanded", """
            {"materials":{"dark_steel":{"level":15},"violet_gold":{"width":4},"hardwood":{"height":5}}}
            """,DEFAULTS);
        var runes = new HashMap<>(rules.runes());
        for (int i=0; runes.size()<WorkshopRules.MAX_RUNES; i++)
            runes.put(String.format(Locale.ROOT,"compat:%0121d",i),new Rune("square",127));
        var full = new WorkshopRules(rules.materials(),rules.weights(),runes);
        roundTrip(test,full);
        test.succeed();
    }

    private static void roundTrip(GameTestHelper test,WorkshopRules full) {
        var bytes = Unpooled.buffer();
        try {
            for (boolean fallback : List.of(false,true)) {
                var packet = new Workshop.Snapshot(WorkshopCodec.encode(full),fallback);
                Workshop.Snapshot.CODEC.encode(bytes,packet);
                var received = Workshop.Snapshot.CODEC.decode(bytes);
                test.assertTrue(received.rules().equals(full) && received.fallback()==fallback && !bytes.isReadable(),
                    "incomplete workshop snapshot");
            }
        } finally {
            bytes.release();
        }
    }

    @GameTest(template="empty",batch=BATCH)
    public static void fullLegacySnapshot(GameTestHelper test) {
        var old = JsonParser.parseString(WorkshopCodec.encode(DEFAULTS)).getAsJsonObject();
        var runes = old.getAsJsonObject("runes");
        runes.keySet().removeIf(k -> k.startsWith(MOD_ID+":advanced_") || k.startsWith(MOD_ID+":pinnacle_")
                || k.startsWith(MOD_ID+":") && (k.endsWith("_slayer") || k.endsWith("_oath"))
                || k.equals(MOD_ID+":royal_cleave") || k.equals(MOD_ID+":covenant_fangs")
                || k.equals(MOD_ID+":skybound")
               
                || k.equals(MOD_ID+":parallax_edge")
                || k.equals(MOD_ID+":crimson_feast")
                || k.equals(MOD_ID+":hollow_blow")
                || k.equals(MOD_ID+":lunar_pursuit")
               
                || k.equals(MOD_ID+":void_anchor")
                || k.equals(MOD_ID+":star_rend")
               
                || k.equals(MOD_ID+":threefold_sting")
                || k.equals(MOD_ID+":marsh_venom")
                || k.equals(MOD_ID+":trench_cutter")
                || k.equals(MOD_ID+":fault_splitter")
                || k.equals(MOD_ID+":gorgon_stare")
                || k.equals(MOD_ID+":labyrinth_charge")
                || k.equals(MOD_ID+":black_current")
                || k.equals(MOD_ID+":hellhound_pursuit")
               
                || k.equals(MOD_ID+":cinder_wake")
                || k.equals(MOD_ID+":jade_rebuke")
                || k.equals(MOD_ID+":stripe_rend")
                || k.equals(MOD_ID+":torrent_edge")
                || k.equals(MOD_ID+":cavern_glint")
                || k.equals(MOD_ID+":cataclysm_ward")
                || k.equals(MOD_ID+":permafrost_ward")
                || k.equals(MOD_ID+":tempest_ward")
               
                || k.equals(MOD_ID+":threefold_edge")
               
                || k.equals(MOD_ID+":last_chord")
               
                || k.equals(MOD_ID+":acoustic_ward")
                || k.equals(MOD_ID+":death_siphon"));
        old.getAsJsonObject("materials").remove("royal");
        old.getAsJsonObject("materials").remove("regal");
        old.getAsJsonObject("materials").remove("sepulchral");
        test.assertTrue(runes.size()==46,"old rune count");
        runes.entrySet().forEach(e -> {
            e.getValue().getAsJsonObject().remove("tier");
            e.getValue().getAsJsonObject().remove("family");
        });
        runes.getAsJsonObject("minecraft:sharpness").addProperty("shape","step");
        runes.getAsJsonObject("minecraft:sharpness").addProperty("cap",11);
        for (int i=0;i<82;i++) runes.add(String.format(Locale.ROOT,"compat:%0121d",i),
                JsonParser.parseString("{\"shape\":\"line\",\"cap\":127}"));
        var tag = new CompoundTag();
        tag.putString("rules",old.toString());
        var registry = test.getLevel().registryAccess();
        var restored = Workshop.LastGood.load(tag,registry);
        var upgraded = WorkshopCodec.decode("upgraded",restored.save(new CompoundTag(),registry).getString("rules"),DEFAULTS);
        test.assertTrue(restored.isDirty() && upgraded.runes().size()==191
                && upgraded.materials().containsKey("royal")
                && upgraded.runes().get("minecraft:sharpness").cap()==11
                && upgraded.runes().get(MOD_ID+":advanced_sharpness").equals(new Rune("step",10,"advanced","minecraft:sharpness"))
                && upgraded.runes().get(MOD_ID+":pinnacle_sharpness").equals(new Rune("step",10,"pinnacle","minecraft:sharpness"))
                && upgraded.runes().get(MOD_ID+":brine_echo").tier().equals("pinnacle"),"incomplete old full snapshot");
        for (int i=0;i<82;i++) {
            String id = String.format(Locale.ROOT,"compat:%0121d",i);
            test.assertTrue(new Rune("line",127,"standard",id).equals(upgraded.runes().get(id)),"missing extension "+i);
        }
        roundTrip(test,upgraded);
        try {
            WorkshopCodec.decode("overflow","{\"runes\":{\"compat:above\":{\"shape\":\"square\",\"cap\":1}}}",upgraded);
            test.fail("accepted entry 139");
        } catch (IllegalArgumentException expected) {
            test.assertTrue(expected.getMessage().contains("191"),"unexpected limit failure");
        }
        test.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void layeredFamilyUsesSingleShape(GameTestHelper test) {
        var server=test.getLevel().getServer();
        var base=server.getResourceManager().getResource(Workshop.PATH).orElseThrow();
        var lower=layer(base,"""
            {"runes":{"minecraft:sharpness":{"shape":"step","cap":9}}}
            """);
        var upper=layer(base,"""
            {"runes":{"the_ancient_souls:advanced_sharpness":{"shape":"fork","cap":7}}}
            """);
        var saved=new Workshop.LastGood();
        var result=saved.reload(server,List.of(base,lower,upper));
        var family=result.rules().runes();
        test.assertTrue(result.problem().isEmpty()
                && family.get("minecraft:sharpness").equals(new Rune("fork",9,"standard","minecraft:sharpness"))
                && family.get(MOD_ID+":advanced_sharpness").equals(new Rune("fork",7,"advanced","minecraft:sharpness"))
                && family.get(MOD_ID+":pinnacle_sharpness").equals(new Rune("fork",10,"pinnacle","minecraft:sharpness")),
                "shape propagation or cap leakage");
        for (String row : List.of(
                "\"minecraft:sharpness\":{\"shape\":\"line\"},\"the_ancient_souls:pinnacle_sharpness\":{\"shape\":\"cross\"}",
                "\"the_ancient_souls:advanced_sharpness\":{\"tier\":\"standard\"}",
                "\"the_ancient_souls:brine_echo\":{\"family\":\"minecraft:power\"}",
                "\"minecraft:sharpness\":{\"family\":\"test:renamed\"}",
                "\"the_ancient_souls:pinnacle_power\":{\"tier\":\"advanced\"}")) {
            var bad=layer(base,"{\"materials\":{\"iron\":{\"level\":31}},\"runes\":{"+row+"}}");
            var denied=saved.reload(server,List.of(base,bad));
            test.assertTrue(!denied.problem().isBlank() && denied.rules().equals(result.rules()),"partial overlay "+row);
        }
        test.succeed();
    }
}
