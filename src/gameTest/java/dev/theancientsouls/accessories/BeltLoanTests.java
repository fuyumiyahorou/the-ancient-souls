package dev.theancientsouls.accessories;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import dev.theancientsouls.trauma.CareSession;
import java.util.List;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.CommonHooks;
import static dev.theancientsouls.accessories.Accessories.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BeltLoanTests {
    @GameTest(template="empty",batch="belt_loan")
    public static void swapInterruptsAndReturnsFoodFirst(GameTestHelper t) {
        var p=CareSession.join(t);
        try {
            var belt=POUCH_BELT.toStack();
            AccessoriesMenu.store(belt,List.of(new ItemStack(Items.APPLE,2)));
            replace(p,encode(p,List.of(ItemStack.EMPTY,belt,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
            refresh(p);
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.STICK,5));
            p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.TORCH,3));
            p.getFoodData().setFoodLevel(5);
            var snap=BeltUse.quote(p,1);
            t.assertTrue(snap!=null && BeltUse.choose(p,snap.ticket(),0) && p.isUsingItem(),"belt eating");
            var event=CommonHooks.onLivingSwapHandItems(p);
            t.assertTrue(!event.isCanceled() && !p.isUsingItem(),"swap did not interrupt");
            p.setItemInHand(InteractionHand.OFF_HAND,event.getItemSwappedToOffHand());
            p.setItemInHand(InteractionHand.MAIN_HAND,event.getItemSwappedToMainHand());
            BeltUse.tick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(p));
            var food=contents(equipped(p,1)).getStackInSlot(0);
            t.assertTrue(food.is(Items.APPLE) && food.getCount()==2 && p.getMainHandItem().is(Items.TORCH)
                    && p.getMainHandItem().getCount()==3 && p.getOffhandItem().is(Items.STICK)
                    && p.getOffhandItem().getCount()==5,"hand cargo captured on return");
        } finally { CareSession.leave(p); }
        t.succeed();
    }
}
