package dev.theancientsouls.events;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.expedition.Hunters;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Conditional selection rates, distinct from arrivals per tick in natural terrain. */
@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class ExpeditionRateTests {
    private static final int TRIALS=400;
    private static final long SEED=77113L;

    @GameTest(template="site", batch="expedition_frequency", skyAccess=true)
    public static void stageThreePairedSelection(GameTestHelper test) {
        for(var kind:EventKind.values()) try(var f=new EventTestsFixture(test,kind)) {
            f.unlock();
            var normal=observe(f,false);
            f.begin();
            var active=observe(f,true);
            test.assertTrue(normal.hunters>0 && normal.hunters<TRIALS,"empty hunter sample "+kind);
            if(kind==EventKind.HUNT) {
                test.assertTrue(normal.hunters==active.hunters,"mountain event changed spider odds");
                test.assertTrue(normal.weight>0 && active.weight>normal.weight,"unchanged mountain table");
            } else test.assertTrue(active.hunters>normal.hunters,"unchanged hunter sample "+kind);
        }
        test.succeed();
    }

    private record Result(int hunters,int weight) {}

    private static Result observe(EventTestsFixture f,boolean active) {
        var type=switch(f.kind) {
            case HUNT -> EntityType.SPIDER;
            case TIDE -> EntityType.MAGMA_CUBE;
            case DRIFT -> EntityType.ENDERMAN;
        };
        var random=RandomSource.create(SEED);
        int marked=0, residents=0, weight=0;
        for(int i=0;i<TRIALS;i++) {
            Mob mob=type.create(f.world);
            mob.setPos(f.pos.getBottomCenter());
            mob.setUUID(new UUID(random.nextLong(),random.nextLong()));
            mob.getRandom().setSeed(SEED+i);
            EventHooks.finalizeMobSpawn(mob,f.world,f.world.getCurrentDifficultyAt(f.pos),MobSpawnType.NATURAL,null);
            f.t.assertTrue(!mob.isSpawnCancelled() && f.world.addFreshEntity(mob),"candidate insertion failed "+f.kind);
            if(mob.getPersistentData().contains(Hunters.HUNTER)) marked++;
            if(EventEncounters.id(mob)>0) residents++;
            mob.discard();
        }
        if(f.kind==EventKind.HUNT) {
            var table=f.world.getBiome(f.pos).value().getMobSettings().getMobs(MobCategory.MONSTER);
            var pool=EventHooks.getPotentialSpawns(f.world,MobCategory.MONSTER,f.pos,table);
            var stream=RandomSource.create(SEED);
            int total=0, selected=0;
            for(var entry:pool.unwrap()) {
                total+=entry.getWeight().asInt();
                if(entry.type==RimeLurker.TYPE.get()) weight+=entry.getWeight().asInt();
            }
            for(int i=0;i<5000;i++) if(pool.getRandom(stream).orElseThrow().type==RimeLurker.TYPE.get()) selected++;
            System.out.println("TAS_MOUNTAIN_POOL active="+active+" seed="+SEED+" weight="+weight+" total="+total
                    +" draws=5000 selected="+selected);
        }
        System.out.println("TAS_EXPEDITION_RATE kind="+f.kind+" active="+active+" seed="+SEED+" pressure=3"
                +" callback=NATURAL accepted="+TRIALS+" hunters="+marked+" eventTagged="+residents);
        f.t.assertTrue(residents==(active && f.kind!=EventKind.HUNT ? marked : 0),"wrong event attribution "+f.kind);
        return new Result(marked,weight);
    }
}
