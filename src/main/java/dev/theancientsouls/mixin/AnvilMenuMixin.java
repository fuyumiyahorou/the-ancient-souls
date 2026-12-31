package dev.theancientsouls.mixin;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.enchant.BookPlan;
import dev.theancientsouls.equipment.AnvilRepairs;
import dev.theancientsouls.equipment.RepairSelection;
import java.util.List;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep vanilla input/output slots, break chance, recipe events and level accounting. */
@Mixin(AnvilMenu.class)
abstract class AnvilMenuMixin extends ItemCombinerMenu implements RepairSelection, BookPlan.Access {
    @Shadow public int repairItemCountCost;
    @Shadow private String itemName;
    @Shadow public abstract int getCost();

    @Unique private DataSlot ancient$index;
    @Unique private DataSlot ancient$revision;
    @Unique private BookPlan ancient$plan;
    @Override public BookPlan ancient$book() { return ancient$plan; }
    @Override public int ancient$version() { return ancient$revision.get(); }
    @Unique private void ancient$changed() {
        if (!player.level().isClientSide()) ancient$revision.set(BookPlan.nextRevision());
    }
    @Unique private ItemStack ancient$left;
    @Unique private ItemStack ancient$right;
    @Unique private List<AnvilRepairs.Quote> ancient$options;

    protected AnvilMenuMixin(MenuType<?> type, int id, Inventory inventory, ContainerLevelAccess access) {
        super(type, id, inventory, access);
    }

    @Inject(method = "<init>(ILnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/inventory/ContainerLevelAccess;)V", at = @At("RETURN"))
    private void ancient$init(int id, Inventory inv, ContainerLevelAccess access, CallbackInfo ci) {
        ancient$index = addDataSlot(DataSlot.standalone());
        ancient$index.set(-1);
        ancient$revision = addDataSlot(DataSlot.standalone());
        ancient$left = ancient$right = ItemStack.EMPTY;
        ancient$options = List.of();
    }

    @Override public int ancient$target() { return ancient$index.get(); }
    @Override public List<AnvilRepairs.Quote> ancient$quotes() { return ancient$options; }

    @Unique private AnvilRepairs.Quote ancient$find(int index) {
        for (var q : ancient$options) if (q.index() == index) return q;
        return null;
    }

    @Unique private boolean ancient$unchanged() {
        return (ancient$options.isEmpty() || ancient$options.getFirst().current(player))
            && ItemStack.matches(inputSlots.getItem(0), ancient$left)
            && ItemStack.matches(inputSlots.getItem(1), ancient$right);
    }

    @Inject(method = "createResult", at = @At("HEAD"))
    private void ancient$quote(CallbackInfo ci) {
        ItemStack left = inputSlots.getItem(0), right = inputSlots.getItem(1);
        Rules rules = Rules.forPlayer(player);
        if (ancient$plan == null || !ancient$plan.matches(left,right,rules)) {
            boolean books = BookPlan.accepts(left,right);
            if (books || ancient$plan != null) ancient$changed();
            ancient$plan = books ? new BookPlan(left,right,rules) : null;
        }
        if (ancient$plan != null || !AnvilRepairs.accepts(left)) {
            // onTake clears the left slot BEFORE it consumes repairItemCountCost from the right.
            ancient$left = ancient$right = ItemStack.EMPTY;
            ancient$options = List.of();
            ancient$index.set(-1);
            return;
        }
        if (ancient$unchanged()) return;
        boolean sameItem = ItemStack.matches(left, ancient$left);
        ancient$left = left.copy();
        ancient$right = right.copy();
        ancient$options = AnvilRepairs.options(player, left, right);
        if (!sameItem || ancient$find(ancient$target()) == null)
            ancient$index.set(ancient$options.isEmpty() ? -1 : ancient$options.getFirst().index());
    }

    @Unique private boolean ancient$quotedBook() {
        return ancient$plan != null && ancient$plan.issue() == null && getCost() == ancient$plan.cost()
            && ancient$plan.matches(inputSlots.getItem(0),inputSlots.getItem(1),Rules.forPlayer(player));
    }

    @Override public boolean clickMenuButton(Player user, int button) {
        if (ancient$plan != null) {
            if (user != player || user.level().isClientSide() || !user.isAlive() || user.isSpectator()
                    || user.containerMenu != this || !stillValid(user) || !getCarried().isEmpty()
                    || !ancient$quotedBook() || repairItemCountCost != 1
                    || !ancient$plan.move(ancient$version(),button)) return false;
            ancient$changed();
            createResult();
            broadcastChanges();
            return true;
        }
        int target = button - RepairSelection.BUTTON;
        if (target < 0 || target > 3) return super.clickMenuButton(user, button);
        if (user != player || user.containerMenu != this || user.isSpectator() || !user.isAlive() || !stillValid(user)
                || !ancient$unchanged() || ancient$find(target) == null) return false;
        ancient$index.set(target);
        createResult();
        broadcastChanges();
        return true;
    }

    @Unique private boolean ancient$repairing() {
        return RepairSelection.repairPair(ancient$left, ancient$right)
            || RepairSelection.repairPair(inputSlots.getItem(0), inputSlots.getItem(1));
    }

    @Inject(method = "mayPickup", at = @At("HEAD"), cancellable = true)
    private void ancient$verify(Player user, boolean hasStack, CallbackInfoReturnable<Boolean> ci) {
        if (ancient$plan != null || BookPlan.accepts(inputSlots.getItem(0),inputSlots.getItem(1))) {
            if (user.level().isClientSide()) {
                if (ancient$plan != null && !ancient$quotedBook()) ci.setReturnValue(false);
                return;
            }
            ci.setReturnValue(ancient$quotedBook() && hasStack && user == player && user.containerMenu == this
                && !user.isSpectator() && user.isAlive() && stillValid(user) && repairItemCountCost == 1
                && (user.hasInfiniteMaterials() || user.experienceLevel >= getCost())
                && ItemStack.matches(ancient$plan.output(itemName),getSlot(2).getItem()));
            return;
        }
        if (!ancient$repairing()) return;
        ci.setReturnValue(false);
        if (!hasStack || user != player || user.containerMenu != this || user.isSpectator() || !user.isAlive()
                || !ancient$unchanged() || !stillValid(user)) return;
        var quote = ancient$find(ancient$target());
        if (quote == null || quote.units() < 1 || quote.units() > ancient$right.getCount()) return;
        if (!user.level().isClientSide()) {
            ItemStack result = quote.result().copy();
            int levels = RepairSelection.rename(ancient$left, result, itemName);
            if (levels != getCost() || repairItemCountCost != quote.units()
                    || !ItemStack.matches(result, getSlot(2).getItem())) return;
        }
        ci.setReturnValue(user.hasInfiniteMaterials() || user.experienceLevel >= getCost());
    }

    // The standard click handler checks mayPickup. Mods can also invoke quickMoveStack directly.
    @Override public ItemStack quickMoveStack(Player user, int slot) {
        if (slot == 2 && (ancient$repairing() || ancient$plan != null || BookPlan.accepts(inputSlots.getItem(0),inputSlots.getItem(1)))
                && !getSlot(slot).mayPickup(user)) return ItemStack.EMPTY;
        return super.quickMoveStack(user, slot);
    }

    @Inject(method = "onTake", at = @At("HEAD"))
    private void ancient$predict(Player user, ItemStack output, CallbackInfo ci) {
        // Vanilla only synchronizes the level cost. The selected slot determines the client's
        // predicted material count, including after a button click with unchanged input stacks.
        if (user.level().isClientSide() && ancient$repairing()) {
            var quote = ancient$find(ancient$target());
            if (quote != null && quote.units() > 0) repairItemCountCost = quote.units();
        }
    }
}
