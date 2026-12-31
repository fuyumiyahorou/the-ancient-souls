package tasprobe;

import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@Mod("tas_probe")
@GameTestHolder("tas_probe")
@PrefixGameTestTemplate(false)
public final class Deployment_Probe {
    @GameTest(template="empty")
    public static void deploymentLoaded(GameTestHelper helper) {
        String id = System.getProperty("tas.probe.id");
        ModList list = ModList.get();
        String neo = list.getModContainerById("neoforge").orElseThrow().getModInfo().getVersion().toString();
        String version = list.getModContainerById(id).orElseThrow().getModInfo().getVersion().toString();
        var path = list.getModFileById(id).getFile().getFilePath();
        boolean match;
        try {
            match = Files.isSameFile(path, Path.of(System.getProperty("tas.probe.jar")));
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Cannot validate " + path, ex);
        }
        if (!match || !neo.equals(System.getProperty("tas.probe.neo")) || !version.equals(System.getProperty("tas.probe.version"))
                || !BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.fromNamespaceAndPath(id, "bristleboar"))
                || !BuiltInRegistries.ITEM.containsKey(ResourceLocation.fromNamespaceAndPath(id, "fitted_shield"))) {
            helper.fail("Deployment mismatch: " + path + " NeoForge " + neo + " mod " + version);
            return;
        }
        System.out.println("TAS_DEPLOY_PROBE_OK neo=" + neo + " mod=" + version + " jar=" + path);
        helper.succeed();
    }
}
