package dev.theancientsouls.survival;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.trauma.Trauma;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.InteractionHand.MAIN_HAND;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class FieldWaterTests {
    private static final BlockPos SOURCE = new BlockPos(2, 0, 2);
    private static final BlockPos FEET = SOURCE.above();

    private static Item item(String name) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID, name)).orElseThrow();
    }

    private static ItemStack stack(ItemStack stack, int count) {
        // Test a component override, not a new stacking rule for normal flasks.
        stack.set(DataComponents.MAX_STACK_SIZE, 16);
        stack.setCount(count);
        return stack;
    }

    private static final class Drinker extends ServerPlayer implements AutoCloseable {
        Drinker(GameTestHelper test, CommonListenerCookie cookie) {
            super(test.getLevel().getServer(), test.getLevel(), cookie.gameProfile(), cookie.clientInformation());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            test.getLevel().getServer().getPlayerList().placeNewPlayer(connection, this, cookie);
            setGameMode(GameType.SURVIVAL);
            setPos(test.absolutePos(FEET).getBottomCenter());
            setXRot(90);
            getInventory().clearContent();
            PlayerState.vitals(this).putFloat("water", 2);
        }

        void pack() {
            for (int i = 0; i < getInventory().items.size(); ++i)
                getInventory().setItem(i, new ItemStack(Items.STONE, 64));
        }

        void use(InteractionHand hand) {
            gameMode.useItem(this, level(), getItemInHand(hand), hand);
        }

        void drink(InteractionHand hand) {
            use(hand);
            // Exercise the vanilla Tick / finishUsingItem / Finish path without
            // advancing the world's time or ticking an unconnected HUD.
            for (int i = 0; i < 32 && isUsingItem(); ++i) updateUsingItem(getUseItem());
            if (isUsingItem()) throw new IllegalStateException("drink did not finish in 32 ticks");
        }

        @Override public void close() {
            disconnect();
            serverLevel().getServer().getPlayerList().remove(this);
        }
    }

    private static Drinker player(GameTestHelper test) {
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "sip-" + id.toString().substring(0, 8));
        return new Drinker(test, CommonListenerCookie.createInitial(profile, false));
    }

    private static void click(GameTestHelper test, Drinker p) {
        var pos = test.absolutePos(SOURCE);
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(p, MAIN_HAND, pos, hit));
    }

    @GameTest(template = "empty", batch = "field_water")
    public static void exposedSourceOnly(GameTestHelper test) {
        try (var p = player(test)) {
            p.setShiftKeyDown(true);
            var v = PlayerState.vitals(p);
            v.putFloat("hp_left_arm", 0);
            v.putFloat("hp_right_arm", 0);
            test.assertTrue(Trauma.armsDisabled(p), "both arms should be disabled");
            test.setBlock(SOURCE, Blocks.WATER);
            p.setPos(test.absolutePos(FEET.above(4)).getBottomCenter());
            click(test, p);
            test.assertTrue(Survival.water(p) == 2, "out of reach");
            p.setPos(test.absolutePos(FEET).getBottomCenter());
            test.setBlock(FEET, Blocks.STONE);
            click(test, p);
            test.assertTrue(Survival.water(p) == 2, "drank through a wall");
            test.setBlock(FEET, Blocks.AIR);
            test.setBlock(SOURCE, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 4));
            click(test, p);
            test.assertTrue(Survival.water(p) == 2, "flowing water mistaken for a source");
            test.assertTrue(!Milestone.WATER.done(p), "rejected sip credited drinking");
            var slab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true);
            test.setBlock(SOURCE, slab.setValue(SlabBlock.TYPE, SlabType.TOP));
            click(test, p);
            test.assertTrue(Survival.water(p) == 2 && !v.contains("nextSip"), "drank through sealed top slab");
            p.setItemInHand(MAIN_HAND, new ItemStack(item("flask")));
            p.use(MAIN_HAND);
            test.assertTrue(p.getMainHandItem().is(item("flask")), "filled through sealed top slab");
            p.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
            test.setBlock(SOURCE, slab.setValue(SlabBlock.TYPE, SlabType.BOTTOM));
            click(test, p);
            click(test, p);
            test.assertTrue(Survival.water(p) == 6 && v.getLong("nextSip") == p.level().getGameTime() + 16,
                    "visible source, arms or sip cooldown");
            test.assertTrue(Milestone.WATER.done(p) && !Milestone.FLASK.done(p), "direct sip assumed a flask");
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "field_water")
    public static void reusableFlasks(GameTestHelper test) {
        try (var p = player(test)) {
            p.pack();
            var flask = item("flask");
            var raw = item("raw_water");
            test.setBlock(SOURCE, Blocks.WATER);
            p.setItemInHand(MAIN_HAND, stack(new ItemStack(flask), 2));
            p.use(MAIN_HAND);
            test.assertTrue(p.getInventory().countItem(flask) == 1, "spent more than one empty flask");
            test.assertItemEntityCountIs(raw, FEET, 2, 1);
            p.use(MAIN_HAND);
            test.assertTrue(p.getMainHandItem().is(raw) && p.getInventory().countItem(flask) == 0, "last flask fill");
            p.drink(MAIN_HAND);
            test.assertTrue(p.getMainHandItem().is(flask) && Survival.water(p) == 6, "last raw flask did not return");
            test.assertTrue(!Milestone.CLEAN.done(p), "raw water completed clean-drinking guidance");
            test.assertItemEntityCountIs(flask, FEET, 2, 0);
            test.assertItemEntityCountIs(raw, FEET, 2, 1);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "field_water")
    public static void stackedCleanWater(GameTestHelper test) {
        try (var p = player(test)) {
            p.pack();
            var hand = InteractionHand.OFF_HAND;
            var flask = item("flask");
            var clean = item("clean_water");
            p.setItemInHand(hand, stack(new ItemStack(clean), 3));
            p.use(hand);
            p.stopUsingItem();
            test.assertTrue(Survival.water(p) == 2 && p.getItemInHand(hand).getCount() == 3, "interrupted use");
            test.assertTrue(!Milestone.CLEAN.done(p), "interrupted clean drink completed guidance");
            p.drink(hand);
            test.assertTrue(p.getItemInHand(hand).is(clean) && p.getItemInHand(hand).getCount() == 2,
                    "stacked flask discarded the other drinks");
            test.assertTrue(Milestone.CLEAN.done(p), "finished clean drink did not complete guidance");
            test.assertItemEntityCountIs(flask, FEET, 2, 1);
            p.getInventory().setItem(17, ItemStack.EMPTY);
            p.drink(hand);
            test.assertTrue(p.getInventory().getItem(17).is(flask), "empty flask missed the last free slot");
            p.drink(hand);
            var v = PlayerState.vitals(p);
            test.assertTrue(p.getItemInHand(hand).is(flask) && p.getInventory().countItem(flask) == 2
                    && Survival.water(p) == 14 && !v.contains("thirst") && !v.contains("parasites"), "clean water return");
            test.assertItemEntityCountIs(flask, FEET, 2, 1);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "field_water")
    public static void glassBottleRemainders(GameTestHelper test) {
        try (var p = player(test)) {
            p.pack();
            p.setItemInHand(MAIN_HAND, stack(PotionContents.createItemStack(Items.POTION, Potions.WATER), 3));
            p.drink(MAIN_HAND);
            test.assertTrue(p.getMainHandItem().getCount() == 2 && Survival.water(p) == 6, "stacked potion consumption");
            test.assertItemEntityCountIs(Items.GLASS_BOTTLE, FEET, 2, 1);
            p.getInventory().setItem(17, new ItemStack(Items.GLASS_BOTTLE, 63));
            p.drink(MAIN_HAND);
            test.assertTrue(p.getInventory().getItem(17).getCount() == 64, "glass bottle failed to merge");
            p.drink(MAIN_HAND);
            test.assertTrue(p.getMainHandItem().is(Items.GLASS_BOTTLE) && p.getInventory().countItem(Items.GLASS_BOTTLE) == 65
                    && Survival.water(p) == 14, "last glass bottle");
            test.assertItemEntityCountIs(Items.GLASS_BOTTLE, FEET, 2, 1);
            p.setItemInHand(MAIN_HAND, PotionContents.createItemStack(Items.POTION, Potions.AWKWARD));
            p.drink(MAIN_HAND);
            test.assertTrue(Survival.water(p) == 16 && p.getMainHandItem().is(Items.GLASS_BOTTLE), "non-water potion hydration and bottle");
        }
        test.succeed();
    }
}
