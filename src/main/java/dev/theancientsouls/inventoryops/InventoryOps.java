package dev.theancientsouls.inventoryops;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.accessories.AccessoriesMenu;
import dev.theancientsouls.core.StateSync;
import java.util.*;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.inventoryops.InventoryGrid.Action;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;

/** Authoritative edits on the server thread. The client sends only menu state and ordered slot inputs. */
public final class InventoryOps {
    private InventoryOps() {}
    private static final Map<ServerPlayer,Budget> budgets=new WeakHashMap<>();
    static final int STALE=Integer.MIN_VALUE;
    static final int MAX_INPUTS=54;
    private static final Action[] ACTIONS=Action.values();
    // Updated only on the receiving client. No client classes in server payload registration.
    static Receipt last;
    record Receipt(int sequence,int result,int stacks) implements CustomPacketPayload {
        static final Type<Receipt> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"inventory_receipt"));
        @Override public Type<Receipt> type() { return TYPE; }
    }
    record Request(int menu,int state,int revision,List<Integer> slots,int operation,int sequence) implements CustomPacketPayload {
        Request { slots=List.copyOf(slots); }
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"inventory_operation"));
        @Override public Type<Request> type() { return TYPE; }
        Receipt rejected() { return new Receipt(sequence,STALE,0); }
    }
    private static final class Budget {
        int tick,used;
        boolean allow(int time) {
            if (tick!=time) { tick=time; used=0; }
            return ++used<=8;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var channel=event.registrar("2");
        channel.playToServer(Request.TYPE,StreamCodec.composite(
                VAR_INT,Request::menu,VAR_INT,Request::state,VAR_INT,Request::revision,
                VAR_INT.apply(ByteBufCodecs.list(MAX_INPUTS)),Request::slots,
                VAR_INT,Request::operation,VAR_INT,Request::sequence,Request::new),(request,ctx)->{
            if (!(ctx.player() instanceof ServerPlayer p) || p.connection!=ctx.listener() || !StateSync.current(ctx)) return;
            var server=p.serverLevel().getServer();
            if (!server.isSameThread() || server.getPlayerList().getPlayer(p.getUUID())!=p || p.isChangingDimension()
                    || p.hasDisconnected() || !budgets.computeIfAbsent(p,k->new Budget()).allow(server.getTickCount())) return;
            // All slot updates, including the changed rack quote, precede this acknowledgement.
            ctx.reply(perform(p,request));
        });
        channel.playToClient(Receipt.TYPE,StreamCodec.composite(
                VAR_INT,Receipt::sequence,VAR_INT,Receipt::result,VAR_INT,Receipt::stacks,Receipt::new),(reply,ctx)->{
            if (StateSync.current(ctx)) last=reply;
        });
    }

    static int revision(AbstractContainerMenu menu) {
        return menu instanceof AccessoriesMenu pack?pack.quickRevision():0;
    }

    static Receipt perform(ServerPlayer p,Request request) {
        var menu=p.containerMenu;
        if (!p.isAlive() || p.isRemoved() || p.isSpectator() || p.isSleeping() || p.isUsingItem()
                || menu.containerId!=request.menu || !menu.getCarried().isEmpty() || !menu.stillValid(p)
                || request.slots.isEmpty() || request.slots.size()>MAX_INPUTS
                || request.operation<0 || request.operation>=ACTIONS.length) return request.rejected();
        var action=ACTIONS[request.operation];
        if (request.slots.size()>1 && action!=Action.SWEEP && !action.wheel()) return request.rejected();
        // A second player or a hopper may have edited a shared chest since its last broadcast.
        menu.broadcastChanges();
        if (menu.getStateId()!=request.state || revision(menu)!=request.revision) {
            menu.broadcastFullState();
            return request.rejected();
        }
        var layout=InventoryGrid.of(menu,p);
        if (layout==null) return request.rejected();
        // Reject a malformed batch before touching either region. A stroke stays on one side
        // and visits each slot once. Wheel notches all refer to the same hovered stack.
        var inputs=new ArrayList<Slot>(request.slots.size());
        for (int index:request.slots) {
            if (index<0 || index>=menu.slots.size()) return request.rejected();
            var slot=menu.getSlot(index);
            if (!inputs.isEmpty() && action.wheel()) {
                if (slot!=inputs.getFirst()) return request.rejected();
                continue;
            }
            if (!layout.allows(slot,action) || !inputs.isEmpty() && (inputs.contains(slot)
                    || layout.main().contains(slot)!=layout.main().contains(inputs.getFirst()))) return request.rejected();
            inputs.add(slot);
        }
        Receipt result;
        if (menu instanceof AccessoriesMenu pack && pack.quickCapacity()>0) {
            var moved=new Receipt[1];
            boolean committed=pack.quickOperate(p,request.revision,(inventory,bag)->{
                moved[0]=apply(p,request,layout,inputs,action,inventory,bag);
                return moved[0].result!=0;
            });
            result=committed?moved[0]:new Receipt(request.sequence,0,0);
        } else {
            var main=InventoryGrid.copy(layout.main());
            var storage=InventoryGrid.copy(layout.storage());
            var nextMain=new ArrayList<>(main);
            var nextStorage=new ArrayList<>(storage);
            result=apply(p,request,layout,inputs,action,nextMain,nextStorage);
            if (result.result==0) return result;
            if (p.containerMenu!=menu || !menu.stillValid(p) || !menu.getCarried().isEmpty()
                    || !InventoryGrid.valid(p,layout.main(),main,nextMain)
                    || !InventoryGrid.valid(p,layout.storage(),storage,nextStorage)) return request.rejected();
            InventoryGrid.commit(layout.main(),nextMain);
            InventoryGrid.commit(layout.storage(),nextStorage);
            p.getInventory().setChanged();
            // Only loose bags/belts contribute weight in the main inventory. Equipped storage
            // is committed and weighed by quickOperate above.
            for (int i=0;i<main.size();i++) {
                if (ItemStack.matches(main.get(i),nextMain.get(i))) continue;
                if (Accessories.capacity(main.get(i))>0 || Accessories.capacity(nextMain.get(i))>0) {
                    Accessories.refresh(p);
                    break;
                }
            }
        }
        menu.broadcastChanges();
        return result;
    }

    private static Receipt apply(ServerPlayer owner,Request request,InventoryGrid layout,List<Slot> inputs,
                                 Action action,List<ItemStack> main,List<ItemStack> storage) {
        int amount=0,stacks=0;
        for (var slot:inputs) {
            int moved=layout.apply(owner,main,storage,slot,action,request.slots.size());
            amount+=moved;
            if (action==Action.SWEEP && moved!=0) stacks++;
        }
        return new Receipt(request.sequence,amount,stacks);
    }

    /** Existing pack buttons use the same merge and pre-transfer matching rules as keyboard commands. */
    public static boolean backpack(List<ItemStack> main,List<ItemStack> bag,boolean sort) {
        return sort?InventoryGrid.sort(bag,9,Action.SORT):
                InventoryGrid.transfer(null,List.of(),List.of(),main,bag,ItemStack.EMPTY,-1,Action.MATCHING,true,1)>0;
    }
}
