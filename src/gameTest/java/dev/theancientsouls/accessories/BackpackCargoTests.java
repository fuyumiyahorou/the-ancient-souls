package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.SeededContainerLoot;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.ITEMS;
import static dev.theancientsouls.accessories.AccessoriesMenu.PACK;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BackpackCargoTests {
    private static ServerPlayer player(GameTestHelper test) {
        var p = new FakePlayer(test.getLevel(),new GameProfile(UUID.randomUUID(),"porter"));
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        return p;
    }

    private static AccessoriesMenu menu(ServerPlayer p, boolean storage) {
        var menu = new AccessoriesMenu(1,p.getInventory(),storage);
        p.containerMenu = menu;
        menu.broadcastChanges();
        return menu;
    }

    private static ItemStack loaded(ItemStack bag, int slots, int last) {
        var cargo = NonNullList.withSize(slots,ItemStack.EMPTY);
        for (int i=0; i<slots; i++) cargo.set(i,new ItemStack(Items.COBBLESTONE,i == slots-1 ? last : 64));
        bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(cargo));
        return bag;
    }

    private static double slowdown(ServerPlayer p) {
        var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"pack_load");
        var modifier = p.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(id);
        return modifier == null ? 0 : modifier.amount();
    }

    @GameTest(template="empty",batch="backpack_cargo")
    public static void carriedLoadSurvivesTransitions(GameTestHelper test) {
        var p = player(test);
        var pack = loaded(FRAME_PACK.toStack(),5,64);
        p.getInventory().setItem(9,pack);
        login(new PlayerEvent.PlayerLoggedInEvent(p));
        test.assertTrue(slowdown(p) == -.04,"login ignored the unequipped pack");
        p.inventoryMenu.setCarried(p.getInventory().removeItemNoUpdate(9));
        refresh(p);
        test.assertTrue(slowdown(p) == -.04,"cursor bypassed load");
        var grid = p.inventoryMenu.getCraftSlots();
        grid.setItem(2,p.inventoryMenu.getCarried());
        p.inventoryMenu.setCarried(loaded(POUCH_BELT.toStack(),1,64));
        dimension(new PlayerEvent.PlayerChangedDimensionEvent(p,Level.NETHER,Level.OVERWORLD));
        test.assertTrue(slowdown(p) == -.12,"crafting grid and cursor must each count once");
        grid.setItem(2,ItemStack.EMPTY);
        respawn(new PlayerEvent.PlayerRespawnEvent(p,false));
        test.assertTrue(slowdown(p) == 0,"respawn retained a stale load modifier");
        test.succeed();
    }

    @GameTest(template="empty",batch="backpack_cargo")
    public static void nestedCargoAndLegacyWithdrawal(GameTestHelper test) {
        var p = player(test);
        var bow = new ItemStack(Items.CROSSBOW);
        bow.set(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.of(new ItemStack(Items.ARROW)));
        test.assertTrue(accepts(bow),"ordinary loaded crossbow blocked");
        var hidden = bow.copy();
        hidden.set(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.of(loaded(TRAVEL_PACK.toStack(),1,64)));
        var loot = new ItemStack(Items.CHEST);
        loot.set(DataComponents.CONTAINER_LOOT,new SeededContainerLoot(BuiltInLootTables.IGLOO_CHEST,12L));
        test.assertTrue(!accepts(loot) && !accepts(hidden),"container escaped the deposit filter");
        var food = new ItemStack(Items.APPLE);
        for (var remainder : List.of(Items.BOWL, FRAME_PACK.get())) {
            food.set(DataComponents.FOOD, new net.minecraft.world.food.FoodProperties.Builder()
                    .nutrition(2).usingConvertsTo(remainder).build());
            test.assertTrue(accepts(food) == (remainder == Items.BOWL), "unchecked food remainder");
        }
        var bag = FRAME_PACK.toStack();
        bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(ItemStack.EMPTY,hidden)));
        test.assertTrue(!valid(bag,0),"prepacking bypassed the deposit filter");
        var rack = NonNullList.withSize(SIZE,ItemStack.EMPTY);
        rack.set(0,bag);
        replace(p,encode(p,rack));
        var storage = menu(p,true);
        storage.clickMenuButton(p,storage.request(PACK+1,0));
        test.assertTrue(ItemStack.matches(hidden,p.getInventory().getItem(0))
                && contents(equipped(p,0)).getSlots()==0,"old cargo locked or altered on withdrawal");
        storage.clickMenuButton(p,storage.request(ITEMS,0));
        test.assertTrue(ItemStack.matches(hidden,p.getInventory().getItem(0))
                && contents(equipped(p,0)).getSlots()==0,"withdrawing made nested cargo admissible");
        test.succeed();
    }

    @GameTest(template="empty",batch="backpack_cargo")
    public static void repeatedFullInventoryPackExchange(GameTestHelper test) {
        var p = player(test);
        var inv = p.getInventory();
        var frame = loaded(FRAME_PACK.toStack(),5,64);
        frame.set(DataComponents.CUSTOM_NAME,Component.literal("Stone camp"));
        var travel = TRAVEL_PACK.toStack();
        var sparse = NonNullList.withSize(9,ItemStack.EMPTY);
        sparse.set(8,new ItemStack(Items.DIAMOND,17));
        travel.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(sparse));
        var rack = NonNullList.withSize(SIZE,ItemStack.EMPTY);
        rack.set(0,frame);
        replace(p,encode(p,rack));
        for (int i=0;i<36;i++) inv.setItem(i,i==9 ? travel.copy() : new ItemStack(Items.STICK,64));
        var gear = menu(p,false);
        for (int i=0;i<64;i++) {
            int button = gear.request(ITEMS+9,0);
            test.assertTrue(gear.clickMenuButton(p,button) && !gear.clickMenuButton(p,button),"swap replay at "+i);
            test.assertTrue(ItemStack.matches(equipped(p,0),i%2==0 ? travel : frame)
                    && ItemStack.matches(inv.getItem(9),i%2==0 ? frame : travel)
                    && gear.rawMass()==42 && slowdown(p)==-.06,"cargo or load changed at "+i);
        }
        test.assertTrue(inv.countItem(Items.STICK)==35*64,"displaced unrelated stacks");
        test.succeed();
    }

    @GameTest(template="empty",batch="backpack_cargo")
    public static void partialDepositAcrossBothPacks(GameTestHelper test) {
        var p = player(test);
        var inv = p.getInventory();
        var rack = NonNullList.withSize(SIZE,ItemStack.EMPTY);
        rack.set(0,loaded(TRAVEL_PACK.toStack(),9,63));
        rack.set(1,loaded(POUCH_BELT.toStack(),4,62));
        replace(p,encode(p,rack));
        for (int i=0;i<36;i++) inv.setItem(i,new ItemStack(Items.STICK,64));
        inv.setItem(9,new ItemStack(Items.COBBLESTONE,10));
        var storage = menu(p,true);
        storage.clickMenuButton(p,storage.request(ITEMS+9,0));
        test.assertTrue(inv.getItem(9).getCount()==7 && contents(equipped(p,0)).getStackInSlot(8).getCount()==64
                && contents(equipped(p,1)).getStackInSlot(3).getCount()==64,"partial overflow not conserved");
        var full = saved(p);
        storage.clickMenuButton(p,storage.request(PACK+8,1));
        test.assertTrue(inv.getItem(9).getCount()==8 && contents(equipped(p,0)).getStackInSlot(8).getCount()==63,
                "single-item retrieval from full packs");
        storage.clickMenuButton(p,storage.request(ITEMS+9,0));
        test.assertTrue(saved(p).equals(full) && inv.getItem(9).getCount()==7,"round trip changed inventory");
        test.succeed();
    }
}
