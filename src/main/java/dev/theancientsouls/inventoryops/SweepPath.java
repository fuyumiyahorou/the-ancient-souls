package dev.theancientsouls.inventoryops;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** A single stroke in menu-local coordinates. Only the 16px slot interiors count as hits. */
final class SweepPath {
    final Slot first;
    final ItemStack initial;
    final List<Slot> source;
    final double startX,startY;
    private final BitSet visited=new BitSet();
    private final ArrayList<Entry> entries=new ArrayList<>();
    private static final Comparator<Entry> BY_TIME=Comparator.comparingDouble(Entry::time);
    private double x,y;
    boolean confirmed;
    private record Entry(Slot slot,double time) {}

    SweepPath(Slot first,List<Slot> source,double x,double y) {
        this.first=first;
        this.initial=first.getItem().copy();
        this.source=List.copyOf(source);
        this.startX=this.x=x;
        this.startY=this.y=y;
        visited.set(first.index);
    }

    boolean unchanged() {
        return first.isActive() && ItemStack.matches(initial,first.getItem());
    }

    /** Return false when the pending click leaves its region before crossing another valid slot. */
    boolean move(double endX,double endY,Predicate<Slot> visible,Consumer<Slot> submit) {
        if (!confirmed && !unchanged()) return false;
        entries.clear();
        double dx=endX-x,dy=endY-y;
        for (var s:source) {
            if (visited.get(s.index)) continue;
            double t=entry(x,y,dx,dy,s.x,s.y);
            if (Double.isFinite(t) && s.isActive() && visible.test(s)) entries.add(new Entry(s,t));
        }
        if (entries.size()>1) entries.sort(BY_TIME);
        for (var entry:entries) {
            if (!confirmed) {
                confirmed=true;
                if (!initial.isEmpty()) submit.accept(first);
            }
            var slot=entry.slot;
            visited.set(slot.index);
            if (slot.hasItem()) submit.accept(slot);
        }
        x=endX;
        y=endY;
        // Allow the two-pixel gutters between neighboring cells, but never treat them as hits.
        if (confirmed) return true;
        for (var s:source) if (x>=s.x-2 && x<s.x+18 && y>=s.y-2 && y<s.y+18 && s.isActive()) return true;
        return false;
    }

    static double entry(double x,double y,double dx,double dy,int left,int top) {
        double begin=0,end=1;
        if (dx==0) {
            if (x<left || x>=left+16) return Double.NaN;
        } else {
            double a=(left-x)/dx,b=(left+16-x)/dx;
            begin=Math.max(begin,Math.min(a,b));
            end=Math.min(end,Math.max(a,b));
        }
        if (dy==0) {
            if (y<top || y>=top+16) return Double.NaN;
        } else {
            double a=(top-y)/dy,b=(top+16-y)/dy;
            begin=Math.max(begin,Math.min(a,b));
            end=Math.min(end,Math.max(a,b));
        }
        // Do not take cells touched at a corner. The endpoint belongs to its half-open slot.
        return begin<end || begin==1 && end==1 && x+dx>=left && x+dx<left+16
                && y+dy>=top && y+dy<top+16 ? begin:Double.NaN;
    }
}
