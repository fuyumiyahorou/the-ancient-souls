package dev.theancientsouls.ecology;

import dev.theancientsouls.ecology.Elites.Kind;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public class EliteRulesTests {
    private static final String BATCH = "elite_rules";
    private static final String KIND = MOD_ID + ":elite_kind";

    private static Resource layer(Resource base, String json) {
        return new Resource(base.source(), () -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eliteLayerFallback(GameTestHelper test) {
        var level = test.getLevel();
        var resources = level.getServer().getResourceManager();
        var base = resources.getResource(EliteConfig.PATH).orElseThrow();
        var rules = new EliteConfig.LastGood();
        var lower = layer(base, """
                {"affix_per_mille":200,"frenzy_per_mille":300,"champion_per_mille":100,
                 "second_affix_per_mille":250,"affixes":["webber","vampire"],"sources":["patrol"]}
                """);
        var upper = layer(base, "{\"champion_per_mille\":500}");
        test.assertTrue(rules.reload(List.of(lower, base)).isEmpty() && rules.rules().equals(EliteRules.DEFAULTS)
                && EliteConfig.current().equals(EliteRules.DEFAULTS) && EliteConfig.problem().isEmpty(),
                "packaged default table missing fields or failed to load");
        test.assertTrue(rules.reload(List.of(base, lower, upper)).isEmpty(), "valid layer rejected");
        var saved = rules.rules();
        test.assertTrue(saved.classify(99) == Kind.WEBBER && saved.classify(100) == Kind.VAMPIRE
                && saved.classify(200) == Kind.FRENZY && saved.classify(500) == Kind.CHAMPION
                && saved.classify(999) == Kind.CHAMPION && saved.secondAffixPerMille() == 250,
                "layer merge changed intervals or lost pool order");
        var tag = rules.save(new CompoundTag(), level.registryAccess());
        var loaded = EliteConfig.LastGood.load(tag, level.registryAccess());
        var bad = layer(base, "{\"champion_per_mille\":501}");
        String error = loaded.reload(List.of(base, lower, bad));
        test.assertTrue(error.contains("champion_per_mille") && error.contains("elites/defaults.json")
                && loaded.rules().equals(saved), "invalid stack leaked a partial result on restart");
        var fresh = new EliteConfig.LastGood();
        test.assertTrue(!fresh.reload(List.of(lower, bad)).isEmpty() && fresh.rules().equals(EliteRules.DEFAULTS),
                "another world inherited an invalid override");
        test.assertTrue(loaded.reload(List.of(base)).isEmpty() && loaded.rules().equals(EliteRules.DEFAULTS),
                "removing overrides did not restore defaults");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eliteMalformedLayers(GameTestHelper test) {
        var base = test.getLevel().getServer().getResourceManager().getResource(EliteConfig.PATH).orElseThrow();
        var rules = new EliteConfig.LastGood();
        for (String json : List.of("{}", "[]", "{\"other\":1}", "{\"frenzy_per_mille\":null}",
                "{\"affix_per_mille\":-1}", "{\"second_affix_per_mille\":1001}",
                "{\"frenzy_per_mille\":1.0}", "{\"frenzy_per_mille\":1e2}", "{\"frenzy_per_mille\":\"3\"}",
                "{\"champion_per_mille\":1,\"champion_per_mille\":2}", "{\"affixes\":[]}",
                "{\"affixes\":[\"webber\",\"webber\"]}", "{\"affixes\":[\"vampire\"],\"second_affix_per_mille\":1}",
                "{\"affixes\":[\"champion\"]}", "{\"sources\":[\"natural\",\"natural\"]}",
                "{\"sources\":[\"spawner\"]}", "{\"sources\":[\"triggered\"]}", "{\"sources\":[\"command\"]}",
                "{\"sources\":[1]}", "{\"sources\":[]}{}", " ".repeat(16384) + "{\"sources\":[]}")) {
            String error = rules.reload(List.of(layer(base, json)));
            test.assertTrue(!error.isEmpty() && rules.rules().equals(EliteRules.DEFAULTS),
                    "invalid elite override accepted " + json.substring(0, Math.min(80, json.length())));
        }
        var malformed = new Resource(base.source(), () -> new ByteArrayInputStream(new byte[]{(byte)0xFF}));
        test.assertTrue(!rules.reload(List.of(malformed)).isEmpty(), "malformed UTF-8 accepted");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eliteSpawnSources(GameTestHelper test) {
        var level = test.getLevel();
        var all = EliteRules.decode("test", """
                {"affix_per_mille":1000,"frenzy_per_mille":0,"champion_per_mille":0,
                 "affixes":["webber"],"sources":["natural","patrol","chunk_generation"]}
                """, EliteRules.DEFAULTS);
        for (var source : MobSpawnType.values()) {
            var mob = EntityType.SKELETON.create(level);
            Elites.roll(mob, source, all);
            boolean selected = source == MobSpawnType.NATURAL || source == MobSpawnType.PATROL
                    || source == MobSpawnType.CHUNK_GENERATION;
            test.assertTrue(mob.getPersistentData().getString(KIND).equals(selected ? "WEBBER" : ""),
                    "unexpected source " + source);
        }
        var other = EntityType.ZOMBIE.create(level);
        Elites.roll(other, MobSpawnType.NATURAL, EliteRules.decode("test", "{\"sources\":[]}", all));
        Elites.roll(other, MobSpawnType.NATURAL, all);
        test.assertTrue(!other.getPersistentData().getBoolean(Elites.ELITE), "disabled source rerolled after a change");
        var boss = EntityType.STRAY.create(level);
        boss.addTag(MOD_ID + ":boss");
        var unique = EntityType.SKELETON.create(level);
        unique.getPersistentData().putBoolean(Elites.ELITE, true);
        for (var mob : List.of(boss, unique, EntityType.WARDEN.create(level), EntityType.COW.create(level))) {
            Elites.roll(mob, MobSpawnType.NATURAL, all);
            test.assertTrue(!mob.getPersistentData().contains(KIND), "special identity received a random affix");
        }
        var plain = EntityType.SKELETON.create(level);
        Elites.roll(plain, MobSpawnType.NATURAL, EliteRules.decode("test", "{\"affix_per_mille\":0}", all));
        var copy = EntityType.SKELETON.create(level);
        copy.load(plain.saveWithoutId(new CompoundTag()));
        Elites.roll(copy, MobSpawnType.NATURAL, all);
        test.assertTrue(!copy.getPersistentData().getBoolean(Elites.ELITE), "normal result rerolled after reload");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eliteDualAffixes(GameTestHelper test) {
        var level = test.getLevel();
        var rules = EliteRules.decode("test", """
                {"affix_per_mille":1000,"frenzy_per_mille":0,"champion_per_mille":0,
                 "second_affix_per_mille":1000,"affixes":["vampire","webber"]}
                """, EliteRules.DEFAULTS);
        var first = EntityType.SKELETON.create(level);
        Elites.roll(first, MobSpawnType.NATURAL, rules);
        var mob = EntityType.SKELETON.create(level);
        mob.load(first.saveWithoutId(new CompoundTag()));
        Elites.roll(mob, MobSpawnType.NATURAL, EliteRules.DEFAULTS);
        test.assertTrue(mob.getMaxHealth() == 30 && mob.getName().getContents() instanceof TranslatableContents title
                && title.getKey().equals("elite." + MOD_ID + ".vampire_webber"), "double health boost or lost title");
        var target = EntityType.COW.create(level);
        mob.setHealth(10);
        var thorns = new DamageContainer(level.damageSources().thorns(mob), 4);
        Elites.hit(new LivingDamageEvent.Post(target, thorns));
        var damage = new DamageContainer(level.damageSources().mobAttack(mob), 30);
        damage.setNewDamage(0);
        Elites.hit(new LivingDamageEvent.Post(target, damage));
        test.assertTrue(mob.getHealth() == 10 && !target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN),
                "reflected or fully blocked hit triggered an affix");
        damage.setNewDamage(5);
        mob.getRandom().setSeed(0); // first nextInt(3) == 0
        Elites.hit(new LivingDamageEvent.Post(target, damage));
        var slow = target.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        test.assertTrue(mob.getHealth() == 11.5F && slow != null && slow.getAmplifier() == 1 && slow.getDuration() == 40,
                "dual affix did not apply both effects once from final damage");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void eliteRewardReplay(GameTestHelper test) {
        var level = test.getLevel();
        var cause = level.damageSources().playerAttack(test.makeMockPlayer(GameType.SURVIVAL));
        for (int stars : List.of(1, 5)) {
            var champion = EntityType.SKELETON.create(level);
            Elites.apply(champion, Kind.CHAMPION);
            champion.getPersistentData().putInt(MOD_ID + ":stars", stars);
            champion.getRandom().setSeed(2L); // first nextInt(5) == 3
            var first = new LivingDropsEvent(champion, cause, new ArrayList<>(), true);
            Elites.championDrop(first);
            Elites.championDrop(first);
            test.assertTrue(stars == 1 ? first.getDrops().isEmpty()
                    : first.getDrops().size() == 1 && first.getDrops().iterator().next().getItem().is(Items.ENCHANTED_BOOK),
                    "repeated book roll or missing champion reward");
            var loaded = EntityType.SKELETON.create(level);
            loaded.load(champion.saveWithoutId(new CompoundTag()));
            loaded.getPersistentData().putInt(MOD_ID + ":stars", 5);
            var second = new LivingDropsEvent(loaded, cause, new ArrayList<>(), true);
            Elites.championDrop(second);
            test.assertTrue(second.getDrops().isEmpty(), "saved champion reward rerolled");
        }
        test.succeed();
    }
}
