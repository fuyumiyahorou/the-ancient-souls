package dev.theancientsouls.accessories;

import java.util.ArrayList;
import java.util.function.BiPredicate;
import dev.theancientsouls.inventoryops.InventoryOps;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import static dev.theancientsouls.accessories.Accessories.*;

/**
 * The upper slots are mirrors, never item owners. No assets are deferred until close.
 * Both screens use vanilla clicks. An edit publishes all changed wearables together,
 * before a close, death, or another authoritative transaction can observe them.
 */
public final class AccessoriesMenu extends AbstractContainerMenu {
    public static final int PACK = SIZE, BELT = PACK + 27, ITEMS = BELT + 8;
    public static final int SORT = ITEMS + 36, DEPOSIT = SORT + 1;
    static final int WAIST = DEPOSIT + 1;
    // Container ids wrap after 100 opens. Share a quote sequence between both pages.
    private static final AtomicInteger QUOTES = new AtomicInteger();
    private final Inventory inventory;
    private final boolean pack;
    private final SimpleContainer mirror = new SimpleContainer(ITEMS);
    private final DataSlot revision = DataSlot.standalone(), revisionHigh = DataSlot.standalone();
    private final NonNullList<ItemStack> shown = NonNullList.withSize(36,ItemStack.EMPTY);
    private ItemStack cursorBag=ItemStack.EMPTY;
    private final DataSlot rawMass = DataSlot.standalone(), allowance = DataSlot.standalone();
    private final DataSlot amulet = DataSlot.standalone();
    private final DataSlot feedback = DataSlot.standalone();
    private CompoundTag current;
    private List<ItemStack> displayed;
    private final NonNullList<ItemStack> baseline = NonNullList.withSize(ITEMS,ItemStack.EMPTY);
    private final ItemStack[] icons = {ItemStack.EMPTY,ItemStack.EMPTY};
    private final int[] capacities = new int[2];
    private boolean editing;
    private static final String[] HINTS = {"controls","no_room","no_bag","nested","filled","duplicate","invalid",
            "only_wear","use_gear","no_match","sorted","deposited","no_belt","belt_full","wrong_slot","occupied"};

    AccessoriesMenu(int id, Inventory inventory) {
        this(id,inventory,false);
    }

    AccessoriesMenu(int id, Inventory inventory, boolean pack) {
        super((pack ? BACKPACK : MENU).get(), id);
        this.pack = pack;
        this.inventory = inventory;
        int packTop = pack ? 24 : 21;
        for (int i=0; i<SIZE; i++) {
            boolean ring=i>=3;
            addSlot(new WearSlot(i,ring?152:8,ring?31+(i-3)*28:21+i*24));
        }
        for (int i=PACK; i<ITEMS; i++) {
            int first = i < BELT ? PACK : BELT;
            int n = Math.max(0,i-first);
            addSlot(new PocketSlot(i,first,8+18*(n%9),packTop+(i<BELT ? 18*(n/9) : 57)));
        }
        for (int i=0; i<36; i++)
            addSlot(new Slot(inventory,i,8+18*(i%9),packTop+(i<9 ? 145 : 87+18*(i/9-1))));
        addDataSlot(rawMass);
        addDataSlot(allowance);
        addDataSlot(feedback);
        addDataSlot(revision);
        addDataSlot(amulet);
        addDataSlot(revisionHigh);
        if (inventory.player instanceof ServerPlayer player) reload(player);
    }

    private final class WearSlot extends Slot {
        WearSlot(int id, int x, int y) { super(mirror,id,x,y); }

        @Override public boolean isActive() { return !pack; }
        @Override public int getMaxStackSize() { return 1; }
        @Override public boolean mayPickup(Player player) { return isActive() && player==inventory.player; }
        @Override public boolean mayPlace(ItemStack stack) {
            int slot=getContainerSlot();
            return isActive() && !stack.isEmpty() && valid(stack,slot)
                    && (slot<3 || !mirror.getItem(7-slot).is(stack.getItem()));
        }
    }

    // The stripped icons are replaced by menu sync. Reading capacity on every
    // render/hit-test of all 35 pockets would copy the same custom NBT repeatedly.
    int pocketSize(int side) {
        if (!pack) return 0;
        if (inventory.player instanceof ServerPlayer) return capacities[side];
        var icon=mirror.getItem(side);
        if (icons[side]!=icon) {
            icons[side]=icon;
            capacities[side]=capacity(icon);
        }
        return capacities[side];
    }

    private final class PocketSlot extends Slot {
        private final int first;

        PocketSlot(int id,int first,int x,int y) {
            super(mirror,id,x,y);
            this.first=first;
        }

        @Override public boolean isActive() {
            int n=getContainerSlot()-first;
            return n>=0 && n<pocketSize(first==PACK ? 0 : 1);
        }

        @Override public boolean mayPlace(ItemStack stack) { return isActive() && accepts(stack); }
        @Override public boolean mayPickup(Player player) { return isActive() && player==inventory.player; }
        // Vanilla Shift-double-click compares inventories. The serialized pockets share
        // a mirror for sync, but sweeping a backpack stack must not empty the belt.
        @Override public boolean isSameInventory(Slot other) {
            return other instanceof PocketSlot pocket && pocket.container==container && pocket.first==first;
        }
    }

    private void reload(ServerPlayer player) {
        reload(player,saved(player));
    }

    private void reload(ServerPlayer player, CompoundTag rack) {
        resetQuickCraft();
        inventoryChanged(false);
        renew();
        current = rack;
        displayed = readableRoot(player) ? workingCopy(player,current) : null;
        mirror.clearContent();
        baseline.clear();
        capacities[0]=capacities[1]=0;
        if (displayed == null) {
            report(6);
            return;
        }
        for (int i=0; i<(pack ? 2 : SIZE); i++) show(i,displayed.get(i));
        syncLoad(rawLoad(player,displayed),limit(player),displayed.get(2).is(AETHER_AMULET.get()));
    }

    private void show(int i,ItemStack item) {
        if (!pack) {
            mirror.setItem(i,item.copy());
            return;
        }
        if (i>1) return;
        capacities[i]=capacity(item);
        var icon=item.copy();
        if (!icon.isEmpty()) icon.remove(DataComponents.CONTAINER);
        if (!ItemStack.matches(mirror.getItem(i),icon)) mirror.setItem(i,icon);
        var items=contents(item);
        int first=i==0 ? PACK : BELT;
        for (int j=0;j<pocketSize(i);j++) {
            var stack=j<items.getSlots() ? items.getStackInSlot(j) : ItemStack.EMPTY;
            baseline.set(first+j,stack);
            if (!ItemStack.matches(stack,mirror.getItem(first+j))) mirror.setItem(first+j,stack.copy());
        }
    }

    private void renew() {
        // The button has 23 usable bits above slot and mouse button. Vanilla data slots are shorts.
        int quote = QUOTES.updateAndGet(n -> n >= 0x7fffff ? 1 : n + 1);
        revision.set(quote & 0x7fff);
        revisionHigh.set(quote >>> 15);
    }

    private boolean inventoryChanged(boolean updateLoad) {
        boolean changed = false;
        var bag=storageItem(getCarried()) ? getCarried() : ItemStack.EMPTY;
        boolean packChanged=!ItemStack.matches(cursorBag,bag);
        if (packChanged) cursorBag=bag.copy();
        for (int i=0; i<shown.size(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (ItemStack.matches(stack, shown.get(i))) continue;
            if (storageItem(stack) || storageItem(shown.get(i))) packChanged = true;
            shown.set(i,stack.copy());
            changed = true;
        }
        // A loose bag may be picked up while the menu is open. Sync its load with the slot change.
        if (updateLoad && packChanged && inventory.player instanceof ServerPlayer owner) {
            if (displayed!=null && unchanged(owner,current) && stillValid(owner)) apply(owner,current,displayed,false);
            else refresh(owner);
        }
        return changed;
    }

    @Override public void broadcastChanges() {
        if (editing) return;
        if (inventory.player instanceof ServerPlayer && inventoryChanged(true)) renew();
        super.broadcastChanges();
    }

    @Override public void removed(Player player) {
        boolean loadedCursor=storageItem(getCarried());
        super.removed(player);
        // Vanilla may drop the bag instead of returning it when every slot is full.
        if (loadedCursor && player instanceof ServerPlayer p && p.isAlive() && !p.hasDisconnected()) refresh(p);
    }

    // A restored rack must replace the visible slots and expire outstanding button requests
    // together with its passives, even when no inventory slot or weight changed.
    void syncLoad(int raw,int cap,boolean lightened,CompoundTag rack) {
        if (!current.equals(rack) && inventory.player instanceof ServerPlayer owner) {
            report(0);
            reload(owner,rack.copy());
        }
        syncLoad(raw,cap,lightened);
    }

    private void syncLoad(int raw,int cap,boolean lightened) {
        rawMass.set(raw);
        allowance.set(cap);
        amulet.set(lightened ? 1 : 0);
    }

    public int rawMass() { return rawMass.get(); }
    public boolean lightened() { return amulet.get()!=0; }
    public int mass() { return effectiveLoad(rawMass(),lightened()); }
    public int allowance() { return allowance.get(); }
    // Vanilla syncs only changed data slots. Give repeated outcomes a fresh receipt in the same short.
    private void report(int code) {
        if (!(inventory.player instanceof ServerPlayer)) return;
        if (code==0 && (feedback.get()&15)==0) return;
        feedback.set(((feedback.get()+16)&0x7ff0) | code);
    }
    int receipt() { return feedback.get(); }
    String hint() { return HINTS[Math.min(receipt()&15,HINTS.length-1)]; }
    private int quote() { return revisionHigh.get() << 15 | revision.get(); }
    public int request(int slot, int button) { return quote() << 8 | button << 7 | slot; }

    @Override public boolean stillValid(Player player) {
        return player == inventory.player && player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isSleeping()
                && player.containerMenu == this;
    }

    @Override public boolean isValidSlotIndex(int slot) {
        return slot==-999 || slot>=0 && slot<slots.size() && slots.get(slot).isActive();
    }

    @Override public boolean canDragTo(Slot slot) { return slot.isActive(); }
    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) { return slot.isActive(); }

    private boolean validClick(int slot,int button,ClickType type) {
        if (!isValidSlotIndex(slot)) return false;
        return switch (type) {
            case PICKUP, QUICK_MOVE -> button==0 || button==1;
            case THROW, PICKUP_ALL -> slot>=0 && (button==0 || button==1);
            case SWAP -> slot>=0 && (button>=0 && button<9 || button==40);
            case CLONE -> slot>=0 && button==2;
            // Vanilla reads slots.get(id) for the middle packets, including malformed negative IDs.
            case QUICK_CRAFT -> button>=0 && button<=10 && getQuickcraftHeader(button)!=3
                    && (getQuickcraftHeader(button)==1 ? slot>=0 : slot==-999);
        };
    }

    @Override public ItemStack quickMoveStack(Player player,int slot) {
        if (player!=inventory.player || slot<0 || !isValidSlotIndex(slot)) return ItemStack.EMPTY;
        Slot source=slots.get(slot);
        if (!source.hasItem() || !source.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack=source.getItem();
        ItemStack original=stack.copy();
        // A direct call must pass the same transaction boundary as a network QUICK_MOVE.
        if (!editing) {
            clicked(slot,0,ClickType.QUICK_MOVE,player);
            return source.getItem().getCount()<original.getCount() ? original : ItemStack.EMPTY;
        }
        if (!pack && slot>=ITEMS) {
            int target=role(stack);
            if (target<0) { report(14); return ItemStack.EMPTY; }
            if (target==3) {
                if (mirror.getItem(3).is(stack.getItem()) || mirror.getItem(4).is(stack.getItem())) {
                    report(5);
                    return ItemStack.EMPTY;
                }
                if (!mirror.getItem(3).isEmpty()) target++;
            }
            if (slots.get(target).hasItem()) { report(15); return ItemStack.EMPTY; }
            if (!slots.get(target).mayPlace(stack) || !moveItemStackTo(stack,target,target+1,false)) {
                report(6);
                return ItemStack.EMPTY;
            }
        } else if (slot>=ITEMS) {
            int back=quickCapacity(), belt=pocketSize(1);
            if (back==0 && belt==0) { report(2); return ItemStack.EMPTY; }
            // moveItemStackTo does not ask mayPlace when merging existing stacks.
            if (!accepts(stack)) { report(3); return ItemStack.EMPTY; }
            // Separate ranges keep even a free backpack slot ahead of a matching belt stack.
            if (back>0) moveItemStackTo(stack,PACK,PACK+back,false);
            if (!stack.isEmpty() && belt>0) moveItemStackTo(stack,BELT,BELT+belt,false);
            if (stack.getCount()==original.getCount()) { report(4); return ItemStack.EMPTY; }
        } else if (!moveItemStackTo(stack,ITEMS,ITEMS+36,false)) {
            report(1);
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) source.setByPlayer(ItemStack.EMPTY);
        source.onTake(player,stack);
        return original;
    }

    @Override public void clicked(int slot,int button,ClickType type,Player player) {
        if (editing || player!=inventory.player || !stillValid(player)) return;
        if (!validClick(slot,button,type) || player.isUsingItem()) {
            resetQuickCraft();
            return;
        }
        if (player instanceof ServerPlayer owner) {
            if (owner.hasDisconnected() || owner.isChangingDimension() || !owner.serverLevel().getServer().isSameThread()) return;
            if (displayed==null || !unchanged(owner,current) || changedSlots()!=0) {
                reload(owner);
                report(6);
                broadcastFullState();
                return;
            }
        }
        // Drag start and add-slot packets only collect slot references. Commit once on release.
        if (type==ClickType.QUICK_CRAFT && getQuickcraftHeader(button)!=2) {
            super.clicked(slot,button,type,player);
            return;
        }
        report(0);
        if (slot>=0 && slot<ITEMS && (type==ClickType.PICKUP || type==ClickType.SWAP)) {
            var incoming=type==ClickType.PICKUP ? getCarried() : inventory.getItem(button);
            if (!incoming.isEmpty() && !slots.get(slot).mayPlace(incoming)) {
                report(pack ? 3 : slot>=3 && mirror.getItem(7-slot).is(incoming.getItem()) ? 5 : 14);
                resetQuickCraft();
                return;
            }
        }
        editing=true;
        try {
            if (player instanceof ServerPlayer owner) edit(owner,slot,button,type);
            else super.clicked(slot,button,type,player);
        } finally {
            editing=false;
        }
        if (player instanceof ServerPlayer) broadcastChanges();
    }

    // Compare against detached copies. Slot operations can mutate counts in place,
    // so relying only on Slot.set would miss merges and some split operations.
    private int changedSlots() {
        int changed=0;
        if (!pack) {
            for (int i=0;i<SIZE;i++)
                if (!ItemStack.matches(displayed.get(i),mirror.getItem(i))) changed|=1<<i;
        } else for (int side=0;side<2;side++) {
            int first=side==0 ? PACK : BELT;
            for (int i=first;i<first+pocketSize(side);i++) {
                if (!ItemStack.matches(baseline.get(i),mirror.getItem(i))) {
                    changed|=1<<side;
                    break;
                }
            }
        }
        return changed;
    }

    private void edit(ServerPlayer owner,int slot,int button,ClickType type) {
        // THROW has an external side effect. Publish the removal before the toss event
        // can inspect the rack, change equipment, or close this menu.
        if (type==ClickType.THROW && slot>=0 && slot<ITEMS && getCarried().isEmpty()) {
            resetQuickCraft();
            Slot source=slots.get(slot);
            var drop=source.safeTake(button==0 ? 1 : source.getItem().getCount(),Integer.MAX_VALUE,owner);
            if (!drop.isEmpty()) {
                if (saveChanges(owner,changedSlots())) owner.drop(drop,true);
                else reject(owner);
            }
            return;
        }
        // An ordinary player-slot click or a drop outside cannot modify a wearable.
        if (type==ClickType.CLONE || type==ClickType.THROW || (slot<0 || slot>=ITEMS)
                && (type==ClickType.PICKUP || type==ClickType.SWAP)) {
            super.clicked(slot,button,type,owner);
            return;
        }
        var cursor=getCarried().copy();
        var offhand=owner.getOffhandItem().copy();
        // 'shown' already holds a detached snapshot of the 36 player slots. Keep it
        // current before the click and freeze it until the transaction is finished.
        if (inventoryChanged(true)) renew();
        super.clicked(slot,button,type,owner);
        int changed=changedSlots();
        if (changed==0 || saveChanges(owner,changed)) return;
        for (int i=0;i<shown.size();i++)
            if (!ItemStack.matches(inventory.getItem(i),shown.get(i))) inventory.setItem(i,shown.get(i).copy());
        if (!ItemStack.matches(owner.getOffhandItem(),offhand)) inventory.setItem(40,offhand);
        inventory.setChanged();
        setCarried(cursor);
        reject(owner);
    }

    private void reject(ServerPlayer owner) {
        reload(owner);
        report(6);
        broadcastFullState();
    }

    private boolean saveChanges(ServerPlayer owner,int changed) {
        if (changed==0 || !stillValid(owner)) return false;
        var gear=new ArrayList<>(displayed);
        for (int side=0;side<SIZE;side++) {
            if ((changed & 1<<side)==0) continue;
            if (!pack) {
                var stack=mirror.getItem(side);
                if (!stack.isEmpty() && !slots.get(side).mayPlace(stack)) return false;
                gear.set(side,stack.copy());
                continue;
            }
            var bag=gear.get(side).copy();
            int first=side==0 ? PACK : BELT;
            int size=pocketSize(side);
            var items=new ArrayList<ItemStack>(size);
            for (int i=first;i<first+size;i++) {
                var stack=mirror.getItem(i);
                var prior=baseline.get(i);
                // Legacy cargo may leave or shrink but cannot be inserted anew.
                if (!stack.isEmpty() && !ItemStack.matches(stack,prior) && !accepts(stack)
                        && (!ItemStack.isSameItemSameComponents(prior,stack) || stack.getCount()>prior.getCount()))
                    return false;
                items.add(stack);
            }
            store(bag,items);
            gear.set(side,bag);
        }
        return commit(owner,gear,Map.of());
    }

    @Override public boolean clickMenuButton(Player player, int action) {
        int slot = action & 127;
        boolean waist = slot >= WAIST && slot < WAIST+36;
        if (waist && !pack) return false;
        boolean bulk = slot == SORT || slot == DEPOSIT;
        if (!(player instanceof ServerPlayer owner) || owner.hasDisconnected() || !stillValid(owner) || player.isUsingItem()
                || editing || !getCarried().isEmpty()
                || action >>> 8 != quote() || !bulk && !waist && slot >= ITEMS+36) return false;
        if (bulk && (!pack || (action & 128) != 0 || owner.isChangingDimension() || owner.connection == null
                || owner.connection.player != owner || !owner.connection.isAcceptingMessages()
                || !owner.serverLevel().getServer().isSameThread()
                || owner.serverLevel().getServer().getPlayerList().getPlayer(owner.getUUID()) != owner)) return false;
        // A pickup, command or another menu can have changed the slot before the next tick's sync.
        if (inventoryChanged(true) || !unchanged(owner,current)) {
            reload(owner);
            broadcastFullState();
            return false;
        }
        var gear = workingCopy(owner,current);
        if (!readableRoot(owner) || gear == null) { owner.closeContainer(); return false; }
        if (bulk) {
            report(0);
            if (quickCapacity()==0) { report(2); return true; }
            if (!valid(gear.getFirst(),0)) { report(6); return true; }
            boolean sort=slot==SORT;
            boolean moved=modify(owner,gear,(main,bag)->InventoryOps.backpack(main,bag,sort));
            if (moved || sort) report(sort?10:11);
            else report(9);
        } else if (waist) {
            report(0);
            int index=slot-WAIST;
            var cargo=inventory.getItem(index);
            if (gear.get(1).isEmpty()) { report(2); return true; }
            if (!accepts(cargo)) { report(3); return true; }
            int moved=put(gear.get(1),cargo,(action&128)==0 ? cargo.getCount() : 1);
            if (moved==0) { report(4); return true; }
            commit(owner,gear,index,cargo.copyWithCount(cargo.getCount()-moved));
        } else transact(owner,gear,slot,(action >>> 7)&1);
        return true;
    }

    public int quickFirst() { return PACK; }
    public int quickCapacity() { return pocketSize(0); }
    public int quickRevision() { return quote(); }

    public boolean quickOperate(ServerPlayer owner, int expected,
                                BiPredicate<List<ItemStack>,List<ItemStack>> operation) {
        if (quickCapacity()==0 || !stillValid(owner) || expected!=quote() || owner.isUsingItem()
                || editing || !getCarried().isEmpty()
                || !BeltUse.online(owner) || !readableRoot(owner)) return false;
        if (inventoryChanged(true) || !unchanged(owner,current)) {
            reload(owner);
            broadcastFullState();
            return false;
        }
        var gear=workingCopy(owner,current);
        return gear!=null && valid(gear.getFirst(),0) && modify(owner,gear,operation);
    }

    // This transaction never exposes quickbar, belt or live inventory stacks to bulk moves.
    private boolean modify(ServerPlayer owner, List<ItemStack> gear,
                           BiPredicate<List<ItemStack>,List<ItemStack>> operation) {
        var packItem=gear.getFirst();
        var bag=NonNullList.withSize(capacity(packItem),ItemStack.EMPTY);
        contents(packItem).copyInto(bag);
        var main=new ArrayList<ItemStack>(27);
        for (int i=9;i<36;i++) main.add(inventory.getItem(i).copy());
        if (!operation.test(main,bag) || main.size()!=27 || bag.size()!=capacity(packItem)) return false;
        for (var stack:bag) if (!stack.isEmpty() && !accepts(stack)) return false;
        if (inventoryChanged(false) || !unchanged(owner,current) || !stillValid(owner) || !getCarried().isEmpty()) {
            reload(owner);
            broadcastFullState();
            return false;
        }
        var changes=new LinkedHashMap<Integer,ItemStack>();
        for (int i=0;i<27;i++) {
            var next=main.get(i);
            if (ItemStack.matches(next,inventory.getItem(i+9))) continue;
            if (!next.isEmpty() && next.getCount()>next.getMaxStackSize()) return false;
            changes.put(i+9,next.copy());
        }
        store(packItem,bag);
        return commit(owner,gear,changes);
    }

    private void transact(ServerPlayer owner, List<ItemStack> gear, int slot, int button) {
        report(0);
        if (slot >= ITEMS) {
            int index = slot - ITEMS;
            var stack = inventory.getItem(index);
            if (stack.isEmpty()) return;
            int target = role(stack);
            if (pack && target>=0) { report(8); return; }
            if (!pack && target<0) { report(7); return; }
            if (target >= 0) {
                if (target == 3) {
                    if (gear.get(3).is(stack.getItem()) || gear.get(4).is(stack.getItem())) {
                        report(5);
                        return;
                    }
                    if (!gear.get(3).isEmpty()) target++;
                }
                if (!valid(stack,target)) { report(6); return; }
                var previous = gear.set(target,stack.copy());
                commit(owner,gear,index,previous);
            } else {
                if (!accepts(stack)) { report(3); return; }
                if (gear.get(0).isEmpty() && gear.get(1).isEmpty()) { report(2); return; }
                var cargo = stack.copy();
                int remaining = button == 1 ? 1 : stack.getCount();
                for (int bag=0; bag<=1 && remaining>0; bag++) {
                    int moved = put(gear.get(bag),cargo,remaining);
                    cargo.shrink(moved);
                    remaining -= moved;
                }
                if (cargo.getCount() == stack.getCount()) { report(4); return; }
                commit(owner,gear,index,cargo);
            }
        } else if (slot < SIZE) {
            if (pack || gear.get(slot).isEmpty()) return;
            if (button == 1 && slot >= 3) {
                // Exchange the two ring positions without a temporary inventory slot.
                java.util.Collections.swap(gear,3,4);
                commit(owner,gear,Map.of());
                return;
            }
            int available = inventory.getFreeSlot();
            if (available < 0) { report(1); return; }
            commit(owner,gear,available,gear.set(slot,ItemStack.EMPTY));
        } else if (pack && slot < BELT + 8) {
            var bag = gear.get(slot < BELT ? 0 : 1);
            int index = slot - (slot < BELT ? PACK : BELT);
            if (index >= capacity(bag)) return;
            var cargo = contents(bag).getSlots() > index ? contents(bag).getStackInSlot(index) : ItemStack.EMPTY;
            if (cargo.isEmpty()) return;
            var changes = withdraw(cargo, button == 1 ? 1 : cargo.getCount());
            if (changes.isEmpty()) { report(1); return; }
            var items = NonNullList.withSize(capacity(bag),ItemStack.EMPTY);
            contents(bag).copyInto(items);
            items.set(index,cargo);
            store(bag,items);
            commit(owner,gear,changes);
        }
    }

    // cargo is a detached copy. Fill compatible stacks first, then use a free slot.
    // Inventory.add can consume a creative player's overflow and also targets the offhand.
    private Map<Integer,ItemStack> withdraw(ItemStack cargo, int count) {
        var changes = new LinkedHashMap<Integer,ItemStack>();
        int remaining = count;
        for (int i=0; i<shown.size() && remaining>0; i++) {
            var old = inventory.getItem(i);
            int amount = Math.min(remaining,room(old,cargo));
            if (amount == 0) continue;
            changes.put(i,old.copyWithCount(old.getCount()+amount));
            remaining -= amount;
        }
        if (remaining > 0) {
            int free = inventory.getFreeSlot();
            if (free >= 0) {
                changes.put(free,cargo.copyWithCount(remaining));
                remaining = 0;
            }
        }
        cargo.shrink(count-remaining);
        return changes;
    }

    private void commit(ServerPlayer player, List<ItemStack> gear, int slot, ItemStack incoming) {
        commit(player,gear,Map.of(slot,incoming));
    }

    private boolean commit(ServerPlayer player, List<ItemStack> gear, Map<Integer,ItemStack> changes) {
        var next=commitRack(player,current,gear);
        if (next==null) { report(6); return false; }
        current=next;
        changes.forEach(inventory::setItem);
        if (!changes.isEmpty()) inventory.setChanged();
        for (int i=0;i<SIZE;i++) {
            if (!ItemStack.matches(displayed.get(i),gear.get(i))) show(i,gear.get(i));
        }
        displayed=gear;
        resetQuickCraft();
        renew();
        inventoryChanged(false);
        apply(player,current,displayed,!pack);
        if (!editing) broadcastChanges();
        return true;
    }

    private static int room(ItemStack dest, ItemStack source) {
        return !dest.isEmpty() && ItemStack.isSameItemSameComponents(dest,source)
                ? Math.max(0,dest.getMaxStackSize()-dest.getCount()) : 0;
    }

    static void store(ItemStack bag, List<ItemStack> items) {
        var cargo = ItemContainerContents.fromItems(items);
        if (cargo.getSlots() == 0) bag.remove(DataComponents.CONTAINER);
        else bag.set(DataComponents.CONTAINER,cargo);
    }

    private static int put(ItemStack bag, ItemStack cargo, int count) {
        if (capacity(bag) == 0) return 0;
        var items = NonNullList.withSize(capacity(bag), ItemStack.EMPTY);
        contents(bag).copyInto(items);
        int remaining = count;
        for (var dest : items) {
            int amount = Math.min(remaining,room(dest,cargo));
            if (amount > 0) {
                dest.grow(amount);
                remaining -= amount;
            }
        }
        if (remaining > 0) {
            for (int i=0; i<items.size(); i++) if (items.get(i).isEmpty()) {
                items.set(i,cargo.copyWithCount(remaining));
                remaining = 0;
                break;
            }
        }
        if (count != remaining) store(bag,items);
        return count-remaining;
    }
}
