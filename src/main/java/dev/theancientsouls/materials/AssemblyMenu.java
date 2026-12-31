package dev.theancientsouls.materials;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.remains.StationInputs;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Blocks;

/** The four station inputs are real. No preview or plan icon ever enters that container. */
public final class AssemblyMenu extends AbstractContainerMenu implements StationInputs {
    static final int INPUT = 2, PREVIEW = 6, CONFIRM = 8, INVENTORY = 9;
    static final int ASSEMBLE_TAB = 1, DISASSEMBLE_TAB = 2;
    static final int TEMPLATE_BUTTON = 16;
    // 40..68 already encode plan, service and component actions. Keep old packet IDs stable.
    static int templateButton(EquipmentTemplate template) {
        return template.ordinal() >= EquipmentTemplate.HEAVY_HELMET.ordinal() ? 69 + template.ordinal() - EquipmentTemplate.HEAVY_HELMET.ordinal()
                : TEMPLATE_BUTTON + template.ordinal();
    }

    private static int selectedTemplate(int action) {
        for (var template : TEMPLATES) if (templateButton(template) == action) return template.ordinal();
        return -1;
    }
    static final int SAVE_PLAN = 40, OPEN_PLAN = 41, CLOSE_PLAN = 42, MAKE_ONE = 43, MAKE_ALL = 44, FORGET_PLAN = 45;
    static final int PART_TAB = 46, PART_SELECT = 47, PART_LESS = 51, PART_MORE = 52;
    static final int MODIFY_TAB=53, CHANGE_ROLE=54, CHOOSE_ACTION=58;
    static final int NEXT_PATTERNS=62, GROUP_PREV=63, GROUP_NEXT=64, CORE_PREV=65, CORE_NEXT=66;
    static final int HONE_TAB=67, SPECIALIZE=68;
    private List<List<RecipeHolder<CraftingRecipe>>> catalog=List.of();
    private int group,variant;
    private AssemblyCore.Draft coreOffer;
    private final DataSlot[] costs={DataSlot.standalone(),DataSlot.standalone(),DataSlot.standalone(),DataSlot.standalone()};
    private final DataSlot service=DataSlot.standalone(), position=DataSlot.standalone();
    private static final AssemblyService.Action[] ACTIONS=AssemblyService.Action.values();
    private final DataSlot pattern = DataSlot.standalone(), quantity = DataSlot.standalone();
    private final DataSlot rawCost = DataSlot.standalone(), fiberCost = DataSlot.standalone();
    private PartBench.Quote partOffer;
    private static final int PLAN_MODE = 3, BASE_SPLIT = 4, GRINDSTONE_ONLY = 5;
    // A virtual preview never owns a stack. The server holds a short-lived transaction
    // for the displayed inventory. The skill cap is separate from the number currently affordable.
    // Bit 0 records a saved plan. Bits 1–4 mark columns: missing supplies in plan mode,
    // incompatible runes in manual mode. Bits 5+ hold the affordable batch size.
    private final DataSlot previewFlags = DataSlot.standalone();
    private final DataSlot planLimit = DataSlot.standalone();
    private AssemblyPlan offer;
    private AssemblyPlan.Stock manualStock;
    private Tag previousRecipe;
    private WorkshopRules previewRules;
    private static final EquipmentTemplate[] TEMPLATES = EquipmentTemplate.values();
    private final DataSlot blueprint = DataSlot.standalone();
    private final DataSlot legacy = DataSlot.standalone();
    private final SimpleContainer inputs = new SimpleContainer(4);
    private final SimpleContainer display = new SimpleContainer(9);
    private final int[] origins = {-1,-1,-1,-1};
    private int cursorOrigin = -1;
    private boolean hidden, closed;
    private List<ItemStack> previewInputs;
    private final Inventory inventory;

    private final ServerPlayer owner;
    private final ServerLevel world;
    private final BlockPos station;
    private final DataSlot mode = DataSlot.standalone();
    // Window ids wrap, so a new menu must not restart the sequence at the same preview.
    private static final AtomicInteger REVISIONS = new AtomicInteger();
    private final DataSlot revision = DataSlot.standalone(), revisionHigh = DataSlot.standalone();
    private final DataSlot[] selected = {DataSlot.standalone(), DataSlot.standalone(), DataSlot.standalone(), DataSlot.standalone()};

    AssemblyMenu(int id, Inventory inventory) {
        this(id, inventory, null, null);
    }

    AssemblyMenu(int id, ServerPlayer owner, BlockPos pos) {
        this(id, owner.getInventory(), owner, pos.immutable());
        if (world.getBlockState(pos).is(Blocks.GRINDSTONE)) mode.set(GRINDSTONE_ONLY);
        else if (GearPolicy.disabled(owner.getMainHandItem())) mode.set(BASE_SPLIT);
        else {
            var suggested=Honing.suggestion(owner.getMainHandItem(),owner.getOffhandItem());
            if (suggested!=null) service.set(AssemblyService.Action.valueOf(suggested.name()).ordinal()+1);
        }
        draw(hasGrindstone());
    }

    private AssemblyMenu(int id, Inventory inventory, ServerPlayer owner, BlockPos pos) {
        super(Materials.ASSEMBLY_MENU.get(), id);
        this.inventory = inventory;
        this.owner = owner;
        world = owner == null ? null : owner.serverLevel();
        station = pos;
        for (int i=0; i<INVENTORY; i++) {
            if (i >= INPUT && i < INPUT+4) addSlot(new MaterialSlot(i-INPUT));
            else addSlot(new Slot(display,i,0,0) {
                @Override public boolean isActive() { return false; }
                @Override public boolean mayPickup(Player player) { return false; }
                @Override public boolean mayPlace(ItemStack stack) { return false; }
            });
        }
        for (int i=0; i<36; i++) {
            addSlot(new Slot(inventory,(i+9)%36,13+18*(i%9),i<27 ? 133+18*(i/9) : 191) {
                @Override public boolean isActive() { return !closed && !hidden; }
            });
        }
        addDataSlot(mode);
        addDataSlot(blueprint);
        addDataSlot(legacy);
        for (var source : selected) addDataSlot(source);
        addDataSlot(previewFlags);
        addDataSlot(revision);
        addDataSlot(planLimit);
        addDataSlot(revisionHigh);
        addDataSlot(pattern);
        addDataSlot(quantity);
        addDataSlot(rawCost);
        addDataSlot(fiberCost);
        addDataSlot(service);
        addDataSlot(position);
        for (var cost : costs) addDataSlot(cost);
    }

    @Override public Container stationInputs() { return inputs; }
    void hideSlots(boolean hide) { hidden = hide; }

    private final class MaterialSlot extends Slot {
        private final int column;

        MaterialSlot(int column) {
            super(inputs,column,25+48*column,57);
            this.column = column;
        }

        private boolean live() {
            if (makingCores()) return false;
            if (honing()) return column==0;
            if (makingParts() || modifying()) return column < 2;
            return !planning() && column < (disassembling() ? 1 : template().size());
        }

        // The client gets one synchronized view per slot. Only the server owns the independent mirrors.
        @Override public ItemStack getItem() {
            return owner == null || live() ? super.getItem() : display.getItem(INPUT+column);
        }
        @Override public boolean isActive() { return !closed && !hidden && live(); }
        @Override public int getMaxStackSize() { return modifying() ? 1 : super.getMaxStackSize(); }
        @Override public boolean mayPickup(Player player) { return isActive(); }
        @Override public boolean mayPlace(ItemStack stack) {
            if (!isActive() || stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) return false;
            if (modifying()) return column==0 ? ((Equipment.isEquipment(stack) || dev.theancientsouls.accessories.Accessories.capacity(stack)>0) && stack.getCount()==1 || Honing.accepts(stack))
                    : Equipment.isHead(stack) || Equipment.isHandle(stack) || Equipment.isBinding(stack) || Equipment.isGuard(stack);
            if (makingParts()) return PartBench.plain(stack) && PartBench.auxiliary(stack) == (column == 1)
                    && !Equipment.isEquipment(stack) && !Equipment.isHead(stack) && !Equipment.isGuard(stack);
            if (disassembling()) return column == 0 && stack.getCount() == 1
                    && (GearPolicy.disabled(stack) || upgraded() && Equipment.isEquipment(stack));
            // Normal placement, hotbar swaps and drag are bound to the visible template.
            // Only quick-move may explicitly select a different template on an empty table.
            return template().accepts(column,stack);
        }
    }

    @Override public boolean stillValid(Player player) {
        if (closed || player != inventory.player) return false;
        if (owner == null) return player.isAlive();
        return player == owner && owner.isAlive() && !owner.isRemoved() && !owner.hasDisconnected()
                && !owner.isSpectator() && !owner.isSleeping() && owner.serverLevel() == world
                && owner.canInteractWithBlock(station, 0)
                && world.getBlockState(station).is(grindstoneOnly() ? Blocks.GRINDSTONE : Materials.ASSEMBLY_TABLE.get());
    }

    EquipmentTemplate template() { return TEMPLATES[blueprint.get()]; }
    int columns() { return singleCore() ? 1 : legacy.get() != 0 ? 3 : template().size(); }
    Component role(int column) {
        if (singleCore() && !reclaiming()) return text("recover");
        return template().role(legacy.get()!=0 && column==2 ? 3 : column);
    }
    int storageIndex(int column) {
        return legacy() && template() == EquipmentTemplate.SWORD && column == 2
                ? 2 : template().storageIndex(column);
    }
    int partWeight(int column) {
        if (column < 0 || column >= columns()) return 0;
        ItemStack gear = getSlot(disassembling() ? INPUT : PREVIEW).getItem();
        if (Equipment.isEquipment(gear)) {
            var stored = Equipment.parts(gear);
            if (storageIndex(column) < stored.size())
                return PartGrades.weight(stored, storageIndex(column));
        }
        return PartGrades.weight(template(), column);
    }
    boolean legacy() { return legacy.get()!=0; }
    boolean upgraded() { return mode.get() == ASSEMBLE_TAB || mode.get() == DISASSEMBLE_TAB || planning(); }
    boolean grindstoneOnly() { return mode.get() == GRINDSTONE_ONLY; }
    boolean disassembling() { return mode.get() == DISASSEMBLE_TAB || mode.get() == BASE_SPLIT || grindstoneOnly(); }
    boolean reclaiming() { return disassembling() && GearPolicy.disabled(getSlot(INPUT).getItem()); }
    private boolean singleCore() { return disassembling() && (!upgraded() || reclaiming()); }
    private int tabMode(boolean upgraded, int action) {
        if (grindstoneOnly()) return GRINDSTONE_ONLY;
        return upgraded ? action : action == DISASSEMBLE_TAB ? BASE_SPLIT : 0;
    }
    boolean ready() { return getSlot(CONFIRM).getItem().is(Items.LIME_DYE); }
    boolean canSavePlan() { return upgraded() && !modifying() && !makingParts() && !planning() && !disassembling() && getSlot(PREVIEW).hasItem(); }
    boolean modifying() { return service.get()!=0; }
    boolean honing() { return service.get()>1; }
    int serviceColumn() { return position.get(); }
    AssemblyService.Action operation() { return ACTIONS[service.get()-1]; }
    boolean makingParts() { return pattern.get() > 0; }
    boolean makingCores() { return pattern.get()==9; }
    int partIndex() { return pattern.get()-1; }
    int quantity() { return quantity.get(); }
    int rawCost() { return rawCost.get(); }
    int fiberCost() { return fiberCost.get(); }
    boolean planning() { return mode.get() == PLAN_MODE; }
    boolean hasPlan() { return (previewFlags.get() & 1) != 0; }
    private boolean marked(int column) {
        return column >= 0 && column < columns() && (previewFlags.get() & (2 << column)) != 0;
    }
    boolean missing(int column) { return planning() && marked(column); }
    boolean conflicted(int column) { return !planning() && !disassembling() && marked(column); }
    List<Component> runeProblem() {
        if (planning() || disassembling() || (previewFlags.get() & 0x1e) == 0) return List.of();
        var status = getSlot(CONFIRM).getItem();
        var lore = status.get(DataComponents.LORE);
        return status.is(Items.BARRIER) && lore != null && lore.lines().size() == 2 ? lore.lines() : List.of();
    }
    int batchCount() { return previewFlags.get() >>> 5; }
    int batchLimit() { return planLimit.get(); }
    MutableComponent planHint() { return text("plan_hint", batchLimit()); }
    int selectedColumn(int inventoryIndex) {
        for (int i = 0; i < selected.length; i++)
            if (selected[i].get() == inventoryIndex + 1) return i;
        return -1;
    }

    // A button belongs to the exact preview that was visible when the player pressed it.
    private int revision() { return revisionHigh.get() << 15 | revision.get(); }
    int request(int action) { return revision() << 8 | action; }
    public int confirmationRequest() { return request(CONFIRM); }

    private boolean previewChanged(boolean upgraded) {
        if (upgraded != upgraded()) return true;
        for (int i=0; i<4; i++)
            if (!ItemStack.matches(previewInputs.get(i),inputs.getItem(i))) return true;
        if (planning()) return offer == null || !offer.current(owner);
        return batchLimit() != AssemblyPlan.limit(owner) || !manualStock.current(owner)
                || upgraded && !disassembling() && !Objects.equals(previousRecipe, AssemblyPlan.recipeTag(owner, template()));
    }

    // A reload normally closes the server menu. If a caller still owns an old menu,
    // invalidate both manual and planned actions before any real stack is touched.
    private boolean refreshChangedRules() {
        if (previewRules == Workshop.current()) return false;
        returnInputs(true);
        pattern.set(0);
        service.set(0);
        if (!grindstoneOnly()) mode.set(ASSEMBLE_TAB);
        draw(hasGrindstone());
        broadcastFullState();
        return true;
    }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (owner == null || !usable(player) || refreshChangedRules()
                || !getCarried().isEmpty() || id >>> 8 != revision()) return false;
        int action = id & 255;
        if (grindstoneOnly() && action != CONFIRM) return false;
        boolean upgraded = hasGrindstone();
        if (action != CLOSE_PLAN && previewChanged(upgraded)) {
            updateInputs();
            broadcastFullState();
            return false;
        }
        if (modifying() && (action==MODIFY_TAB || action==HONE_TAB)) {
            if (!inputs.getItem(1).isEmpty()) return false;
            service.set(action==MODIFY_TAB ? 1 : AssemblyService.Action.KEEN.ordinal()+1);
            draw(upgraded);
            broadcastFullState();
            return true;
        }
        if (!planning() && (action==MODIFY_TAB || action==PART_TAB || action==HONE_TAB)) {
            if (!returnInputs(false)) return false;
            mode.set(upgraded ? ASSEMBLE_TAB : 0);
            service.set(action==MODIFY_TAB ? 1 : action==HONE_TAB ? AssemblyService.Action.KEEN.ordinal()+1 : 0);
            position.set(0);
            pattern.set(action==PART_TAB ? 1 : 0);
            quantity.set(1);
            draw(upgraded);
            broadcastFullState();
            return true;
        }
        if (modifying()) {
            boolean accepted=true;
            if (action==ASSEMBLE_TAB || action==DISASSEMBLE_TAB) {
                if (!returnInputs(false)) return false;
                service.set(0);
                mode.set(tabMode(upgraded,action));
            } else if (action==SPECIALIZE || action>=CHOOSE_ACTION && action<CHOOSE_ACTION+4) {
                if (!inputs.getItem(1).isEmpty() && action!=CHOOSE_ACTION) return false;
                service.set(action==SPECIALIZE ? AssemblyService.Action.SPECIALIZE.ordinal()+1 : action-CHOOSE_ACTION+1);
            } else if (action>=CHANGE_ROLE && action<CHANGE_ROLE+Equipment.parts(inputs.getItem(0)).size()) {
                position.set(action-CHANGE_ROLE);
            } else if (action==CONFIRM) accepted=ready() && commitService();
            else return false;
            draw(upgraded);
            broadcastFullState();
            return accepted;
        }
        if (makingParts()) {
            boolean accepted = true;
            if (action == ASSEMBLE_TAB || action == DISASSEMBLE_TAB) {
                if (!returnInputs(false)) return false;
                pattern.set(0);
                mode.set(tabMode(upgraded,action));
            } else if (action==NEXT_PATTERNS) {
                if (makingCores()) {
                    catalog=List.of();
                    pattern.set(1);
                } else if (partIndex()>=4) {
                    var recipes=AssemblyCore.catalog(owner);
                    if (recipes.isEmpty() || !returnInputs(false)) return false;
                    catalog=recipes;
                    group=variant=0;
                    pattern.set(9);
                } else pattern.set(5);
                quantity.set(1);
            } else if (makingCores() && action>=GROUP_PREV && action<=CORE_NEXT) {
                if (action<=GROUP_NEXT) {
                    group=Math.floorMod(group+(action==GROUP_NEXT ? 1 : -1),catalog.size());
                    variant=0;
                } else variant=Math.floorMod(variant+(action==CORE_NEXT ? 1 : -1),catalog.get(group).size());
                quantity.set(1);
            } else if (!makingCores() && action >= PART_SELECT && action < PART_SELECT+4) {
                pattern.set(action-PART_SELECT+1+(partIndex()>=4 ? 4 : 0));
                quantity.set(1);
            } else if (action == PART_LESS && quantity()>1) quantity.set(quantity()-1);
            else if (action == PART_MORE && quantity()<batchLimit()) quantity.set(quantity()+1);
            else if (action == CONFIRM) accepted = ready() && (makingCores() ? makeCores() : makeParts());
            else return false;
            draw(upgraded);
            broadcastFullState();
            return accepted;
        }
        if (action >= SAVE_PLAN && action <= FORGET_PLAN) return planAction(action,upgraded);
        if (planning()) return false;
        if (action == CONFIRM) {
            if (!ready()) return false;
            boolean committed = disassembling() ? disassemble() : assemble();
            draw(upgraded);
            broadcastFullState();
            return committed;
        }
        int next = selectedTemplate(action);
        if (next >= 0) {
            if (disassembling()) return false;
            if (next != blueprint.get()) {
                if (!returnInputs(false)) return false;
                blueprint.set(next);
            }
        } else if (action == ASSEMBLE_TAB || action == DISASSEMBLE_TAB) {
            if (disassembling() != (action == DISASSEMBLE_TAB) && !returnInputs(false)) return false;
            mode.set(tabMode(upgraded,action));
        } else return false;
        draw(upgraded);
        broadcastFullState();
        return true;
    }

    private List<ItemStack> materials() {
        return inputs.getItems().subList(0,template().size());
    }

    private boolean assemble() {
        int free = inventory.getFreeSlot();
        if (free < 0) return false;
        var result = template().assemble(materials());
        if (result.isEmpty() || !ItemStack.matches(result,display.getItem(PREVIEW))) return false;
        if (!owner.isCreative()) {
            for (int i=0; i<template().size(); i++) inputs.removeItem(i,1);
        }
        inventory.setItem(free,result);
        inventory.setChanged();
        owner.displayClientMessage(Component.translatable("message.the_ancient_souls.assembly_done", result.getHoverName()),true);
        world.playSound(null,station,SoundEvents.SMITHING_TABLE_USE,SoundSource.BLOCKS,.8F,1F);
        return true;
    }

    // A voluntary page change can wait for room. Only a forced close or invalidation
    // may drop overflow at the player's feet, just like a vanilla crafting table.
    private boolean returnInputs(boolean forced) {
        if (inputs.isEmpty()) return true;
        var draft = new ArrayList<>(inventory.items);
        var overflow = new ArrayList<ItemStack>();
        long vacant = draft.stream().filter(ItemStack::isEmpty).count();
        long pending = inputs.getItems().stream().filter(s -> !s.isEmpty()).count();
        if (!getCarried().isEmpty()) pending++;
        for (int i=0; i<4; i++) {
            var stack = inputs.getItem(i).copy();
            int original = origins[i];
            if (stack.isEmpty()) continue;
            if (owner.isAlive()) {
                boolean originalFree = original >= 0 && original < draft.size() && draft.get(original).isEmpty();
                // Keep original slots when possible. With fewer slots than returns, merge first
                // so a stack of handles does not crowd out a blade or the carried stack.
                boolean merge = !originalFree || vacant < pending;
                pending--;
                for (int slot=0; merge && slot<draft.size() && !stack.isEmpty(); slot++) {
                    var previous = draft.get(slot);
                    if (!ItemStack.isSameItemSameComponents(previous,stack)) continue;
                    int move = Math.min(stack.getCount(),previous.getMaxStackSize()-previous.getCount());
                    if (move > 0) {
                        draft.set(slot,previous.copyWithCount(previous.getCount()+move));
                        stack.shrink(move);
                    }
                }
                if (stack.isEmpty()) continue;
                int free = originalFree ? original : 0;
                while (free < draft.size() && !draft.get(free).isEmpty()) free++;
                if (free < draft.size()) {
                    draft.set(free,stack);
                    vacant--;
                    continue;
                }
            }
            if (!forced) {
                owner.displayClientMessage(text("plan_full"),true);
                return false;
            }
            overflow.add(stack);
        }
        inputs.clearContent();
        Arrays.fill(origins,-1);
        for (int i=0; i<draft.size(); i++)
            if (draft.get(i) != inventory.getItem(i)) inventory.setItem(i,draft.get(i));
        inventory.setChanged();
        for (var stack : overflow) owner.drop(stack,false);
        return true;
    }

    @Override public void removed(Player player) {
        if (closed || player != inventory.player) return;
        closed = true;
        if (owner != null) returnInputs(true);
        super.removed(player);
    }

    @Override public boolean canDragTo(Slot slot) { return slot.isActive(); }

    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot == null || slot.isActive();
    }

    private boolean usable(Player player) {
        if (closed || player != inventory.player) return false;
        if (owner == null) return true;
        if (owner.containerMenu != this) return false;
        if (stillValid(owner)) return true;
        if (owner.isAlive()) owner.closeContainer();
        return false;
    }

    private void chooseForShift(ItemStack stack) {
        if (disassembling() || makingParts() || modifying()) return;
        if (inputs.isEmpty()) {
            if (GearPolicy.disabled(stack) || upgraded() && Equipment.isEquipment(stack)) {
                mode.set(tabMode(upgraded(),DISASSEMBLE_TAB));
            } else {
                var head = EquipmentTemplate.forHead(stack);
                if (head != null && !template().accepts(0,stack)) blueprint.set(head.ordinal());
                if (Equipment.isGuard(stack)) blueprint.set(EquipmentTemplate.SWORD.ordinal());
            }
        } else if (template() == EquipmentTemplate.AXE && !inputs.getItem(0).isEmpty()
                && EquipmentTemplate.forHead(stack) == EquipmentTemplate.AXE) {
            // Insert the rear blade before the grip and tie without discarding those stacks.
            for (int i=3; i>=2; i--) {
                inputs.setItem(i,inputs.removeItemNoUpdate(i-1));
                origins[i] = origins[i-1];
            }
            origins[1] = -1;
            blueprint.set(EquipmentTemplate.DOUBLE_AXE.ordinal());
        }
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (!usable(player) || owner != null && refreshChangedRules() || planning() || makingCores()
                || index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        if (owner != null && upgraded() != hasGrindstone()) {
            updateInputs();
            broadcastFullState();
            return ItemStack.EMPTY;
        }
        var source = getSlot(index);
        if (!source.isActive() || !source.hasItem() || !source.mayPickup(player)) return ItemStack.EMPTY;
        var stack = source.getItem();
        if (stack.getCount() > stack.getMaxStackSize() || Equipment.isEquipment(stack) && stack.getCount()!=1)
            return ItemStack.EMPTY;
        var previous = stack.copy();
        if (index < INVENTORY) {
            if (!moveItemStackTo(stack,INVENTORY,slots.size(),false)) return ItemStack.EMPTY;
        } else {
            chooseForShift(stack);
            for (int i=0; i<4 && !stack.isEmpty(); i++) {
                var target = getSlot(INPUT+i);
                if (!target.mayPlace(stack)) continue;
                boolean empty = !target.hasItem();
                target.safeInsert(stack);
                if (empty && target.hasItem()) origins[i] = source.getContainerSlot();
            }
            if (previous.getCount() == stack.getCount()) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) source.setByPlayer(ItemStack.EMPTY);
        else source.setChanged();
        source.onTake(player,stack);
        updateInputs();
        return previous;
    }

    private void updateInputs() {
        var first = inputs.getItem(0);
        if (disassembling() && !first.isEmpty()) {
            var schema = GearPolicy.disabled(first) ? EquipmentTemplate.forHead(GearPolicy.replacement(first))
                    : EquipmentTemplate.forStack(first);
            if (schema != null) blueprint.set(schema.ordinal());
        }
        for (int i=0; i<4; i++) if (inputs.getItem(i).isEmpty()) origins[i]=-1;
        if (owner != null) draw(hasGrindstone());
    }

    @Override public void clicked(int slot, int button, ClickType type, Player player) {
        if (!usable(player)) return;
        if (owner != null && refreshChangedRules()) return;
        if (slot < 0) {
            if (slot != SLOT_CLICKED_OUTSIDE || type != ClickType.PICKUP && type != ClickType.QUICK_MOVE
                    && (type != ClickType.QUICK_CRAFT || getQuickcraftHeader(button) == 1)) return;
        } else if (slot >= slots.size() || !getSlot(slot).isActive()) return;
        if (owner != null && upgraded() != hasGrindstone()) {
            draw(hasGrindstone());
            broadcastFullState();
            return;
        }
        boolean emptyCursor = getCarried().isEmpty();
        int from = cursorOrigin;
        if (slot >= INVENTORY && emptyCursor) from = getSlot(slot).getContainerSlot();
        if (slot >= INPUT && slot < INPUT+4 && emptyCursor) from = origins[slot-INPUT];
        super.clicked(slot,button,type,player);
        cursorOrigin = getCarried().isEmpty() ? -1 : from;
        if (slot >= INPUT && slot < INPUT+4 && !emptyCursor && type == ClickType.PICKUP
                && !inputs.getItem(slot-INPUT).isEmpty()) origins[slot-INPUT] = from;
        if (owner != null && previewChanged(hasGrindstone())) updateInputs();
        else if (owner == null && !planning()) updateInputs();
    }

    @Override public void broadcastChanges() {
        if (owner != null && !closed && owner.containerMenu == this && owner.isAlive()) {
            if (!stillValid(owner)) {
                owner.closeContainer();
                return;
            }
            if (refreshChangedRules()) return;
            boolean upgraded = hasGrindstone();
            if (previewChanged(upgraded)) updateInputs();
        }
        super.broadcastChanges();
    }

    private boolean planAction(int action, boolean upgraded) {
        boolean accepted = false;
        if (upgraded && upgraded() && !disassembling()) {
            if (!planning()) {
                if (action == SAVE_PLAN && canSavePlan()) {
                    var recipe = List.copyOf(materials());
                    accepted = returnInputs(false) && AssemblyPlan.save(owner, template(), recipe);
                } else if (action == OPEN_PLAN && hasPlan()) {
                    accepted = !AssemblyPlan.load(owner, template()).isEmpty() && returnInputs(false);
                }
                if (accepted) mode.set(PLAN_MODE);
            } else if (action == CLOSE_PLAN || action == FORGET_PLAN) {
                if (action == FORGET_PLAN) AssemblyPlan.forget(owner, template());
                mode.set(ASSEMBLE_TAB);
                accepted = true;
            } else if ((action == MAKE_ONE || action == MAKE_ALL) && offer != null && ready()) {
                int amount = action == MAKE_ONE ? 1 : offer.count();
                accepted = offer.commit(owner, amount);
                if (accepted) {
                    owner.displayClientMessage(text("plan_made", template().label(), amount), true);
                    world.playSound(null, station, SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, .8F, 1F);
                }
            }
        }
        // Even a failed commit must discard a stale preview and its revision.
        draw(upgraded);
        broadcastFullState();
        return accepted;
    }

    private boolean hasGrindstone() {
        if (grindstoneOnly()) return false;
        for (Direction side : Direction.values()) {
            BlockPos pos = station.relative(side);
            if (world.hasChunkAt(pos) && world.getBlockState(pos).is(Blocks.GRINDSTONE)) return true;
        }
        return false;
    }

    private record Recovery(List<ItemStack> parts, int[] slots, String error) {}

    /** Plan every destination first, so a full backpack cannot swallow a fourth part. */
    private Recovery recovery() {
        ItemStack stack = inputs.getItem(0);
        if (CrossbowItem.isCharged(stack)) return new Recovery(List.of(),null,GearPolicy.disabled(stack) ? "reclaim_loaded" : "loaded");
        List<ItemStack> recovered;
        if (GearPolicy.disabled(stack)) {
            recovered = List.of(GearPolicy.recoveredCore(stack));
        } else {
            // These payloads belong to the product, not to any of the parts we can return.
            if (!upgraded() || stack.has(DataComponents.CONTAINER) || stack.has(DataComponents.CONTAINER_LOOT)
                    || stack.has(DataComponents.BUNDLE_CONTENTS) || stack.has(DataComponents.BLOCK_ENTITY_DATA))
                return new Recovery(List.of(),null,"invalid_parts");
            recovered = template().displayParts(Equipment.parts(stack));
        }
        if (stack.getCount() != 1 || recovered.isEmpty() || recovered.stream().anyMatch(part -> part.getCount() != 1))
            return new Recovery(List.of(),null,"invalid_parts");
        int[] targets = new int[recovered.size()];
        int count = 0;
        for (int slot = 0; slot < inventory.items.size() && count<targets.length; slot++) {
            if (inventory.getItem(slot).isEmpty()) targets[count++] = slot;
        }
        return new Recovery(recovered, targets, count==targets.length ? null : "need_space");
    }

    private boolean disassemble() {
        Recovery plan = recovery();
        if (plan.error != null) return false;
        inputs.removeItemNoUpdate(0);
        for (int i=0; i<plan.parts.size(); i++) inventory.setItem(plan.slots[i],plan.parts.get(i));
        inventory.setChanged();
        origins[0] = -1;
        world.playSound(null, station, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.8F, 1.0F);
        return true;
    }

    static MutableComponent text(String key, Object... args) {
        return Component.translatable("assembly.the_ancient_souls." + key, args);
    }

    private static ItemStack icon(Item item, String key, ChatFormatting color) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.ITEM_NAME, text(key).withStyle(color));
        return stack;
    }

    private void draw(boolean upgraded) {
        previewRules = Workshop.current();
        if (!upgraded && disassembling() && !inputs.isEmpty() && !GearPolicy.disabled(inputs.getItem(0))) returnInputs(true);
        previewInputs = inputs.getItems().stream().map(ItemStack::copy).toList();
        var pattern = upgraded && !disassembling() ? AssemblyPlan.load(owner, template()) : List.<ItemStack>of();
        mode.set(tabMode(upgraded, disassembling() ? DISASSEMBLE_TAB : planning() && !pattern.isEmpty() ? PLAN_MODE : ASSEMBLE_TAB));
        offer = planning() ? AssemblyPlan.prepare(owner, template(), pattern) : null;
        manualStock = planning() ? null : new AssemblyPlan.Stock(owner);
        var recipe = !planning() && upgraded && !disassembling() ? AssemblyPlan.recipeTag(owner, template()) : null;
        previousRecipe = recipe == null ? null : recipe.copy();
        planLimit.set(AssemblyPlan.limit(owner));
        previewFlags.set(offer == null ? (pattern.isEmpty() ? 0 : 1) : 1 | offer.missingMask() << 1 | offer.count() << 5);
        for (int i = 0; i < selected.length; ++i) {
            selected[i].set(offer != null && i < template().size() ? offer.source(i)+1 : 0);
        }
        legacy.set(0);
        int next = REVISIONS.updateAndGet(n -> n >= 0x7fffff ? 1 : n+1);
        revision.set(next & 0x7fff);
        revisionHigh.set(next >>> 15);
        var row = display;
        row.clearContent();
        if (modifying()) {
            drawService();
            return;
        }
        if (makingParts()) {
            drawParts();
            return;
        }
        var help = icon(Items.BOOK, "help", ChatFormatting.GOLD);
        help.set(DataComponents.LORE, new ItemLore(List.of(text("select"), text("clear"), text("cost"))));
        row.setItem(0, help);
        var upgrade = icon(Items.GRINDSTONE, upgraded ? "upgrade_active" : "upgrade", upgraded ? ChatFormatting.GREEN : ChatFormatting.GRAY);
        upgrade.set(DataComponents.LORE, new ItemLore(List.of(text(upgraded ? "disassemble_hint" : "upgrade_hint"))));
        row.setItem(1, upgrade);
        if (offer != null) {
            for (int i = 0; i < pattern.size(); i++) row.setItem(INPUT+i, pattern.get(i).copy());
            row.setItem(PREVIEW, template().assemble(pattern));
            if (offer.count() > 0) {
                var status = icon(Items.LIME_DYE, "plan_one", ChatFormatting.GREEN);
                status.set(DataComponents.LORE, new ItemLore(List.of(text("plan_count",offer.count()),planHint())));
                row.setItem(CONFIRM, status);
            } else if (offer.missingMask() != 0) {
                var lines = new ArrayList<Component>();
                for (int i=0; i<pattern.size(); i++) if (missing(i))
                    lines.add(text("plan_missing",role(i),pattern.get(i).getHoverName()));
                var status = icon(Items.GRAY_DYE, "missing", ChatFormatting.GRAY);
                status.set(DataComponents.LORE, new ItemLore(lines));
                row.setItem(CONFIRM, status);
            } else row.setItem(CONFIRM, icon(Items.BARRIER, "plan_full", ChatFormatting.RED));
            return;
        }
        if (disassembling()) {
            if (inputs.getItem(0).isEmpty()) {
                row.setItem(CONFIRM, icon(Items.GRAY_DYE, upgraded ? "choose_gear" : "choose_vanilla", ChatFormatting.GRAY));
                return;
            }
            Recovery plan = recovery();
            if (template()==EquipmentTemplate.SWORD && plan.parts.size()==3) legacy.set(1);
            row.setItem(3, icon(Items.ARROW, "recover", ChatFormatting.AQUA));
            for (int i = 0; i < plan.parts.size(); i++) row.setItem(4 + i, plan.parts.get(i));
            if (plan.error != null) {
                var error = icon(Items.BARRIER, plan.error, ChatFormatting.RED);
                if ("need_space".equals(plan.error)) error.set(DataComponents.ITEM_NAME,
                    text("need_slots",plan.parts.size()).withStyle(ChatFormatting.RED));
                row.setItem(CONFIRM,error);
            } else {
                var confirm = icon(Items.LIME_DYE, "disassemble", ChatFormatting.GREEN);
                confirm.set(DataComponents.LORE, new ItemLore(List.of(reclaiming() ? text("reclaim_hint") :
                        text("return_parts",plan.parts.size()),text("disassemble_cancel"))));
                row.setItem(CONFIRM, confirm);
            }
            return;
        }
        int missing = -1;
        boolean enchanted = false;
        for (int i=0; i<template().size(); i++) {
            var part = inputs.getItem(i);
            if (part.isEmpty() && missing < 0) missing = i;
            enchanted |= !part.isEmpty() && !part.getEnchantments().isEmpty();
        }
        ItemStack result = missing >= 0 ? ItemStack.EMPTY : template().assemble(materials());
        if (result.isEmpty() && enchanted && showRuneProblem()) return;
        if (missing >= 0) {
            var alert = icon(Items.GRAY_DYE,"missing",ChatFormatting.GRAY);
            alert.set(DataComponents.ITEM_NAME,text("need_role",template().label(),template().role(missing)));
            row.setItem(CONFIRM,alert);
            return;
        }
        if (result.isEmpty()) {
            var error = icon(Items.BARRIER, "incompatible", ChatFormatting.RED);
            error.set(DataComponents.LORE, new ItemLore(List.of(text("unsupported"))));
            row.setItem(CONFIRM, error);
            return;
        }
        row.setItem(PREVIEW, result);
        // The head is in a station slot and does not free a player slot when consumed.
        if (inventory.getFreeSlot() < 0) {
            row.setItem(CONFIRM, icon(Items.BARRIER, "plan_full", ChatFormatting.RED));
            return;
        }
        var confirm = icon(Items.LIME_DYE, "confirm", ChatFormatting.GREEN);
        if (template().storage()) {
            confirm.set(DataComponents.LORE,new ItemLore(List.of(text("capacity",dev.theancientsouls.accessories.Accessories.capacity(result)))));
            row.setItem(CONFIRM,confirm);
            return;
        }
        int level = Equipment.level(result);
        List<Component> details = new ArrayList<>();
        details.add(Component.translatable("tooltip.the_ancient_souls.gear_level", level).withStyle(ChatFormatting.GOLD));
        for (String skill : Equipment.skills(result)) {
            int available = PlayerState.skill(owner, skill);
            Component name = Component.translatable("souls.the_ancient_souls.skill." + skill);
            int required=Equipment.requirement(result,skill);
            details.add(text("skill", name, available, required).withStyle(available < required ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
        }
        int deficit = Equipment.deficit(owner, result);
        if (deficit > 0) details.add(text("penalty", deficit).withStyle(ChatFormatting.YELLOW));
        if (Equipment.broken(result)) details.add(Equipment.brokenReason(result).withStyle(ChatFormatting.RED));
        confirm.set(DataComponents.LORE, new ItemLore(details));
        row.setItem(CONFIRM, confirm);
    }

    private void drawService() {
        var work=inputs.getItem(0);
        if (serviceColumn()>=Equipment.parts(work).size()) position.set(0);
        if (honing() && dev.theancientsouls.accessories.Accessories.capacity(work)>0)
            service.set(AssemblyService.Action.REINFORCE.ordinal()+1);
        var quote=AssemblyService.quote(owner,work,inputs.getItem(1),operation(),serviceColumn());
        display.setItem(4,quote.original().copy());
        display.setItem(5,quote.material().copy());
        display.setItem(PREVIEW,quote.result());
        rawCost.set(quote.cost());
        fiberCost.set(quote.stock());
        var status=icon(quote.ready() ? Items.LIME_DYE : Items.BARRIER,"modify_confirm",ChatFormatting.GREEN);
        if (quote.problem()!=null) status.set(DataComponents.ITEM_NAME,quote.problem());
        display.setItem(CONFIRM,status);
    }

    private boolean commitService() {
        var quote=AssemblyService.quote(owner,inputs.getItem(0),inputs.getItem(1),operation(),serviceColumn());
        if (!quote.ready() || !ItemStack.matches(quote.original(),display.getItem(4))
                || !ItemStack.matches(quote.material(),display.getItem(5))
                || !ItemStack.matches(quote.result(),display.getItem(PREVIEW))
                || rawCost()!=quote.cost() || fiberCost()!=quote.stock()) return false;
        // A spare and its predecessor trade the same real slot, even with a full inventory.
        if (operation()==AssemblyService.Action.SWAP) {
            inputs.setItem(1,quote.original());
        } else if (quote.cost()>0 && !owner.isCreative()) {
            int left=quote.cost();
            for (var stack : inventory.items) {
                if (!AssemblyService.payment(stack,quote.material())) continue;
                int used=Math.min(left,stack.getCount());
                stack.shrink(used);
                left-=used;
                if (left==0) break;
            }
            inventory.setChanged();
        }
        inputs.setItem(0,quote.result());
        world.playSound(null,station,SoundEvents.SMITHING_TABLE_USE,SoundSource.BLOCKS,.8F,1F);
        return true;
    }

    private boolean supplied(PartBench.Quote quote) {
        if (quote == null || quantity()<1 || quantity()>batchLimit()) return false;
        var supply = inputs.getItem(1);
        if (inputs.getItem(0).getCount()<quantity()*quote.material()
                || quote.extras()>0 && (!PartBench.plain(supply) || !ItemStack.isSameItemSameComponents(supply,quote.supply())
                || supply.getCount()<quantity()*quote.extras())) return false;
        int free = 0;
        for (var stack : inventory.items) if (stack.isEmpty() && ++free>=quantity()) return true;
        return false;
    }

    private void drawParts() {
        quantity.set(Math.clamp(quantity(),1,batchLimit()));
        if (makingCores()) {
            drawCores();
            return;
        }
        for (int i=0; i<PartBench.SLOTS.length; i++) {
            var quote = PartBench.quote(owner,inputs.getItem(0),i+(partIndex()>=4 ? 4 : 0),inputs.getItem(1));
            if (quote != null) display.setItem(PartBench.SLOTS[i],quote.output().copy());
            if (partIndex()%4!=i) continue;
            partOffer = quote;
            rawCost.set(quote==null ? 0 : quote.material());
            fiberCost.set(quote==null ? 0 : quote.extras());
            if (quote != null) display.setItem(PREVIEW,quote.output().copy());
        }
        display.setItem(CONFIRM,supplied(partOffer) ? icon(Items.LIME_DYE,"confirm",ChatFormatting.GREEN)
                : icon(Items.GRAY_DYE,"parts_stock",ChatFormatting.GRAY));
    }

    private void drawCores() {
        var list=catalog.get(group);
        coreOffer=AssemblyCore.simulate(owner,list.get(variant),quantity());
        rawCost.set(group+1);
        fiberCost.set(variant+1);
        selected[0].set(catalog.size());
        selected[1].set(list.size());
        boolean ready=coreOffer!=null && coreOffer.ready();
        var status=icon(ready ? Items.LIME_DYE : Items.BARRIER,ready ? "core_ready" : "parts_stock",
                ready ? ChatFormatting.GREEN : ChatFormatting.RED);
        if (coreOffer!=null) {
            display.setItem(PREVIEW,coreOffer.output());
            var lines=new ArrayList<Component>();
            int i=0;
            for (var cost : coreOffer.supplies()) {
                int stock=0;
                for (var item : inventory.items) if (PartBench.plain(item) && item.is(cost.getItem())) stock+=item.getCount();
                lines.add(text("modify_cost",cost.getHoverName(),cost.getCount(),stock)
                        .withStyle(stock<cost.getCount()?ChatFormatting.RED:ChatFormatting.GREEN));
                if (i<costs.length) {
                    costs[i].set(cost.getCount());
                    display.setItem(INPUT+i++,cost.copyWithCount(1));
                }
            }
            status.set(DataComponents.LORE,new ItemLore(lines));
        }
        display.setItem(CONFIRM,status);
    }

    int groupCount() { return selected[0].get(); }
    int variantCount() { return selected[1].get(); }
    int coreCost(int index) { return costs[index].get(); }

    private boolean makeCores() {
        var live=AssemblyCore.simulate(owner,catalog.get(group).get(variant),quantity());
        if (live==null || !live.ready() || coreOffer==null || !coreOffer.ready()
                || !ItemStack.matches(live.output(),display.getItem(PREVIEW))) return false;
        for (int i=0; i<live.after().size(); i++)
            if (!ItemStack.matches(live.after().get(i),coreOffer.after().get(i))) return false;
        for (int i=0; i<live.after().size(); i++)
            if (live.after().get(i)!=inventory.items.get(i)) inventory.setItem(i,live.after().get(i));
        inventory.setChanged();
        world.playSound(null,station,SoundEvents.SMITHING_TABLE_USE,SoundSource.BLOCKS,.8F,1F);
        return true;
    }

    private boolean makeParts() {
        var live = PartBench.quote(owner,inputs.getItem(0),partIndex(),inputs.getItem(1));
        if (!supplied(live) || partOffer == null || !live.recipe().equals(partOffer.recipe())
                || live.material()!=rawCost() || live.extras()!=fiberCost()
                || !ItemStack.matches(live.supply(),partOffer.supply())
                || !ItemStack.matches(live.output(),display.getItem(PREVIEW))) return false;
        if (!owner.isCreative()) {
            inputs.removeItem(0,quantity()*live.material());
            if (live.extras()>0) inputs.removeItem(1,quantity()*live.extras());
        }
        for (int i=0; i<quantity(); i++) inventory.setItem(inventory.getFreeSlot(),live.output().copy());
        inventory.setChanged();
        world.playSound(null,station,SoundEvents.SMITHING_TABLE_USE,SoundSource.BLOCKS,.8F,1F);
        return true;
    }

    /** Explain a rejected or partial preview without touching any real inventory slots. */
    private boolean showRuneProblem() {
        var template = template();
        var stored = new ItemStack[template.size()];
        int[] columns = new int[stored.length];
        for (int column = 0; column < stored.length; column++) {
            int index = template.storageIndex(column);
            columns[index] = column;
            stored[index] = inputs.getItem(column);
        }
        var issue = Enchanting.conflict(List.of(stored));
        if (issue == null) return false;
        int first = columns[issue.first()];
        int flags = 2 << first;
        Component roles = role(first);
        if (issue.second() >= 0 && issue.second() != issue.first()) {
            int second = columns[issue.second()];
            flags |= 2 << second;
            roles = text("rune", roles, role(second));
        }
        previewFlags.set(previewFlags.get() | flags);
        var status = icon(Items.BARRIER, "incompatible", ChatFormatting.RED);
        status.set(DataComponents.LORE, new ItemLore(List.of(roles, issue.reason())));
        display.setItem(CONFIRM, status);
        return true;
    }
}
