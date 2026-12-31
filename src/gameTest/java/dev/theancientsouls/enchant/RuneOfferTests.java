package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.traits.MaterialTraits;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RuneOfferTests {
    @GameTest(template = "empty")
    public static void payExactlyThirtyNineFortyAndFortyFiveLevels(GameTestHelper test) {
        var at = new BlockPos(2,1,2);
        test.setBlock(at.below(),Blocks.STONE);
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var sharp = registry.getHolderOrThrow(Enchantments.SHARPNESS);
        for (int fee : new int[]{39,40,45}) {
            test.setBlock(at,Blocks.ANVIL);
            var player = new FakePlayer(test.getLevel(),new GameProfile(UUID.randomUUID(),"anvil-fee"));
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(test.absolutePos(at.south()).getBottomCenter());
            PlayerState.setSouls(player,17);
            player.giveExperienceLevels(fee-1);
            var menu = new AnvilMenu(1,player.getInventory(),
                    ContainerLevelAccess.create(test.getLevel(),test.absolutePos(at)));
            player.containerMenu = menu;
            var left = new ItemStack(Items.ENCHANTED_BOOK);
            var right = new ItemStack(Items.ENCHANTED_BOOK);
            Enchanting.put(left,sharp,5);
            Enchanting.put(right,sharp,5);
            // Sharpness VI costs 36. Regulation I adds 3, Efficiency II or III adds 4 or 9.
            if (fee == 39) Enchanting.put(right,registry.getHolderOrThrow(MaterialTraits.REGULATION),1);
            else Enchanting.put(right,registry.getHolderOrThrow(Enchantments.EFFICIENCY),fee==40 ? 2 : 3);
            left.set(DataComponents.REPAIR_COST,63);
            right.set(DataComponents.REPAIR_COST,31);
            menu.getSlot(0).set(left.copy());
            menu.getSlot(1).set(right.copy());
            menu.createResult();
            var preview = menu.getSlot(2).getItem().copy();
            test.assertTrue(menu.getCost()==fee && !preview.isEmpty() && !menu.getSlot(2).mayPickup(player)
                    && preview.get(DataComponents.STORED_ENCHANTMENTS).getLevel(sharp)==6,"quote "+fee);
            menu.clicked(2,0,ClickType.PICKUP,player);
            test.assertTrue(menu.getCarried().isEmpty() && player.experienceLevel==fee-1
                    && ItemStack.matches(left,menu.getSlot(0).getItem())
                    && ItemStack.matches(right,menu.getSlot(1).getItem()),"underpaid "+fee);
            player.giveExperienceLevels(1);
            menu.clicked(2,0,ClickType.PICKUP,player);
            test.assertTrue(ItemStack.matches(menu.getCarried(),preview) && player.experienceLevel==0
                    && PlayerState.souls(player)==17 && !menu.getSlot(0).hasItem() && !menu.getSlot(1).hasItem(),
                    "take "+fee);
            player.closeContainer();
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void shieldShowsThreeDistinctOffersWithPaidLedgerFallback(GameTestHelper test) {
        var at = new BlockPos(2,1,2);
        test.setBlock(at, Blocks.ENCHANTING_TABLE);
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(),"shield-runner"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(at.south()).getBottomCenter());
        player.giveExperienceLevels(8);
        var menu = new RuneMenu(1,player,test.absolutePos(at),false);
        player.containerMenu = menu;
        var shield = Fittings.core("shield");
        menu.getSlot(RuneMenu.TARGET).set(shield.copy());
        menu.getSlot(RuneMenu.LAPIS).set(new ItemStack(Items.LAPIS_LAZULI, 5));
        test.assertTrue(!menu.getSlot(6).hasItem() && menu.request(53) < 0, "missing ledger allowed a quote");
        menu.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        var ids = new HashSet<String>();
        String stored = null;
        for (int i=0; i<3; i++) {
            var row = menu.getSlot(RuneMenu.choiceSlot(i)).getItem();
            var offer = row.get(DataComponents.STORED_ENCHANTMENTS);
            test.assertTrue(offer != null && offer.size() == 1, "missing offer " + i);
            var key = offer.keySet().iterator().next();
            test.assertTrue(key.is(EnchantmentTags.IN_ENCHANTING_TABLE) && ids.add(key.getRegisteredName())
                    && RuneMenu.ledgerOnly(row) != Enchanting.supported(shield,key)
                    && RuneMenu.shownGlyph(row) != 0, "ineligible or repeated offer " + i);
            if (i == 0) test.assertTrue(!RuneMenu.ledgerOnly(row), "lost direct option");
            if (i == 2) {
                test.assertTrue(RuneMenu.ledgerOnly(row), "shield expected a ledger-only option");
                stored = key.getRegisteredName()+"#"+offer.getLevel(key);
            }
        }
        menu.clicked(RuneMenu.choiceSlot(0),0,ClickType.PICKUP,player);
        menu.clicked(0,0,ClickType.PICKUP,player);
        int anchors=0;
        for (int i=0;i<5;i++) for (int j=0;j<5;j++)
            if (RuneMenu.mark(menu.getSlot(9*i+j).getItem())!=0) anchors++;
        test.assertTrue(anchors==1 && menu.getSlot(47).hasItem(),"missing or repeated anchor");
        menu.clicked(RuneMenu.choiceSlot(2),0,ClickType.PICKUP,player);
        int pay = menu.request(53);
        test.assertTrue(!menu.getSlot(47).hasItem() && !menu.clickMenuButton(player,menu.request(51))
                && player.experienceLevel == 8 && menu.getSlot(RuneMenu.LAPIS).getItem().getCount() == 5,
                "ledger-only offer applied or charged");
        test.assertTrue(menu.clickMenuButton(player,pay) && !menu.clickMenuButton(player,pay)
                && Ledger.read(menu.getSlot(RuneMenu.DICTIONARY).getItem()).getInt(stored) == 1
                && ItemStack.matches(menu.getSlot(RuneMenu.TARGET).getItem(),shield)
                && player.experienceLevel == 5 && menu.getSlot(RuneMenu.LAPIS).getItem().getCount() == 2,
                "incorrect charge, duplicate reward or shield mutation");
        player.closeContainer();
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void thrustWeaponsUseMeleeRunesAndDistinctMarks(GameTestHelper test) {
        var signs = new HashSet<Integer>();
        for (var id : WorkshopRules.DEFAULTS.runes().keySet()) {
            int mark = RuneMark.forId(id);
            test.assertTrue(mark > 0 && mark < 1<<25 && signs.add(mark), "invalid or repeated mark for "+id);
        }
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var sharp = registry.getHolderOrThrow(Enchantments.SHARPNESS);
        var sweep = registry.getHolderOrThrow(Enchantments.SWEEPING_EDGE);
        var mine = registry.getHolderOrThrow(Enchantments.EFFICIENCY);
        for (var kind : List.of("spear","dagger")) {
            var weapon = Equipment.create(kind,"iron");
            var parts = Equipment.parts(weapon);
            test.assertTrue(parts.size()==3, "missing " + kind);
            for (int i=0; i<2; i++) {
                var part = parts.get(i);
                test.assertTrue(!Enchanting.supported(part,sweep) && !Enchanting.supported(part,mine)
                        && Enchanting.put(part,sharp,1) == 1, "wrong target for " + kind + " part " + i);
            }
            var assembled = Equipment.withParts(weapon,parts);
            test.assertTrue(!assembled.isEmpty() && assembled.getTagEnchantments().getLevel(sharp) == 2,
                    "lost equal-level pair on " + kind);
            var other = Equipment.parts(Equipment.create("sword","iron")).get(1);
            test.assertTrue(Enchanting.put(other,sweep,1)==1, "ordinary sword grip cannot sweep");
            var tie = parts.get(2);
            test.assertTrue(Enchanting.put(tie,sweep,1)==1 && Enchanting.conflict(parts)!=null,
                    "shared binding bypassed the finished weapon check");
        }
        test.succeed();
    }
}
