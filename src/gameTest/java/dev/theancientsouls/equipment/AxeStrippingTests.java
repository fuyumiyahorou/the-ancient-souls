package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.level.BlockEvent.BlockToolModificationEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.InteractionHand.OFF_HAND;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AxeStrippingTests {
    private static final String BATCH = "axe_stripping";
    private static final BlockPos AT = new BlockPos(3, 1, 2);

    private static FakePlayer player(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-woodcutter"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(AT.south()).getBottomCenter());
        player.setItemInHand(MAIN_HAND, Equipment.create("axe", "iron"));
        return player;
    }

    private static ItemStack doubleAxe() {
        return EquipmentTemplate.DOUBLE_AXE.assemble(List.of(Equipment.head("axe", "iron"),
                Equipment.head("axe", "stone"), new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
    }

    private static boolean use(GameTestHelper test, FakePlayer player, InteractionHand hand) {
        var pos = test.absolutePos(AT);
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        return player.gameMode.useItemOn(player, test.getLevel(), player.getItemInHand(hand), hand, hit).consumesAction();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void bothTemplatesStripOnce(GameTestHelper test) {
        var player = player(test);
        for (var axe : List.of(player.getMainHandItem(), doubleAxe())) {
            player.setItemInHand(MAIN_HAND, axe);
            test.assertTrue(axe.canPerformAction(ItemAbilities.AXE_DIG) && axe.canPerformAction(ItemAbilities.AXE_STRIP),
                    "assembled axe must keep digging and support stripping");
            for (var axis : Direction.Axis.values()) {
                int expected = axe.getDamageValue() + 1;
                test.setBlock(AT, Blocks.BIRCH_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis));
                test.assertTrue(use(test, player, MAIN_HAND), "log refused axe");
                test.assertBlockPresent(Blocks.STRIPPED_BIRCH_LOG, AT);
                test.assertTrue(test.getBlockState(AT).getValue(RotatedPillarBlock.AXIS) == axis, "log rotated");
                var after = axe.copy();
                test.assertTrue(!use(test, player, MAIN_HAND) && ItemStack.matches(axe, after),
                        "already stripped log consumed another use");
                var parts = Equipment.parts(axe);
                test.assertTrue(axe.getDamageValue() == expected && !parts.isEmpty() && parts.stream().allMatch(
                        part -> part.getDamageValue() == expected && Honing.read(part).practice() == expected),
                        "stripping must count as one normal wear and practice action on each part");
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void handsAndShield(GameTestHelper test) {
        var player = player(test);
        var main = player.getMainHandItem();
        var off = doubleAxe();
        player.setItemInHand(OFF_HAND, off);
        test.setBlock(AT, Blocks.CRIMSON_STEM);
        test.assertTrue(!use(test, player, OFF_HAND) && use(test, player, MAIN_HAND)
                && !use(test, player, OFF_HAND) && main.getDamageValue() == 1 && off.getDamageValue() == 0,
                "two axes must prefer the main hand");
        test.assertBlockPresent(Blocks.STRIPPED_CRIMSON_STEM, AT);
        player.setItemInHand(MAIN_HAND, ItemStack.EMPTY);
        test.setBlock(AT, Blocks.OAK_WOOD);
        test.assertTrue(use(test, player, OFF_HAND) && off.getDamageValue() == 1, "offhand axe did not work");
        test.assertBlockPresent(Blocks.STRIPPED_OAK_WOOD, AT);
        player.setItemInHand(MAIN_HAND, main);
        player.setItemInHand(OFF_HAND, Equipment.assemble(Fittings.core("shield"),
                new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        test.setBlock(AT, Blocks.OAK_LOG);
        test.assertTrue(!use(test, player, MAIN_HAND) && main.getDamageValue() == 1, "shield lost priority");
        player.setShiftKeyDown(true);
        test.assertTrue(use(test, player, MAIN_HAND) && main.getDamageValue() == 2, "sneaking did not bypass shield");
        test.assertBlockPresent(Blocks.STRIPPED_OAK_LOG, AT);
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void lastUseAndInvalidTools(GameTestHelper test) {
        var player = player(test);
        var axe = player.getMainHandItem();
        var malformed = axe.copy();
        malformed.set(Equipment.PARTS.get(), ItemContainerContents.EMPTY);
        axe.setDamageValue(axe.getMaxDamage() - 2);
        test.setBlock(AT, Blocks.OXIDIZED_COPPER);
        test.assertTrue(!use(test, player, MAIN_HAND), "stripping introduced copper scraping");
        test.setBlock(AT, Blocks.OAK_LOG);
        test.assertTrue(use(test, player, MAIN_HAND) && !axe.isEmpty() && Equipment.broken(axe)
                && !axe.canPerformAction(ItemAbilities.AXE_STRIP), "last use must leave a repairable, disabled axe");
        test.setBlock(AT, Blocks.OAK_LOG);
        for (var invalid : List.of(axe, malformed, Equipment.create("pickaxe", "iron"),
                Equipment.create("sword", "iron"), new ItemStack(Items.IRON_AXE))) {
            player.setItemInHand(MAIN_HAND, invalid);
            var before = invalid.copy();
            test.assertTrue(!use(test, player, MAIN_HAND) && ItemStack.matches(before, invalid),
                    "invalid or disabled tool acted on log");
            test.assertBlockPresent(Blocks.OAK_LOG, AT);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void toolHooksAndCreative(GameTestHelper test) {
        var player = player(test);
        var before = player.getMainHandItem().copy();
        var pos = test.absolutePos(AT);
        int[] calls = {0}, sounds = {0};
        Consumer<BlockToolModificationEvent> hook = event -> {
            if (event.getPlayer() != player || event.getItemAbility() != ItemAbilities.AXE_STRIP || event.isSimulated()) return;
            if (++calls[0] == 1) event.setCanceled(true);
            else event.setFinalState(Blocks.STRIPPED_CHERRY_LOG.defaultBlockState());
        };
        Consumer<PlayLevelSoundEvent.AtPosition> sound = event -> {
            var played = event.getSound();
            if (event.getLevel() == test.getLevel() && pos.equals(BlockPos.containing(event.getPosition()))
                    && played != null && played.value() == SoundEvents.AXE_STRIP) sounds[0]++;
        };
        test.setBlock(AT, Blocks.OAK_LOG);
        NeoForge.EVENT_BUS.addListener(BlockToolModificationEvent.class, hook);
        NeoForge.EVENT_BUS.addListener(PlayLevelSoundEvent.AtPosition.class, sound);
        try {
            test.assertTrue(!use(test, player, MAIN_HAND) && calls[0] == 1 && sounds[0] == 0
                    && ItemStack.matches(before, player.getMainHandItem()), "cancelled action mutated axe or played sound");
            test.assertBlockPresent(Blocks.OAK_LOG, AT);
            player.setGameMode(GameType.CREATIVE);
            test.assertTrue(use(test, player, MAIN_HAND) && calls[0] == 2 && sounds[0] == 1
                    && ItemStack.matches(before, player.getMainHandItem()), "creative action changed axe or repeated effects");
            test.assertBlockPresent(Blocks.STRIPPED_CHERRY_LOG, AT);
        } finally {
            NeoForge.EVENT_BUS.unregister(sound);
            NeoForge.EVENT_BUS.unregister(hook);
        }
        test.succeed();
    }
}
