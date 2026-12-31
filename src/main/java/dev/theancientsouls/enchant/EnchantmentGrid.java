package dev.theancientsouls.enchant;

import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.*;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Each row is five bits. Existing shapes are never resized on upgrade. */
public final class EnchantmentGrid {
    private static final String KEY = "the_ancient_souls:enchantment_grid";
    private EnchantmentGrid() {}

    private static final String LEVELS = KEY + "_levels";

    public static int width(ItemStack part) {
        var material = PartGrades.material(part);
        return material == null ? 3 : material.width();
    }
    public static int height(ItemStack part) {
        var material = PartGrades.material(part);
        return material == null ? 3 : material.height();
    }

    private static int extent(ItemStack part,boolean horizontal,int size) {
        if (size == 5 || part.getTagEnchantments().isEmpty()) return size;
        var data = part.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound(KEY);
        for (var key : part.getTagEnchantments().keySet()) {
            int mask = data.getInt(key.getRegisteredName()) & 0x1ffffff;
            while (mask != 0) {
                int i = Integer.numberOfTrailingZeros(mask);
                size = Math.max(size,1+(horizontal ? i%5 : i/5));
                mask &= mask-1;
            }
        }
        return size;
    }

    static int visibleWidth(ItemStack part) { return extent(part,true,width(part)); }
    static int visibleHeight(ItemStack part) { return extent(part,false,height(part)); }

    enum Piece {
        LINE("###"), SQUARE("##","##"), HOOK("###","#.."), ELBOW("#.","##"),
        FORK("###",".#."), STEP(".##","##."), CROSS(".#.","###",".#.");

        final int[][] cells;
        Piece(String... rows) {
            var points = new ArrayList<int[]>();
            for (int y = 0; y < rows.length; y++) for (int x = 0; x < rows[y].length(); x++)
                if (rows[y].charAt(x) == '#') points.add(new int[]{x,y});
            cells = points.toArray(int[][]::new);
        }
        int[][] copy() { return Arrays.stream(cells).map(int[]::clone).toArray(int[][]::new); }
    }

    public static int previewMask(String shape) {
        return mask(Piece.valueOf(shape.toUpperCase(Locale.ROOT)),0,0,0,3,3);
    }

    static Piece piece(Holder<Enchantment> key) {
        var rune = Workshop.current().runes().get(key.getRegisteredName());
        return rune == null ? Piece.ELBOW : Piece.valueOf(rune.shape().toUpperCase(Locale.ROOT));
    }

    private static final Map<Integer,Piece> SHAPES = new HashMap<>();
    static {
        for (var piece : Piece.values())
            for (var placement : placements(5,5,piece)) SHAPES.put(placement,piece);
    }

    // An already placed piece retains its geometry through pack changes, including old elbow layouts.
    static Piece existing(Holder<Enchantment> key,int mask) {
        return SHAPES.getOrDefault(mask,piece(key));
    }

    /** Centering is left to the screen. Keep the saved shape and rotation, including overhangs. */
    static int previewMask(Holder<Enchantment> key, int saved) {
        if (!SHAPES.containsKey(saved)) return mask(piece(key),0,0,0,3,3);
        int left = 4;
        for (int bits=saved; bits!=0; bits &= bits-1)
            left = Math.min(left,Integer.numberOfTrailingZeros(bits)%5);
        return saved >>> (Integer.numberOfTrailingZeros(saved)/5*5 + left);
    }

    static boolean grandfathered(ItemStack part,Holder<Enchantment> key,int level) {
        String id = key.getRegisteredName();
        var tag = part.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        if (!SHAPES.containsKey(tag.getCompound(KEY).getInt(id))) return false;
        var original = WorkshopRules.DEFAULTS.runes().get(id);
        var levels = tag.getCompound(LEVELS);
        if (levels.contains(id)) return levels.getInt(id) == level;
        // Legacy layouts predate the level stamp. Only trust levels within their original limit.
        int baseline = original == null ? key.value().getMaxLevel() : original.cap();
        return level <= baseline;
    }

    static Set<Integer> placements(int width, int height, Piece piece) {
        int[][] cells = piece.copy();
        Set<Integer> masks = new LinkedHashSet<>();
        for (int rotation = 0; rotation < 4; rotation++) {
            int maxX = 0, maxY = 0;
            for (int[] c : cells) { maxX = Math.max(maxX,c[0]); maxY = Math.max(maxY,c[1]); }
            for (int y = 0; y < height - maxY; y++) {
                for (int x = 0; x < width - maxX; x++) {
                    int mask = 0;
                    for (int[] c : cells) mask |= 1 << (x + c[0] + (y + c[1]) * 5);
                    masks.add(mask);
                }
            }
            for (int[] c : cells) {
                int old = c[0]; c[0] = maxY - c[1]; c[1] = old;
            }
        }
        return masks;
    }

    /** The clicked cell anchors the top left corner of the piece's bounding box. */
    static int mask(Piece piece, int turns, int x, int y, int width, int height) {
        int[][] cells = piece.copy();
        for (int i = 0; i < (turns & 3); i++) {
            int bottom = 0;
            for (int[] cell : cells) bottom = Math.max(bottom, cell[1]);
            for (int[] cell : cells) {
                int before = cell[0];
                cell[0] = bottom - cell[1];
                cell[1] = before;
            }
        }
        int mask = 0;
        for (var cell : cells) {
            int cx = x + cell[0], cy = y + cell[1];
            if (cx < 0 || cx >= width || cy < 0 || cy >= height) return 0;
            mask |= 1 << (cx + cy * 5);
        }
        return mask;
    }

    private static boolean valid(ItemStack part, Map<Holder<Enchantment>, Integer> layout) {
        int used = 0;
        var data = part.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(KEY);
        for (var e : layout.entrySet()) {
            int mask = e.getValue();
            int saved = data.getInt(e.getKey().getRegisteredName());
            Piece shape = existing(e.getKey(),saved);
            if ((mask & used) != 0 || SHAPES.get(mask) != shape) return false;
            if (mask != saved && !placements(width(part), height(part), shape).contains(mask)) return false;
            used |= mask;
        }
        return true;
    }

    public static boolean save(ItemStack part, Map<Holder<Enchantment>, Integer> layout) {
        var stored = part.getTagEnchantments();
        if (!stored.keySet().equals(layout.keySet()) || !valid(part,layout)) return false;
        CompoundTag data = new CompoundTag();
        CompoundTag levels = new CompoundTag();
        for (var entry : layout.entrySet()) {
            var key = entry.getKey();
            int level = stored.getLevel(key);
            if (level > Enchanting.cap(key) && !grandfathered(part,key,level)) return false;
            data.putInt(key.getRegisteredName(),entry.getValue());
            levels.putInt(key.getRegisteredName(),level);
        }
        CustomData.update(DataComponents.CUSTOM_DATA, part, tag -> {
            if (data.isEmpty()) tag.remove(KEY);
            else tag.put(KEY,data);
            if (levels.isEmpty()) tag.remove(LEVELS);
            else tag.put(LEVELS,levels);
        });
        return true;
    }

    /** Reassembly also runs during wear. Validate saved pieces without rebuilding a preview map. */
    static boolean fits(ItemStack part, ItemEnchantments enchantments) {
        return readLayout(part, enchantments, null);
    }

    /** Existing parts predate the saved layout. Fill only missing shapes, without moving saved ones. */
    public static Map<Holder<Enchantment>, Integer> layout(ItemStack part, ItemEnchantments enchantments) {
        var result = new LinkedHashMap<Holder<Enchantment>,Integer>();
        return readLayout(part, enchantments, result) ? result : null;
    }

    /** Anvil preview only. Preserve upgrades and overhangs, try each saved position first.
     * Never use this to silently repair a corrupt layout or to rearrange equipment during wear. */
    @Nullable
    static Map<Holder<Enchantment>,Integer> repack(ItemStack part, List<Holder<Enchantment>> movable) {
        var layout = layout(part,part.getTagEnchantments());
        if (layout == null) return null;
        int w = width(part), h = height(part), available = 0;
        for (int y=0; y<h; y++) available |= ((1 << w)-1) << (5*y);
        var order = new ArrayList<Holder<Enchantment>>();
        var masks = new ArrayList<Set<Integer>>();
        int required = 0;
        // New pieces come first in the UI, but try to preserve the original pieces first here.
        for (var key : movable.reversed()) {
            int prior = layout.getOrDefault(key,0);
            if ((prior & ~available) != 0) continue;
            var shape = existing(key,prior);
            required += shape.cells.length;
            var options = new LinkedHashSet<Integer>();
            if (prior != 0) options.add(layout.remove(key));
            options.addAll(placements(w,h,shape));
            order.add(key);
            masks.add(options);
        }
        int used = 0;
        for (int mask : layout.values()) used |= mask;
        if (required > Integer.bitCount(available & ~used)) return null;
        return fit(order,masks,layout,new HashSet<>(),0,used) ? layout : null;
    }

    private static boolean readLayout(ItemStack part, ItemEnchantments enchantments,
            @Nullable Map<Holder<Enchantment>,Integer> result) {
        var root = part.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (root.contains(KEY) && !root.contains(KEY,Tag.TAG_COMPOUND)) return false;
        var data = root.getCompound(KEY);
        int used = 0;
        List<Holder<Enchantment>> pieces = null;
        for (var key : enchantments.keySet()) {
            String id = key.getRegisteredName();
            if (!data.contains(id)) {
                // Every piece fits an empty grid of the minimum size (3 by 3).
                if (result == null && enchantments.size() == 1) return true;
                if (pieces == null) pieces = new ArrayList<>();
                pieces.add(key);
                continue;
            }
            int mask = data.getInt(id);
            // Old shapes and overhangs survive rule changes, but never overlap.
            if (!data.contains(id,Tag.TAG_INT) || !SHAPES.containsKey(mask) || (used & mask) != 0) return false;
            if (result != null) result.put(key,mask);
            used |= mask;
        }
        if (pieces == null) return true;
        pieces.sort(Comparator.comparing(entry -> entry.getRegisteredName()));
        int w = width(part), h = height(part);
        int available = 0;
        for (int row=0;row<h;row++) available |= ((1 << w)-1) << (row*5);
        if (Integer.bitCount(used & available) + pieces.stream().mapToInt(e -> piece(e).cells.length).sum() > w*h) return false;
        var masks = pieces.stream().map(e -> placements(w,h,piece(e))).toList();
        return fit(pieces, masks, result, new HashSet<>(), 0, used);
    }

    private static boolean fit(List<Holder<Enchantment>> pieces, List<Set<Integer>> options,
            @Nullable Map<Holder<Enchantment>, Integer> result, Set<Integer> tried, int index, int used) {
        if (index == pieces.size()) return true;
        if (!tried.add(used) || tried.size() > 30000) return false;
        for (int mask : options.get(index)) {
            if ((mask & used) != 0) continue;
            if (result != null) result.put(pieces.get(index), mask);
            if (fit(pieces, options, result, tried, index+1, used | mask)) return true;
        }
        if (result != null) result.remove(pieces.get(index));
        return false;
    }
}
