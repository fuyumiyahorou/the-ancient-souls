package dev.theancientsouls.events;

import dev.theancientsouls.events.EventTestsFixture.Participant;
import dev.theancientsouls.world.Climate;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CalendarEventTests {
    private CalendarEventTests() {}

    private static void reload(EventTestsFixture f) {
        var access=f.world.registryAccess();
        f.install(EventData.load(f.data().save(new CompoundTag(),access),access));
    }

    private static void bed(EventTestsFixture f) {
        f.block(f.pos,Blocks.RED_BED);
        f.block(f.pos.south(),Blocks.RED_BED);
        f.world.setBlock(f.pos,Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART,BedPart.HEAD),2);
    }

    private static void activate(EventTestsFixture f) {
        var old=f.data().incident;
        f.data().incident=new Incidents.Site(old.id(),old.type(),old.center(),old.radius(),f.now(),f.now()+2000);
    }

    @GameTest(template="empty",batch="event_moon_calendar")
    public static void bloodMoonPersistsWithoutTakingRandomWindow(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"MoonWitness")) {
            for (int day=1;day<=224;day++)
                t.assertTrue(BloodMoon.scheduled((day-1)*24000L+18000)==(day%28==0),"calendar mismatch "+day);
            f.unlock();
            long last=111*24000L;
            f.time(last+6000);
            BloodMoon.step(f.world);
            t.assertTrue(!WorldEvents.bloodMoon(f.world) && f.data().moonWarning==111
                    && !WorldEvents.bloodMoon(f.server.getLevel(Level.NETHER)),"warning or dimension");
            f.time(last+18000);
            var window=f.begin();
            int previous=p.alerts;
            BloodMoon.step(f.world);
            t.assertTrue(WorldEvents.bloodMoon(f.world) && p.alerts==previous+1
                    && window.equals(WorldEvents.active(f.world,f.pos)),"parallel moon and hunt");
            reload(f);
            BloodMoon.step(f.world);
            t.assertTrue(window.equals(WorldEvents.active(f.world,f.pos)) && p.alerts==previous+1
                    && f.data().moonStart==111 && f.data().serial==window.id(),"duplicate after reload");
            f.time(last+24000);
            t.assertTrue(!WorldEvents.bloodMoon(f.world),"moon past new year");
            f.time(last+28*24000L+18000);
            BloodMoon.step(f.world);
            t.assertTrue(p.alerts==previous+2 && f.data().moonStart==139,"new year moon skipped");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_moon_sleep")
    public static void sleepingPlayersWakeAndBedKeepsRespawn(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"MoonSleeper");
             var second=new Participant(f,"MoonGuest")) {
            bed(f);
            t.assertTrue(p.startSleepInBed(f.pos).right().isPresent() && p.isSleeping(),"ordinary bed blocked");
            f.time(27*24000L+12000);
            BloodMoon.step(f.world);
            t.assertTrue(!p.isSleeping() && f.pos.equals(p.getRespawnPosition()),"sleep did not end cleanly");
            f.time(27*24000L+18000);
            var result=second.startSleepInBed(f.pos);
            t.assertTrue(result.left().orElse(null)==Player.BedSleepingProblem.OTHER_PROBLEM
                    && !second.isSleeping() && f.pos.equals(second.getRespawnPosition()),"moon denied respawn or allowed sleep");
            long now=f.world.getDayTime();
            t.assertTrue(EventHooks.onSleepFinished(f.world,28*24000L,now)==now,"multiplayer skip");
            f.time(28*24000L+18000);
            t.assertTrue(second.startSleepInBed(f.pos).right().isPresent(),"next night still blocked");
            second.stopSleepInBed(true,true);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_local_weather")
    public static void disasterUsesLocalSeasonAndShelter(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"SnowWatcher")) {
            t.assertTrue(!Incidents.start(p,Incidents.Type.BLIZZARD),"stage zero weather");
            f.unlock();
            t.assertTrue(!Incidents.start(p,Incidents.Type.HEATWAVE)
                    && !Incidents.start(p,Incidents.Type.SANDSTORM)
                    && Incidents.start(p,Incidents.Type.BLIZZARD),"cold biome events");
            t.assertTrue(EventEncounters.heat(p)==0 && !WorldEvents.start(f.world,f.pos,f.kind),"warning leaks");
            activate(f);
            reload(f);
            t.assertTrue(EventEncounters.heat(p)==-14,"outdoor storm lost on reload");
            f.block(f.pos.above(3),Blocks.STONE);
            t.assertTrue(EventEncounters.heat(p)==0,"storm penetrated roof");
            f.block(f.pos.above(3),Blocks.AIR);
            f.time(39*24000L+6000);
            WorldEvents.step(f.server);
            t.assertTrue(f.data().incident==null && EventEncounters.heat(p)==0,"out-of-season storm");
            t.assertTrue(Incidents.climate(Incidents.Type.SANDSTORM,Climate.Season.DRY,true)
                    && !Incidents.climate(Incidents.Type.SANDSTORM,Climate.Season.WET,true)
                    && !Incidents.climate(Incidents.Type.SANDSTORM,Climate.Season.DRY,false)
                    && Incidents.climate(Incidents.Type.HEATWAVE,Climate.Season.SUMMER,false)
                    && Incidents.climate(Incidents.Type.COLD_SNAP,Climate.Season.WINTER,false),"season checks");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_local_defense")
    public static void siegeRequiresHomeAndRetiresOrders(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"BedGuard")) {
            f.unlock();
            t.assertTrue(!Incidents.start(p,Incidents.Type.SIEGE),"siege without bed");
            bed(f);
            p.setRespawnPosition(Level.OVERWORLD,f.pos,0,false,false);
            t.assertTrue(Incidents.start(p,Incidents.Type.SIEGE),"valid base");
            activate(f);
            var site=f.data().incident;
            t.assertTrue(!Incursion.outside(f.world,site,f.pos),"spawn in base");
            var zombie=EntityType.ZOMBIE.create(f.world);
            zombie.moveTo(f.pos.east(2).getBottomCenter());
            zombie.setCanBreakDoors(true);
            Incursion.enlist(zombie,site);
            zombie.setTarget(p);
            t.assertTrue(zombie.getTarget()==p && !zombie.canBreakDoors()
                    && zombie.getAttributeValue(Attributes.SPAWN_REINFORCEMENTS_CHANCE)==0
                    && !EventHooks.canEntityGrief(f.world,zombie),"siege grief or budget escape");
            p.setPos(f.pos.east(40).getBottomCenter());
            Incidents.step(f.world,f.data());
            reload(f);
            t.assertTrue(f.data().deserted==f.now() && site.equals(f.data().incident),"lost abandonment timer");
            f.data().incident=new Incidents.Site(site.id(),site.type(),site.center(),site.radius(),f.now()-1,f.now());
            WorldEvents.step(f.server);
            Incursion.maintain(f.world,zombie);
            t.assertTrue(zombie.getTarget()==null && f.data().incident==null,"orders survived end");
            p.setPos(f.pos.east(1).getBottomCenter());
            t.assertTrue(Incidents.start(p,Incidents.Type.INVASION),"open night invasion");
            t.assertTrue(WorldEvents.stop(f.world) && f.data().incident==null,"operator stop");
        }
        t.succeed();
    }
}
