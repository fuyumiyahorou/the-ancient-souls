package dev.theancientsouls.enchant;

import dev.theancientsouls.equipment.Equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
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
public class BookPlanTests {
    private static final String BATCH = "anvil_puzzle";
    private static final BlockPos AT = new BlockPos(2, 1, 2);

    private record Bench(FakePlayer player, AnvilMenu menu) {
        int revision() { return ((BookPlan.Access)menu).ancient$version(); }
        boolean place(int piece,int turns,int cell) {
            return menu.clickMenuButton(player,BookPlan.request(revision(),piece,turns,cell));
        }
        void inputs(ItemStack part, ItemStack book) {
            menu.getSlot(0).set(part);
            menu.getSlot(1).set(book);
            menu.createResult();
        }

        ItemStack slot(int index) {
            return menu.getSlot(index).getItem();
        }

        void take(ClickType click) {
            menu.clicked(AnvilMenu.RESULT_SLOT, 0, click, player);
        }
    }

    private static Bench open(GameTestHelper test) {
        test.setBlock(AT.below(), Blocks.STONE);
        test.setBlock(AT, Blocks.ANVIL);
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "artisan"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(test.absolutePos(AT.south()).getBottomCenter());
        player.getInventory().clearContent();
        var menu = new AnvilMenu(1, player.getInventory(), ContainerLevelAccess.create(level, test.absolutePos(AT)));
        player.containerMenu = menu;
        test.assertTrue(menu.stillValid(player) && player.experienceLevel == 0 && !player.hasInfiniteMaterials(),
                "survival player must be in range of an actual anvil");
        return new Bench(player, menu);
    }

    private static Holder<Enchantment> key(GameTestHelper t, ResourceKey<Enchantment> name) {
        return t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(name);
    }

    private static ItemStack book(Holder<Enchantment> key,int level) {
        var item = new ItemStack(Items.ENCHANTED_BOOK);
        var stored = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        stored.set(key,level);
        EnchantmentHelper.setEnchantments(item,stored.toImmutable());
        return item;
    }

    private static ItemStack blade() { return Equipment.parts(Equipment.create("sword","iron")).getFirst(); }

    @GameTest(template="empty", batch=BATCH)
    public static void rejectPreviousAnvilAfterContainerIdReuse(GameTestHelper t) {
        var first = open(t);
        var sharp = key(t, Enchantments.SHARPNESS);
        first.inputs(blade(), book(sharp, 2));
        int oldMove = BookPlan.request(first.revision(), 0, 1, 2);
        var player = first.player();
        player.closeContainer();
        var menu = new AnvilMenu(first.menu().containerId, player.getInventory(),
                ContainerLevelAccess.create(t.getLevel(), t.absolutePos(AT)));
        player.containerMenu = menu;
        var second = new Bench(player, menu);
        second.inputs(blade(), book(sharp, 2));
        var before = second.slot(2).copy();
        t.assertTrue(!before.isEmpty() && !menu.clickMenuButton(player, oldMove)
                && ItemStack.matches(before, second.slot(2)), "stale anvil quote survived container id reuse");
        t.assertTrue(second.place(0,1,2), "fresh anvil quote rejected");
        player.closeContainer();
        t.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void rotateMoveRejectStaleAndTake(GameTestHelper t) {
        var b=open(t);
        var sharp=key(t,Enchantments.SHARPNESS);
        var item=blade();
        item.set(DataComponents.REPAIR_COST,63);
        b.inputs(item,book(sharp,2));
        int cost=b.menu.getCost();
        var before=b.slot(2).copy();
        int old=b.revision();
        t.assertTrue(cost==4 && !before.isEmpty() && !b.place(0,1,18) && !b.place(1,0,0),"off-board or unknown piece");
        t.assertTrue(b.place(0,1,2) && b.revision()!=old && !b.menu.clickMenuButton(b.player,BookPlan.request(old,0,0,0)),
                "valid move or stale edit");
        t.assertTrue(!ItemStack.matches(before,b.slot(2)) && !item.isEnchanted()
                && EnchantmentGrid.layout(b.slot(2),b.slot(2).getEnchantments()).get(sharp)==8460,"wrong anchor");
        b.player.giveExperienceLevels(3);
        b.take(ClickType.QUICK_MOVE);
        t.assertTrue(b.player.experienceLevel==3 && b.slot(1).getCount()==1 && b.slot(0).getCount()==1,"underpayment");
        b.player.giveExperienceLevels(1);
        b.take(ClickType.PICKUP);
        var output=b.menu.getCarried();
        t.assertTrue(b.player.experienceLevel==0 && b.slot(1).isEmpty() && b.slot(0).isEmpty()
                && output.getEnchantments().getLevel(sharp)==2 && !output.has(DataComponents.REPAIR_COST)
                && EnchantmentGrid.layout(output,output.getEnchantments()).get(sharp)==8460,"saved layout or payment");
        t.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void originalLayoutAndOverlap(GameTestHelper t) {
        var b=open(t);
        var fire=key(t,Enchantments.FIRE_ASPECT);
        var sharp=key(t,Enchantments.SHARPNESS);
        var item=blade();
        item.enchant(fire,1);
        t.assertTrue(EnchantmentGrid.save(item,Map.of(fire,99)),"setup");
        b.inputs(item,book(sharp,1));
        var before=b.slot(2).copy();
        t.assertTrue(!before.isEmpty() && !b.place(0,0,0) && ItemStack.matches(before,b.slot(2)),"overlap");
        int version=b.revision();
        b.slot(1).set(DataComponents.CUSTOM_NAME,Component.literal("replacement"));
        b.player.giveExperienceLevels(100);
        t.assertTrue(!b.place(0,1,2) && b.menu.quickMoveStack(b.player,2).isEmpty()
                && b.player.experienceLevel==100 && !b.slot(0).isEmpty(),"edited input used");
        b.menu.createResult();
        t.assertTrue(b.revision()!=version && !b.menu.clickMenuButton(b.player,BookPlan.request(version,0,1,2)),"old quote replayed");
        b.slot(2).set(DataComponents.CUSTOM_NAME,Component.literal("edited output"));
        t.assertTrue(!b.menu.getSlot(2).mayPickup(b.player),"stale output");
        t.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void legacyFilledGridUpgradesWithoutMoving(GameTestHelper t) {
        var b=open(t);
        var sharp=key(t,Enchantments.SHARPNESS);
        var item=blade();
        var layout=Map.of(sharp,39,key(t,Enchantments.UNBREAKING),458752,key(t,Enchantments.KNOCKBACK),8456,
                key(t,Enchantments.VANISHING_CURSE),4288,key(t,Enchantments.SWEEPING_EDGE),35840);
        layout.forEach((k,mask)->item.enchant(k,k.equals(sharp)?5:1));
        // Sweeping Edge in old saves had a three-cell elbow. Keep it in place.
        CustomData.update(DataComponents.CUSTOM_DATA,item,tag->{
            var grid=new net.minecraft.nbt.CompoundTag();
            layout.forEach((k,mask)->grid.putInt(k.getRegisteredName(),mask));
            tag.put("the_ancient_souls:enchantment_grid",grid);
        });
        t.assertTrue(layout.equals(EnchantmentGrid.layout(item,item.getEnchantments())),"legacy grid");
        b.inputs(item,book(key(t,Enchantments.FIRE_ASPECT),1));
        t.assertTrue(!b.menu.getSlot(2).hasItem() && !b.place(0,1,0),"accepted new piece in full grid");
        b.inputs(item,book(sharp,5));
        t.assertTrue(b.menu.getCost()==36 && b.slot(2).getEnchantments().getLevel(sharp)==6 && !b.place(0,1,0)
                && layout.equals(EnchantmentGrid.layout(b.slot(2),b.slot(2).getEnchantments()))
                && item.getEnchantments().getLevel(sharp)==5,"existing rune moved on upgrade");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void mixedBookFailureIsAtomic(GameTestHelper t) {
        var b=open(t);
        var item=blade();
        var clear=item.copy();
        var sharp=key(t,Enchantments.SHARPNESS);
        var bad=book(sharp,2);
        var values=new ItemEnchantments.Mutable(EnchantmentHelper.getEnchantmentsForCrafting(bad));
        values.set(key(t,Enchantments.SILK_TOUCH),1);
        EnchantmentHelper.setEnchantments(bad,values.toImmutable());
        b.inputs(item,bad);
        b.player.giveExperienceLevels(150);
        b.take(ClickType.QUICK_MOVE);
        t.assertTrue(ItemStack.matches(clear,b.slot(0)) && b.slot(2).isEmpty() && b.player.experienceLevel==150
                && EnchantmentHelper.getEnchantmentsForCrafting(b.slot(1)).size()==2,"partial mixed book consumed");
        b.inputs(item,book(sharp,11));
        t.assertTrue(b.slot(2).isEmpty(),"part bypassed cap");
        b.inputs(book(sharp,10),book(sharp,10));
        t.assertTrue(EnchantmentHelper.getEnchantmentsForCrafting(b.slot(2)).getLevel(sharp)==11
                && b.menu.getCost()==121 && b.menu.getSlot(2).mayPickup(b.player),"book capped like a component");
        t.succeed();
    }
}
