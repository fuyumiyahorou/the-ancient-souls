package dev.theancientsouls.workshop;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;


@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorkshopSnapshotTests {
    @GameTest(template="empty")
    public static void unchangedSnapshotKeepsQuotes(GameTestHelper t) {
        var previous=WorkshopRules.DEFAULTS;
        var same=new Workshop.Snapshot(WorkshopCodec.encode(previous),false);
        t.assertTrue(same.resolve(previous)==previous,"identical snapshot invalidated an open preview");
        var changed=new Workshop.Snapshot("{\"materials\":{\"iron\":{\"level\":12}}}",false);
        var current=changed.resolve(previous);
        t.assertTrue(current!=previous && current.materials().get("iron").level()==12
                && current.materials().get("shield").level()==12,"material edit did not invalidate the old rules");
        var fallback=new Workshop.Snapshot(WorkshopCodec.encode(current),true);
        t.assertTrue(fallback.resolve(current)==current && fallback.fallback(),"fallback incorrectly reset a quote");
        t.succeed();
    }
}
