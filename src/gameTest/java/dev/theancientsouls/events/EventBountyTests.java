package dev.theancientsouls.events;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import dev.theancientsouls.potential.AllocationRequest;
import dev.theancientsouls.potential.Potential;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventBountyTests {
    private EventBountyTests() {}
    private static final String BATCH="event_bounty";

    private static int rewardCount(ServerPlayer p) {
        return p.getInventory().countItem(WorldEvents.rules().reward(EventKind.HUNT).getItem());
    }

    private static void hit(GameTestHelper t,ServerPlayer p,Mob mob,boolean fatal) {
        mob.invulnerableTime=0;
        float before=mob.getHealth();
        t.assertTrue(mob.hurt(p.damageSources().playerAttack(p),fatal ? 500 : 3)
                && mob.getHealth()<before && mob.isDeadOrDying()==fatal,"hit by "+p.getGameProfile().getName());
    }

    @GameTest(template="empty",batch=BATCH)
    public static void contributionDisconnectAndLifeBoundary(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var closer=new Participant(f,"EventCloser");
            var witness=new Participant(f,"EventWitness")) {
            f.unlock();
            var w=f.begin();
            GameProfile profile;
            var first=f.enemy();
            try(var owner=new Participant(f,"EventRejoin")) {
                profile=owner.getGameProfile();
                PlayerState.setSouls(owner,37);
                owner.getInventory().setItem(14,Potential.CRYSTAL.toStack(Potential.cost(owner)));
                t.assertTrue(AllocationRequest.capture(owner,2,14).handle(owner),"could not allocate");
                hit(t,owner,first,false);
                owner.disconnect();
                t.assertTrue(!WorldEvents.claim(owner,w.id()),"disconnected owner could claim");
            }
            var save=f.data().save(new CompoundTag(),f.world.registryAccess());
            f.install(EventData.load(save,f.world.registryAccess()));
            int amount=WorldEvents.rules().reward(f.kind).getCount();
            try(var owner=new Participant(f,profile)) {
                t.assertTrue(Potential.spent(owner)==1 && PlayerState.souls(owner)==37,"login reset progress");
                hit(t,closer,first,true);
                first.discard();
                t.assertTrue(rewardCount(owner)==amount && rewardCount(closer)==amount && rewardCount(witness)==0
                        && f.data().claimed.equals(Set.of(owner.getUUID(),closer.getUUID())),"split or bystander payout");
                owner.kill();
                owner.connection.handleClientCommand(new ServerboundClientCommandPacket(
                        ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                var next=owner.connection.player;
                Participant.moveToSite(next,f);
                t.assertTrue(next!=owner && rewardCount(next)==0 && !WorldEvents.claim(next,w.id())
                        && !WorldEvents.claim(owner,w.id()) && Potential.spent(next)==1,"claim reset by death");
                for (int i=0;i<2;i++) f.server.getCommands().performPrefixedCommand(next.createCommandSourceStack(),"remains swap 1 0");
                t.assertTrue(rewardCount(next)==amount && PlayerState.souls(next)==37 && Potential.spent(next)==1,
                        "replayed recovery lost or duplicated rewards");
                var again=f.enemy();
                hit(t,closer,again,false);
                hit(t,next,again,true);
                again.discard();
                t.assertTrue(rewardCount(next)==amount && rewardCount(closer)==amount,"second kill paid twice");
            }
            try(var owner=new Participant(f,profile)) {
                t.assertTrue(!WorldEvents.claim(owner,w.id()) && rewardCount(owner)==amount
                        && PlayerState.souls(owner)==37 && Potential.spent(owner)==1,"reconnect duplicated payout");
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void withdrawalLootRuleAndPriorWindow(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var owner=new Participant(f,"EventGuest");
            var guest=new Participant(f,"EventAway")) {
            f.unlock();
            var first=f.begin();
            var loot=f.world.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
            var denied=f.enemy();
            hit(t,guest,denied,false);
            loot.set(false,f.server);
            hit(t,owner,denied,true);
            denied.discard();
            t.assertTrue(f.data().claimed.isEmpty() && rewardCount(owner)==0 && rewardCount(guest)==0,"doMobLoot=false paid");
            loot.set(true,f.server);
            var old=f.enemy();
            hit(t,owner,old,false);
            WorldEvents.stop(f.world);
            var next=f.begin();
            hit(t,owner,old,true);
            old.discard();
            t.assertTrue(f.data().claimed.isEmpty() && next.id()>first.id() && !WorldEvents.claim(owner,first.id()),
                    "old encounter paid after restart");
            var enemy=f.enemy();
            hit(t,guest,enemy,false);
            guest.teleportTo(f.server.getLevel(Level.NETHER),8,216,8,0,0);
            guest.hasChangedDimension();
            t.assertTrue(WorldEvents.snapshot(guest).isEmpty() && !WorldEvents.claim(guest,next.id()),
                    "cross-dimensional event effect");
            hit(t,owner,enemy,true);
            enemy.discard();
            t.assertTrue(rewardCount(guest)==0 && f.data().claimed.equals(Set.of(owner.getUUID())),"absent partner paid");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void fullInventoryPrivateDrop(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventPack");
            var other=new Participant(f,"EventOther")) {
            f.unlock();
            f.begin();
            for (int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Items.COBBLESTONE,64));
            var mob=f.enemy();
            hit(t,p,mob,true);
            mob.discard();
            var expected=WorldEvents.rules().reward(f.kind);
            var drops=f.world.getEntitiesOfClass(ItemEntity.class,new AABB(f.pos).inflate(4),
                    e->p.getUUID().equals(e.getTarget()) && ItemStack.matches(e.getItem(),expected));
            t.assertTrue(drops.isEmpty() && f.data().claimed.equals(Set.of(p.getUUID())) && rewardCount(p)==0
                    && f.data().pending(p.getUUID())==1,"full pack exposed reward to hopper or lost receipt");
            WorldEvents.step(f.server);
            t.assertTrue(rewardCount(other)==0 && f.data().pending(p.getUUID())==1,"stolen or premature reward");
            p.getInventory().setItem(10,ItemStack.EMPTY);
            WorldEvents.step(f.server);
            WorldEvents.step(f.server);
            t.assertTrue(f.data().pending(p.getUUID())==0 && rewardCount(p)==expected.getCount()
                    && rewardCount(other)==0,"owner pickup");
        }
        t.succeed();
    }
}
