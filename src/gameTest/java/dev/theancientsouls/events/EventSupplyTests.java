package dev.theancientsouls.events;

import dev.theancientsouls.events.EventTestsFixture.Participant;
import dev.theancientsouls.expedition.ExpeditionItems;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.potential.Potential;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LocalMobCapCalculator;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventSupplyTests {
    @GameTest(template="empty",batch="event_stage_alert")
    public static void onePersonalAlertPerWindow(GameTestHelper t) {
        for (var kind: EventKind.values()) {
            try(var f=new EventTestsFixture(t,kind); var p=new Participant(f,"EventAlert")) {
                f.unlock();
                int start=p.alerts;
                var sound=switch(kind) {
                    case HUNT -> SoundEvents.WOLF_HOWL;
                    case TIDE -> SoundEvents.BLAZE_AMBIENT;
                    case DRIFT -> SoundEvents.ENDERMAN_AMBIENT;
                };
                t.assertTrue(WorldEvents.start(f.world,f.pos,kind) && p.alerts==start+1 && p.lastAlert==sound,
                        "missing personal sound "+kind);
                p.setPos(f.pos.east(WorldEvents.rules().radius()+2).getBottomCenter());
                WorldEvents.step(f.server);
                Participant.moveToSite(p,f);
                WorldEvents.step(f.server);
                f.activate();
                WorldEvents.step(f.server);
                t.assertTrue(p.alerts==start+1 && WorldEvents.stop(f.world),"repeated warning "+kind);
                t.assertTrue(WorldEvents.start(f.world,f.pos,kind) && p.alerts==start+2,
                        "second event silent "+kind);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_supply")
    public static void tieredAndLegacy(GameTestHelper t) {
        var rules=WorldEvents.rules();
        t.assertTrue(rules.reward(EventKind.HUNT).is(ExpeditionItems.ECHO_SHARD.get())
                && rules.reward(EventKind.TIDE).is(Materials.FROST_FLUX.get())
                && rules.reward(EventKind.DRIFT).is(Potential.CRYSTAL.get()),"wrong stage supplies");
        for (var k:EventKind.values()) t.assertTrue(rules.reward(k).getCount()==(k==EventKind.TIDE?2:1),"default amount "+k);
        var previous=EventRules.decode("""
                {"rewards":{"tide":{"item":"the_ancient_souls:ember_steel_ingot","count":1}}}
                """,rules);
        t.assertTrue(EventRules.decode(previous.encode(),rules).reward(EventKind.TIDE).is(Materials.EMBER_STEEL_INGOT.get()),
                "legacy tide override lost");
        try {
            EventRules.decode("""
                    {"rewards":{"hunt":{"item":"the_ancient_souls:potential_crystal"}}}
                    """,rules);
            t.fail("advanced award on a low stage");
        } catch(IllegalArgumentException expected) {
            t.assertTrue(expected.getMessage().contains("above stage"),"stage gate was not checked");
        }
        var old=EventRules.decode("""
                {"rewards":{"hunt":{"item":"minecraft:leather","count":2},
                            "tide":{"item":"minecraft:magma_cream","count":2},
                            "drift":{"item":"minecraft:chorus_fruit","count":2}}}
                """,rules);
        t.assertTrue(EventRules.decode(old.encode(),rules).equals(old),"legacy award overrides");
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventLegacy")) {
            f.unlock();
            var w=f.begin();
            t.assertTrue(WorldEvents.claim(p,w.id()),"claim");
            f.data().defer(p.getUUID(),w.id(),old.rewards().get(f.kind));
            var access=f.world.registryAccess();
            f.install(EventData.load(f.data().save(new CompoundTag(),access),access));
            t.assertTrue(EventBounty.flush(p) && !EventBounty.flush(p)
                    && p.getInventory().countItem(Items.LEATHER)==2
                    && p.getInventory().countItem(ExpeditionItems.ECHO_SHARD.get())==0
                    && !WorldEvents.claim(p,w.id()),"replayed or repriced a 0.41 receipt");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_surface_budget")
    public static void exhaustedBudgetAndCamp(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventSurface")) {
            f.unlock();
            var w=f.begin();
            var state=NaturalSpawner.createState(0,List.of(),(key,receiver)->{},
                    new LocalMobCapCalculator(f.world.getChunkSource().chunkMap));
            f.data().window=new WorldEvents.Window(w.id(),w.kind(),w.center(),w.radius(),f.now()-1,w.end());
            var before=SurfaceHunt.stats();
            SurfaceHunt.pulse(f.world,state);
            var now=SurfaceHunt.stats();
            t.assertTrue(now.pulses()==before.pulses()+1 && now.columns()>before.columns()
                    && now.budget()==before.budget() && now.added()==before.added(),"empty natural budget "+now);
            f.block(f.pos.east(),Blocks.CAMPFIRE);
            SurfaceHunt.pulse(f.world,state);
            t.assertTrue(SurfaceHunt.stats().equals(now),"camp did not block surface pulse");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_receipt_tier")
    public static void forgedCurrentTier(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventForgery")) {
            f.unlock();
            var w=f.begin();
            t.assertTrue(WorldEvents.claim(p,w.id()),"claim");
            f.data().defer(p.getUUID(),w.id(),WorldEvents.rules().rewards().get(f.kind));
            var registry=f.world.registryAccess();
            var saved=f.data().save(new CompoundTag(),registry);
            var live=saved.getList("Pending",Tag.TAG_COMPOUND).getCompound(0);
            t.assertTrue(live.getString("Kind").equals("hunt"),"missing receipt kind");
            for (String kind:List.of("hunt","drift","","unknown")) {
                var copy=saved.copy();
                var ticket=copy.getList("Pending",Tag.TAG_COMPOUND).getCompound(0);
                if (kind.isEmpty()) ticket.remove("Kind"); else ticket.putString("Kind",kind);
                ticket.putString("Item",MOD_ID+":potential_crystal");
                ticket.putInt("Count",8);
                f.install(EventData.load(copy,registry));
                t.assertTrue(f.data().pending(p.getUUID())==0 && !EventBounty.flush(p)
                        && !WorldEvents.claim(p,w.id()) && p.getInventory().countItem(Potential.CRYSTAL.get())==0,
                        "forged current ticket accepted "+kind);
            }
            live.remove("Kind");
            live.putString("Item","minecraft:leather");
            live.putInt("Count",2);
            f.install(EventData.load(saved,registry));
            t.assertTrue(f.data().save(new CompoundTag(),registry).getList("Pending",Tag.TAG_COMPOUND)
                    .getCompound(0).getString("Kind").equals("hunt") && EventBounty.flush(p)
                    && p.getInventory().countItem(Items.LEATHER)==2 && !EventBounty.flush(p),
                    "0.41 current receipt not restored");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_receipt_history")
    public static void historicalDriftAndLegacy(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventHistory")) {
            f.unlock();
            f.data().serial=4;
            var current=f.begin();
            var registry=f.world.registryAccess();
            var saved=f.data().save(new CompoundTag(),registry);
            var tickets=new net.minecraft.nbt.ListTag();
            for (int id=1;id<=4;id++) {
                var ticket=new CompoundTag();
                ticket.putUUID("Owner",p.getUUID());
                ticket.putLong("Id",id);
                if (id==2) ticket.putString("Kind","drift");
                if (id==4) ticket.putString("Kind","hunt");
                ticket.putString("Item",id==1 ? "minecraft:leather" : MOD_ID+":potential_crystal");
                ticket.putInt("Count",id==1 ? 2 : 1);
                tickets.add(ticket);
            }
            saved.put("Pending",tickets);
            f.install(EventData.load(saved,registry));
            f.install(EventData.load(f.data().save(new CompoundTag(),registry),registry));
            t.assertTrue(f.data().pending(p.getUUID())==2 && EventBounty.flush(p) && EventBounty.flush(p)
                    && !EventBounty.flush(p) && p.getInventory().countItem(Items.LEATHER)==2
                    && p.getInventory().countItem(Potential.CRYSTAL.get())==1 && WorldEvents.claim(p,current.id()),
                    "historical tickets repriced or conflicting with later hunt");
        }
        t.succeed();
    }
}
