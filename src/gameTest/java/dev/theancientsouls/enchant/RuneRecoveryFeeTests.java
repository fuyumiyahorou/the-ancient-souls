package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.equipment.Equipment;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RuneRecoveryFeeTests {
    private static final String BATCH = "rune_recovery_fee";

    @GameTest(template = "empty", batch = BATCH)
    public static void percentageAndRounding(GameTestHelper test) {
        test.assertTrue(RuneMenu.recoveryFee(5, 1) == 5 && RuneMenu.recoveryFee(5, 6) == 4
            && RuneMenu.recoveryFee(5, 11) == 3 && RuneMenu.recoveryFee(3, 11) == 2
            && RuneMenu.recoveryFee(1, 11) == 1 && RuneMenu.recoveryFee(5, 20) == 3,
            "enchanting skill discount, half cost or minimum changed");
        for (int rank = 1; rank <= 11; rank++) for (int original = 1; original <= 20; original++) {
            int expected = Math.max(1, (original * (105 - rank * 5) + 99) / 100);
            test.assertTrue(RuneMenu.recoveryFee(original, rank) == expected,
                "wrong recovery rounding at skill=" + rank + " fee=" + original);
        }
        test.succeed();
    }

    private static void recover(GameTestHelper test, int rank, int perk, int expected) {
        var level = test.getLevel();
        var p = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "tas-rune-fee")) {
            // FakePlayer normally discards all menu requests. Exercise the actual interaction's
            // provider locally without a client connection or an open-screen packet.
            @Override public OptionalInt openMenu(MenuProvider provider) {
                var opened = provider.createMenu(1, getInventory(), this);
                if (opened == null) return OptionalInt.empty();
                containerMenu = opened;
                return OptionalInt.of(opened.containerId);
            }
        };
        p.setGameMode(GameType.SURVIVAL);
        var relative = new BlockPos(2, 1, 2);
        test.setBlock(relative, Blocks.GRINDSTONE);
        var station = test.absolutePos(relative);
        p.setPos(station.south().getBottomCenter());
        PlayerState.setSkill(p, "enchanting", rank);
        PlayerState.setPerk(p, "enchanting", perk);
        var sharp = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
            .getHolderOrThrow(Enchantments.SHARPNESS);
        var part = Equipment.parts(Equipment.create("sword", "iron")).getFirst();
        test.assertTrue(Enchanting.put(part, sharp, 5) == 5, "could not prepare enchanted part");
        test.assertTrue(!Milestone.RECYCLE.done(p), "unrecycled rune completed guidance");
        p.giveExperienceLevels(12);
        var hit = new BlockHitResult(station.getCenter(), Direction.UP, station, false);
        Enchanting.interact(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, station, hit));
        test.assertTrue(p.containerMenu instanceof RuneMenu opened && opened.grinding(),
            "real grindstone menu did not open");
        var menu = (RuneMenu)p.containerMenu;
        test.assertTrue(!menu.getSlot(RuneMenu.LAPIS).isActive()
                && !menu.getSlot(RuneMenu.LAPIS).mayPlace(Items.LAPIS_LAZULI.getDefaultInstance()),
                "grindstone accepted lapis");
        menu.getSlot(RuneMenu.TARGET).set(part);
        test.assertTrue(menu.request(53)==-1 && !menu.getSlot(RuneMenu.choiceSlot(0)).hasItem(),
                "no dictionary required for recovery");
        menu.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        var option = menu.getContainer().getItem(RuneMenu.choiceSlot(0));
        test.assertTrue(RuneMenu.shownFee(option, true, 0) == expected
            && option.getHoverName().getSiblings().contains(Enchanting.text("recover_cost", expected)),
            "displayed recovery price differs from server fee");
        int before = p.experienceLevel;
        menu.clicked(RuneMenu.choiceSlot(0), 0, ClickType.PICKUP, p);
        test.assertTrue(!Milestone.RECYCLE.done(p), "grindstone preview completed recycling before confirmation");
        int request = menu.request(53);
        test.assertTrue(menu.clickMenuButton(p,request), "valid recovery was rejected");
        var returned = menu.getSlot(RuneMenu.TARGET).getItem();
        test.assertTrue(p.experienceLevel == before - expected && returned.is(part.getItem()) && !returned.isEnchanted()
            && Ledger.read(menu.getSlot(RuneMenu.DICTIONARY).getItem()).getInt(sharp.getRegisteredName() + "#5") == 1,
            "recovery payment or returned rune changed");
        test.assertTrue(Milestone.RECYCLE.done(p), "paid grindstone recycling did not complete guidance");
        test.assertTrue(!menu.clickMenuButton(p,request), "second recovery accepted");
        test.assertTrue(p.experienceLevel == before - expected, "replayed recovery charged twice");
        p.closeContainer();
        menu.removed(p);
        test.assertTrue(p.getInventory().countItem(part.getItem())==1
                && p.getInventory().countItem(Enchanting.LEDGER.get())==1, "lost or duplicated grindstone inputs");
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void originalPriceAtFirstRank(GameTestHelper test) {
        recover(test, 1, 10, 5); // The enchanting specialty does not change this skill discount.
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void halfPriceAtEleventhRank(GameTestHelper test) {
        recover(test, 11, 0, 3);
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void specialtyDoesNotChangePrice(GameTestHelper test) {
        recover(test, 11, 10, 3);
        test.succeed();
    }
}
