package dev.theancientsouls.travel.orders;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.Visitor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class VillageOrderTests {
    private static final String BATCH = "village_orders";

    // Two occupied POIs in distinct vertical sections, without loading any faraway chunks.
    private record Site(ServerLevel level, BlockPos bell) implements AutoCloseable {
        Site(GameTestHelper test, int height) {
            this(test.getLevel(), test.absolutePos(new BlockPos(5, height, 5)));
            test.assertTrue(level.isEmptyBlock(bell) && level.isEmptyBlock(bell.below()), "occupied fixture");
            level.setBlock(bell.below(), Blocks.STONE.defaultBlockState(), 2);
            level.setBlock(bell, Blocks.BELL.defaultBlockState(), 2);
            var manager = level.getPoiManager();
            var home = level.registryAccess().registryOrThrow(Registries.POINT_OF_INTEREST_TYPE)
                    .getHolderOrThrow(PoiTypes.HOME);
            manager.add(bell.west(), home);
            test.assertTrue(manager.take(h -> h.is(PoiTypes.HOME), (h,p) -> p.equals(bell.west()), bell, 2).isPresent()
                    && level.isVillage(bell), "occupied village missing");
        }

        long day() { return Math.floorDiv(level.getDayTime(), 24000L); }
        VillageOrders.Order order(int i) { return VillageOrders.offers(bell, day()).get(i); }

        boolean click(ServerPlayer p, boolean sneak, InteractionHand hand) {
            p.moveTo(bell.getX() + .5, bell.getY(), bell.getZ() + 1.8, 180, 0);
            p.setShiftKeyDown(sneak);
            var hit = new BlockHitResult(Vec3.atCenterOf(bell), Direction.SOUTH, bell, false);
            var event = new PlayerInteractEvent.RightClickBlock(p, hand, bell, hit);
            NeoForge.EVENT_BUS.post(event);
            return event.isCanceled();
        }

        boolean use(ServerPlayer p) { return click(p, true, InteractionHand.MAIN_HAND); }

        @Override public void close() {
            level.getPoiManager().remove(bell.west());
            level.removeBlock(bell, false);
            level.removeBlock(bell.below(), false);
        }
    }

    @GameTest(template="site", batch=BATCH)
    public static void threeOffersAndIndependentPlayers(GameTestHelper t) {
        try (var first = new Site(t, 5); var second = new Site(t, 101)) {
            for (int i = 0; i < 3; i++) {
                try (var visitor = new Visitor(t.getLevel(), "Order" + i)) {
                    var p = visitor.p;
                    var offer = first.order(i).offer();
                    var cost = offer.getCostA();
                    var reward = offer.getResult();
                    p.setItemInHand(InteractionHand.MAIN_HAND, cost.copyWithCount(cost.getCount() + 1));
                    t.assertTrue(first.use(p) && p.getMainHandItem().getCount() == 1
                            && p.getInventory().countItem(reward.getItem()) == reward.getCount()
                            && VillageOrders.completed(p, first.day()), "wrong delivery " + i);
                    var other = second.order((i + 1) % 3).offer();
                    p.setItemInHand(InteractionHand.MAIN_HAND, other.getCostA().copy());
                    t.assertTrue(first.use(p) && second.use(p)
                            && ItemStack.matches(p.getMainHandItem(), other.getCostA())
                            && p.getInventory().countItem(other.getResult().getItem()) == 0,
                            "same-day repeat at another village or role");
                    var clone = new FakePlayer(t.getLevel(), p.getGameProfile());
                    clone.restoreFrom(p, false);
                    t.assertTrue(VillageOrders.completed(clone, first.day())
                            && VillageOrders.completed(clone, first.day() - 1)
                            && !VillageOrders.completed(clone, first.day() + 1), "respawn or time reversal reset");
                    t.assertTrue(!VillageOrders.offers(first.bell(), first.day() + 1).get(i).offer()
                            .getCostA().is(cost.getItem()), "order failed to rotate");
                }
            }
        }
        t.succeed();
    }

    @GameTest(template="site", batch=BATCH)
    public static void gesturesAndProtectedPayment(GameTestHelper t) {
        try (var site = new Site(t, 5); var visitor = new Visitor(t.getLevel(), "OrderHands")) {
            var p = visitor.p;
            t.assertTrue(!site.click(p, false, InteractionHand.MAIN_HAND), "normal bell canceled");
            for (var item : new Item[]{Items.PAPER, Items.STICK}) {
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, 2));
                t.assertTrue(!site.click(p, false, InteractionHand.MAIN_HAND)
                        && !site.click(p, true, InteractionHand.OFF_HAND) && site.use(p)
                        && ItemStack.matches(p.getMainHandItem(), new ItemStack(item, 2)), "inspection consumed item");
            }
            var offer = site.order(1).offer();
            var cost = offer.getCostA();
            var special = cost.copy();
            special.set(DataComponents.CUSTOM_NAME, Component.literal("Preserve"));
            p.getInventory().setItem(10, cost.copy());
            for (var input : new ItemStack[]{special, cost.copyWithCount(cost.getCount() - 1)}) {
                p.setItemInHand(InteractionHand.MAIN_HAND, input.copy());
                t.assertTrue(site.use(p) && ItemStack.matches(p.getMainHandItem(), input)
                        && ItemStack.matches(p.getInventory().getItem(10), cost)
                        && p.getInventory().countItem(offer.getResult().getItem()) == 0
                        && !PlayerState.permanent(p).contains(VillageOrders.LAST_DAY),
                        "protected stack consumed, searched other slots or spent quota");
            }
        }
        t.succeed();
    }

    @GameTest(template="site", batch=BATCH)
    public static void fullInventoryAndExactPayment(GameTestHelper t) {
        try (var site = new Site(t, 5); var visitor = new Visitor(t.getLevel(), "OrderSpace")) {
            var p = visitor.p;
            var inventory = p.getInventory();
            var offer = site.order(0).offer();
            var cost = offer.getCostA();
            var reward = offer.getResult();
            for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) inventory.setItem(i, new ItemStack(Items.STONE, 64));
            inventory.setItem(12, reward.copyWithCount(63));
            var excess = cost.copyWithCount(cost.getCount() + 1);
            p.setItemInHand(InteractionHand.MAIN_HAND, excess.copy());
            t.assertTrue(site.use(p) && ItemStack.matches(p.getMainHandItem(), excess)
                    && inventory.countItem(reward.getItem()) == 63 && !VillageOrders.completed(p, site.day()),
                    "partial fit leaked reward, consumed payment or quota");
            p.setItemInHand(InteractionHand.MAIN_HAND, cost.copy());
            t.assertTrue(site.use(p) && inventory.getItem(12).getCount() == 64
                    && ItemStack.matches(p.getMainHandItem(), reward.copyWithCount(1))
                    && inventory.countItem(reward.getItem()) == 65 && VillageOrders.completed(p, site.day()),
                    "freed hand failed to receive exact remainder");
        }
        t.succeed();
    }
}
