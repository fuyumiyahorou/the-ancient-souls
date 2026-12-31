package dev.theancientsouls.events;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.commands.CommandSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventEngineTests {
    private EventEngineTests() {}

    @GameTest(template="empty",batch="event_schedule")
    public static void gracePressureWarningAndTimeout(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventSchedule")) {
            WorldEvents.step(f.server);
            long earliest=f.now()+WorldEvents.rules().grace();
            t.assertTrue(f.data().next==earliest && WorldEvents.current(f.world)==null
                    && !WorldEvents.start(f.world,f.pos,f.kind),"fresh save bypassed pressure/grace");
            f.unlock();
            WorldEvents.step(f.server);
            t.assertTrue(f.data().next==earliest && WorldEvents.current(f.world)==null,"pressure bypassed grace");
            f.time(6000);
            t.assertTrue(!WorldEvents.start(f.world,f.pos,f.kind),"day hunt");
            f.time(18000);
            t.assertTrue(!WorldEvents.start(f.world,f.pos.atY(95),f.kind),"lowland hunt");
            f.data().next=f.now();
            WorldEvents.step(f.server);
            var w=WorldEvents.current(f.world);
            var view=WorldEvents.snapshot(p);
            t.assertTrue(w!=null && w.kind()==f.kind && w.start()==f.now()+1200 && w.end()==w.start()+6000
                    && w.radius()==96 && w.contains(f.pos.east(96)) && !w.contains(f.pos.east(97))
                    && !w.contains(f.pos.east(72).north(72)) && !WorldEvents.claim(p,w.id())
                    && view.getString("kind").equals("hunt") && view.getBoolean("warning")
                    && view.getBoolean("inside") && view.getInt("seconds")==60,"wrong automatic warning "+w+" "+view);
            t.assertTrue(WorldEvents.current(f.server.getLevel(Level.NETHER))==null
                    && WorldEvents.current(f.server.getLevel(Level.END))==null,"warning leaked across dimensions");
            var active=f.activate();
            t.assertTrue(!WorldEvents.snapshot(p).getBoolean("warning") && WorldEvents.snapshot(p).getInt("seconds")==300,
                    "active countdown");
            p.setPos(f.pos.east(97).getBottomCenter());
            t.assertTrue(WorldEvents.active(f.world,p.blockPosition())==null && !WorldEvents.claim(p,w.id())
                    && !WorldEvents.snapshot(p).getBoolean("inside"),"outside circle");
            p.setPos(f.pos.getBottomCenter());
            f.data().window=new WorldEvents.Window(active.id(),f.kind,f.pos,96,f.now()-1,f.now());
            t.assertTrue(WorldEvents.active(f.world,f.pos)==null && !WorldEvents.claim(p,w.id()),"paid expired claim");
            WorldEvents.step(f.server);
            t.assertTrue(f.data().window==null && f.data().next>=f.now()+48000
                    && f.data().claimed.isEmpty() && WorldEvents.snapshot(p).isEmpty(),"timeout left effects or no cooldown");
            WorldEvents.step(f.server);
            t.assertTrue(f.data().serial==w.id() && f.data().window==null,"cooldown retriggered");
            var spawns=f.world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
            t.assertTrue(WorldEvents.start(f.world,f.pos,f.kind),"manual restart");
            spawns.set(false,f.server);
            WorldEvents.step(f.server);
            t.assertTrue(f.data().window==null && !WorldEvents.start(f.world,f.pos,f.kind),"doMobSpawning off");
        }
        t.succeed();
    }

    private static final class Receiver implements CommandSource {
        final List<Component> messages=new ArrayList<>();
        final List<Integer> codes=new ArrayList<>();
        @Override public void sendSystemMessage(Component msg) { messages.add(msg); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }

        boolean run(EventTestsFixture f,int permission,String text) {
            messages.clear();
            codes.clear();
            var source=f.server.createCommandSourceStack().withSource(this).withPermission(permission)
                    .withLevel(f.world).withPosition(f.pos.getBottomCenter())
                    .withCallback((ok,n)->codes.add(n));
            f.server.getCommands().performPrefixedCommand(source,"/tasevent "+text);
            f.t.assertTrue(!messages.isEmpty(),"no command feedback "+text);
            return codes.equals(List.of(1));
        }
    }

    @GameTest(template="empty",batch="event_admin")
    public static void permissionAndWorldSingleton(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT)) {
            var c=new Receiver();
            f.unlock();
            t.assertTrue(!c.run(f,1,"start hunt") && c.codes.isEmpty() && f.data().window==null,"permission level 1");
            t.assertTrue(!c.run(f,2,"start tide") && f.data().window==null,"wrong dimension");
            t.assertTrue(c.run(f,2,"start hunt") && f.data().window.center().equals(f.pos),"start not at source");
            var w=f.data().window;
            t.assertTrue(c.run(f,2,"status") && !c.run(f,2,"start hunt") && w.equals(f.data().window)
                    && !c.run(f,1,"stop") && w.equals(f.data().window),"overlap or unauthorized stop");
            t.assertTrue(c.run(f,2,"stop") && f.data().window==null && c.run(f,2,"start hunt")
                    && f.data().window.id()>w.id(),"restart recycled serial");
            var ledger=f.data();
            var previous=ledger.window;
            try (var second=new EventTestsFixture(t,EventKind.TIDE)) {
                second.unlock();
                second.install(ledger);
                t.assertTrue(WorldEvents.habitat(second.world,second.pos,second.kind)
                        && !WorldEvents.start(second.world,second.pos,second.kind)
                        && previous.equals(WorldEvents.current(f.world)),"nether replaced overworld event");
            }
            t.assertTrue(c.run(f,2,"stop"),"stop");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_receipts")
    public static void concurrentClaimsAndReload(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT); var a=new Participant(f,"EventOwner");
             var b=new Participant(f,"EventAlly")) {
            f.unlock();
            var w=f.begin();
            a.setGameMode(GameType.CREATIVE);
            t.assertTrue(!WorldEvents.claim(a,w.id()),"creative");
            a.setGameMode(GameType.SPECTATOR);
            t.assertTrue(!WorldEvents.claim(a,w.id()),"spectator");
            a.setGameMode(GameType.SURVIVAL);
            var loot=f.world.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
            loot.set(false,f.server);
            t.assertTrue(!WorldEvents.claim(a,w.id()) && f.data().claimed.isEmpty(),"false doMobLoot wrote receipt");
            loot.set(true,f.server);
            t.assertTrue(!WorldEvents.claim(a,w.id()+1),"future claim");
            // Network requests can race to enqueue, but their authority is the normal server executor.
            var pending=new ArrayList<CompletableFuture<Boolean>>();
            for (int i=0;i<12;i++) {
                var owner=(i&1)==0 ? a : b;
                pending.add(CompletableFuture.supplyAsync(()->f.server.submit(()->WorldEvents.claim(owner,w.id())))
                        .thenCompose(result->result).orTimeout(5,TimeUnit.SECONDS));
            }
            var completed=CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new));
            f.server.managedBlock(completed::isDone);
            completed.join();
            t.assertTrue(pending.stream().filter(CompletableFuture::join).count()==2
                    && f.data().claimed.equals(java.util.Set.of(a.getUUID(),b.getUUID())),"duplicate receipts");
            var nbt=f.data().save(new CompoundTag(),f.world.registryAccess());
            var loaded=EventData.load(nbt.copy(),f.world.registryAccess());
            f.install(loaded);
            t.assertTrue(w.equals(WorldEvents.current(f.world)) && !WorldEvents.claim(a,w.id()) && !WorldEvents.claim(b,w.id())
                    && loaded.claimed.size()==2,"saved claims replayed");
            var duplicate=nbt.copy();
            var receipts=duplicate.getCompound("Window").getList("Claimed",Tag.TAG_INT_ARRAY);
            receipts.add(receipts.getFirst().copy());
            var wrong=nbt.copy();
            wrong.getCompound("Window").putString("Dimension","minecraft:the_nether");
            for (var malformed:List.of(duplicate,wrong)) {
                var recovered=EventData.load(malformed,f.world.registryAccess());
                t.assertTrue(recovered.window==null && recovered.serial>=w.id() && recovered.claimed.isEmpty(),
                        "malformed receipts reopened");
            }
            nbt.putInt("Version",200);
            nbt.putUUID("Future",UUID.randomUUID());
            f.install(EventData.load(nbt,f.world.registryAccess()));
            WorldEvents.step(f.server);
            t.assertTrue(f.data().readOnly() && !WorldEvents.start(f.world,f.pos,f.kind)
                    && f.data().save(new CompoundTag(),f.world.registryAccess()).equals(nbt),"future data overwritten");
        }
        t.succeed();
    }
}
