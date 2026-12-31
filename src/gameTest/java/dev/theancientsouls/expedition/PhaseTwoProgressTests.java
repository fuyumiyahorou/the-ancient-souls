package dev.theancientsouls.expedition;

import dev.theancientsouls.world.Climate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PhaseTwoProgressTests {
    private static final String BATCH = "phase_two_progress";
    private static final long YEAR = 24000L * Climate.DAYS_PER_YEAR;

    @GameTest(template="empty",batch=BATCH)
    public static void bothGatesAtEveryBoundary(GameTestHelper t) {
        int[] scores = {0,15,32,50,60,65};
        int[] counts = {0,0,1,3,6,10};
        for (int stage=0; stage<scores.length; stage++) {
            int score=scores[stage], count=counts[stage];
            t.assertTrue(WorldPressure.threshold(stage)==score && WorldPressure.requiredBosses(stage)==count
                    && WorldPressure.stageFor(score,count)==stage,"wrong gate "+stage);
            if (stage>0) t.assertTrue(WorldPressure.stageFor(Math.nextDown((double)score),10)==stage-1,
                    "score rounded up at "+score);
            if (count>0) t.assertTrue(WorldPressure.stageFor(90,count-1)==stage-1,
                    "score bypassed boss requirement at "+count);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void timeNeverOpensANewGate(GameTestHelper t) {
        var access=t.getLevel().registryAccess();
        var fresh=new PressureData();
        for (String category:List.of("special","elite")) {
            for (int i=0;i<5;i++) fresh.record(category,"type_"+i,3);
        }
        fresh.advance(YEAR);
        t.assertTrue(fresh.adventurePoints()==10 && fresh.points()==15 && fresh.stage()==0
                && fresh.bossCount()==0,"time or capped non-boss categories opened the first gate");
        var restored=PressureData.load(fresh.save(new CompoundTag(),access),access);
        restored.advance(Long.MAX_VALUE);
        t.assertTrue(restored.stage()==0,"reopening promoted a new ledger to legacy");

        var late=new PressureData();
        late.visit(Level.NETHER);
        late.visit(Level.END);
        for (int i=0;i<10;i++) late.record("boss","low_"+i,1);
        late.advance(YEAR);
        t.assertTrue(late.bossCount()==10 && late.adventurePoints()==61.25 && late.points()==66.25
                && late.stage()==4,"elapsed time opened the last gate");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void independentSharesAndAlternateRoute(GameTestHelper t) {
        for (String first:List.of("elite","special")) {
            String second=first.equals("elite") ? "special" : "elite";
            var data=new PressureData();
            data.visit(Level.NETHER);
            data.visit(Level.END);
            data.record("boss","first",2);
            for (int i=0;i<4;i++) data.record(first,"type_"+i,3);
            data.record(second,"type_0",3);
            data.record(second,"type_1",2);
            t.assertTrue(data.adventurePoints()==50 && data.bossCount()==1 && data.stage()==2,
                    first+" consumed the other cap or bypassed the boss gate");
        }
        var route=new PressureData();
        route.visit(Level.NETHER);
        for (String category:List.of("elite","special"))
            for (int i=0;i<4;i++) route.record(category,"type_"+i,3);
        for (int i=0;i<10;i++) route.record("boss","type_"+i,i<4 ? 3 : 2);
        t.assertTrue(route.adventurePoints()==65 && route.bossCount()==10 && route.stage()==5,
                "required a specific boss or dimension at the last gate");
        t.succeed();
    }

    // The unversioned 0.44.0 shape, independent of the current writer.
    private static CompoundTag legacy(long elapsed,boolean nether,boolean end) {
        var tag=new CompoundTag();
        tag.putBoolean("Nether",nether);
        tag.putBoolean("End",end);
        tag.putLong("Elapsed",elapsed);
        for (String category:List.of("boss","special","elite")) tag.put(category,new CompoundTag());
        return tag;
    }

    @GameTest(template="empty",batch=BATCH)
    public static void originalUnlockFloorIsFrozenOnce(GameTestHelper t) {
        var access=t.getLevel().registryAccess();
        var old=legacy(YEAR,true,true);
        old.getCompound("boss").putInt("wither",3);
        var saved=old.copy();
        var migrated=PressureData.load(old,access);
        t.assertTrue(migrated.isDirty() && old.equals(saved) && migrated.stage()==3
                && migrated.adventurePoints()<50 && migrated.points()>50 && migrated.bossCount()==1,
                "lost a 0.44 unlock or changed the source");
        var rewritten=migrated.save(new CompoundTag(),access);
        t.assertTrue(rewritten.getCompound("boss").equals(saved.getCompound("boss"))
                && rewritten.getLong("Elapsed")==YEAR,"rewrote the first kill or high-water mark");
        var reopened=PressureData.load(rewritten,access);
        reopened.advance(0);
        t.assertTrue(!reopened.record("boss","wither",5) && !reopened.isDirty()
                && reopened.stage()==3 && reopened.points()==migrated.points(),"overworld Wither counted twice");
        for (int i=0;i<4;i++) reopened.record("boss","later_"+i,5);
        t.assertTrue(reopened.adventurePoints()>65 && reopened.stage()==3,
                "legacy unlock waived a later boss requirement");
        reopened.record("boss","later_4",4);
        t.assertTrue(reopened.stage()==4 && reopened.bossCount()==6,"legacy world could not progress");
        var updated=PressureData.load(reopened.save(new CompoundTag(),access),access);
        t.assertTrue(updated.bossCount()==6 && updated.adventurePoints()==reopened.adventurePoints()
                && updated.stage()==4,"lost new boss weights on a migrated ledger");

        // With both visits and no bosses, two time points qualified for the old second gate.
        var below=PressureData.load(legacy(YEAR/4-1,true,true),access);
        var exact=PressureData.load(legacy(YEAR/4,true,true),access);
        t.assertTrue(below.stage()==1 && exact.stage()==2 && exact.points()==32 && exact.bossCount()==0,
                "incorrect 0.44 boundary");
        below.advance(YEAR);
        t.assertTrue(PressureData.load(below.save(new CompoundTag(),access),access).stage()==1,
                "migration recomputed the old gate with new time");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void publicSnapshotTracksNewStagesAndReload(GameTestHelper t) {
        var level=t.getLevel();
        var other=level.getServer().getLevel(Level.END);
        var storage=level.getServer().overworld().getDataStorage();
        var previous=WorldPressure.data(level);
        try {
            var data=new PressureData();
            data.visit(Level.NETHER);
            data.visit(Level.END);
            data.advance(YEAR/4);
            t.assertTrue(data.points()==32 && data.adventurePoints()==30 && data.stage()==1
                    && ExpeditionOres.active(Level.NETHER,data.stage())==null,
                    "28 days opened Pyre without a boss");
            storage.set(WorldPressure.KEY,data);
            WorldPressure.refresh(level);
            var waiting=WorldPressure.overview(other);
            t.assertTrue(WorldPressure.stage(level)==1 && WorldPressure.bossCount(other)==0
                    && waiting.hundredths()>=3200 && waiting.adventureHundredths()==3000
                    && waiting.hint()==PressureView.Hint.HUNT,
                    "dimension visits bypassed the boss gate");
            data.advance(YEAR);
            for (int count=1;count<=10;count++) {
                String id="test_"+count;
                t.assertTrue(WorldPressure.record(other,"boss",id,count==1 ? 5 : 1)
                        && !WorldPressure.record(level,"boss",id,4),"duplicate worldwide boss "+count);
                int expected=count<3 ? 2 : count<6 ? 3 : count<10 ? 4 : 5;
                t.assertTrue(WorldPressure.stage(level)==expected && WorldPressure.bossCount(other)==count,
                        "wrong stage after "+count+" bosses");
            }
            var tag=data.save(new CompoundTag(),level.registryAccess());
            storage.set(WorldPressure.KEY,PressureData.load(tag,level.registryAccess()));
            WorldPressure.refresh(other);
            var view=WorldPressure.overview(level);
            t.assertTrue(view.stage()==5 && view.hint()==PressureView.Hint.COMPLETE
                    && view.adventureHundredths()==6500 && view.hundredths()>=7000 && view.bossCount()==10,
                    "lost public progress or tier five weight after reload");
            t.assertTrue(CompletableFuture.supplyAsync(() -> WorldPressure.generationStage(other)==5
                    && WorldPressure.adventurePoints(other)==65 && WorldPressure.bossCount(level)==10
                    && WorldPressure.points(level)>=70).orTimeout(5,TimeUnit.SECONDS).join(),
                    "stale world generation snapshot");
        } finally {
            storage.set(WorldPressure.KEY,previous);
            WorldPressure.refresh(level);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void earlierResourcesRemainAvailable(GameTestHelper t) {
        for (int stage=4;stage<=5;stage++) {
            for (var seam:ExpeditionOres.Seam.values())
                t.assertTrue(ExpeditionOres.active(seam.dimension,stage)==seam,"lost old seam "+seam);
            for (var type:List.of(EntityType.SPIDER,EntityType.SKELETON,EntityType.MAGMA_CUBE,EntityType.ENDERMAN)) {
                var mob=type.create(t.getLevel());
                var kind=Hunters.Kind.species(type);
                for (int roll=0;roll<100;roll++) {
                    mob.setUUID(new UUID(0,roll));
                    t.assertTrue(Hunters.eligible(mob,MobSpawnType.NATURAL,kind,stage)==(roll<15),
                            "hunter share changed at "+stage+" for "+kind);
                }
            }
        }
        t.succeed();
    }
}
