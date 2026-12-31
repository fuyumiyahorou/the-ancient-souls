package dev.theancientsouls.golden.court;

import dev.theancientsouls.world.CalendarQuota;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class Rewind52Tests {
    @GameTest(template="empty",batch="rewind_52")
    public static void replayedDatesRequireElapsedTime(GameTestHelper t) {
        var quota=new CalendarQuota("day","tick");
        var tag=new CompoundTag();
        tag.putLong("day",100); // legacy order, no elapsed tick on disk
        t.assertTrue(!quota.available(tag,2,1000) && !quota.available(tag,3,24999)
                && quota.available(tag,3,25000),"rewind bypassed quota or permanently locked");
        quota.record(tag,3,25000);
        var saved=tag.copy();
        t.assertTrue(quota.sameDay(saved,3) && !quota.available(saved,3,90000)
                && !quota.available(saved,100,25001) && !quota.available(saved,4,48999)
                && quota.available(saved,4,49000),"day toggling or repeated harvest");
        t.assertTrue(quota.available(saved,101,25001),"ordinary new date after sleep");
        t.succeed();
    }

    @GameTest(template="empty",batch="rewind_52")
    public static void successionSurvivesCalendarRewind(GameTestHelper t) {
        var access=t.getLevel().registryAccess();
        for (boolean old:new boolean[]{true,false}) {
            var data=new Succession();
            var id=UUID.randomUUID();
            var seat=BlockPos.ZERO;
            long death=100*24000L;
            t.assertTrue(data.take(seat,id,death-1) && data.vacate(seat,id,death,true,old?-1:100),
                    "failed to record vacancy");
            t.assertTrue(!data.ready(seat,10000,200),"instant heir");
            var reload=Succession.load(data.save(new CompoundTag(),access),access);
            long due=Succession.SEASON+(old?200:100);
            t.assertTrue(!reload.ready(seat,death+1,due-1) && reload.ready(seat,death+2,due),
                    "restored date lost guarded cooldown");
        }
        t.succeed();
    }
}
