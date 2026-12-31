package dev.theancientsouls.materials;

import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Honing;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static dev.theancientsouls.materials.AssemblyMenu.text;

/** A detached preview. The real workpiece and spare are only exchanged on a successful commit. */
final class AssemblyService {
    enum Action { SWAP, REINFORCE, KEEN, RESILIENT, SPECIALIZE }

    record Quote(ItemStack original, ItemStack result, ItemStack material, int cost, int stock, Component problem) {
        boolean ready() { return problem==null && !result.isEmpty(); }
    }

    private static Quote fail(ItemStack previous, Component reason) {
        return new Quote(previous,ItemStack.EMPTY,ItemStack.EMPTY,0,0,reason);
    }

    static boolean payment(ItemStack stack, ItemStack material) {
        return PartBench.plain(stack) && ItemStack.isSameItemSameComponents(stack,material);
    }

    static Quote quote(ServerPlayer player, ItemStack work, ItemStack spare, Action action, int column) {
        if (Accessories.capacity(work)>0) {
            if (work.getCount()!=1 || action!=Action.REINFORCE || column!=0 || !spare.isEmpty())
                return fail(work,text("expand_hint"));
            var payment=Accessories.mainMaterial(work);
            var result=Accessories.upgrade(work,payment);
            if (result.isEmpty() || payment.isEmpty()) return fail(work,text("modify_max"));
            int stock=0;
            for (var stack:player.getInventory().items) if (payment(stack,payment)) stock+=stack.getCount();
            return new Quote(work,result,payment,1,stock,stock<1?text("modify_short"):null);
        }
        boolean whole=Equipment.isEquipment(work);
        var stored=Equipment.parts(work);
        var schema=EquipmentTemplate.forParts(stored);
        if (work.getCount()!=1 || (whole ? schema==null || column<0 || column>=stored.size()
                : !Honing.accepts(work) || column!=0))
            return fail(ItemStack.EMPTY,text("modify_input"));
        int actual=whole && schema==EquipmentTemplate.SWORD && stored.size()==3 && column==2 ? 3 : column;
        int index=whole ? schema.storageIndex(actual) : 0;
        var old=whole ? stored.get(index) : work;
        ItemStack replacement, material=ItemStack.EMPTY;
        int cost=0, count=0;
        if (action==Action.SWAP) {
            if (!whole) return fail(old,text("choose_gear"));
            if (spare.isEmpty()) return fail(old,text("modify_spare"));
            if (spare.getCount()!=1 || !schema.accepts(actual,spare))
                return fail(old,text("modify_wrong",schema.role(actual)));
            replacement=spare.copy();
        } else {
            if (Equipment.broken(work) || Equipment.inactive(old)) return fail(old,text("modify_broken"));
            var upgrade=Honing.preview(old,Honing.Improvement.valueOf(action.name()));
            if (upgrade==null) return fail(old,text(action==Action.REINFORCE ? "modify_max" :
                    Honing.choices(old)>=3 ? "modify_spent" : "modify_practice"));
            replacement=upgrade.result();
            cost=upgrade.cost();
            if (cost>0) {
                material=upgrade.material().getDefaultInstance();
                for (var stack : player.getInventory().items) if (payment(stack,material)) count+=stack.getCount();
            }
        }
        ItemStack result=replacement;
        if (whole) {
            stored.set(index,replacement);
            var issue=Enchanting.conflict(stored);
            if (issue!=null) return fail(old,issue.reason());
            result=Equipment.withParts(work,stored);
            if (result.isEmpty()) return fail(old,text("incompatible"));
        }
        return new Quote(old,result,material,cost,count,count<cost ? text("modify_short") : null);
    }
}
