package dev.theancientsouls.potential;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.packs.resources.Resource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PotentialRulesTests {
    private static Resource layer(Resource source,String json) {
        return new Resource(source.source(),()->new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @GameTest(template="empty",batch="crystal_rules")
    public static void reloadAndRestart(GameTestHelper t) {
        var manager=t.getLevel().getServer().getResourceManager();
        var base=manager.getResource(PotentialRules.PATH).orElseThrow();
        var state=new PotentialRules.Prices();
        var initial=state.reload(List.of(base));
        t.assertTrue(initial.equals(PotentialRules.DEFAULT) && initial.price(23)==1 && initial.price(24)==2
                && initial.price(35)==2 && initial.price(36)==3 && initial.price(768)==64
                && initial.price(Long.MAX_VALUE)==64,"defaults or boundaries");
        var good=state.reload(List.of(base,layer(base,"{\"step\":6}"),layer(base,"{\"maximum\":4}")));
        t.assertTrue(good.price(30)==3 && good.price(80)==4 && state.isDirty(),"partial layers");
        var lookup=t.getLevel().registryAccess();
        var restored=PotentialRules.Prices.load(state.save(new CompoundTag(),lookup),lookup);
        for (String bad:List.of("{}","{\"step\":0}","{\"maximum\":65}","{\"step\":3.0}",
                "{\"step\":2,\"step\":4}","{\"other\":1}","{\"maximum\":2}{}")) {
            var rejected=restored.reload(List.of(base,layer(base,"{\"step\":1}"),layer(base,bad)));
            t.assertTrue(rejected.equals(good) && !restored.isDirty(),"partial price leak "+bad);
        }
        t.assertTrue(restored.reload(List.of()).equals(initial) && restored.isDirty(),"pack withdrawal");
        t.succeed();
    }
}
