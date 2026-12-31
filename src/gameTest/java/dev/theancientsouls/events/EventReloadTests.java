package dev.theancientsouls.events;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventReloadTests {
    private EventReloadTests() {}

    @GameTest(template="empty",batch="event_rule_validation")
    public static void limitsAndLayering(GameTestHelper t) {
        var base=EventRules.DEFAULTS;
        t.assertTrue(base.equals(EventRules.decode(base.encode(),base)),"defaults round-trip");
        var small=EventRules.decode("""
            {"grace":20,"cooldown":20,"warning":20,"duration":20,"radius":24,"multiplier":1,"cap":0.15,
            "rewards":{"tide":{"item":"minecraft:blaze_powder","count":8}}}
            """,base);
        var layered=EventRules.decode("""
            {"grace":2400000,"cooldown":2400000,"warning":24000,"duration":24000,"radius":192,
            "rewards":{"tide":{"count":1}}}
            """,small);
        t.assertTrue(layered.radius()==192 && layered.multiplier()==1 && layered.cap()==.15
                && ItemStack.matches(layered.reward(EventKind.TIDE),new ItemStack(Items.BLAZE_POWDER))
                && ItemStack.matches(layered.reward(EventKind.DRIFT),base.reward(EventKind.DRIFT)),"missing defaults or layer");
        for (var invalid:List.of("""
                    {"duration":20,"duration":21}
                    ""","""
                    {"rewards":{"hunt":{"item":"minecraft:netherite_ingot"}}}
                    ""","""
                    {"rewards":{"drift":{"count":9}}}
                    ""","""
                    {"enabled":false,"radius":193}
                    ""","""
                    {"warning":19}
                    ""","""
                    {"cooldown":2400001}
                    ""","""
                    {"grace":-1}
                    ""","""
                    {"cap":0.201}
                    ""","""
                    {"cap":0.149}
                    ""","""
                    {"multiplier":1e500}
                    ""","""
                    {"enabled":"false"}
                    ""","""
                    {"typo":1}
                    """)) {
            try {
                EventRules.decode(invalid,layered);
                t.fail("accepted "+invalid);
            } catch (IllegalArgumentException expected) {
                t.assertTrue(layered.radius()==192 && layered.enabled(),"bad layer altered baseline");
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_live_reload",timeoutTicks=600)
    public static void enabledInvalidDisabledAndWithdrawal(GameTestHelper t) throws IOException {
        var server=t.getLevel().getServer();
        t.assertTrue(server instanceof GameTestServer,"isolated test server required");
        var repo=server.getPackRepository();
        var old=List.copyOf(repo.getSelectedIds());
        var baseline=WorldEvents.rules();
        var root=Files.createTempDirectory(Files.createDirectories(server.getWorldPath(LevelResource.DATAPACK_DIR)),"tas_events_");
        var meta=root.resolve("pack.mcmeta");
        var path=root.resolve("data").resolve(MOD_ID).resolve("events/defaults.json");
        String id="file/"+root.getFileName();
        try (var f=new EventTestsFixture(t,EventKind.HUNT)) {
            f.unlock();
            var packs=new ArrayList<>(old);
            packs.add(id);
            long first;
            try {
                Files.createDirectories(path.getParent());
                Files.writeString(meta,"""
                    {"pack":{"pack_format":48,"description":"event rule test"}}
                    """);
                Files.writeString(path,"""
                    {"radius":54,"warning":60,"multiplier":1.125,
                    "rewards":{"hunt":{"item":"minecraft:rabbit_hide","count":3}}}
                    """);
                repo.reload();
                t.assertTrue(repo.getAvailableIds().contains(id),"test pack not found");
                server.reloadResources(packs).join();
                var good=WorldEvents.rules();
                t.assertTrue(good.radius()==54 && good.warning()==60 && good.multiplier()==1.125
                        && good.cooldown()==baseline.cooldown()
                        && ItemStack.matches(good.reward(EventKind.HUNT),new ItemStack(Items.RABBIT_HIDE,3)),
                        "live overlay not installed");
                t.assertTrue(WorldEvents.start(f.world,f.pos,f.kind),"enabled pack cannot start");
                var window=WorldEvents.current(f.world);
                first=window.id();
                t.assertTrue(window.radius()==54 && window.start()==f.now()+60,"new window ignored overlay");
                Files.writeString(path,"""
                    {"enabled":false,"warning":40,"radius":88,"rewards":{"drift":{"item":"minecraft:diamond"}}}
                    """);
                server.reloadResources(packs).join();
                t.assertTrue(WorldEvents.rules().equals(good) && window.equals(WorldEvents.current(f.world)),
                        "invalid layer partially applied or cleared good window");
                Files.writeString(path,"""
                    {"enabled":false}
                    """);
                server.reloadResources(packs).join();
                WorldEvents.step(server);
                t.assertTrue(!WorldEvents.rules().enabled() && WorldEvents.current(f.world)==null
                        && !WorldEvents.start(f.world,f.pos,f.kind),"disabled layer left active or startable window");
            } finally {
                server.reloadResources(old).join();
                Files.deleteIfExists(path);
                Files.deleteIfExists(meta);
                for (var dir=path.getParent();dir!=null && dir.startsWith(root);dir=dir.getParent()) Files.deleteIfExists(dir);
                repo.reload();
            }
            t.assertTrue(WorldEvents.rules().equals(baseline) && !repo.getAvailableIds().contains(id)
                    && WorldEvents.start(f.world,f.pos,f.kind) && WorldEvents.current(f.world).id()>first,
                    "withdrawal did not restore baseline or recycled event serial");
        }
        t.succeed();
    }
}
