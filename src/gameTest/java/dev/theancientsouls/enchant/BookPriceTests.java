package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.equipment.Equipment;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class BookPriceTests {
    private static final String BATCH = "anvil_prices";

    private static ItemStack book(GameTestHelper test, int sharpness, int unbreaking) {
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var stored = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        stored.set(registry.getHolderOrThrow(Enchantments.SHARPNESS),sharpness);
        if (unbreaking > 0) stored.set(registry.getHolderOrThrow(Enchantments.UNBREAKING),unbreaking);
        var result = new ItemStack(Items.ENCHANTED_BOOK);
        EnchantmentHelper.setEnchantments(result,stored.toImmutable());
        return result;
    }

    @GameTest(template="empty", batch=BATCH)
    public static void differentRatesKeepTheSameGrid(GameTestHelper test) {
        var part = Equipment.parts(Equipment.create("sword","iron")).getFirst();
        var input = book(test,5,0);
        var half = Rules.DEFAULTS.withAnvilPercent(50);
        var raised = Rules.DEFAULTS.withAnvilPercent(180);
        var low = new BookPlan(part,input,half);
        var high = new BookPlan(part,input,raised);
        test.assertTrue(low.cost()==13 && high.cost()==45 && !low.output(null).isEmpty()
                && ItemStack.matches(low.output(null),high.output(null)), "ceil each fee and preserve output");
        test.assertTrue(low.matches(part,input,half) && !low.matches(part,input,raised)
                && !high.matches(part,input,half), "a different rate invalidates either quote");
        var rounded = new BookPlan(part,input,Rules.DEFAULTS.withAnvilPercent(99));
        test.assertTrue(rounded.cost()==25 && !rounded.matches(part,input,Rules.DEFAULTS),
                "matching rounded total did not invalidate the old rate");
        test.assertTrue(!part.isEnchanted() && input.getCount()==1, "creating previews spent inputs");
        test.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void roundEachChangeBeforeAddingAndCapTheSum(GameTestHelper test) {
        var original = book(test,1,0);
        var cheap = new BookPlan(original,book(test,1,1),Rules.DEFAULTS.withAnvilPercent(1));
        test.assertTrue(cheap.cost()==2 && cheap.changes().size()==2 && cheap.changes().stream().allMatch(c -> c.fee() == 1),
                "the minimum charge applies once to each changed rune");
        var expensive = new BookPlan(original,book(test,50,30),Rules.DEFAULTS.withAnvilPercent(1000));
        test.assertTrue(expensive.cost()==32767 && expensive.changes().size()==2
                && EnchantmentHelper.getEnchantmentsForCrafting(expensive.output(null)).size()==2,
                "combined price must fit one signed menu data slot without losing runes");
        test.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void mismatchedPriceAndClosedMenuNeverCharge(GameTestHelper test) {
        var at = new BlockPos(2,1,2);
        test.setBlock(at.below(),Blocks.STONE);
        test.setBlock(at,Blocks.ANVIL);
        var level = test.getLevel();
        var p = new FakePlayer(level,new GameProfile(UUID.randomUUID(),"book_fee"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(at.south()).getBottomCenter());
        p.giveExperienceLevels(120);
        var menu = new AnvilMenu(1,p.getInventory(),ContainerLevelAccess.create(level,test.absolutePos(at)));
        p.containerMenu = menu;
        var part = Equipment.parts(Equipment.create("sword","iron")).getFirst();
        var input = book(test,5,0);
        menu.getSlot(0).set(part.copy());
        menu.getSlot(1).set(input.copy());
        menu.createResult();
        int quoted = menu.getCost();
        int version = ((BookPlan.Access)menu).ancient$version();
        int action = BookPlan.request(version,0,1,2);
        test.assertTrue(quoted==25 && menu.getSlot(2).mayPickup(p),"survival preview");
        for (int stale : new int[]{quoted-1,quoted+1}) {
            menu.setMaximumCost(stale);
            test.assertTrue(!menu.clickMenuButton(p,action) && !menu.getSlot(2).mayPickup(p)
                    && menu.quickMoveStack(p,2).isEmpty(),"changed quote accepted an edit or quick take");
            menu.clicked(2,0,ClickType.PICKUP,p);
            test.assertTrue(p.experienceLevel==120 && menu.getCarried().isEmpty()
                    && ItemStack.matches(part,menu.getSlot(0).getItem())
                    && ItemStack.matches(input,menu.getSlot(1).getItem()),"stale pickup changed inputs");
        }
        menu.setMaximumCost(quoted);
        p.closeContainer();
        test.assertTrue(!menu.clickMenuButton(p,action) && menu.quickMoveStack(p,2).isEmpty()
                && p.getInventory().items.stream().filter(s->ItemStack.matches(s,part)).count()==1
                && p.getInventory().items.stream().filter(s->ItemStack.matches(s,input)).count()==1
                && p.getInventory().countItem(part.getItem())==1 && p.experienceLevel==120,
                "closing the stale menu failed to return each input once");
        test.succeed();
    }
}
