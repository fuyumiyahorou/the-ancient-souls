package dev.theancientsouls.cartography;

import dev.theancientsouls.cartography.MapMarkers.Icon;
import dev.theancientsouls.cartography.MapMarkers.Mark;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;

/** Build once per completed response. A 64-block cell covers four chunks per side. */
final class MarkerIndex {
    static final MarkerIndex EMPTY = new MarkerIndex(List.of());
    private final List<Mark> all;
    private final Long2ObjectOpenHashMap<List<Entry>> cells = new Long2ObjectOpenHashMap<>();
    private record Entry(int order,Icon icon) {}

    MarkerIndex(List<Mark> marks) {
        all = List.copyOf(marks);
        var groups = new Long2ObjectOpenHashMap<Entry>();
        for (int i=0;i<all.size();i++) {
            var m = all.get(i);
            long key = BlockPos.asLong(m.x(),m.kind()==0?0:1,m.z());
            Entry first = groups.get(key);
            if (first==null) groups.put(key,new Entry(i,new Icon(m,1,null)));
            else {
                var icon=first.icon();
                var other=icon.other()==null && !m.equals(icon.mark())?m:icon.other();
                groups.put(key,new Entry(first.order(),new Icon(icon.mark(),icon.count()+1,other)));
            }
        }
        for (var entry:groups.values()) {
            var m=entry.icon().mark();
            long key=BlockPos.asLong(m.x()>>6,0,m.z()>>6);
            var cell=cells.get(key);
            if (cell==null) cells.put(key,cell=new ArrayList<>());
            cell.add(entry);
        }
    }

    List<Mark> all() { return all; }

    private record View(int x0,int z0,int x1,int z1,List<Icon> icons) {}
    // The parchment and HUD can both render in one frame. Keep the two most recent windows.
    private View last,previous;

    List<Icon> within(int x0,int z0,int x1,int z1) {
        if (cells.isEmpty() || x1<x0 || z1<z0) return List.of();
        if (last!=null && last.x0==x0 && last.z0==z0 && last.x1==x1 && last.z1==z1) return last.icons;
        if (previous!=null && previous.x0==x0 && previous.z0==z0 && previous.x1==x1 && previous.z1==z1)
            return previous.icons;
        var found=new ArrayList<Entry>();
        int left=x0>>6, right=x1>>6, top=z0>>6, bottom=z1>>6;
        if ((long)(right-left+1)*(bottom-top+1)>cells.size()) {
            // Huge rectangles and very sparse sheets: visit occupied cells only.
            for (var pair:cells.long2ObjectEntrySet()) {
                int x=BlockPos.getX(pair.getLongKey()), z=BlockPos.getZ(pair.getLongKey());
                if (x>=left && x<=right && z>=top && z<=bottom) found.addAll(pair.getValue());
            }
        } else {
            for (int x=left;x<=right;x++) for (int z=top;z<=bottom;z++) {
                var cell=cells.get(BlockPos.asLong(x,0,z));
                if (cell!=null) found.addAll(cell);
            }
        }
        found.removeIf(e->{
            var m=e.icon().mark();
            return m.x()<x0 || m.x()>x1 || m.z()<z0 || m.z()>z1;
        });
        found.sort(Comparator.comparingInt(Entry::order));
        previous=last;
        last=new View(x0,z0,x1,z1,found.stream().map(Entry::icon).toList());
        return last.icons;
    }
}
