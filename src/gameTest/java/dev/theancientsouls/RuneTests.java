package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.enchant.Ledger;
import dev.theancientsouls.enchant.RuneMenu;
import dev.theancientsouls.equipment.Equipment;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class RuneTests {
    private static ServerPlayer survivor(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var profile = new GameProfile(UUID.randomUUID(), "tas-" + UUID.randomUUID().toString().substring(0,8));
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var p = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, p, cookie);
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(new BlockPos(2,1,2)).getCenter());
        p.getInventory().clearContent();
        return p;
    }

    @GameTest(template = "empty")
    public static void mixedRuneBook(GameTestHelper test) {
        var p = survivor(test);
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var sharp = registry.getHolderOrThrow(Enchantments.SHARPNESS);
        var durability = registry.getHolderOrThrow(Enchantments.UNBREAKING);
        var blade = Equipment.parts(Equipment.create("sword","iron")).getFirst();
        blade.enchant(sharp,6);
        test.assertTrue(EnchantmentGrid.save(blade,Map.of(sharp,39)), "save sharpness");
        var runes = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        runes.set(sharp,3);
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.REPAIR_COST,63);
        EnchantmentHelper.setEnchantments(book,runes.toImmutable());
        var anvil = new AnvilMenu(1,p.getInventory());
        anvil.getSlot(0).set(blade);
        anvil.getSlot(1).set(book);
        anvil.createResult();
        test.assertTrue(!anvil.getSlot(2).hasItem(), "weaker book should not charge");
        runes.set(durability,2);
        var mixed = book.copy();
        EnchantmentHelper.setEnchantments(mixed,runes.toImmutable());
        anvil.getSlot(1).set(mixed);
        anvil.createResult();
        var out = anvil.getSlot(2).getItem();
        test.assertTrue(out.getEnchantments().getLevel(sharp)==6 && out.getEnchantments().getLevel(durability)==2,
                "weaker rune rejected a useful upgrade");
        test.assertTrue(EnchantmentGrid.layout(out,out.getEnchantments()).get(sharp)==39
                && anvil.getCost()==4*durability.value().getAnvilCost(), "moved saved piece or charged history");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void staleLedgerClick(GameTestHelper test) {
        var p = survivor(test);
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var runes = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        runes.set(registry.getHolderOrThrow(Enchantments.SHARPNESS),3);
        runes.set(registry.getHolderOrThrow(Enchantments.UNBREAKING),2);
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        EnchantmentHelper.setEnchantments(book,runes.toImmutable());
        p.setItemInHand(InteractionHand.MAIN_HAND,Enchanting.LEDGER.toStack());
        p.setItemInHand(InteractionHand.OFF_HAND,book);
        Ledger.use(new PlayerInteractEvent.RightClickItem(p,InteractionHand.MAIN_HAND));
        var menu = p.containerMenu;
        p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.BOOK,2));
        int action = ((Ledger)menu).request(0);
        test.assertTrue(menu.clickMenuButton(p,action) && !menu.clickMenuButton(p,action)
                && p.getOffhandItem().getCount()==1 && menu.getSlot(0).hasItem(), "stale click took a different rune");
        p.closeContainer();
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void runeShelfPayment(GameTestHelper test) {
        var p = survivor(test);
        var relative = new BlockPos(2,1,2);
        test.setBlock(relative,Blocks.ENCHANTING_TABLE);
        var pos = test.absolutePos(relative);
        var hit = new BlockHitResult(pos.getCenter(),Direction.UP,pos,false);
        var blade = Equipment.parts(Equipment.create("sword","iron")).getFirst();
        p.setItemInHand(InteractionHand.MAIN_HAND,blade);
        p.setItemInHand(InteractionHand.OFF_HAND,Enchanting.LEDGER.toStack());
        p.giveExperienceLevels(3);
        Enchanting.interact(new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,pos,hit));
        var menu = (RuneMenu)p.containerMenu;
        test.assertTrue(menu.stationInputs().isEmpty() && menu.request(53)==-1
                && p.getMainHandItem()==blade && p.getOffhandItem().is(Enchanting.LEDGER.get()),
                "opening took items from either hand");
        menu.clicked(81+p.getInventory().selected,0,ClickType.QUICK_MOVE,p);
        test.assertTrue(menu.getSlot(RuneMenu.TARGET).hasItem() && menu.request(53)==-1
                && !menu.getSlot(6).hasItem(), "offhand ledger bypassed the dictionary slot");
        menu.clicked(RuneMenu.DICTIONARY,40,ClickType.SWAP,p);
        var ledger = menu.getSlot(RuneMenu.DICTIONARY).getItem();
        test.assertTrue(ledger.is(Enchanting.LEDGER.get()) && p.getOffhandItem().isEmpty(), "dictionary swap");
        menu.clicked(6,0,ClickType.PICKUP,p);
        int request = menu.request(53);
        test.assertTrue(request>=0 && !menu.clickMenuButton(p,request) && p.experienceLevel==3
                && !ledger.has(DataComponents.CUSTOM_DATA),"missing lapis charged");
        p.getInventory().setItem(2,new ItemStack(Items.LAPIS_LAZULI,3));
        test.assertTrue(!menu.clickMenuButton(p,request) && p.getInventory().countItem(Items.LAPIS_LAZULI)==3
                && p.experienceLevel==3, "paid out of the inventory without a lapis slot");
        menu.clicked(83,0,ClickType.QUICK_MOVE,p);
        var lapis = menu.getSlot(RuneMenu.LAPIS);
        test.assertTrue(lapis.getItem().getCount()==3 && p.getInventory().countItem(Items.LAPIS_LAZULI)==0
                && !menu.clickMenuButton(p,request), "old request survived new slot contents");
        menu.clicked(6,0,ClickType.PICKUP,p);
        request = menu.request(53);
        test.setBlock(relative.offset(2,0,0),Blocks.BOOKSHELF);
        test.assertTrue(!menu.clickMenuButton(p,request) && menu.request(53)!=request
                && p.experienceLevel==3 && lapis.getItem().getCount()==3, "stale shelf offer paid");
        menu.clicked(6,0,ClickType.PICKUP,p);
        int powered = menu.request(53);
        test.setBlock(relative.offset(1,0,0),Blocks.STONE);
        test.assertTrue(!menu.clickMenuButton(p,powered) && !menu.clickMenuButton(p,request)
                && p.experienceLevel==3 && lapis.getItem().getCount()==3,"restored power resurrected an old quote");
        menu.clicked(6,0,ClickType.PICKUP,p);
        int current = menu.request(53);
        test.assertTrue(menu.clickMenuButton(p,current) && !menu.clickMenuButton(p,current), "invalid repeat settlement");
        test.assertTrue(p.experienceLevel==2 && lapis.getItem().getCount()==2
                && ledger.has(DataComponents.CUSTOM_DATA) && !menu.getSlot(RuneMenu.TARGET).getItem().isEnchanted(),
                "blocked shelf or repeated payment");
        p.closeContainer();
        test.assertTrue(p.getInventory().countItem(Items.LAPIS_LAZULI)==2
                && p.getInventory().countItem(Enchanting.LEDGER.get())==1, "closing did not return remaining supplies");
        test.succeed();
    }
}
