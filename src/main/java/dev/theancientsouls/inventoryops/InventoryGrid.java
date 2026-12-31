package dev.theancientsouls.inventoryops;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.accessories.AccessoriesMenu;
import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;

/** The two usable regions, in display order. No equipment, machine, result or hotbar slots. */
record InventoryGrid(List<Slot> main,List<Slot> storage,int columns) {
    enum Action {
        SORT, ROWS, COLUMNS, ALL, MATCHING, POINTED, SWEEP, DEPOSIT, WITHDRAW, DEPOSIT_STACK, WITHDRAW_STACK;
        boolean sorting() { return this==SORT || this==ROWS || this==COLUMNS; }
        boolean wheel() { return this==DEPOSIT || this==WITHDRAW || this==DEPOSIT_STACK || this==WITHDRAW_STACK; }
    }
    static final int SORTED=Integer.MAX_VALUE;
    private static final Set<MenuType<?>> CHESTS=Set.of(MenuType.GENERIC_9x1,MenuType.GENERIC_9x2,MenuType.GENERIC_9x3,
            MenuType.GENERIC_9x4,MenuType.GENERIC_9x5,MenuType.GENERIC_9x6);

    static InventoryGrid of(AbstractContainerMenu menu,Player player) {
        Slot[] slots=new Slot[27];
        for (var slot:menu.slots) {
            int index=slot.getContainerSlot()-9;
            if (slot.container!=player.getInventory() || index<0 || index>=27) continue;
            if (slots[index]!=null || !slot.isActive()) return null;
            slots[index]=slot;
        }
        for (var slot:slots) if (slot==null) return null;

        // Several custom workstations inherit ChestMenu. Allow only actual storage menus.
        int start=0,size=0,columns=9;
        if (menu instanceof AccessoriesMenu pack) {
            start=pack.quickFirst();
            size=pack.quickCapacity();
        } else if (menu.getClass()==ChestMenu.class && CHESTS.contains(menu.getType())) {
            size=((ChestMenu)menu).getRowCount()*9;
        } else if (menu.getClass()==ShulkerBoxMenu.class) size=27;
        else if (menu.getClass()==DispenserMenu.class) { size=9; columns=3; }
        else if (menu.getClass()==HopperMenu.class) size=columns=5;
        else if (menu.getClass()==HorseInventoryMenu.class) {
            start=2; // saddle and body armor
            size=menu.slots.size()-38;
            columns=Math.max(1,size/3);
        }
        if (size<0 || size>54 || start<0 || start+size>menu.slots.size()) return null;
        var storage=menu.slots.subList(start,start+size);
        for (var slot:storage) if (slot.container==player.getInventory() || !slot.isActive()) return null;
        return new InventoryGrid(Arrays.asList(slots),storage,columns);
    }

    boolean allows(Slot slot,Action action) {
        return (action.sorting() || !storage.isEmpty()) && (main.contains(slot) || storage.contains(slot))
                && (action.sorting() || action==Action.ALL || action==Action.MATCHING || slot.hasItem());
    }

    static List<ItemStack> copy(List<Slot> slots) {
        var list=new ArrayList<ItemStack>(slots.size());
        for (Slot s:slots) list.add(s.getItem().copy());
        return list;
    }

    // Lists are detached snapshots. For accessory storage, only its authoritative menu commits.
    int apply(Player owner,List<ItemStack> inventory,List<ItemStack> chest,Slot hover,Action action,int notches) {
        if (main.size()!=inventory.size() || storage.size()!=chest.size() || !allows(hover,action)) return 0;
        boolean inMain=main.contains(hover);
        int pointed=(inMain?main:storage).indexOf(hover);
        var key=(inMain?inventory:chest).get(pointed);
        if (action.sorting()) {
            return sort(inMain?inventory:chest,inMain?9:columns,action)?SORTED:0;
        }
        boolean deposit=action.wheel()?action==Action.DEPOSIT || action==Action.DEPOSIT_STACK:inMain;
        int count=transfer(owner,deposit?main:storage,deposit?storage:main,deposit?inventory:chest,deposit?chest:inventory,
                key,deposit==inMain?pointed:-1,action,deposit,notches);
        return deposit?count:-count;
    }

    private static boolean same(ItemStack a,ItemStack b) {
        return !a.isEmpty() && !b.isEmpty() && ItemStack.isSameItemSameComponents(a,b);
    }

    static int transfer(Player owner,List<Slot> from,List<Slot> to,List<ItemStack> src,List<ItemStack> dst,
                        ItemStack key,int pointed,Action action,boolean deposit,int notches) {
        // Stacks are replaced, never mutated in place. This shallow snapshot remains the initial filter.
        var initial=action==Action.MATCHING?List.copyOf(dst):List.<ItemStack>of();
        int moved=0;
        boolean single=action==Action.DEPOSIT || action==Action.WITHDRAW;
        // A wheel over the source stops when that exact stack is depleted. Over the
        // destination it may continue with the next matching source, in display order.
        int limit=action==Action.SWEEP || action.wheel() && pointed>=0?1:src.size();
        for (int pass=0;pass<limit;pass++) {
            int i=pointed<0?pass:(pass+pointed)%src.size();
            var stack=src.get(i);
            if (stack.isEmpty() || !from.isEmpty() && !from.get(i).mayPickup(owner)) continue;
            if (action==Action.MATCHING && initial.stream().noneMatch(old->same(stack,old))) continue;
            if ((action==Action.POINTED || action.wheel()) && !same(stack,key)) continue;
            if (deposit && !Accessories.accepts(stack)) continue;
            int wanted=single?Math.min(notches,stack.getCount()):stack.getCount();
            int left=wanted;
            // Top up every existing stack before considering any free slot.
            for (int phase=0;phase<2 && left>0;phase++) for (int j=0;j<dst.size() && left>0;j++) {
                var target=dst.get(j);
                if (phase==0?!same(stack,target):!target.isEmpty()) continue;
                int max=stack.getMaxStackSize();
                if (!to.isEmpty()) {
                    Slot slot=to.get(j);
                    if (!slot.mayPlace(stack) || !slot.container.canPlaceItem(slot.getContainerSlot(),stack)) continue;
                    max=Math.min(max,slot.getMaxStackSize(stack));
                }
                int amount=Math.min(left,max-target.getCount());
                if (amount<=0) continue;
                dst.set(j,stack.copyWithCount(target.getCount()+amount));
                left-=amount;
            }
            if (left<wanted) {
                src.set(i,stack.copyWithCount(stack.getCount()-wanted+left));
                moved+=wanted-left;
            }
            if (action.wheel()) {
                notches-=single?wanted-left:1;
                if (notches==0 || left>0) break;
            }
        }
        return moved;
    }

    private static int category(ItemStack stack) {
        var item=stack.getItem();
        if (item instanceof BlockItem) return 0;
        if (item instanceof ArmorItem) return 1;
        if (item instanceof TieredItem || item instanceof ProjectileWeaponItem || stack.isDamageableItem()) return 2;
        if (stack.has(DataComponents.FOOD) || item instanceof PotionItem) return 3;
        return 4;
    }

    static boolean sort(List<ItemStack> area,int columns,Action action) {
        var compact=new ArrayList<ItemStack>();
        for (var stack:area) {
            if (stack.isEmpty()) continue;
            int left=stack.getCount();
            if (left>stack.getMaxStackSize()) return false;
            for (var earlier:compact) {
                if (earlier.getCount()>=earlier.getMaxStackSize() || !same(earlier,stack)) continue;
                int add=Math.min(left,earlier.getMaxStackSize()-earlier.getCount());
                earlier.grow(add);
                left-=add;
                if (left==0) break;
            }
            if (left>0) compact.add(stack.copyWithCount(left));
        }
        // Server-side name order is independent of the clients' resource packs. Keep the original
        // order for equal names / registry keys with distinct components.
        // Resolve component-rich display names once per stack, not once per comparison.
        record Key(ItemStack stack,int category,String name,String id) {}
        var ordered=new ArrayList<Key>(compact.size());
        for (var stack:compact) ordered.add(new Key(stack,action==Action.SORT?0:category(stack),
                stack.getHoverName().getString(),BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
        ordered.sort(Comparator.comparingInt(Key::category).thenComparing(Key::name,String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Key::id));
        Collections.fill(area,ItemStack.EMPTY);
        int index=0;
        if (action==Action.COLUMNS) {
            for (int col=0;col<columns;col++) for (int slot=col;slot<area.size();slot+=columns) {
                if (index<ordered.size()) area.set(slot,ordered.get(index++).stack());
            }
        } else for (var key:ordered) area.set(index++,key.stack());
        return true;
    }

    static boolean valid(Player owner,List<Slot> slots,List<ItemStack> original,List<ItemStack> next) {
        for (int i=0;i<slots.size();i++) {
            Slot slot=slots.get(i);
            var old=original.get(i);
            var replacement=next.get(i);
            if (!ItemStack.matches(slot.getItem(),old) || !slot.isActive()) return false;
            if (ItemStack.matches(old,replacement)) continue;
            if (!old.isEmpty() && !slot.mayPickup(owner)) return false;
            if (!replacement.isEmpty() && (!slot.mayPlace(replacement)
                    || !slot.container.canPlaceItem(slot.getContainerSlot(),replacement)
                    || replacement.getCount()>slot.getMaxStackSize(replacement))) return false;
        }
        return true;
    }

    static void commit(List<Slot> slots,List<ItemStack> next) {
        for (int i=0;i<slots.size();i++) {
            var slot=slots.get(i);
            if (!ItemStack.matches(slot.getItem(),next.get(i))) slot.setByPlayer(next.get(i));
        }
    }
}
