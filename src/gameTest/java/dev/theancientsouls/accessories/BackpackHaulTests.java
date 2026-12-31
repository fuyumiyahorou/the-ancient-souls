package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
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
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.accessories.AccessoriesMenu.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BackpackHaulTests {
    private static ServerPlayer player(GameTestHelper test, GameType mode) {
        var p = new FakePlayer(test.getLevel(),new GameProfile(UUID.randomUUID(),"carrier"));
        p.setGameMode(mode);
        p.getInventory().clearContent();
        return p;
    }

    private static AccessoriesMenu page(ServerPlayer p, boolean storage) {
        var menu = new AccessoriesMenu(1,p.getInventory(),storage);
        p.containerMenu = menu;
        return menu;
    }

    private static void transfer(GameTestHelper test, ServerPlayer p, AccessoriesMenu menu, int slot) {
        int request = menu.request(slot,0);
        test.assertTrue(menu.clickMenuButton(p,request) && !menu.clickMenuButton(p,request),
                "missed transfer or accepted replay at " + slot);
    }

    // Across four bags: five stacks of blocks, three damaged tools and 27 stacks of items = 157.
    private static ItemStack cargo(int id) {
        var stack = switch (id) {
            case 0,9,18,22,31 -> new ItemStack(Items.COBBLESTONE,64);
            case 1,19,23 -> new ItemStack(Items.IRON_AXE);
            default -> new ItemStack(Items.IRON_INGOT,64);
        };
        if (stack.isDamageableItem()) stack.setDamageValue(id);
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag -> tag.putInt("lot",id));
        return stack;
    }

    private static int weight(ItemStack stack) {
        return stack.is(Items.COBBLESTONE) ? 8 : stack.is(Items.IRON_AXE) ? 3 : 4;
    }

    private static ItemStack full(ItemStack bag, int first) {
        var stacks = NonNullList.withSize(capacity(bag),ItemStack.EMPTY);
        for (int i=0; i<stacks.size(); i++) stacks.set(i,cargo(first+i));
        bag.set(DataComponents.CUSTOM_NAME,Component.literal("Depot " + first));
        bag.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(stacks));
        return bag;
    }

    private static void checkLoad(GameTestHelper test, ServerPlayer p, AccessoriesMenu menu, int raw, int cap,
                                  boolean lightened) {
        int effective = lightened ? (raw*4+4)/5 : raw;
        int penalty = p.isCreative() ? 0 : Math.clamp(effective-cap,0,30);
        var id = ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"pack_load");
        var modifier = p.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(id);
        test.assertTrue(menu.allowance()==cap && menu.rawMass()==raw && menu.mass()==effective
                && menu.lightened()==lightened && (penalty==0 ? modifier==null
                : modifier!=null && modifier.amount()==-penalty/100.0),
                "incorrect load or speed at " + raw + "/" + cap + " lightened=" + lightened);
    }

    private static void haul(GameTestHelper test, GameType mode) {
        var p = player(test,mode);
        test.assertTrue(p.isCreative()==(mode==GameType.CREATIVE),"wrong game mode");
        var inv = p.getInventory();
        var back = List.of(full(FRAME_PACK.toStack(),0),full(TRAVEL_PACK.toStack(),22));
        var belt = List.of(full(POUCH_BELT.toStack(),18),full(POUCH_BELT.toStack(),31));
        var neck = List.of(WIND_AMULET.toStack(),AETHER_AMULET.toStack());
        var rack = List.of(back.getFirst(),belt.getFirst(),neck.getFirst(),MINER_RING.toStack(),GUARD_RING.toStack());
        var original = encode(p,rack);
        replace(p,original);
        for (int i=0; i<36; i++) inv.setItem(i,new ItemStack(Items.STICK,64));
        inv.setItem(1,belt.getLast().copy());
        inv.setItem(9,back.getLast().copy());
        inv.setItem(10,neck.getLast().copy());

        // Each pair visits a different frame slot, with the smaller pack and both belts rotating too.
        for (int round=0; round<36; round++) {
            int step = round;
            test.runAfterDelay(step+1, () -> {
                int active = step%2, next = 1-active;
                int level = step < 21 ? step+1 : Integer.MAX_VALUE;
                int cap = 36 + 6*Math.min(step,20);
                PlayerState.setSkill(p,"gathering",level);
                refresh(p);
                var storage = page(p,true);
                int main = (step/2)%capacity(back.get(active)), waist = (step/2)%4;
                var a = contents(back.get(active)).getStackInSlot(main);
                var b = contents(belt.get(active)).getStackInSlot(waist);
                var before = saved(p);
                checkLoad(test,p,storage,157,cap,active==1);
                // A live slot may be clicked but cannot eject overflow into a full inventory.
                storage.clicked(PACK+main,0,ClickType.QUICK_MOVE,p);
                storage.clicked(BELT+waist,2,ClickType.CLONE,p);
                if (p.getAbilities().instabuild) {
                    test.assertTrue(ItemStack.matches(storage.getCarried(),b.copyWithCount(b.getMaxStackSize()))
                            && before.equals(saved(p)),"creative clone changed cargo or lost components");
                    storage.setCarried(ItemStack.EMPTY);
                }
                test.assertTrue(storage.quickMoveStack(p,PACK+main).isEmpty() && storage.getCarried().isEmpty()
                        && storage.isValidSlotIndex(PACK+main) && before.equals(saved(p)),
                        "full inventory changed live cargo");
                storage.clickMenuButton(p,storage.request(BELT+waist,0));
                test.assertTrue(storage.hint().equals("no_room") && before.equals(saved(p)),
                        "full inventory lost belt cargo at " + step);
                storage.clickMenuButton(p,storage.request(ITEMS,0));
                test.assertTrue(storage.hint().equals("filled") && before.equals(saved(p)),
                        "full bags accepted overflow at " + step);
                var spareA = inv.removeItemNoUpdate(0);
                var spareB = inv.removeItemNoUpdate(35);
                storage.broadcastChanges();
                transfer(test,p,storage,PACK+main);
                transfer(test,p,storage,BELT+waist);
                test.assertTrue(ItemStack.matches(inv.getItem(0),a) && ItemStack.matches(inv.getItem(35),b)
                        && storage.getSlot(PACK+main).getItem().isEmpty()
                        && storage.getSlot(BELT+waist).getItem().isEmpty(),"wrong cargo at " + step);
                checkLoad(test,p,storage,157-weight(a)-weight(b),cap,active==1);
                transfer(test,p,storage,ITEMS);
                transfer(test,p,storage,ITEMS+35);
                test.assertTrue(before.equals(saved(p)) && inv.getItem(0).isEmpty() && inv.getItem(35).isEmpty(),
                        "haul changed slots, components or count at " + step);
                inv.setItem(0,spareA);
                inv.setItem(35,spareB);
                int stale = storage.request(PACK+main,0);
                var wear = page(p,false);
                test.assertTrue(!storage.clickMenuButton(p,stale),"closed page took cargo");
                wear.clickMenuButton(p,wear.request(1,0));
                test.assertTrue(wear.hint().equals("no_room") && saved(p).equals(before),"removed belt without space");
                transfer(test,p,wear,ITEMS+9);
                transfer(test,p,wear,ITEMS+1);
                transfer(test,p,wear,ITEMS+10);
                checkLoad(test,p,wear,157,cap,next==1);
                var expected = List.of(back.get(next),belt.get(next),neck.get(next),rack.get(3),rack.get(4));
                test.assertTrue(saved(p).equals(encode(p,expected)) && ItemStack.matches(inv.getItem(9),back.get(active))
                        && ItemStack.matches(inv.getItem(1),belt.get(active))
                        && ItemStack.matches(inv.getItem(10),neck.get(active))
                        && inv.countItem(Items.STICK)==33*64 && inv.getFreeSlot()<0,
                        "full-inventory swap drifted at " + step);
                if (step==35) {
                    test.assertTrue(saved(p).equals(original),"round trip did not restore the original rack");
                    test.succeed();
                }
            });
        }
    }

    @GameTest(template="empty",batch="backpack_hauls")
    public static void survivalFullHauls(GameTestHelper test) { haul(test,GameType.SURVIVAL); }

    @GameTest(template="empty",batch="backpack_hauls")
    public static void creativeFullHauls(GameTestHelper test) { haul(test,GameType.CREATIVE); }

    @GameTest(template="empty",batch="backpack_hauls")
    public static void installedPartsCannotHideBags(GameTestHelper test) {
        var p = player(test,GameType.SURVIVAL);
        var axe = Equipment.create("axe","iron");
        var parts = Equipment.parts(axe);
        parts.get(1).set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(full(POUCH_BELT.toStack(),18))));
        var hidden = Equipment.withParts(axe,parts);
        var bow = new ItemStack(Items.CROSSBOW);
        bow.set(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.of(hidden));
        var loaded = TRAVEL_PACK.toStack();
        loaded.set(DataComponents.CONTAINER,ItemContainerContents.fromItems(List.of(hidden)));
        test.assertTrue(!hidden.isEmpty() && accepts(axe) && !accepts(hidden) && !accepts(bow)
                && !valid(loaded,0),"container bypassed the installed-part check");
        var inv = p.getInventory();
        inv.setItem(9,loaded.copy());
        var gear = page(p,false);
        gear.clickMenuButton(p,gear.request(ITEMS+9,0));
        test.assertTrue(saved(p).isEmpty() && ItemStack.matches(inv.getItem(9),loaded)
                && gear.hint().equals("invalid"),"prepacked nested storage equipped");
        // Legacy records remain readable, with withdrawal allowed and redeposit denied.
        replace(p,encode(p,List.of(loaded,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY,ItemStack.EMPTY)));
        var storage = page(p,true);
        transfer(test,p,storage,PACK);
        var empty = saved(p);
        storage.clickMenuButton(p,storage.request(ITEMS,0));
        test.assertTrue(storage.hint().equals("nested") && saved(p).equals(empty)
                && ItemStack.matches(inv.getItem(0),hidden),"legacy withdrawal lost or reinserted nested cargo");
        inv.setItem(1,axe.copy());
        storage.broadcastChanges();
        transfer(test,p,storage,ITEMS+1);
        transfer(test,p,storage,PACK);
        test.assertTrue(ItemStack.matches(inv.getItem(1),axe) && saved(p).equals(empty),
                "ordinary equipment parts changed during storage");
        test.succeed();
    }
}
