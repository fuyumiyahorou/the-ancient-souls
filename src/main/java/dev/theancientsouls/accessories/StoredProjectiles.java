package dev.theancientsouls.accessories;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;

import static dev.theancientsouls.accessories.Accessories.*;

/** Server-side fallback only. Vanilla resolves hands and inventory first. Never give
 * a weapon a reference into an equipped container, even during a simulated draw. */
public final class StoredProjectiles {
    private StoredProjectiles() {}
    private record Quote(ItemStack offered,ItemStack original,int bag,int slot,CompoundTag rack,
                         Object revision,ResourceKey<Level> dimension,long tick) {}
    private static final Map<ServerPlayer,Quote> QUOTES=new WeakHashMap<>();

    public static Object revision(ServerPlayer p) {
        return p.serverLevel().getServer().isSameThread() ? BeltUse.projectileRevision(p) : null;
    }

    private static boolean ready(ServerPlayer p) {
        return (p instanceof FakePlayer || BeltUse.online(p)) && p.isAlive() && !p.isRemoved()
                && !p.isSpectator() && !p.isSleeping() && p.containerMenu==p.inventoryMenu
                && p.inventoryMenu.getCarried().isEmpty() && readableRoot(p);
    }

    /** Menu changes need not invalidate the client's display-only candidate. */
    public static ItemStack preview(ServerPlayer p) {
        if (!p.serverLevel().getServer().isSameThread() || !readableRoot(p)) return ItemStack.EMPTY;
        return scan(p,null);
    }

    public static ItemStack find(Player player,Predicate<ItemStack> supported) {
        if (!(player instanceof ServerPlayer p) || !p.serverLevel().getServer().isSameThread()) return ItemStack.EMPTY;
        QUOTES.remove(p);
        if (supported==null || !ready(p)) return ItemStack.EMPTY;
        return scan(p,supported);
    }

    private static boolean arrow(ItemStack stack) {
        return stack.is(Items.ARROW) || stack.is(Items.SPECTRAL_ARROW) || stack.is(Items.TIPPED_ARROW);
    }

    private static ItemStack scan(ServerPlayer p,Predicate<ItemStack> supported) {
        int reserved=BeltUse.reserved(p);
        for (int bag=0;bag<=1;bag++) {
            var item=equipped(p,bag);
            if (item.isEmpty() || !valid(item,bag)) continue;
            var contents=contents(item);
            for (int slot=0;slot<contents.getSlots();slot++) {
                if (bag==1 && slot==reserved) continue;
                var stack=contents.getStackInSlot(slot);
                if (!arrow(stack) || !stack.isItemEnabled(p.level().enabledFeatures())) continue;
                if (supported==null) return stack.copy();
                var offered=stack.copy();
                if (!supported.test(offered) || !ItemStack.matches(offered,stack)) continue;
                var rack=saved(p);
                if (!BeltUse.currentLoan(p,rack)) return ItemStack.EMPTY;
                QUOTES.put(p,new Quote(offered,stack.copy(),bag,slot,rack,revision(p),
                        p.level().dimension(),p.serverLevel().getGameTime()));
                return offered;
            }
        }
        return ItemStack.EMPTY;
    }

    /** One use per exact reference, including free creative or Infinity draws. */
    public static boolean consume(ServerPlayer p,ItemStack quoted,int count) {
        if (!p.serverLevel().getServer().isSameThread()) return false;
        var q=QUOTES.get(p);
        if (q==null || q.offered!=quoted) return false;
        QUOTES.remove(p);
        long elapsed=p.serverLevel().getGameTime()-q.tick;
        if (!ready(p) || elapsed<0 || elapsed>40 || p.level().dimension()!=q.dimension
                || count<0 || count>q.original.getCount() || !ItemStack.matches(quoted,q.original)
                || q.revision!=revision(p) || !unchanged(p,q.rack) || !BeltUse.currentLoan(p,q.rack)
                || q.bag==1 && q.slot==BeltUse.reserved(p)) return false;
        if (count==0) return true;
        var gear=workingCopy(p,q.rack);
        if (gear==null) return false;
        var bag=gear.get(q.bag);
        var slots=NonNullList.withSize(capacity(bag),ItemStack.EMPTY);
        contents(bag).copyInto(slots);
        if (q.slot>=slots.size() || !ItemStack.matches(slots.get(q.slot),q.original)) return false;
        slots.set(q.slot,q.original.copyWithCount(q.original.getCount()-count));
        AccessoriesMenu.store(bag,slots);
        var next=commitRack(p,q.rack,gear);
        if (next==null) return false;
        BeltUse.spentProjectile(p,q.rack,next);
        apply(p,next,gear,false);
        return true;
    }
}
