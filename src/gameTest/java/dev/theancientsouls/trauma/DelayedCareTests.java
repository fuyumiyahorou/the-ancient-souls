package dev.theancientsouls.trauma;

import dev.theancientsouls.core.PlayerState;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.trauma.CareSession.join;
import static dev.theancientsouls.trauma.CareSession.leave;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DelayedCareTests {
    @GameTest(template = "empty", batch = "targeted_care")
    public static void rejoinRetainsOnlyPaidCare(GameTestHelper test) {
        var first = join(test);
        CareRequest pending;
        try {
            var state = PlayerState.vitals(first);
            state.putFloat("hp_left_arm", 0);
            state.putFloat("hp_right_arm", 0);
            first.getInventory().setItem(15, Trauma.BANDAGE.toStack(3));
            test.assertTrue(CareRequest.capture(first, 2, 15).apply(first), "first dressing failed");
            pending = CareRequest.capture(first, 3, 15);
            first.disconnect();
            first.tickCount = 20;
            Trauma.recover(new PlayerTickEvent.Post(first));
            test.assertTrue(!pending.apply(first) && Care.remaining(first, 2) == 5 && Trauma.hp(first, 2) == 0,
                    "a disconnected player spent a bandage or a dose");
        } finally {
            leave(first);
        }
        var next = join(test, first.getGameProfile());
        try {
            test.assertTrue(!pending.apply(first) && !pending.apply(next) && Care.remaining(next, 2) == 5
                    && Care.remaining(next, 3) == 0 && next.getInventory().getItem(15).getCount() == 2,
                    "relogin replayed an unpaid click or lost a dressing");
            test.assertTrue(CareRequest.capture(next, 3, 15).apply(next), "fresh right arm care rejected");
            next.tickCount = 20;
            Trauma.recover(new PlayerTickEvent.Post(next));
            test.assertTrue(Trauma.hp(next, 2) == 1 && Trauma.hp(next, 3) == 1 && Care.remaining(next, 2) == 4
                    && Care.remaining(next, 3) == 4 && next.getInventory().getItem(15).getCount() == 1,
                    "resumed treatment lost, duplicated or redirected");
        } finally {
            leave(next);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "targeted_care")
    public static void dimensionRoundTrip(GameTestHelper test) {
        var p = join(test);
        try {
            var state = PlayerState.vitals(p);
            state.putFloat("hp_left_leg", 0);
            state.putFloat("hp_right_leg", 0);
            p.getInventory().setItem(12, Trauma.BANDAGE.toStack(2));
            test.assertTrue(CareRequest.capture(p, 4, 12).apply(p), "initial dressing failed");
            var before = CareRequest.capture(p, 5, 12);
            var at = p.position();
            var nether = test.getLevel().getServer().getLevel(Level.NETHER);
            p.teleportTo(nether, at.x, at.y, at.z, 0, 0);
            test.assertTrue(p.level() == nether && p.isChangingDimension() && !CareRequest.capture(p, 5, 12).apply(p),
                    "a transfer accepted a new click before acknowledgment");
            p.hasChangedDimension();
            test.assertTrue(!before.apply(p), "overworld click survived a dimension transfer");
            var away = CareRequest.capture(p, 5, 12);
            p.teleportTo(test.getLevel(), at.x, at.y, at.z, 0, 0);
            p.hasChangedDimension();
            test.assertTrue(p.level() == test.getLevel() && !away.apply(p) && !before.apply(p)
                    && Care.remaining(p, 4) == 5 && Care.remaining(p, 5) == 0 && p.getInventory().getItem(12).getCount() == 1,
                    "round trip duplicated an old click or erased the paid course");
            test.assertTrue(CareRequest.capture(p, 5, 12).apply(p) && p.getInventory().getItem(12).isEmpty(),
                    "fresh treatment after return failed");
        } finally {
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "targeted_care")
    public static void oldLifeCannotTreatANewWound(GameTestHelper test) {
        var original = join(test);
        try {
            PlayerState.vitals(original).putFloat("hp_right_arm", 0);
            original.getInventory().setItem(12, Trauma.BANDAGE.toStack());
            var old = CareRequest.capture(original, 3, 12);
            original.getInventory().clearContent();
            original.kill();
            test.assertTrue(!original.isAlive() && !old.apply(original), "death kept a usable click");
            original.connection.handleClientCommand(new ServerboundClientCommandPacket(
                    ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            var next = original.connection.player;
            test.assertTrue(next != original && next.isAlive() && Trauma.hp(next, 3) == Trauma.max(3),
                    "wound survived death");
            PlayerState.vitals(next).putFloat("hp_right_arm", 0);
            next.getInventory().setItem(12, Trauma.BANDAGE.toStack());
            test.assertTrue(!old.apply(next) && next.getInventory().getItem(12).getCount() == 1
                    && CareRequest.capture(next, 3, 12).apply(next), "old click paid for a new-life injury");
        } finally {
            leave(original.connection.player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "targeted_care")
    public static void disabledArmsDrinkAndRecheckWound(GameTestHelper test) {
        var p = join(test);
        try {
            var state = PlayerState.vitals(p);
            state.putFloat("hp_chest", 1);
            state.putFloat("hp_left_arm", 0);
            state.putFloat("hp_right_arm", 0);
            p.getInventory().setItem(12, Trauma.BANDAGE.toStack());
            var chest = CareRequest.capture(p, 1, 12);
            var arm = CareRequest.capture(p, 2, 12);
            var hand = InteractionHand.MAIN_HAND;
            p.setItemInHand(hand, PotionContents.createItemStack(Items.POTION, Potions.HEALING));
            p.gameMode.useItem(p, p.level(), p.getMainHandItem(), hand);
            test.assertTrue(p.isUsingItem() && !chest.apply(p), "drinking and dressing overlapped");
            p.stopUsingItem();
            test.assertTrue(p.getMainHandItem().is(Items.POTION) && Trauma.hp(p, 1) == 1,
                    "interrupted potion charged or healed");
            p.gameMode.useItem(p, p.level(), p.getMainHandItem(), hand);
            int duration = p.getUseItemRemainingTicks();
            for (int i = 1; i < duration; i++) {
                p.tickCount = i;
                p.doTick();
            }
            test.assertTrue(p.isUsingItem() && p.getMainHandItem().is(Items.POTION) && Trauma.hp(p, 1) == 1,
                    "potion paid or healed before its final use tick");
            p.tickCount = duration;
            p.doTick();
            test.assertTrue(!p.isUsingItem() && p.getMainHandItem().is(Items.GLASS_BOTTLE)
                    && p.getInventory().countItem(Items.GLASS_BOTTLE) == 1 && Trauma.hp(p, 1) == 5
                    && Trauma.armsDisabled(p) && !chest.apply(p) && arm.apply(p) && Care.remaining(p, 2) == 5,
                    "potion or stale dressing spent twice, or unrelated arm selection expired");
        } finally {
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "targeted_care")
    public static void oldCareDoesNotCrossWounds(GameTestHelper test) {
        var state = new CompoundTag();
        state.putFloat("hp_left_leg", 2);
        state.putFloat("hp_left_foot", 4);
        state.putInt("care_4", 1);
        state.putInt("care_6", 3);
        state.putFloat("hp_right_leg", 8);
        state.putFloat("hp_right_foot", 1);
        state.putInt("care_5", 4);
        state.putInt("care_7", 2);
        state.putInt(Care.TARGET, 6);
        Trauma.migrate(state);
        test.assertTrue(state.getFloat("hp_left_leg") == 2 && state.getInt("care_4") == 1
                && state.getFloat("hp_right_leg") == 5 && state.getInt("care_5") == 2
                && state.getInt(Care.TARGET) == -1 && !state.contains("care_6") && !state.contains("care_7"),
                "a healed foot or leg transferred a stale selection or paid doses");
        var once = state.copy();
        Trauma.migrate(state);
        test.assertTrue(state.equals(once), "second migration changed care");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "targeted_care")
    public static void duplicateAfterFinalDose(GameTestHelper test) {
        var p = join(test);
        try {
            var state = PlayerState.vitals(p);
            state.putFloat("hp_left_arm", 0);
            state.putFloat("hp_right_arm", 0);
            var rolls = new ItemStack(Trauma.BANDAGE.get(), 2);
            p.getInventory().setItem(15, rolls);
            p.getInventory().setItem(16, Trauma.BANDAGE.toStack());
            var left = CareRequest.capture(p, 2, 15);
            var right = CareRequest.capture(p, 3, 16);
            rolls.shrink(1);
            test.assertTrue(!left.apply(p), "a different roll count was accepted");
            rolls.grow(1);
            test.assertTrue(Trauma.armsDisabled(p) && left.apply(p), "disabled arms prevented self-care");
            rolls.grow(1); // same slot, same count, new supply
            for (int i = 1; i <= Care.BANDAGE_POINTS; i++) {
                p.tickCount = 20 * i;
                Trauma.recover(new PlayerTickEvent.Post(p));
            }
            test.assertTrue(Trauma.hp(p, 2) == 5 && Care.canTreat(p, 2) && !left.apply(p)
                    && rolls.getCount() == 2, "delayed retry started another course");
            test.assertTrue(right.apply(p) && CareRequest.capture(p, 2, 15).apply(p)
                    && rolls.getCount() == 1, "independent or refreshed treatment failed");
        } finally {
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "targeted_care")
    public static void healedThenReinjured(GameTestHelper test) {
        var p = join(test);
        try {
            var state = PlayerState.vitals(p);
            state.putFloat("hp_chest", 11);
            state.putInt(Care.TARGET, 1);
            p.setItemInHand(InteractionHand.MAIN_HAND, Trauma.BANDAGE.toStack());
            var old = CareRequest.capture(p, 1, p.getInventory().selected);
            p.heal(1);
            test.assertTrue(Trauma.hp(p, 1) == 12, "initial injury not healed");
            state.putFloat("hp_chest", 11);
            Care.use(p, InteractionHand.MAIN_HAND);
            test.assertTrue(!old.apply(p) && Care.canTreat(p, 1) && p.getMainHandItem().getCount() == 1,
                    "stale selection or panel click treated the next wound");
            var previousLife = CareRequest.capture(p, 1, p.getInventory().selected);
            var oldPlayer = test.makeMockPlayer(GameType.SURVIVAL);
            Trauma.respawn(new PlayerEvent.Clone(p, oldPlayer, true));
            test.assertTrue(!previousLife.apply(p) && CareRequest.capture(p, 1, p.getInventory().selected).apply(p),
                    "respawn retained an old confirmation or blocked a fresh one");
        } finally {
            leave(p);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "targeted_care", timeoutTicks = 140)
    public static void newHitExpiresHeldAndPanelSelections(GameTestHelper test) {
        var p = join(test);
        test.runAfterDelay(65, () -> {
            try {
                var state = PlayerState.vitals(p);
                state.putFloat("hp_chest", 7);
                state.putInt(Care.TARGET, 1);
                p.setItemInHand(InteractionHand.MAIN_HAND, Trauma.BANDAGE.toStack());
                var slot = p.getInventory().selected;
                var before = CareRequest.capture(p, 1, slot);
                var arrow = EntityType.ARROW.create(p.level());
                arrow.setPos(p.position().add(0, 1, 1));
                arrow.setDeltaMovement(0, 0, -2);
                p.hurt(p.damageSources().arrow(arrow, null), 1);
                Care.use(p, InteractionHand.MAIN_HAND);
                test.assertTrue(Trauma.hp(p, 1) == 6 && Care.canTreat(p, 1) && !before.apply(p),
                        "a different wound accepted an old selection");
                var after = CareRequest.capture(p, 1, slot);
                p.heal(1);
                test.assertTrue(Trauma.hp(p, 1) == 7 && !before.apply(p) && !after.apply(p)
                        && p.getMainHandItem().getCount() == 1 && CareRequest.capture(p, 1, slot).apply(p),
                        "returning to the original health revived a stale confirmation");
            } finally {
                leave(p);
            }
            test.succeed();
        });
    }

    @GameTest(template = "empty", batch = "targeted_care", timeoutTicks = 140)
    public static void totemInvalidatesCriticalWound(GameTestHelper test) {
        var p = join(test);
        test.runAfterDelay(65, () -> {
            try {
                p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                p.getInventory().setItem(12, Trauma.BANDAGE.toStack());
                PlayerState.vitals(p).putFloat("hp_head", 1);
                var old = CareRequest.capture(p, 0, 12);
                var arrow = EntityType.ARROW.create(p.level());
                arrow.setPos(p.position().add(0, 1.65, 1));
                arrow.setDeltaMovement(0, 0, -2);
                p.hurt(p.damageSources().arrow(arrow, null), 9);
                test.assertTrue(p.isAlive() && p.getOffhandItem().isEmpty() && Trauma.hp(p, 0) == 1
                        && !old.apply(p) && CareRequest.capture(p, 0, 12).apply(p),
                        "totem rescue did not invalidate the earlier head injury");
            } finally {
                leave(p);
            }
            test.succeed();
        });
    }
}
