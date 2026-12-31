package dev.theancientsouls.events;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.events.EventTestsFixture.Participant;
import dev.theancientsouls.materials.AssemblyInputs;
import dev.theancientsouls.materials.AssemblyMenu;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.potential.AllocationRequest;
import dev.theancientsouls.potential.Potential;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EventReplayTests {
    private EventReplayTests() {}

    /** Independent producers submit to the real server queue, exactly where gameplay must serialize. */
    private static void race(EventTestsFixture f,int count,IntFunction<Runnable> dispatch) {
        var tasks=new ArrayList<CompletableFuture<Void>>();
        for(int i=0;i<count;i++) {
            var submit=dispatch.apply(i);
            tasks.add(CompletableFuture.supplyAsync(()->f.server.submit(submit))
                    .thenCompose(done->done).orTimeout(5,TimeUnit.SECONDS));
        }
        var finish=CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new));
        f.server.managedBlock(finish::isDone);
        finish.join();
    }

    private static void supply(ServerPlayer p,List<ItemStack> parts) {
        for (int i=0;i<parts.size();i++) p.getInventory().setItem(9+i,parts.get(i).copy());
    }

    private static ServerboundContainerButtonClickPacket quote(EventTestsFixture f,ServerPlayer p,List<ItemStack> parts) {
        var at=f.pos.west();
        var hit=new BlockHitResult(at.getCenter(),Direction.UP,at,false);
        f.world.getBlockState(at).useWithoutItem(f.world,p,hit);
        f.t.assertTrue(p.containerMenu instanceof AssemblyMenu,"server did not open assembly table");
        var menu=(AssemblyMenu)p.containerMenu;
        for (var item:parts) {
            int index=p.getInventory().findSlotMatchingItem(item);
            f.t.assertTrue(index>=0 && p.getInventory().countItem(item.getItem())==1,"station return "+item);
            AssemblyInputs.shift(p,index);
        }
        for (int i=0;i<parts.size();i++)
            f.t.assertTrue(ItemStack.matches(parts.get(i),menu.stationInputs().getItem(i)),"real part absent "+i);
        return new ServerboundContainerButtonClickPacket(menu.containerId,menu.confirmationRequest());
    }

    private static boolean containsOne(ServerPlayer p,ItemStack tool) {
        return p.getInventory().countItem(tool.getItem())==1 && p.getInventory().findSlotMatchingItem(tool)>=0;
    }

    private static int recover(EventTestsFixture f,ServerPlayer p) {
        int[] result={-1};
        f.server.getCommands().performPrefixedCommand(p.createCommandSourceStack()
                .withCallback((ok,value)->result[0]=value),"/remains swap 1 0");
        return result[0];
    }

    @GameTest(template="empty",batch="event_station_replay",timeoutTicks=400)
    public static void interruptedStationContendedGraveAndAllocation(GameTestHelper t) {
        var parts=List.of(Equipment.parts(Equipment.create("sword","iron")).getFirst(),new ItemStack(Items.STICK),
                Equipment.guard("iron"),new ItemStack(Items.STRING));
        var tool=EquipmentTemplate.SWORD.assemble(parts);
        try(var f=new EventTestsFixture(t,EventKind.HUNT); var other=new Participant(f,"EventSecond")) {
            f.unlock();
            var w=f.begin();
            f.block(f.pos.west(),Materials.ASSEMBLY_TABLE.get());
            GameProfile profile;
            ServerboundContainerButtonClickPacket abandoned;
            AllocationRequest old;
            PlayerState.setSouls(other,19);
            supply(other,parts);
            var otherQuote=quote(f,other,parts);
            try(var p=new Participant(f,"EventFirst")) {
                profile=p.getGameProfile();
                PlayerState.setSouls(p,41);
                supply(p,parts);
                p.getInventory().setItem(14,Potential.CRYSTAL.toStack(Potential.cost(p)+1));
                old=AllocationRequest.capture(p,3,14);
                abandoned=quote(f,p,parts);
                t.assertTrue(!old.handle(p) && Potential.spent(p)==0 && !containsOne(p,tool),"preview became a debit");
                // Disconnect without closing the table. Logout must return each physical input once.
            }
            try(var p=new Participant(f,profile)) {
                t.assertTrue(!old.handle(p) && PlayerState.souls(p)==41 && w.equals(WorldEvents.current(f.world)),
                        "old allocation survived relog or lost world window");
                var fresh=quote(f,p,parts);
                t.assertTrue(abandoned.containerId()==fresh.containerId() && !abandoned.equals(fresh),
                        "expected reused container ID with a fresh revision");
                race(f,8,i->()->{
                    if ((i&1)==0) abandoned.handle(p.connection);
                    else fresh.handle(other.connection);
                });
                t.assertTrue(!containsOne(p,tool) && !containsOne(other,tool)
                        && !((AssemblyMenu)p.containerMenu).stationInputs().isEmpty()
                        && !((AssemblyMenu)other.containerMenu).stationInputs().isEmpty(),"stale or other player's quote committed");
                race(f,12,i->()->{
                    if ((i&1)==0) fresh.handle(p.connection);
                    else otherQuote.handle(other.connection);
                });
                for(var account:List.of(p,other)) {
                    t.assertTrue(((AssemblyMenu)account.containerMenu).stationInputs().isEmpty()
                            && containsOne(account,tool),"duplicate or missing physical sword");
                    account.closeContainer();
                    for(var part:parts) t.assertTrue(account.getInventory().countItem(part.getItem())==0,"part duplicated");
                }
                int slot=Potential.slot(p);
                var claim=AllocationRequest.capture(p,3,slot);
                var paid=new ArrayList<Boolean>();
                race(f,10,i->()->paid.add(claim.handle(p)));
                t.assertTrue(paid.stream().filter(Boolean::booleanValue).count()==1
                        && p.getInventory().countItem(Potential.CRYSTAL.get())==1
                        && Potential.spent(p)==1 && Potential.permanent(p,3)==1,"concurrent allocation mismatch");
                var enemy=f.enemy();
                try {
                    t.assertTrue(enemy.hurt(p.damageSources().playerAttack(p),1000) && enemy.isDeadOrDying()
                            && f.data().claimed.contains(p.getUUID()),"event reward missing before death");
                } finally { enemy.discard(); }
                p.kill();
                p.connection.handleClientCommand(new ServerboundClientCommandPacket(
                        ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
                var next=p.connection.player;
                Participant.moveToSite(next,f);
                t.assertTrue(next!=p && next.getInventory().isEmpty() && PlayerState.souls(next)==0
                        && Potential.spent(next)==1 && !claim.handle(next),"death checkpoint");
                var ownerCodes=new ArrayList<Integer>();
                var foreignCodes=new ArrayList<Integer>();
                race(f,12,i->()->{
                    if ((i&1)==0) ownerCodes.add(recover(f,next));
                    else foreignCodes.add(recover(f,other));
                });
                t.assertTrue(ownerCodes.size()==6 && ownerCodes.stream().filter(v->v==1).count()==1
                        && ownerCodes.stream().filter(v->v==0).count()==5 && foreignCodes.size()==6
                        && foreignCodes.stream().allMatch(v->v==0),"grave contention "+ownerCodes+" / "+foreignCodes);
            }
            try(var saved=new Participant(f,profile)) {
                var supply=WorldEvents.rules().reward(f.kind);
                abandoned.handle(saved.connection);
                t.assertTrue(recover(f,saved)==0 && !old.handle(saved) && !WorldEvents.claim(saved,w.id())
                        && containsOne(saved,tool) && saved.getInventory().countItem(Potential.CRYSTAL.get())==1
                        && saved.getInventory().countItem(supply.getItem())==supply.getCount()
                        && Potential.spent(saved)==1 && Potential.permanent(saved,3)==1 && PlayerState.souls(saved)==41
                        && containsOne(other,tool) && other.getInventory().countItem(supply.getItem())==0
                        && PlayerState.souls(other)==19 && Potential.spent(other)==0 && f.data().claimed.size()==1,
                        "replay changed souls, potential, event or physical ownership");
                System.out.println("TAS_EVENT_REPLAY stale_station=8 paid_station=2/12 allocation=1/10 graves=1/6 foreign=0/6 souls=41+19");
            }
        }
        t.succeed();
    }
}
