package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.realms.RealmRunes;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RealmRunesTests {
    private static final class Reader extends FakePlayer {
        int seed;
        Reader(GameTestHelper test) { this(test,new GameProfile(UUID.randomUUID(),"rune-reader")); }
        Reader(GameTestHelper test, GameProfile profile) {
            super(test.getLevel(),profile);
            setGameMode(GameType.SURVIVAL);
        }
        @Override public int getEnchantmentSeed() { return seed; }
    }

    private static Holder<Enchantment> rune(ItemStack book) {
        return book.get(DataComponents.STORED_ENCHANTMENTS).keySet().iterator().next();
    }

    @GameTest(template="empty", batch="realm_runes")
    public static void physicalTransferRelogAndDeath(GameTestHelper test) {
        var owner = new Reader(test);
        var friend = new Reader(test);
        var book = RealmRunes.book(test.getLevel(),1);
        owner.getInventory().setItem(0,book);
        RealmRunes.login(new PlayerEvent.PlayerLoggedInEvent(owner));
        RealmRunes.login(new PlayerEvent.PlayerLoggedInEvent(friend));
        test.assertTrue(RealmRunes.learned(owner)==1 && RealmRunes.learned(friend)==0 && book.getCount()==1,
            "login consumed a book or shared the unlock");
        friend.getInventory().setItem(0,owner.getInventory().removeItemNoUpdate(0));
        friend.inventoryMenu.broadcastChanges();
        test.assertTrue(RealmRunes.learned(friend)==1 && RealmRunes.learned(owner)==1 && friend.getMainHandItem()==book,
            "transfer failed to teach both owners permanently");
        var reloaded = new Reader(test,owner.getGameProfile());
        reloaded.load(owner.saveWithoutId(new CompoundTag()));
        test.assertTrue(RealmRunes.learned(reloaded)==1 && reloaded.getInventory().isEmpty(),"offline save lost rune");
        var respawned = new Reader(test,owner.getGameProfile());
        respawned.restoreFrom(reloaded,false);
        test.assertTrue(RealmRunes.learned(respawned)==1,"unlock lost on death");
        test.succeed();
    }

    @GameTest(template="empty", batch="realm_runes")
    public static void borrowedLedgerRequiresRealBook(GameTestHelper test) {
        var p = new Reader(test);
        var ledger = Enchanting.LEDGER.toStack();
        var key = rune(RealmRunes.book(test.getLevel(),3));
        test.assertTrue(Ledger.add(ledger,key,1),"ledger refused realm rune");
        p.setItemInHand(InteractionHand.MAIN_HAND,ledger);
        var menu = new Ledger(1,p.getInventory());
        p.containerMenu = menu;
        test.assertTrue(!menu.clickMenuButton(p,menu.request(0)) && RealmRunes.learned(p)==0,"ledger preview taught rune");
        p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.BOOK));
        test.assertTrue(menu.clickMenuButton(p,menu.request(0)) && RealmRunes.learned(p)==4
            && rune(p.getInventory().getItem(1)).equals(key),"paid withdrawal failed to teach rune");
        p.closeContainer();
        test.succeed();
    }

    @GameTest(template="empty", batch="realm_runes")
    public static void personalOffersRejectStaleRolls(GameTestHelper test) {
        var p = new Reader(test);
        var at = new BlockPos(2,1,2);
        test.setBlock(at,Blocks.ENCHANTING_TABLE);
        p.setPos(test.absolutePos(at.south()).getBottomCenter());
        p.giveExperienceLevels(30);
        var menu = new RuneMenu(1,p,test.absolutePos(at),false);
        p.containerMenu = menu;
        menu.getSlot(RuneMenu.TARGET).set(new ItemStack(Items.BOOK));
        menu.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        menu.getSlot(RuneMenu.LAPIS).set(new ItemStack(Items.LAPIS_LAZULI,10));
        var gifted = RealmRunes.book(test.getLevel(),2);
        for (int i=0; i<12; i++) {
            p.seed = i;
            menu.broadcastChanges();
            for (int j=0; j<3; j++) test.assertTrue(rune(menu.getSlot(RuneMenu.choiceSlot(j)).getItem())
                .is(EnchantmentTags.IN_ENCHANTING_TABLE),"unlearned rune on reroll");
        }
        menu.clicked(RuneMenu.choiceSlot(0),0,ClickType.PICKUP,p);
        int stale = menu.request(53);
        p.getInventory().setItem(0,gifted);
        RealmRunes.observe(p,gifted);
        test.assertTrue(stale>=0 && !menu.clickMenuButton(p,stale) && p.experienceLevel==30,
            "pre-unlock quote remained payable");
        boolean available = false;
        for (int i=0; i<160 && !available; i++) {
            p.seed = i;
            menu.broadcastChanges();
            for (int j=0; j<3; j++) {
                var offered = rune(menu.getSlot(RuneMenu.choiceSlot(j)).getItem());
                if (offered.equals(rune(gifted))) available = true;
                else test.assertTrue(offered.is(EnchantmentTags.IN_ENCHANTING_TABLE),"another realm leaked into pool");
            }
        }
        test.assertTrue(available,"learned rune never offered");
        p.closeContainer();
        test.succeed();
    }

    @GameTest(template="empty", batch="realm_runes")
    public static void exclusiveShapesAndLootIsolation(GameTestHelper test) {
        var shapes = List.of(EnchantmentGrid.Piece.FORK,EnchantmentGrid.Piece.HOOK,EnchantmentGrid.Piece.CROSS);
        var first = rune(RealmRunes.book(test.getLevel(),1));
        for (int i=1; i<=3; i++) {
            var book = RealmRunes.book(test.getLevel(),i);
            var key = rune(book);
            for (var tag : List.of(EnchantmentTags.IN_ENCHANTING_TABLE,EnchantmentTags.TRADEABLE,
                EnchantmentTags.ON_RANDOM_LOOT,EnchantmentTags.ON_TRADED_EQUIPMENT,EnchantmentTags.ON_MOB_SPAWN_EQUIPMENT))
                test.assertTrue(!key.is(tag),"realm rune in random vanilla acquisition pool " + tag);
            var part = i==3 ? Fittings.core("bow") : Equipment.parts(Equipment.create("sword","iron")).getFirst();
            test.assertTrue(Enchanting.cap(key)==1 && EnchantmentGrid.piece(key)==shapes.get(i-1)
                && Enchanting.put(part,key,1)==1 && EnchantmentGrid.layout(part,part.getTagEnchantments()).containsKey(key)
                && Enchanting.put(part,key,1)==0,"wrong shape, level, or rejected part " + i);
            if (i!=1) test.assertTrue(!Enchantment.areCompatible(first,key),"realm exclusivity lost");
            if (i==2) test.assertTrue(Enchanting.put(part,first,1)==0,"incompatible melee runes stacked");
        }
        test.succeed();
    }
}
