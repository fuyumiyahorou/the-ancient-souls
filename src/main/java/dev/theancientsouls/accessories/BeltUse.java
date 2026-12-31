package dev.theancientsouls.accessories;

import dev.theancientsouls.core.StateSync;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.living.LivingSwapItemsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.accessories.Accessories.*;
import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;

/** A radial selection quotes a particular server-side belt, never client-supplied items. */
@EventBusSubscriber(modid=MOD_ID)
public final class BeltUse {
    private BeltUse() {}
    record Request(int window) implements CustomPacketPayload {
        static final Type<Request> ID=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"belt_request"));
        @Override public Type<Request> type() { return ID; }
    }
    record Snapshot(int window,int ticket,ItemStack belt) implements CustomPacketPayload {
        static final Type<Snapshot> ID=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"belt_snapshot"));
        @Override public Type<Snapshot> type() { return ID; }
    }
    record Choose(int ticket,int index) implements CustomPacketPayload {
        static final Type<Choose> ID=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"belt_choose"));
        @Override public Type<Choose> type() { return ID; }
    }
    record Swap(int ticket,int index) implements CustomPacketPayload {
        static final Type<Swap> ID=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"belt_swap"));
        @Override public Type<Swap> type() { return ID; }
    }
    // The first eight values retain the original release-to-swap action.
    static final int STORE=8;
    static Snapshot view;
    private static final AtomicInteger NEXT=new AtomicInteger();
    private record Quote(int id,long time,ResourceKey<Level> dimension,CompoundTag rack,Object revision,
                         int slot,ItemStack held) {}
    private record Loan(int index,int parked,ItemStack previous,CompoundTag rack,ItemStack borrowed) {}
    private static final Map<ServerPlayer,Quote> QUOTES=new WeakHashMap<>();
    private static final Map<ServerPlayer,Loan> USING=new WeakHashMap<>();
    private static final Map<ServerPlayer,Long> LAST=new WeakHashMap<>();

    // A belt action parks the owner's previous offhand in the borrowed slot.
    // Ammo elsewhere may be spent without invalidating this exact loan.
    static int reserved(ServerPlayer p) {
        var loan=USING.get(p);
        return loan==null ? -1 : loan.index;
    }

    static Object projectileRevision(ServerPlayer p) {
        var loan=USING.get(p);
        return loan==null ? rackRevision(p) : loan;
    }

    static boolean currentLoan(ServerPlayer p,CompoundTag rack) {
        var loan=USING.get(p);
        return loan==null || loan.rack.equals(rack);
    }

    static void spentProjectile(ServerPlayer p,CompoundTag before,CompoundTag after) {
        var loan=USING.get(p);
        if (loan!=null && loan.rack.equals(before))
            USING.put(p,new Loan(loan.index,loan.parked,loan.previous,after,loan.borrowed));
    }

    static void network(RegisterPayloadHandlersEvent event) {
        var channel=event.registrar("1");
        channel.playToServer(Request.ID,StreamCodec.composite(VAR_INT,Request::window,Request::new),(msg,ctx)->{
            if (StateSync.current(ctx) && ctx.player() instanceof ServerPlayer p && p.connection==ctx.listener()) {
                Snapshot data=quote(p,msg.window);
                if (data!=null) PacketDistributor.sendToPlayer(p,data);
            }
        });
        channel.playToClient(Snapshot.ID,StreamCodec.composite(VAR_INT,Snapshot::window,VAR_INT,Snapshot::ticket,
                ItemStack.OPTIONAL_STREAM_CODEC,Snapshot::belt,Snapshot::new),(msg,ctx)->{
            if (StateSync.current(ctx)) view=msg;
        });
        channel.playToServer(Swap.ID,StreamCodec.composite(VAR_INT,Swap::ticket,VAR_INT,Swap::index,
                Swap::new),(msg,ctx)->{
            if (StateSync.current(ctx) && ctx.player() instanceof ServerPlayer p && p.connection==ctx.listener())
                transfer(p,msg.ticket,msg.index);
        });
        channel.playToServer(Choose.ID,StreamCodec.composite(VAR_INT,Choose::ticket,VAR_INT,Choose::index,
                Choose::new),(msg,ctx)->{
            if (StateSync.current(ctx) && ctx.player() instanceof ServerPlayer p && p.connection==ctx.listener())
                choose(p,msg.ticket,msg.index);
        });
    }

    static boolean online(ServerPlayer p) {
        return p.serverLevel().getServer().isSameThread() && !p.hasDisconnected() && !p.isChangingDimension()
                && p.connection!=null && p.connection.player==p && p.connection.isAcceptingMessages()
                && p.serverLevel().getServer().getPlayerList().getPlayer(p.getUUID())==p;
    }

    private static boolean ready(ServerPlayer p) {
        return online(p) && p.isAlive() && !p.isRemoved() && !p.isSleeping() && !p.isSpectator()
                && !p.isUsingItem() && !USING.containsKey(p) && p.containerMenu==p.inventoryMenu
                && p.inventoryMenu.getCarried().isEmpty() && p.inventoryMenu.getCraftSlots().isEmpty()
                && readableRoot(p);
    }

    static Snapshot quote(ServerPlayer p,int window) {
        if (!ready(p)) return null;
        long now=p.serverLevel().getGameTime();
        if (LAST.getOrDefault(p,Long.MIN_VALUE)>=now) return null;
        LAST.put(p,now);
        QUOTES.remove(p);
        var rack=saved(p);
        var gear=workingCopy(p,rack);
        if (gear==null || gear.get(1).isEmpty() || !valid(gear.get(1),1))
            return new Snapshot(window,0,ItemStack.EMPTY);
        int id=NEXT.updateAndGet(n->n==Integer.MAX_VALUE ? 1 : n+1);
        QUOTES.put(p,new Quote(id,now,p.level().dimension(),rack,rackRevision(p),
                p.getInventory().selected,p.getMainHandItem().copy()));
        return new Snapshot(window,id,gear.get(1));
    }

    private static Quote claim(ServerPlayer p,int ticket,boolean swap) {
        var pending=QUOTES.get(p);
        if (pending==null || pending.id!=ticket) return null;
        QUOTES.remove(p);
        long age=p.serverLevel().getGameTime()-pending.time;
        if (!ready(p) || pending.dimension!=p.level().dimension() || age<0 || age>400
                || pending.revision!=rackRevision(p) || !unchanged(p,pending.rack)) return null;
        if (swap && (pending.slot!=p.getInventory().selected || !ItemStack.matches(pending.held,p.getMainHandItem())))
            return null;
        return pending;
    }

    static String depositError(ItemStack held,ItemStack target,Level level) {
        if (held.isEmpty()) return "wheel_empty_hand";
        if (!accepts(held) || !held.isItemEnabled(level.enabledFeatures())) return "wheel_blocked";
        if (!target.isEmpty() && !ItemStack.isSameItemSameComponents(held,target)) return "wheel_other";
        return target.getCount()>=held.getMaxStackSize() ? "wheel_full" : null;
    }

    private static boolean reject(ServerPlayer p,String reason) {
        p.displayClientMessage(text(reason),true);
        return false;
    }

    // Release swaps complete stacks. Only an explicit deposit may top up a stack.
    static boolean transfer(ServerPlayer p,int ticket,int command) {
        boolean deposit=command>=STORE;
        int index=deposit ? command-STORE : command;
        var pending=claim(p,ticket,true);
        if (pending==null) return reject(p,"swap_failed");
        var gear=workingCopy(p,pending.rack);
        if (gear==null || index<0 || index>=capacity(gear.get(1))) return reject(p,"swap_failed");
        var belt=gear.get(1);
        var entries=NonNullList.withSize(capacity(belt),ItemStack.EMPTY);
        contents(belt).copyInto(entries);
        var target=entries.get(index);
        var held=p.getMainHandItem();
        ItemStack hand;
        int moved=0;
        if (deposit) {
            String reason=depositError(held,target,p.level());
            if (reason!=null) return reject(p,reason);
            moved=Math.min(held.getCount(),held.getMaxStackSize()-target.getCount());
            entries.set(index,held.copyWithCount(target.getCount()+moved));
            hand=held.copyWithCount(held.getCount()-moved);
        } else {
            if (!accepts(target) || !target.isItemEnabled(p.level().enabledFeatures())
                    || !held.isEmpty() && !accepts(held)) return reject(p,"swap_failed");
            entries.set(index,held.copy());
            hand=target;
        }
        AccessoriesMenu.store(belt,entries);
        if (commitRack(p,pending.rack,gear)==null) return reject(p,"swap_failed");
        p.setItemInHand(InteractionHand.MAIN_HAND,hand);
        sync(p);
        if (deposit) p.displayClientMessage(text("wheel_put",moved,index+1),true);
        return true;
    }

    static boolean choose(ServerPlayer p,int ticket,int index) {
        var pending=claim(p,ticket,false);
        if (pending==null) return false;
        var gear=workingCopy(p,pending.rack);
        if (gear==null || index<0 || index>=capacity(gear.get(1))) return false;
        var belt=gear.get(1);
        var entries=NonNullList.withSize(capacity(belt),ItemStack.EMPTY);
        contents(belt).copyInto(entries);
        var target=entries.get(index);
        if (!accepts(target) || p.getCooldowns().isOnCooldown(target.getItem())
                || !target.isItemEnabled(p.level().enabledFeatures())) return false;

        // A vanilla item may consult its hand at any time through finishUsingItem or
        // releaseUsing. Transfer ownership before calling it, so even death, a save or
        // an interrupting menu always sees exactly one copy of each stack.
        var previous=p.getOffhandItem();
        int parked=-1;
        if (!previous.isEmpty() && !accepts(previous)) {
            // A box or a second bag cannot be placed in the belt, even temporarily.
            // Park it in an empty main-inventory slot first, never the selected hand.
            var inv=p.getInventory();
            for (int i=0;i<36;i++) {
                int slot=(i+9)%36;
                if (slot!=inv.selected && inv.getItem(slot).isEmpty()) { parked=slot; break; }
            }
            if (parked<0) { p.displayClientMessage(text("hand_busy"),true); return false; }
        }
        entries.set(index,parked<0 ? previous : ItemStack.EMPTY);
        AccessoriesMenu.store(belt,entries);
        var swapped=commitRack(p,pending.rack,gear);
        if (swapped==null) return false;
        if (parked>=0) p.getInventory().setItem(parked,previous);
        p.setItemInHand(InteractionHand.OFF_HAND,target);
        USING.put(p,new Loan(index,parked,previous.copy(),swapped,target));
        try {
            var world=p.serverLevel();
            InteractionResult result=InteractionResult.PASS;
            if (target.getItem() instanceof BlockItem && p.pick(p.blockInteractionRange(),0,false)
                    instanceof BlockHitResult hit && hit.getType()==HitResult.Type.BLOCK
                    && world.hasChunkAt(hit.getBlockPos()) && world.mayInteract(p,hit.getBlockPos())
                    && p.canInteractWithBlock(hit.getBlockPos(),0)) {
                result=p.gameMode.useItemOn(p,world,target,InteractionHand.OFF_HAND,hit);
            }
            if (result==InteractionResult.PASS)
                result=p.gameMode.useItem(p,world,target,InteractionHand.OFF_HAND);
            return result.consumesAction();
        } finally {
            if (!p.isUsingItem() || p.getUsedItemHand()!=InteractionHand.OFF_HAND) {
                // Immediate use can exchange a bucket for a full one, without a Finish event.
                var loan=USING.get(p);
                if (loan!=null) USING.put(p,new Loan(index,parked,loan.previous,loan.rack,p.getOffhandItem()));
                restore(p);
            }
            else sync(p);
        }
    }

    private static void sync(ServerPlayer p) {
        p.getInventory().setChanged();
        refresh(p);
        p.inventoryMenu.broadcastChanges();
    }

    // A completed drink, stew etc. can legally change the identity of the stack.
    // During a sustained use, a manual inventory move must not return unrelated cargo.
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    public static void finished(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.getUsedItemHand()!=InteractionHand.OFF_HAND) return;
        var loan=USING.get(p);
        if (loan!=null) USING.put(p,new Loan(loan.index,loan.parked,loan.previous,loan.rack,event.getResultStack()));
    }

    @SubscribeEvent
    public static void swapHands(LivingSwapItemsEvent.Hands event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !USING.containsKey(p)) return;
        // Interrupt, never release a charged shot. The event captured the borrowed item
        // before the original offhand was restored, so replace both proposed stacks.
        p.stopUsingItem();
        restore(p);
        event.setItemSwappedToMainHand(p.getOffhandItem());
        event.setItemSwappedToOffHand(p.getMainHandItem());
    }

    private static void restore(ServerPlayer p) {
        var loan=USING.remove(p);
        if (loan==null || !p.isAlive() || p.isRemoved() || !unchanged(p,loan.rack)) return;
        var gear=workingCopy(p,loan.rack);
        if (gear==null) return;
        var belt=gear.get(1);
        var entries=NonNullList.withSize(capacity(belt),ItemStack.EMPTY);
        contents(belt).copyInto(entries);
        var previous=loan.parked<0 ? entries.get(loan.index) : p.getInventory().getItem(loan.parked);
        if (!ItemStack.matches(previous,loan.previous)) return;
        var returned=p.getOffhandItem();
        if (!returned.isEmpty() && returned!=loan.borrowed && !ItemStack.matches(returned,loan.borrowed)) return;
        // An item may return a container that cannot itself be put into a belt.
        // In that case leave it in the vanilla hand and keep the previous item safe.
        if (!returned.isEmpty() && !accepts(returned)) return;
        entries.set(loan.index,returned);
        AccessoriesMenu.store(belt,entries);
        if (commitRack(p,loan.rack,gear)==null) return;
        if (loan.parked>=0) p.getInventory().setItem(loan.parked,ItemStack.EMPTY);
        p.setItemInHand(InteractionHand.OFF_HAND,previous);
        sync(p);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        if (USING.containsKey(p) && (!p.isUsingItem() || p.getUsedItemHand()!=InteractionHand.OFF_HAND)) restore(p);
        if (p.tickCount%20==0) {
            var pending=QUOTES.get(p);
            if (pending!=null && (p.serverLevel().getGameTime()-pending.time>400
                    || p.containerMenu!=p.inventoryMenu || p.level().dimension()!=pending.dimension)) QUOTES.remove(p);
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) {
            QUOTES.remove(p);
            LAST.remove(p);
            if (USING.containsKey(p)) {
                p.stopUsingItem();
                restore(p);
            }
        }
    }
}
