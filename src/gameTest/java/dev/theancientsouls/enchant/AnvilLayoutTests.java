package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import java.util.Map;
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
public class AnvilLayoutTests {
    @GameTest(template="empty",batch="anvil_puzzle")
    public static void fragmentedGridRepackedOnlyOnPaidTake(GameTestHelper t) {
        var at = new BlockPos(2,1,2);
        t.setBlock(at.below(),Blocks.STONE);
        t.setBlock(at,Blocks.ANVIL);
        var world = t.getLevel();
        var player = new FakePlayer(world,new GameProfile(UUID.randomUUID(),"runesmith"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(t.absolutePos(at.south()).getBottomCenter());
        var menu = new AnvilMenu(1,player.getInventory(),ContainerLevelAccess.create(world,t.absolutePos(at)));
        player.containerMenu = menu;
        var access = (BookPlan.Access)menu;
        var registry = world.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var fire = registry.getHolderOrThrow(Enchantments.FIRE_ASPECT);
        var knock = registry.getHolderOrThrow(Enchantments.KNOCKBACK);
        var wear = registry.getHolderOrThrow(Enchantments.UNBREAKING);
        var part = Equipment.parts(Equipment.create("sword","iron")).getFirst();
        part.enchant(knock,1);
        part.enchant(wear,2);
        // Two vertical lines through the center leave no free square.
        t.assertTrue(EnchantmentGrid.save(part,Map.of(knock,1057 << 1,wear,1057 << 2)),"invalid lines");
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        var runes = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        runes.set(fire,2);
        EnchantmentHelper.setEnchantments(book,runes.toImmutable());
        menu.getSlot(0).set(part.copy());
        menu.getSlot(1).set(book.copy());
        menu.createResult();
        var plan = access.ancient$book();
        int fee = 4 * fire.value().getAnvilCost();
        t.assertTrue(plan.repacked() && menu.getCost()==fee && menu.getSlot(2).hasItem(),"missing repacked quote");
        int quote = access.ancient$version();
        var preview = menu.getSlot(2).getItem().copy();
        t.assertTrue(!menu.clickMenuButton(player,BookPlan.request(quote,1,0,0))
                && ItemStack.matches(preview,menu.getSlot(2).getItem()),"accepted overlapping old piece");
        // Move the old knockback line from the bottom edge to the right edge.
        var board = EnchantmentGrid.layout(preview,preview.getTagEnchantments());
        t.assertTrue(menu.clickMenuButton(player,BookPlan.request(quote,1,1,3))
                && !menu.clickMenuButton(player,BookPlan.request(quote,1,0,15)),"old piece move or replay");
        player.giveExperienceLevels(fee-1);
        menu.clicked(2,0,ClickType.PICKUP,player);
        t.assertTrue(menu.getCarried().isEmpty() && player.experienceLevel==fee-1
                && ItemStack.matches(part,menu.getSlot(0).getItem()) && ItemStack.matches(book,menu.getSlot(1).getItem()),
                "preview or underpayment mutated inputs");
        player.giveExperienceLevels(1);
        menu.clicked(2,0,ClickType.PICKUP,player);
        var result = menu.getCarried();
        t.assertTrue(player.experienceLevel==0 && !menu.getSlot(0).hasItem() && !menu.getSlot(1).hasItem()
                && result.getTagEnchantments().getLevel(fire)==2 && result.getTagEnchantments().getLevel(knock)==1
                && result.getTagEnchantments().getLevel(wear)==2
                && Map.of(fire,board.get(fire),knock,1057 << 3,wear,1057 << 2)
                        .equals(EnchantmentGrid.layout(result,result.getTagEnchantments())),
                "paid output lost layout or changed levels");
        player.closeContainer();
        t.succeed();
    }
}
