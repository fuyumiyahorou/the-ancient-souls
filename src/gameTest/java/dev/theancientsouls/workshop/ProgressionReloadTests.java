package dev.theancientsouls.workshop;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ProgressionReloadTests {
    private ProgressionReloadTests() {}

    @GameTest(template="empty",batch="tier_pack_reload",timeoutTicks=500)
    public static void realReloadAndRollback(GameTestHelper t) throws IOException {
        var server=t.getLevel().getServer();
        t.assertTrue(server instanceof GameTestServer,"requires isolated game test world");
        var repo=server.getPackRepository();
        var old=List.copyOf(repo.getSelectedIds());
        var baseline=Workshop.current();
        var root=Files.createTempDirectory(Files.createDirectories(server.getWorldPath(LevelResource.DATAPACK_DIR)),"tas_tiers_");
        var meta=root.resolve("pack.mcmeta");
        var path=root.resolve("data").resolve(MOD_ID).resolve("workshop/defaults.json");
        String id="file/"+root.getFileName();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(meta,"""
                {"pack":{"pack_format":48,"description":"isolated tier rule test"}}
                """);
            Files.writeString(path,"""
                {"runes":{"the_ancient_souls:advanced_efficiency":{"shape":"fork","cap":7}}}
                """);
            var packs=new ArrayList<>(old);
            packs.add(id);
            repo.reload();
            t.assertTrue(repo.getAvailableIds().contains(id),"missing temp data pack "+id);
            server.reloadResources(packs).join();
            var good=Workshop.current();
            t.assertTrue(Workshop.problem().isEmpty() && !good.equals(baseline)
                    && good.runes().get("minecraft:efficiency").shape().equals("fork")
                    && good.runes().get(MOD_ID+":pinnacle_efficiency").shape().equals("fork")
                    && good.runes().get(MOD_ID+":advanced_efficiency").cap()==7,"valid pack not published");
            Files.writeString(path,"""
                {"materials":{"iron":{"level":29}},"runes":{"minecraft:efficiency":{"shape":"line"},
                "the_ancient_souls:pinnacle_efficiency":{"shape":"cross"}}}
                """);
            server.reloadResources(packs).join();
            t.assertTrue(Workshop.problem().contains("conflicting shapes") && Workshop.current().equals(good),
                    "invalid pack altered live workshop");
        } finally {
            server.reloadResources(old).join();
            Files.deleteIfExists(path);
            Files.deleteIfExists(meta);
            for (var dir=path.getParent();dir!=null && dir.startsWith(root);dir=dir.getParent()) Files.deleteIfExists(dir);
            repo.reload();
        }
        t.assertTrue(Workshop.problem().isEmpty() && Workshop.current().equals(baseline)
                && !repo.getAvailableIds().contains(id),"pack withdrawal did not restore original workshop");
        t.succeed();
    }
}
