package dev.theancientsouls.events;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import com.mojang.authlib.GameProfile;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventDeliveryTests {
    private EventDeliveryTests() {}

    private static void fill(Participant p) {
        for(int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Items.COBBLESTONE,64));
    }

    private static void kill(EventTestsFixture f,Participant p) {
        var mob=f.enemy();
        try {
            f.t.assertTrue(mob.hurt(p.damageSources().playerAttack(p),1000) && mob.isDeadOrDying(),"event kill");
        } finally { mob.discard(); }
    }

    private static void roundTrip(EventTestsFixture f) {
        var access=f.world.registryAccess();
        f.install(EventData.load(f.data().save(new CompoundTag(),access),access));
    }

    @GameTest(template="empty",batch="event_private_hopper")
    public static void hopperCannotInterceptDeferredReward(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventHopper");
            var other=new Participant(f,"EventNeighbor")) {
            f.unlock();
            f.begin();
            fill(p);
            var expected=WorldEvents.rules().reward(f.kind);
            var cart=EntityType.HOPPER_MINECART.create(f.world);
            cart.setPos(p.position());
            t.assertTrue(f.world.addFreshEntity(cart),"hopper cart");
            try {
                // Positive control at precisely the old private-drop position. Owner locks do not block hoppers.
                var point=f.pos.getCenter().add(0,.7,0);
                var control=new ItemEntity(f.world,point.x,point.y,point.z,new ItemStack(Items.APPLE));
                control.setTarget(p.getUUID());
                control.setNoGravity(true);
                control.setInvulnerable(true);
                t.assertTrue(f.world.addFreshEntity(control) && cart.suckInItems() && cart.countItem(Items.APPLE)==1,
                        "hopper could not collect owner-locked control");
                cart.clearContent();
                kill(f,p);
                kill(f,p);
                for(int i=0;i<5;i++) cart.suckInItems();
                t.assertTrue(cart.countItem(expected.getItem())==0 && f.data().pending(p.getUUID())==1
                        && f.data().pending(other.getUUID())==0 && !EventBounty.flush(other)
                        && other.getInventory().countItem(expected.getItem())==0
                        && f.world.getEntitiesOfClass(ItemEntity.class,new AABB(f.pos).inflate(5),
                            e->e.getItem().is(expected.getItem())).isEmpty(),"hopper or bystander acquired event supply");
                int occupied=expected.getMaxStackSize()-expected.getCount()+1;
                p.getInventory().setItem(15,expected.copyWithCount(occupied));
                t.assertTrue(!EventBounty.flush(p) && f.data().pending(p.getUUID())==1
                        && p.getInventory().getItem(15).getCount()==occupied,"partial delivery");
                p.getInventory().getItem(15).shrink(1);
                t.assertTrue(EventBounty.flush(p) && !EventBounty.flush(p)
                        && p.getInventory().getItem(15).getCount()==expected.getMaxStackSize()
                        && f.data().pending(p.getUUID())==0,"merge or repeated delivery");
            } finally { cart.discard(); }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_delivery_rejoin")
    public static void twoWindowsRelogAndLootPause(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT)) {
            f.unlock();
            var first=f.begin();
            var expected=WorldEvents.rules().reward(f.kind);
            GameProfile profile;
            try(var p=new Participant(f,"EventReceipts")) {
                profile=p.getGameProfile();
                fill(p);
                kill(f,p);
                t.assertTrue(WorldEvents.stop(f.world) && f.data().pending(p.getUUID())==1,"stop lost ticket");
                var second=f.begin();
                kill(f,p);
                t.assertTrue(second.id()>first.id() && f.data().pending(p.getUUID())==2,"second event overwrote ticket");
            }
            roundTrip(f);
            var loot=f.world.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
            loot.set(false,f.server);
            try(var p=new Participant(f,profile); var guest=new Participant(f,"EventNoLoot")) {
                t.assertTrue(f.data().pending(p.getUUID())==2 && f.data().claimed.contains(p.getUUID()),"relog lost receipt");
                p.getInventory().setItem(17,ItemStack.EMPTY);
                WorldEvents.step(f.server);
                kill(f,guest);
                t.assertTrue(!EventBounty.flush(p) && f.data().pending(p.getUUID())==2
                        && p.getInventory().countItem(expected.getItem())==0 && f.data().pending(guest.getUUID())==0
                        && !f.data().claimed.contains(guest.getUUID()) && guest.getInventory().countItem(expected.getItem())==0,
                        "doMobLoot=false spent or created a ticket");
                loot.set(true,f.server);
                WorldEvents.step(f.server);
                t.assertTrue(p.getInventory().countItem(expected.getItem())==expected.getCount()
                        && f.data().pending(p.getUUID())==1,"step did not issue exactly one reward");
            }
            roundTrip(f);
            try(var p=new Participant(f,profile)) {
                WorldEvents.step(f.server);
                WorldEvents.step(f.server);
                kill(f,p);
                t.assertTrue(p.getInventory().countItem(expected.getItem())==2*expected.getCount()
                        && f.data().pending(p.getUUID())==0 && !EventBounty.flush(p),"stale/repeated receipt");
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_delivery_nbt")
    public static void malformedOrDuplicatedTicketIsNotMoney(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"EventTickets")) {
            f.unlock();
            var w=f.begin();
            fill(p);
            kill(f,p);
            var registry=f.world.registryAccess();
            var data=f.data().save(new CompoundTag(),registry);
            var tickets=data.getList("Pending",Tag.TAG_COMPOUND);
            t.assertTrue(tickets.size()==1,"missing serialized ticket");
            var ticket=tickets.getCompound(0);
            var foreign=UUID.randomUUID();
            for(String field:List.of("Owner","Item","Count","Id","missing","duplicate")) {
                var tag=ticket.copy();
                switch(field) {
                    case "Owner" -> tag.putUUID("Owner",foreign);
                    case "Item" -> tag.putString("Item","minecraft:diamond");
                    case "Count" -> tag.putInt("Count",Integer.MAX_VALUE);
                    case "Id" -> tag.putLong("Id",w.id()+1);
                    case "missing" -> tag.remove("Owner");
                }
                // Try malformed records first so duplicate rejection cannot mask a bad field.
                if (field.equals("duplicate")) tickets.add(tag);
                else tickets.add(0,tag);
            }
            f.install(EventData.load(data,registry));
            p.getInventory().setItem(17,ItemStack.EMPTY);
            var reward=WorldEvents.rules().reward(f.kind);
            t.assertTrue(f.data().pending(p.getUUID())==1 && f.data().pending(foreign)==0
                    && EventBounty.flush(p) && !EventBounty.flush(p) && p.getInventory().countItem(Items.DIAMOND)==0
                    && p.getInventory().countItem(reward.getItem())==reward.getCount(),"invalid receipt credited");
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_delivery_rollback")
    public static void paidPlayerRejectsRolledBackWorld(GameTestHelper t) {
        try(var f=new EventTestsFixture(t,EventKind.HUNT)) {
            f.unlock();
            var old=f.begin();
            var registry=f.world.registryAccess();
            var unclaimed=f.data().save(new CompoundTag(),registry);
            var reward=WorldEvents.rules().reward(f.kind);
            CompoundTag unpaid;
            GameProfile profile;
            try(var p=new Participant(f,"DeliveryHistory")) {
                profile=p.getGameProfile();
                fill(p);
                kill(f,p);
                unpaid=f.data().save(new CompoundTag(),registry);
                WorldEvents.stop(f.world);
                var next=f.begin();
                p.getInventory().setItem(10,ItemStack.EMPTY);
                kill(f,p);
                t.assertTrue(EventBounty.received(p,next.id()) && !EventBounty.received(p,old.id())
                        && EventBounty.flush(p) && EventBounty.received(p,old.id())
                        && p.getInventory().countItem(reward.getItem())==2*reward.getCount(),"older ticket lost after new payment");
            }
            try(var p=new Participant(f,profile)) {
                f.install(EventData.load(unpaid,registry));
                t.assertTrue(f.data().pending(p.getUUID())==1 && !EventBounty.flush(p)
                        && f.data().pending(p.getUUID())==0,"stale unpaid snapshot was reissued");
                f.install(EventData.load(unclaimed,registry));
                t.assertTrue(!f.data().claimed.contains(p.getUUID()) && !WorldEvents.claim(p,old.id()),
                        "older world accepted already paid identity");
                kill(f,p);
                t.assertTrue(p.getInventory().countItem(reward.getItem())==2*reward.getCount()
                        && f.data().pending(p.getUUID())==0,"world rollback duplicated supplies");
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_delivery_reload",timeoutTicks=500)
    public static void changedRewardDisabledThenWithdrawn(GameTestHelper t) throws IOException {
        var server=t.getLevel().getServer();
        t.assertTrue(server instanceof GameTestServer,"isolated test server only");
        var repo=server.getPackRepository();
        var old=List.copyOf(repo.getSelectedIds());
        var baseline=WorldEvents.rules();
        var root=Files.createTempDirectory(Files.createDirectories(server.getWorldPath(LevelResource.DATAPACK_DIR)),"tas_deliver_");
        var path=root.resolve("data").resolve(MOD_ID).resolve("events/defaults.json");
        var meta=root.resolve("pack.mcmeta");
        var packs=new ArrayList<>(old);
        packs.add("file/"+root.getFileName());
        try(var f=new EventTestsFixture(t,EventKind.HUNT)) {
            f.unlock();
            GameProfile deferred;
            try {
                Files.createDirectories(path.getParent());
                Files.writeString(meta,"""
                    {"pack":{"pack_format":48,"description":"deferred event payout test"}}
                    """);
                Files.writeString(path,"""
                    {"rewards":{"hunt":{"item":"minecraft:rabbit_hide","count":3}}}
                    """);
                repo.reload();
                server.reloadResources(packs).join();
                f.begin();
                GameProfile early;
                try(var a=new Participant(f,"EventDisabled"); var b=new Participant(f,"EventWithdraw")) {
                    early=a.getGameProfile();
                    deferred=b.getGameProfile();
                    fill(a);
                    fill(b);
                    kill(f,a);
                    kill(f,b);
                    t.assertTrue(f.data().pending(a.getUUID())==1 && f.data().pending(b.getUUID())==1,"missing tickets");
                }
                Files.writeString(path,"""
                    {"enabled":false,"rewards":{"hunt":{"item":"minecraft:blaze_powder","count":7}}}
                    """);
                server.reloadResources(packs).join();
                roundTrip(f);
                t.assertTrue(!WorldEvents.rules().enabled() && WorldEvents.current(f.world)==null,"disable rejected");
                try(var p=new Participant(f,early)) {
                    p.getInventory().setItem(10,ItemStack.EMPTY);
                    WorldEvents.step(server);
                    t.assertTrue(p.getInventory().countItem(Items.RABBIT_HIDE)==3 && !EventBounty.flush(p)
                            && f.data().pending(deferred.getId())==1,"stop repriced or canceled earned reward");
                }
            } finally {
                server.reloadResources(old).join();
                Files.deleteIfExists(path);
                Files.deleteIfExists(meta);
                for(var dir=path.getParent();dir!=null && dir.startsWith(root);dir=dir.getParent()) Files.deleteIfExists(dir);
                repo.reload();
            }
            roundTrip(f);
            try(var p=new Participant(f,deferred)) {
                p.getInventory().setItem(10,ItemStack.EMPTY);
                WorldEvents.step(server);
                t.assertTrue(WorldEvents.rules().equals(baseline) && p.getInventory().countItem(Items.RABBIT_HIDE)==3
                        && !EventBounty.flush(p) && f.data().pending(p.getUUID())==0,"withdrawal repriced or duplicated payment");
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="event_one_tick_pause")
    public static void oneTickSpawnDisableRetiresWindow(GameTestHelper t) {
        var server=t.getLevel().getServer();
        t.startSequence().thenWaitUntil(()->{
            int tick=server.getTickCount()%20;
            t.assertTrue(tick>=2 && tick<=16,"synchronize between scheduler checks");
        }).thenExecute(()->{
            var f=new EventTestsFixture(t,EventKind.HUNT);
            boolean waiting=false;
            try {
                f.unlock();
                var old=f.begin();
                var spawn=f.world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
                spawn.set(false,server);
                t.runAfterDelay(1,()->{
                    try(f) {
                        spawn.set(true,server);
                        t.assertTrue(f.data().window==null && WorldEvents.current(f.world)==null
                                && WorldEvents.start(f.world,f.pos,f.kind) && f.data().window.id()>old.id(),
                                "brief disabled state revived old window");
                    }
                    t.succeed();
                });
                waiting=true;
            } finally { if (!waiting) f.close(); }
        });
    }
}
