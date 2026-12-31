package dev.theancientsouls.enchant;

import dev.theancientsouls.realms.RealmRunes;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.remains.StationInputs;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EnchantingTableBlock;
import static dev.theancientsouls.enchant.Enchanting.text;
import static dev.theancientsouls.enchant.Ledger.icon;

/** Display slots 0..53, player inventory 54..89 and a separate three-slot workstation. */
public final class RuneMenu extends ChestMenu implements StationInputs {
    public static final int TARGET = 90, DICTIONARY = 91, LAPIS = 92;
    private static final int PLAYER = 54, HOTBAR = 81;
    private static final String RECOVERY_FEE = "the_ancient_souls:recovery_fee";
    private static final String GLYPH = "the_ancient_souls:rune_glyph";
    private static final String LEDGER_ONLY = "the_ancient_souls:ledger_only";
    private static final String MARK = "the_ancient_souls:rune_mark";
    private static final String POWER = "the_ancient_souls:shelf_power";
    // Container IDs are reused. Reserve six button bits for the action and 25 for the preview.
    private static final AtomicInteger QUOTES = new AtomicInteger();
    private final DataSlot low = DataSlot.standalone(), high = DataSlot.standalone();
    private final Player owner;
    private final Level world;
    private final SimpleContainer inputs = new SimpleContainer(3);
    private final ItemStack[] references = new ItemStack[3], quoted = new ItemStack[3];
    private final WorkshopRules ruleset = Workshop.current();
    private final List<EnchantmentInstance> choices = new ArrayList<>();
    private int directCount;
    private final BlockPos station;
    private final boolean grind;
    private ItemStack source = ItemStack.EMPTY;
    private int seed, power, enchantingSkill;
    private long learningRevision;
    private int selected = -1;
    private boolean committing, closed, ready, readable;
    private final Map<Holder<Enchantment>, Integer> board = new LinkedHashMap<>();
    private Holder<Enchantment> moving;
    private int rotation;
    private int proposed;

    RuneMenu(int id, Player player, BlockPos pos, boolean grind) {
        super((grind ? Enchanting.GRIND_MENU : Enchanting.RUNE_MENU).get(), id, player.getInventory(), new SimpleContainer(54), 6);
        addDataSlot(low);
        addDataSlot(high);
        owner = player;
        world = player.level();
        this.station = pos.immutable();
        this.grind = grind;
        input(TARGET,10,11);
        input(DICTIONARY,44,11);
        input(LAPIS,78,11);
        if (!world.isClientSide) {
            inputs.addListener(container -> refreshIfChanged());
            refresh();
        }
    }

    @Override protected Slot addSlot(Slot slot) {
        // ChestMenu builds the display and inventory before our constructor runs.
        if (slots.size() < PLAYER) {
            return super.addSlot(new Slot(slot.container,slot.getContainerSlot(),-2000,-2000) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public boolean mayPickup(Player player) { return false; }
                @Override public boolean isActive() { return false; }
            });
        }
        if (slots.size() < TARGET) {
            int offset = slots.size() - PLAYER;
            return super.addSlot(new Slot(slot.container,slot.getContainerSlot(),10+18*(offset%9),
                    slots.size() < HOTBAR ? 149+18*(offset/9) : 207));
        }
        return super.addSlot(slot);
    }

    private void input(int id, int x, int y) {
        addSlot(new Slot(inputs,id-TARGET,x,y) {
            @Override public boolean mayPlace(ItemStack stack) {
                return switch (id) {
                    case TARGET -> Enchanting.isPart(stack) || (!grind && stack.is(Items.BOOK)
                            && !stack.isEnchanted() && !stack.has(DataComponents.STORED_ENCHANTMENTS));
                    case DICTIONARY -> stack.is(Enchanting.LEDGER.get());
                    case LAPIS -> !grind && stack.is(Items.LAPIS_LAZULI);
                    default -> false;
                };
            }
            @Override public int getMaxStackSize() { return id == LAPIS ? 64 : 1; }
            @Override public boolean isActive() { return id != LAPIS || !grind; }
        });
    }

    // The death snapshot drains only the actual inputs. A later close sees empty slots.
    @Override public Container stationInputs() { return inputs; }

    // Compare both identity and contents. Replacing a stack by an equal one, or editing its
    // components in place without notifying the slot, must invalidate the previous button.
    private boolean refreshIfChanged() {
        if (world.isClientSide || closed || committing) return false;
        for (int i=0; i<quoted.length; i++) {
            var item = inputs.getItem(i);
            if (item != references[i] || !ItemStack.matches(item,quoted[i])) {
                refresh();
                return true;
            }
        }
        if (ready && (grind ? enchantingSkill != PlayerState.skill(owner,"enchanting")
                : seed != owner.getEnchantmentSeed() || learningRevision != RealmRunes.revision(owner))) {
            refresh();
            return true;
        }
        return false;
    }

    private void refresh() {
        resetChoice();
        choices.clear();
        board.clear();
        for (int i=0; i<quoted.length; i++) {
            references[i] = inputs.getItem(i);
            quoted[i] = references[i].copy();
        }
        source = quoted[0];
        ready = source.getCount()==1 && getSlot(TARGET).mayPlace(source)
                && Ledger.checked(quoted[1]) != null
                && (quoted[2].isEmpty() || getSlot(LAPIS).mayPlace(quoted[2]));
        readable = false;
        if (ready) {
            enchantingSkill = PlayerState.skill(owner,"enchanting");
            seed = owner.getEnchantmentSeed();
            learningRevision = RealmRunes.revision(owner);
            power = grind ? 0 : bookshelfPower(owner,station);
            if (!source.is(Items.BOOK)) {
                var saved = EnchantmentGrid.layout(source,source.getTagEnchantments());
                readable = saved != null;
                if (readable) board.putAll(saved);
            }
            offers();
        }
        draw();
    }

    @Override public void broadcastChanges() {
        refreshIfChanged();
        super.broadcastChanges();
    }

    private void offers() {
        if (grind) {
            for (var entry : source.getTagEnchantments().entrySet())
                choices.add(new EnchantmentInstance(entry.getKey(), entry.getIntValue()));
            choices.sort(Comparator.comparing(e -> e.enchantment.getRegisteredName()));
        } else {
            // Compatibility with existing runes and board space only affect direct placement.
            // Even an entirely conflicting roll may be purchased for the dictionary.
            var available = owner.registryAccess().registryOrThrow(Registries.ENCHANTMENT).holders()
                .filter(key -> RealmRunes.candidate(owner, key, power))
                .sorted(Comparator.comparing(e -> e.getRegisteredName())).toList();
            var pool = new ArrayList<Holder<Enchantment>>();
            for (var key : available) if (source.is(Items.BOOK) || Enchanting.supported(source,key)) pool.add(key);
            directCount = pool.size();
            var random = new Random(seed);
            Collections.shuffle(pool, random);
            // Keep every applicable candidate before filling vacant rows with
            // other distinct, table-eligible runes for the ledger alone.
            if (pool.size() < 3) {
                var extra = new ArrayList<>(available);
                extra.removeAll(pool);
                Collections.shuffle(extra, random);
                pool.addAll(extra.subList(0, Math.min(3 - pool.size(), extra.size())));
            }
            for (int i = 0; i < Math.min(3,pool.size()); i++) {
                var key = pool.get(i);
                int level = 1 + power * (i + 2) / 15;
                choices.add(new EnchantmentInstance(key,Math.min(Enchanting.cap(key),Math.min(key.value().getMaxLevel(), level))));
            }
        }
    }

    private static int bookshelfPower(Player player, BlockPos table) {
        var world = player.level();
        float power = 0;
        for (var offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
            if (!EnchantingTableBlock.isValidBookShelf(world,table,offset)) continue;
            var pos = table.offset(offset);
            power += world.getBlockState(pos).getEnchantPowerBonus(world,pos);
        }
        return Math.clamp((int)power,0,15);
    }

    private EnchantmentGrid.Piece movingPiece() {
        return EnchantmentGrid.existing(moving, board.getOrDefault(moving,0));
    }

    @Override public boolean stillValid(Player player) {
        if (closed || player != owner || player.level() != world || !Ledger.active(player)) return false;
        if (world.isClientSide) return true;
        return ruleset == Workshop.current() && player.distanceToSqr(station.getCenter()) <= 64 && world.getBlockState(station)
                .is(grind ? Blocks.GRINDSTONE : Blocks.ENCHANTING_TABLE);
    }

    @Override public void removed(Player player) {
        if (player != owner || closed) return;
        closed = true;
        super.removed(player);
        if (!world.isClientSide) clearContainer(player,inputs);
    }

    private static ItemEnchantments stored(EnchantmentInstance entry) {
        var rune = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        rune.set(entry.enchantment,entry.level);
        return rune.toImmutable();
    }

    private ItemStack preview() {
        if (!grind && selected >= directCount) return ItemStack.EMPTY;
        if (source.is(Items.BOOK) && selected >= 0) {
            var result = source.transmuteCopy(Items.ENCHANTED_BOOK,1);
            result.set(DataComponents.STORED_ENCHANTMENTS,stored(choices.get(selected)));
            return result;
        }
        ItemStack result = source.copy();
        if (!readable) return ItemStack.EMPTY;
        if (selected == -1) return EnchantmentGrid.save(result,board) ? result : ItemStack.EMPTY;
        var c = choices.get(selected);
        var preview = new LinkedHashMap<>(board);
        if (grind) {
            var after = new ItemEnchantments.Mutable(source.getTagEnchantments());
            after.set(c.enchantment,0);
            result.set(DataComponents.ENCHANTMENTS, after.toImmutable());
            preview.remove(c.enchantment);
            if (!EnchantmentGrid.save(result,preview)) return ItemStack.EMPTY;
        } else {
            if (!preview.containsKey(c.enchantment)) {
                if (proposed == 0) return ItemStack.EMPTY;
                preview.put(c.enchantment,proposed);
            }
            if (Enchanting.put(result,c.enchantment,c.level,preview) == 0) return ItemStack.EMPTY;
        }
        return result;
    }

    boolean grinding() { return grind; }
    static int choiceSlot(int index) { return 6 + index % 3 + 9 * (index / 3); }
    static int recoveryFee(int original, int skill) {
        int percent = 100 - SkillEffects.recoveryDiscount(skill);
        return Math.max(1, (int)(((long)original * percent + 99) / 100));
    }
    static int shownFee(ItemStack choice, boolean grind, int index) {
        return grind ? Math.max(1, choice.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
            .copyTag().getInt(RECOVERY_FEE)) : index + 1;
    }
    static int shownGlyph(ItemStack choice) {
        return choice.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt(GLYPH);
    }
    static int shownPower(ItemStack icon) {
        var data = icon.get(DataComponents.CUSTOM_DATA);
        return data == null ? -1 : data.copyTag().getInt(POWER);
    }
    static boolean ledgerOnly(ItemStack choice) {
        return choice.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getBoolean(LEDGER_ONLY);
    }
    static int mark(ItemStack cell) {
        var data = cell.get(DataComponents.CUSTOM_DATA);
        return data == null ? 0 : data.copyTag().getInt(MARK);
    }
    private int fee(int index) {
        return grind ? recoveryFee(choices.get(index).level, enchantingSkill) : index + 1;
    }

    private void resetChoice() {
        moving = null;
        selected = -1;
        proposed = rotation = 0;
    }

    private void select(int index) {
        resetChoice();
        selected = index;
        var key = choices.get(index).enchantment;
        if (!grind && index < directCount && readable && !board.containsKey(key)) moving = key;
    }

    private void cell(int x, int y, boolean rotate) {
        if (grind || !readable) return;
        if (moving == null) {
            int bit = 1 << (x + y*5);
            for (var e : board.entrySet()) {
                if ((e.getValue() & bit) == 0) continue;
                resetChoice();
                moving = e.getKey();
                // Retain current orientation when picking up an existing piece.
                for (int r=0; r<4; r++) {
                    int shape = EnchantmentGrid.mask(movingPiece(),r,0,0,3,3);
                    int delta = Integer.numberOfTrailingZeros(e.getValue()) - Integer.numberOfTrailingZeros(shape);
                    if (delta >= 0 && (shape << delta) == e.getValue()) { rotation = r; break; }
                }
                break;
            }
            if (moving == null || !rotate) return;
        }
        if (rotate) {
            rotation = (rotation+1) % 4;
            proposed = 0;
            return;
        }
        int mask = EnchantmentGrid.mask(movingPiece(), rotation, x, y, EnchantmentGrid.width(source), EnchantmentGrid.height(source));
        if (mask == 0) return;
        for (var e : board.entrySet()) if (!e.getKey().equals(moving) && (e.getValue() & mask) != 0) return;
        if (selected >= 0) proposed = mask;
        else {
            board.put(moving,mask);
            resetChoice();
        }
    }

    private void draw() {
        int quote = ready ? QUOTES.updateAndGet(n -> n == 0x1ffffff ? 1 : n + 1) : 0;
        low.set(quote & 0x7fff);
        high.set(quote >>> 15);
        var box = getContainer();
        box.clearContent();
        box.setItem(45,source.copy());
        if (!ready) return;
        for (int i=0; i<Math.min(choices.size(), grind ? 12 : 3); i++) {
            var entry = choices.get(i);
            int price = fee(i);
            var name = Enchantment.getFullname(entry.enchantment,entry.level).copy().append(text(grind ? "recover_cost" : "cost",price));
            var option = icon(i==selected ? Items.ENCHANTED_BOOK : Items.BOOK,name);
            boolean ledgerOnly = !grind && i >= directCount;
            CustomData.update(DataComponents.CUSTOM_DATA, option, tag -> {
                if (grind) tag.putInt(RECOVERY_FEE, price);
                if (ledgerOnly) tag.putBoolean(LEDGER_ONLY,true);
                tag.putInt(GLYPH, EnchantmentGrid.previewMask(entry.enchantment,board.getOrDefault(entry.enchantment,0)));
            });
            // Give the view a structured name, rank and piece identity independent of language.
            option.set(DataComponents.STORED_ENCHANTMENTS,stored(entry));
            box.setItem(choiceSlot(i), option);
        }
        var result = preview();
        if (selected >= 0) {
            if (!result.isEmpty()) box.setItem(47, result);
            if (!grind) box.setItem(51,icon(result.isEmpty()?Items.BARRIER:Items.LIME_DYE,
                    text(result.isEmpty() ? (moving != null && proposed == 0 ? "place" : "invalid") : "apply")));
            box.setItem(53,icon(Enchanting.LEDGER.get(),text("store")));
        }
        if (grind && choices.isEmpty()) box.setItem(49,icon(Items.PAPER,text("no_runes")));
        if (!grind) {
            var shelf = icon(Items.BOOKSHELF,text("power",power));
            CustomData.update(DataComponents.CUSTOM_DATA, shelf, tag -> tag.putInt(POWER,power));
            box.setItem(46,shelf);
            box.setItem(48,icon(Items.FEATHER, text("controls")));
            box.setItem(43,icon(Items.RED_DYE, text("cancel")));
            if (moving != null) {
                int cursor = EnchantmentGrid.mask(movingPiece(),rotation,0,0,3,3);
                for (int row=0; row<3; row++) for (int col=0; col<3; col++) {
                    if ((cursor & 1 << (row*5+col)) != 0)
                        box.setItem(15+row*9+col,icon(Items.LIME_STAINED_GLASS_PANE,text("piece")));
                }
                box.setItem(42,icon(Items.ARROW,text("rotate")));
            }
            if (selected < 0 && moving == null && !board.isEmpty())
                box.setItem(49,icon(Items.WRITABLE_BOOK, text("save")));
        }
        if (!readable) return;
        if (result.isEmpty()) result = source;
        var layout = new LinkedHashMap<>(board);
        if (proposed != 0 && moving != null) layout.put(moving, proposed);
        int rows = EnchantmentGrid.visibleHeight(source), cols = EnchantmentGrid.visibleWidth(source);
        for (int y=0;y<rows;y++) for(int x=0;x<cols;x++) {
            var pixel = x>=EnchantmentGrid.width(source) || y>=EnchantmentGrid.height(source) ? ItemStack.EMPTY : icon(Items.GRAY_STAINED_GLASS_PANE,text(moving == null ? "vacant" : "moving"));
            int i=0;
            for (var entry : layout.entrySet()) {
                if ((entry.getValue() & (1 << (x + y * 5))) != 0) {
                    var color = switch(i) {
                        case 0 -> Items.BLUE_STAINED_GLASS_PANE;
                        case 1 -> Items.YELLOW_STAINED_GLASS_PANE;
                        case 2 -> Items.MAGENTA_STAINED_GLASS_PANE;
                        case 3 -> Items.GREEN_STAINED_GLASS_PANE;
                        case 4 -> Items.ORANGE_STAINED_GLASS_PANE;
                        case 5 -> Items.CYAN_STAINED_GLASS_PANE;
                        case 6 -> Items.BROWN_STAINED_GLASS_PANE;
                        default -> Items.PURPLE_STAINED_GLASS_PANE;
                    };
                    int level = result.getTagEnchantments().getLevel(entry.getKey());
                    if (entry.getKey().equals(moving)) color = Items.LIME_STAINED_GLASS_PANE;
                    if (grind && selected >= 0 && choices.get(selected).enchantment.equals(entry.getKey())) {
                        color = Items.RED_STAINED_GLASS_PANE;
                        level = choices.get(selected).level;
                    }
                    pixel = icon(color, Enchantment.getFullname(entry.getKey(), Math.max(1,level)));
                    if (Integer.numberOfTrailingZeros(entry.getValue()) == x + y * 5)
                        CustomData.update(DataComponents.CUSTOM_DATA, pixel,
                                tag -> tag.putInt(MARK, RuneMark.forId(entry.getKey().getRegisteredName())));
                }
                i++;
            }
            box.setItem(x+9*y,pixel);
        }
    }

    @Override public boolean canDragTo(Slot slot) {
        return slot.index >= PLAYER && slot.isActive();
    }

    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.index >= PLAYER && slot.isActive();
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < PLAYER || index >= slots.size() || committing || player.containerMenu != this
                || !stillValid(player)) return ItemStack.EMPTY;
        var slot = getSlot(index);
        if (!slot.isActive() || !slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        var stack = slot.getItem();
        var original = stack.copy();
        if (index >= TARGET) {
            if (!moveItemStackTo(stack,PLAYER,TARGET,true)) return ItemStack.EMPTY;
        } else {
            int destination = getSlot(TARGET).mayPlace(stack) ? TARGET
                    : getSlot(DICTIONARY).mayPlace(stack) ? DICTIONARY
                    : getSlot(LAPIS).mayPlace(stack) ? LAPIS : -1;
            if (destination >= 0) {
                if (!moveItemStackTo(stack,destination,destination+1,false)) return ItemStack.EMPTY;
            } else if (index < HOTBAR ? !moveItemStackTo(stack,HOTBAR,TARGET,false)
                                     : !moveItemStackTo(stack,PLAYER,HOTBAR,false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        slot.onTake(player,stack);
        return original;
    }

    @Override public void clicked(int slot, int button, ClickType type, Player player) {
        if (player != owner || player.containerMenu != this || closed || committing) return;
        if (!stillValid(player)) { player.closeContainer(); return; }
        if (slot == SLOT_CLICKED_OUTSIDE) {
            if (type == ClickType.PICKUP || type == ClickType.QUICK_MOVE || type == ClickType.QUICK_CRAFT
                    && (getQuickcraftHeader(button)==QUICKCRAFT_HEADER_START || getQuickcraftHeader(button)==QUICKCRAFT_HEADER_END))
                super.clicked(slot,button,type,player);
            return;
        }
        if (slot < 0 || slot >= slots.size()) return;
        if (slot >= PLAYER) {
            if (getSlot(slot).isActive()) super.clicked(slot,button,type,player);
            return;
        }
        if (world.isClientSide) return;
        if (refreshIfChanged() || !ready || type != ClickType.PICKUP || (button != 0 && button != 1) || !getCarried().isEmpty()) {
            broadcastFullState(); return;
        }
        int x = slot % 9, y = slot / 9;
        if (x>=6 && y < (grind ? 4 : 1)) {
            int index = y*3 + x-6;
            if (index >= choices.size()) return;
            select(index);
        } else if (x<5 && y<5) cell(x,y,button==1);
        else if (!grind && moving != null && (slot == 42 || (x>=6 && y>=1 && y<=3))) {
            rotation = (rotation + 1) % 4;
            proposed = 0;
        } else if (!grind && slot == 43) resetChoice();
        else return;
        draw();
        broadcastFullState();
    }

    // Ordinary inventory clicks may edit the preview but cannot spend resources or write a part.
    public int request(int slot) {
        int quote = high.get() << 15 | low.get();
        return quote == 0 || (slot != 49 && slot != 51 && slot != 53) ? -1 : quote << 6 | slot;
    }

    @Override public boolean clickMenuButton(Player player, int action) {
        int slot = action & 63;
        if (action < 0 || committing || world.isClientSide || player.containerMenu != this
                || !stillValid(player) || !getCarried().isEmpty()) return false;
        if (refreshIfChanged() || !ready || action != request(slot)) return false;
        if (!grind && power != bookshelfPower(player,station)) {
            player.displayClientMessage(text("changed"), true);
            refresh();
            broadcastChanges();
            return false;
        }
        committing = true;
        try {
            if (slot == 49) {
                if (grind || selected >= 0 || moving != null || board.isEmpty()) return false;
                var updated = preview();
                if (updated.isEmpty()) return false;
                inputs.setItem(0,updated);
            } else if (selected < 0 || (grind && slot != 53) || !confirm(player,slot==53)) {
                return false;
            }
        } finally {
            committing = false;
        }
        if (!closed) {
            refresh();
            broadcastChanges();
        }
        return true;
    }

    private boolean confirm(Player player, boolean store) {
        boolean writeTarget = grind || !store;
        var result = writeTarget ? preview() : ItemStack.EMPTY;
        if (writeTarget && result.isEmpty()) return false;
        int fee = fee(selected);
        if (!player.hasInfiniteMaterials() && (player.experienceLevel < fee ||
                !grind && inputs.getItem(2).getCount() < fee)) return false;
        var entry = choices.get(selected);
        if (!grind && !RealmRunes.candidate(owner, entry.enchantment, power)) return false;
        if (store && !Ledger.add(inputs.getItem(1),entry.enchantment,entry.level)) return false;
        if (writeTarget) inputs.setItem(0,result);
        if (!player.hasInfiniteMaterials() && !grind) inputs.removeItem(2,fee);
        if (!grind) player.onEnchantmentPerformed(store ? source : result,player.hasInfiniteMaterials()?0:fee);
        else if (!player.hasInfiniteMaterials()) player.giveExperienceLevels(-fee);
        if (grind && store) Milestone.RECYCLE.mark(player);
        return true;
    }
}
