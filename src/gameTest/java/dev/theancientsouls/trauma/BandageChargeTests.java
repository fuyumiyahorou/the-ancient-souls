package dev.theancientsouls.trauma;

import dev.theancientsouls.core.PlayerState;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class BandageChargeTests {
    @GameTest(template = "empty", batch = "targeted_care")
    public static void holdReleaseSwapAndPay(GameTestHelper test) {
        var p = CareSession.join(test);
        try {
            var hand = InteractionHand.MAIN_HAND;
            PlayerState.vitals(p).putFloat("hp_left_arm", 0);
            p.setItemInHand(hand, Trauma.BANDAGE.toStack(2));
            for (int attempt = 0; attempt < 3; attempt++) {
                p.gameMode.useItem(p, p.level(), p.getMainHandItem(), hand);
                test.assertTrue(p.isUsingItem() && p.getUseItemRemainingTicks() == 32, "missing charge");
                for (int i = 1; i <= 31; i++) {
                    p.tickCount = i;
                    p.doTick();
                }
                test.assertTrue(p.getMainHandItem().getCount() == 2 && Care.remaining(p, 2) == 0,
                        "premature payment or treatment");
                if (attempt == 0) p.releaseUsingItem();
                if (attempt == 1) p.setItemInHand(hand, p.getMainHandItem().copy());
                p.tickCount = 32;
                p.doTick();
                boolean paid = attempt == 2;
                test.assertTrue(!p.isUsingItem() && p.getMainHandItem().getCount() == (paid ? 1 : 2)
                        && Care.remaining(p, 2) == (paid ? 5 : 0), "invalid charge at attempt " + attempt);
            }
        } finally { CareSession.leave(p); }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "targeted_care")
    public static void panelHoldRejectsInterruptsAndStaleWounds(GameTestHelper test) {
        var p = CareSession.join(test);
        try {
            int slot = 12;
            var state = PlayerState.vitals(p);
            state.putFloat("hp_left_arm", 0);
            p.getInventory().setItem(slot, Trauma.BANDAGE.toStack(2));
            var tick = new PlayerTickEvent.Post(p);
            for (int attempt = 0; attempt < 4; attempt++) {
                var quote = CareRequest.capture(p, 2, slot);
                BandageCharge.panel(p, quote);
                p.tickCount += 31;
                BandageCharge.tick(tick);
                test.assertTrue(Care.remaining(p, 2) == 0 && p.getInventory().getItem(slot).getCount() == 2,
                        "panel paid before 32 ticks");
                switch (attempt) {
                    case 0 -> BandageCharge.panel(p, new CareRequest(-1, -1, 0, 0, 0));
                    case 1 -> p.getInventory().setItem(slot, p.getInventory().getItem(slot).copy());
                    case 2 -> Care.invalidate(state, 2);
                    case 3 -> BandageCharge.panel(p, quote);
                }
                p.tickCount++;
                BandageCharge.tick(tick);
                BandageCharge.tick(tick);
                test.assertTrue(Care.remaining(p, 2) == (attempt == 3 ? 5 : 0)
                        && p.getInventory().getItem(slot).getCount() == (attempt == 3 ? 1 : 2),
                        "panel cancellation, identity, wound or replay " + attempt);
            }
        } finally { CareSession.leave(p); }
        test.succeed();
    }
}
