package dev.theancientsouls.events;

import dev.theancientsouls.adventure.AdventureSync;
import dev.theancientsouls.events.EventBounty.Status;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AdventureEventTests {
    private AdventureEventTests() {}

    @GameTest(template="empty",batch="adventure_circle")
    public static void warningDoesNotLocateRemotePlayers(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT); var owner=new Participant(f,"CampA");
             var far=new Participant(f,"CampB")) {
            f.unlock();
            far.setPos(f.pos.east(220).getBottomCenter());
            t.assertTrue(WorldEvents.start(f.world,f.pos,f.kind),"event warning");
            var seen=WorldEvents.snapshot(owner);
            var unseen=WorldEvents.snapshot(far);
            t.assertTrue(seen.getBoolean("warning") && seen.getInt("radius")==f.data().window.radius()
                    && seen.getInt("centerX")==f.pos.getX() && seen.getInt("centerZ")==f.pos.getZ()
                    && !unseen.contains("radius") && !unseen.contains("centerX") && !unseen.contains("centerZ"),
                    "coordinate privacy in warning");
            f.activate();
            owner.setPos(far.position());
            t.assertTrue(WorldEvents.snapshot(owner).contains("radius") && !WorldEvents.snapshot(far).contains("radius"),
                    "witness must be personal");
            t.assertTrue(WorldEvents.stop(f.world) && WorldEvents.snapshot(owner).isEmpty(),"stale circle");
            t.assertTrue(WorldEvents.start(f.world,f.pos,f.kind) && !WorldEvents.snapshot(owner).contains("radius"),
                    "reused witness from previous window");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="adventure_rewards")
    public static void ownerHitRangeQueueReloadAndDeposit(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventPanel");
             var other=new Participant(f,"EventOther")) {
            f.unlock();
            f.begin();
            for (int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Items.STONE,64));
            var mob=f.enemy();
            t.assertTrue(mob.hurt(p.damageSources().playerAttack(p),3)
                    && AdventureSync.local(p).rewards().status()==Status.QUALIFIED
                    && AdventureSync.local(other).rewards().status()==Status.NONE,"unearned or missing eligibility");
            p.setPos(f.pos.west(70).getBottomCenter());
            t.assertTrue(AdventureSync.local(p).rewards().status()==Status.HIT,"64 block eligibility");
            Participant.moveToSite(p,f);
            mob.invulnerableTime=0;
            t.assertTrue(mob.hurt(p.damageSources().playerAttack(p),500) && mob.isDeadOrDying(),"kill event mob");
            var queue=AdventureSync.local(p).rewards();
            t.assertTrue(queue.status()==Status.QUEUED && queue.pending().size()==1
                    && queue.pending().getFirst().equals(queue.offer())
                    && AdventureSync.local(other).rewards().pending().isEmpty(),"receipt leaked or reward changed");
            f.install(EventData.load(f.data().save(new CompoundTag(),f.world.registryAccess()),f.world.registryAccess()));
            t.assertTrue(queue.equals(AdventureSync.local(p).rewards()),"preview changed on reload");
            p.getInventory().setItem(14,ItemStack.EMPTY);
            var loot=f.world.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
            loot.set(false,f.server);
            t.assertTrue(!EventBounty.flush(p) && !AdventureSync.local(p).rewards().loot(),"loot pause ignored");
            loot.set(true,f.server);
            t.assertTrue(EventBounty.flush(p) && !EventBounty.flush(p)
                    && AdventureSync.local(p).rewards().status()==Status.PAID
                    && AdventureSync.local(p).rewards().pending().isEmpty()
                    && ItemStack.matches(p.getInventory().getItem(14),WorldEvents.rules().reward(f.kind)),
                    "incorrect displayed payment");
        }
        t.succeed();
    }
}
