package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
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
public final class RuneTransferTests {
    private static final String BATCH = "rune_transfers";
    private static final BlockPos AT = new BlockPos(2,1,2);

    private static final class User extends FakePlayer {
        User(GameTestHelper t) { super(t.getLevel(),new GameProfile(UUID.randomUUID(),"tas-transfer")); }
        void seed(int value) { enchantmentSeed = value; }
    }

    private static User player(GameTestHelper t) {
        var p = new User(t);
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(AT.south()).getBottomCenter());
        p.getInventory().clearContent();
        p.getInventory().selected = 0;
        p.giveExperienceLevels(80);
        return p;
    }

    private static ItemStack blade() {
        return Equipment.parts(Equipment.create("sword","gold")).getFirst();
    }

    private static Holder<Enchantment> custom(GameTestHelper t) {
        return t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(ResourceLocation.fromNamespaceAndPath("compat_test","sharpness")).orElseThrow();
    }

    private static ItemStack book(Holder<Enchantment> custom, Holder<Enchantment> vanilla) {
        var book = new ItemStack(Items.ENCHANTED_BOOK);
        var entries = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        entries.set(custom,2);
        entries.set(vanilla,3);
        EnchantmentHelper.setEnchantments(book,entries.toImmutable());
        return book;
    }

    private static AnvilMenu anvil(GameTestHelper t, FakePlayer p, ItemStack part, ItemStack book) {
        t.setBlock(AT.below(),Blocks.STONE);
        t.setBlock(AT,Blocks.ANVIL);
        var menu = new AnvilMenu(1,p.getInventory(),ContainerLevelAccess.create(t.getLevel(),t.absolutePos(AT)));
        p.containerMenu = menu;
        menu.getSlot(0).set(part);
        menu.getSlot(1).set(book);
        menu.createResult();
        return menu;
    }

    private static RuneMenu open(GameTestHelper t, FakePlayer p, boolean grind) {
        var menu = new RuneMenu(2,p,t.absolutePos(AT),grind);
        p.containerMenu = menu;
        t.assertTrue(menu.stillValid(p),"invalid workstation fixture");
        return menu;
    }

    private static void select(RuneMenu menu, FakePlayer p, int index) {
        menu.clicked(RuneMenu.choiceSlot(index),0,ClickType.PICKUP,p);
    }

    private static ItemStack target(RuneMenu menu) { return menu.getSlot(RuneMenu.TARGET).getItem(); }
    private static ItemStack dictionary(RuneMenu menu) { return menu.getSlot(RuneMenu.DICTIONARY).getItem(); }
    private static int lapis(RuneMenu menu) { return menu.getSlot(RuneMenu.LAPIS).getItem().getCount(); }

    private static void load(RuneMenu menu, ItemStack part, int lapis) {
        menu.getSlot(RuneMenu.TARGET).set(part);
        menu.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        if (lapis > 0) menu.getSlot(RuneMenu.LAPIS).set(new ItemStack(Items.LAPIS_LAZULI,lapis));
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void moveBothPiecesThenRecoverTheLocalLevel(GameTestHelper t) {
        var p = player(t);
        var edge = custom(t);
        var line = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.UNBREAKING);
        var input = blade();
        input.setDamageValue(7);
        var menu = anvil(t,p,input,book(edge,line));
        var plan = (BookPlan.Access)menu;
        int fee = 4 * edge.value().getAnvilCost() + 9 * line.value().getAnvilCost();
        int revision = plan.ancient$version();
        t.assertTrue(menu.getCost()==fee && plan.ancient$book().additions().equals(List.of(edge,line)),
                "unexpected mixed-book ordering or price");
        int stale = BookPlan.request(revision,1,1,5);
        t.assertTrue(menu.clickMenuButton(p,BookPlan.request(revision,0,1,18))
                && !menu.clickMenuButton(p,stale),"first move or delayed second move");
        revision = plan.ancient$version();
        t.assertTrue(!menu.clickMenuButton(p,BookPlan.request(revision,1,0,17))
                && !menu.clickMenuButton(p,BookPlan.request(revision,0,4,5))
                && menu.clickMenuButton(p,BookPlan.request(revision,1,1,5)), "overlap, aliased request or second move");
        var expected = Map.of(edge,35 << 18,line,1057 << 5);
        var output = menu.getSlot(2).getItem();
        t.assertTrue(expected.equals(EnchantmentGrid.layout(output,output.getEnchantments()))
                && !input.isEnchanted() && p.experienceLevel==80,"editing the second piece moved the first or charged early");
        menu.clicked(2,0,ClickType.PICKUP,p);
        var forged = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        t.assertTrue(!menu.getSlot(0).hasItem() && !menu.getSlot(1).hasItem() && !menu.getSlot(2).hasItem()
                && p.experienceLevel==80-fee && forged.getEnchantments().size()==2,"mixed book did not settle once");
        p.closeContainer();

        var guard = Equipment.guard("gold");
        t.assertTrue(Enchanting.put(guard,edge,2)==2,"guard rejected a supported pack enchantment");
        var sword = EquipmentTemplate.SWORD.assemble(List.of(forged,new ItemStack(Items.STICK),guard,new ItemStack(Items.STRING)));
        var access = p.registryAccess();
        var loaded = ItemStack.parse(access,sword.save(access)).orElseThrow();
        var parts = Equipment.parts(loaded);
        var local = parts.getFirst();
        t.assertTrue(loaded.getEnchantments().getLevel(edge)==3 && local.getEnchantments().getLevel(edge)==2
                && expected.equals(EnchantmentGrid.layout(local,local.getEnchantments())), "carry altered a component");
        t.setBlock(AT,Blocks.GRINDSTONE);
        var grind = open(t,p,true);
        load(grind,local,0);
        select(grind,p,0);
        int confirm = grind.request(53);
        t.assertTrue(grind.clickMenuButton(p,confirm) && !grind.clickMenuButton(p,confirm)
                && p.experienceLevel==80-fee-2 && Ledger.read(dictionary(grind)).getInt("compat_test:sharpness#2")==1
                && Ledger.read(dictionary(grind)).size()==1,"recovered assembled rank or duplicated fee");
        var left = grind.getSlot(RuneMenu.TARGET).remove(1);
        var ledger = grind.getSlot(RuneMenu.DICTIONARY).remove(1);
        p.closeContainer();
        t.assertTrue(left.getDamageValue()==7 && left.getEnchantments().getLevel(line)==3
                && Map.of(line,1057 << 5).equals(EnchantmentGrid.layout(left,left.getEnchantments())),
                "grind moved a different piece or reset damage");
        parts.set(0,left);
        t.assertTrue(Equipment.withParts(loaded,parts).getEnchantments().getLevel(edge)==2,
                "remaining guard lost its independent enchantment");
        p.setItemInHand(InteractionHand.MAIN_HAND,ledger);
        p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.BOOK));
        var pages = new Ledger(3,p.getInventory());
        p.containerMenu = pages;
        int withdraw = pages.request(0);
        t.assertTrue(pages.clickMenuButton(p,withdraw) && !pages.clickMenuButton(p,withdraw)
                && Ledger.read(ledger).isEmpty() && p.getOffhandItem().isEmpty(), "ledger settlement");
        var extracted = p.getInventory().getItem(1);
        var stored = EnchantmentHelper.getEnchantmentsForCrafting(extracted);
        t.assertTrue(stored.size()==1 && stored.getLevel(edge)==2 && EnchantmentGrid.piece(edge)==EnchantmentGrid.Piece.ELBOW,
                "recovery confused equal paths across namespaces or registered the wrong level");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectedBookReturnsBothInputsExactlyOnce(GameTestHelper t) {
        var p = player(t);
        var incompatible = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SILK_TOUCH);
        var mixed = book(custom(t),incompatible);
        var original = blade();
        var m = anvil(t,p,original.copy(),mixed.copy());
        m.clicked(2,0,ClickType.QUICK_MOVE,p);
        t.assertTrue(!m.getSlot(2).hasItem() && m.getCarried().isEmpty()
                && ItemStack.matches(m.getSlot(0).getItem(),original) && ItemStack.matches(m.getSlot(1).getItem(),mixed),
                "an incompatible second entry consumed the valid first one");
        p.closeContainer();
        m.removed(p);
        t.assertTrue(!m.getSlot(0).hasItem() && !m.getSlot(1).hasItem() && p.experienceLevel==80
                && p.getInventory().countItem(Items.ENCHANTED_BOOK)==1 && p.getInventory().countItem(original.getItem())==1
                && p.getInventory().items.stream().anyMatch(item -> ItemStack.matches(item,mixed))
                && p.getInventory().items.stream().anyMatch(item -> ItemStack.matches(item,original)),
                "closing an unsuccessful anvil did not return exactly the original two stacks");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void selectionAndOwnershipBindRecovery(GameTestHelper t) {
        t.setBlock(AT,Blocks.GRINDSTONE);
        var a = player(t);
        var b = player(t);
        var edge = custom(t);
        var vanilla = a.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        var part = blade();
        t.assertTrue(Enchanting.put(part,edge,2)==2 && Enchanting.put(part,vanilla,3)==3,"two namespaces setup");
        var first = open(t,a,true);
        var second = open(t,b,true);
        load(first,part.copy(),0);
        load(second,part.copy(),0);
        select(first,a,0);
        select(second,b,1);
        int old = first.request(53);
        t.assertTrue(!first.stillValid(b) && !second.clickMenuButton(b,old), "other player accepted a foreign quote");
        select(first,a,1);
        t.assertTrue(!first.clickMenuButton(a,old),"late confirmation recycled a different selection");
        first.clicked(53,0,ClickType.PICKUP,a);
        int latest = first.request(53);
        first.setCarried(new ItemStack(Items.DIRT));
        t.assertTrue(!first.clickMenuButton(a,latest),"occupied cursor allowed payment");
        first.removed(a);
        first.removed(a);
        t.assertTrue(!first.stillValid(a) && !first.clickMenuButton(a,latest) && a.getInventory().countItem(Items.DIRT)==1
                && a.getInventory().countItem(part.getItem())==1 && a.getInventory().countItem(Enchanting.LEDGER.get())==1
                && first.stationInputs().isEmpty(),
                "closed menu consumed a part or duplicated the cursor");
        var reopened = open(t,a,true);
        for (int slot=54; slot<RuneMenu.TARGET; slot++) {
            var item = reopened.getSlot(slot).getItem();
            if (item.is(part.getItem()) || item.is(Enchanting.LEDGER.get()))
                reopened.clicked(slot,0,ClickType.QUICK_MOVE,a);
        }
        select(reopened,a,0);
        t.assertTrue(reopened.request(53)>=0 && !reopened.clickMenuButton(a,latest) && ItemStack.matches(part,target(reopened))
                && Ledger.read(dictionary(reopened)).isEmpty() && a.experienceLevel==80, "reused container replayed a payment");
        t.assertTrue(second.clickMenuButton(b,second.request(53)) && b.experienceLevel==77
                && Ledger.read(dictionary(second)).getInt("minecraft:sharpness#3")==1
                && target(second).getEnchantments().getLevel(edge)==2 && a.experienceLevel==80,
                "same station or same enchantment path crossed players");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void rejectedRecoveryPreservesPartLedgerAndFee(GameTestHelper t) {
        t.setBlock(AT,Blocks.GRINDSTONE);
        var p = player(t);
        var part = blade();
        t.assertTrue(Enchanting.put(part,custom(t),2)==2,"pack rune setup");
        var before = part.copy();
        var menu = open(t,p,true);
        load(menu,part,0);
        var ledger = dictionary(menu);
        select(menu,p,0);
        int request = menu.request(53);
        menu.getSlot(RuneMenu.DICTIONARY).set(ledger.copy());
        t.assertTrue(!menu.clickMenuButton(p,request) && Ledger.read(dictionary(menu)).isEmpty(),
                "equal replacement ledger was credited");
        menu.getSlot(RuneMenu.DICTIONARY).set(ledger);
        select(menu,p,0);
        request = menu.request(53);
        Ledger.add(ledger,custom(t),1);
        t.assertTrue(!menu.clickMenuButton(p,request), "modified ledger accepted a stale payment");
        var full = new CompoundTag();
        full.putInt("compat_test:sharpness#2",Integer.MAX_VALUE);
        CustomData.update(DataComponents.CUSTOM_DATA,ledger,tag -> tag.put(TheAncientSouls.MOD_ID+":runes",full));
        menu.broadcastChanges();
        select(menu,p,0);
        t.assertTrue(menu.getSlot(47).hasItem() && !menu.clickMenuButton(p,menu.request(53)) && Ledger.read(ledger).equals(full),
                "overflow altered stock");
        menu.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        select(menu,p,0);
        p.giveExperienceLevels(-79);
        t.assertTrue(!menu.clickMenuButton(p,menu.request(53)) && p.experienceLevel==1,"underpaid recovery");
        p.giveExperienceLevels(79);
        PlayerState.setSkill(p,"enchanting",11);
        t.assertTrue(!menu.clickMenuButton(p,menu.request(53)) && p.experienceLevel==80
                && ItemStack.matches(before,target(menu)) && Ledger.read(dictionary(menu)).isEmpty(),
                "changed discount accepted a stale fee or failed recovery mutated inputs");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void onlyOneOfApplyStoreAndFreeRearrangementCanSettle(GameTestHelper t) {
        t.setBlock(AT,Blocks.ENCHANTING_TABLE);
        var p = player(t);
        var table = open(t,p,false);
        load(table,blade(),8);
        select(table,p,1);
        var offer = table.getContainer().getItem(RuneMenu.choiceSlot(1)).get(DataComponents.STORED_ENCHANTMENTS);
        var key = offer.keySet().iterator().next();
        int oldStore = table.request(53);
        table.clicked(0,0,ClickType.PICKUP,p);
        int store = table.request(53);
        int apply = table.request(51);
        t.assertTrue(!table.clickMenuButton(p,oldStore) && table.clickMenuButton(p,apply)
                && !table.clickMenuButton(p,store) && !table.clickMenuButton(p,apply),
                "old offer, second reward or valid placement");
        var part = target(table);
        var first = EnchantmentGrid.layout(part,part.getEnchantments()).get(key);
        t.assertTrue(part.getEnchantments().getLevel(key)==offer.getLevel(key) && p.experienceLevel==78
                && lapis(table)==6 && Ledger.read(dictionary(table)).isEmpty(),
                "two outcomes or incorrect payment");
        int stale = table.request(49);
        int bit = Integer.numberOfTrailingZeros(first);
        table.clicked(bit%5+9*(bit/5),0,ClickType.PICKUP,p);
        table.clicked(10,0,ClickType.PICKUP,p);
        int save = table.request(49);
        t.assertTrue(!table.clickMenuButton(p,stale) && table.clickMenuButton(p,save)
                && !table.clickMenuButton(p,save),"stale or duplicate free layout save");
        var arranged = target(table);
        t.assertTrue(Map.of(key,first << 6).equals(EnchantmentGrid.layout(arranged,arranged.getEnchantments()))
                && p.experienceLevel==78 && lapis(table)==6,
                "free arrangement changed price or did not move exactly one cell each way");
        var unchanged = arranged.copy();
        select(table,p,2);
        var rune = table.getContainer().getItem(RuneMenu.choiceSlot(2)).get(DataComponents.STORED_ENCHANTMENTS);
        var name = rune.keySet().iterator().next();
        int paid = table.request(53);
        t.assertTrue(table.clickMenuButton(p,paid) && !table.clickMenuButton(p,paid)
                && Ledger.read(dictionary(table)).getInt(name.getRegisteredName()+"#"+rune.getLevel(name))==1
                && ItemStack.matches(unchanged,target(table)) && p.experienceLevel==75
                && lapis(table)==3, "storing a candidate moved the existing piece");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void onePlainBookBecomesOneRealEnchantedBook(GameTestHelper t) {
        t.setBlock(AT,Blocks.ENCHANTING_TABLE);
        var p = player(t);
        var books = new ItemStack(Items.BOOK,3);
        books.set(DataComponents.CUSTOM_NAME,Component.literal("Folio"));
        p.getInventory().setItem(9,books);
        p.getInventory().setItem(10,Enchanting.LEDGER.toStack());
        p.getInventory().setItem(11,new ItemStack(Items.LAPIS_LAZULI,5));
        var m = open(t,p,false);
        for (int slot=54; slot<=56; slot++) m.clicked(slot,0,ClickType.QUICK_MOVE,p);
        t.assertTrue(target(m).is(Items.BOOK) && target(m).getCount()==1 && books.getCount()==2
                && dictionary(m).is(Enchanting.LEDGER.get()) && lapis(m)==5,"bad shift-click routing");
        select(m,p,2);
        var choice = m.getSlot(RuneMenu.choiceSlot(2)).getItem().get(DataComponents.STORED_ENCHANTMENTS);
        var preview = m.getSlot(47).getItem().copy();
        t.assertTrue(preview.is(Items.ENCHANTED_BOOK) && choice!=null && choice.size()==1
                && choice.equals(preview.get(DataComponents.STORED_ENCHANTMENTS))
                && !m.getSlot(42).hasItem() && !m.getSlot(0).hasItem(),"ordinary books need no puzzle");
        int apply = m.request(51), store = m.request(53);
        m.clicked(47,0,ClickType.PICKUP,p);
        m.clicked(47,0,ClickType.QUICK_MOVE,p);
        t.assertTrue(m.getCarried().isEmpty() && p.getInventory().countItem(Items.ENCHANTED_BOOK)==0
                && m.clickMenuButton(p,apply) && !m.clickMenuButton(p,apply) && !m.clickMenuButton(p,store)
                && ItemStack.matches(preview,target(m)) && preview.getHoverName().equals(books.getHoverName())
                && Ledger.read(dictionary(m)).isEmpty() && lapis(m)==2 && p.experienceLevel==77,
                "preview was extractable, lost the book, or charged more than once");
        select(m,p,0);
        t.assertTrue(!m.getSlot(RuneMenu.TARGET).mayPlace(target(m)) && !m.getSlot(47).hasItem()
                && m.request(51)==-1 && m.request(53)==-1 && !m.clickMenuButton(p,51)
                && !m.clickMenuButton(p,53) && ItemStack.matches(preview,target(m)),
                "finished book incorrectly became a new table input");
        m.clicked(RuneMenu.TARGET,0,ClickType.QUICK_MOVE,p);
        t.assertTrue(target(m).isEmpty() && p.getInventory().items.stream().anyMatch(s -> ItemStack.matches(s,preview)),
                "could not take the actual enchanted book");
        p.closeContainer();
        m.removed(p);
        t.assertTrue(!m.clickMenuButton(p,apply) && m.stationInputs().isEmpty()
                && p.getInventory().countItem(Items.BOOK)==2 && p.getInventory().countItem(Items.ENCHANTED_BOOK)==1
                && p.getInventory().countItem(Enchanting.LEDGER.get())==1
                && p.getInventory().countItem(Items.LAPIS_LAZULI)==2 && p.experienceLevel==77,"book close conservation");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void closingReturnsUnclaimedEnchantedBookOnce(GameTestHelper t) {
        t.setBlock(AT,Blocks.ENCHANTING_TABLE);
        var p = player(t);
        var m = open(t,p,false);
        load(m,new ItemStack(Items.BOOK),2);
        select(m,p,1);
        var offer = m.getSlot(RuneMenu.choiceSlot(1)).getItem().get(DataComponents.STORED_ENCHANTMENTS);
        int apply=m.request(51);
        t.assertTrue(m.clickMenuButton(p,apply) && target(m).is(Items.ENCHANTED_BOOK)
                && offer!=null && offer.size()==1 && offer.equals(EnchantmentHelper.getEnchantmentsForCrafting(target(m)))
                && lapis(m)==0 && p.experienceLevel==78, "plain book did not receive the selected rune");
        p.closeContainer();
        m.removed(p);
        var inventory = p.getInventory();
        t.assertTrue(!m.clickMenuButton(p,apply) && m.stationInputs().isEmpty()
                && inventory.countItem(Items.ENCHANTED_BOOK)==1 && inventory.countItem(Items.BOOK)==0
                && inventory.countItem(Enchanting.LEDGER.get())==1 && inventory.countItem(Items.LAPIS_LAZULI)==0
                && p.experienceLevel==78, "unclaimed result duplicated, lost, or refunded");
        var claimed = inventory.items.stream().filter(s -> s.is(Items.ENCHANTED_BOOK)).findFirst().orElseThrow();
        var registry = p.registryAccess();
        var restored = ItemStack.parse(registry,claimed.save(registry)).orElseThrow();
        t.assertTrue(offer.equals(EnchantmentHelper.getEnchantmentsForCrafting(restored))
                && !restored.isEnchanted(), "stored book rune became a direct enchantment on reload");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void dictionaryRemovalInvalidatesBothBookActions(GameTestHelper t) {
        t.setBlock(AT,Blocks.ENCHANTING_TABLE);
        var p = player(t);
        var m = open(t,p,false);
        load(m,new ItemStack(Items.BOOK),3);
        select(m,p,0);
        int apply = m.request(51), store = m.request(53);
        t.assertTrue(m.getSlot(47).hasItem() && apply>=0 && store>=0,"missing initial quote");
        m.clicked(RuneMenu.DICTIONARY,40,ClickType.SWAP,p);
        select(m,p,1);
        t.assertTrue(dictionary(m).isEmpty() && p.getOffhandItem().is(Enchanting.LEDGER.get())
                && !m.getSlot(RuneMenu.choiceSlot(0)).hasItem() && !m.getSlot(47).hasItem()
                && m.request(51)==-1 && m.request(53)==-1 && !m.clickMenuButton(p,apply)
                && !m.clickMenuButton(p,store) && !m.clickMenuButton(p,53),"missing dictionary still authorized payment");
        m.clicked(RuneMenu.DICTIONARY,40,ClickType.SWAP,p);
        select(m,p,0);
        int current = m.request(53);
        t.assertTrue(!m.clickMenuButton(p,apply) && !m.clickMenuButton(p,store)
                && m.clickMenuButton(p,current) && !m.clickMenuButton(p,current)
                && Ledger.read(dictionary(m)).size()==1 && target(m).is(Items.BOOK)
                && p.experienceLevel==79 && lapis(m)==2,"restored dictionary replayed a quote or consumed a book");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void conflictBlocksPlacementButCanBeFiledOnce(GameTestHelper t) {
        t.setBlock(AT,Blocks.ENCHANTING_TABLE);
        var p = player(t);
        var m = open(t,p,false);
        var head = Equipment.parts(Equipment.create("pickaxe","gold")).getFirst();
        var registry = p.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var silk = registry.getHolderOrThrow(Enchantments.SILK_TOUCH);
        var fortune = registry.getHolderOrThrow(Enchantments.FORTUNE);
        load(m,head,6);
        int index = -1;
        // The sorted pickaxe pool is efficiency, fortune, silk touch, unbreaking.
        // Adjacent small Java Random seeds all swap silk into the unseen fourth slot.
        // These seeds span all four first swaps while still using real server offers.
        for (int seed : new int[]{77113,4096,16384,1}) {
            p.seed(seed);
            m.broadcastChanges();
            for (int i=0; i<3; i++) {
                var choice = m.getSlot(RuneMenu.choiceSlot(i)).getItem();
                if (choice.getOrDefault(DataComponents.STORED_ENCHANTMENTS,ItemEnchantments.EMPTY).getLevel(silk)>0)
                    index=i;
            }
            if (index>=0) break;
        }
        t.assertTrue(index>=0, "missing silk fixture");
        // Check this specific roll and placement on the clean head before adding the conflict.
        select(m,p,index);
        m.clicked(27,0,ClickType.PICKUP,p);
        var valid = m.getSlot(47).getItem();
        t.assertTrue(valid.getEnchantments().getLevel(silk)==1
                && Map.of(silk,EnchantmentGrid.previewMask("square") << 15)
                    .equals(EnchantmentGrid.layout(valid,valid.getEnchantments())), "control placement did not fit");
        int clean = m.request(51);
        t.assertTrue(Enchanting.put(head,fortune,1)==1, "missing fortune fixture");
        var before = head.copy();
        m.broadcastChanges();
        t.assertTrue(!m.clickMenuButton(p,clean) && !m.getSlot(47).hasItem(), "clean-head quote survived fortune");
        select(m,p,index);
        var choice = m.getSlot(RuneMenu.choiceSlot(index)).getItem().get(DataComponents.STORED_ENCHANTMENTS);
        t.assertTrue(choice!=null && choice.getLevel(silk)==1, "conflicting offer disappeared");
        // Fortune occupies the first two rows. The silk square fits the last two rows.
        m.clicked(27,0,ClickType.PICKUP,p);
        int apply=m.request(51), store=m.request(53);
        t.assertTrue(!m.getSlot(47).hasItem()
                && m.getSlot(51).getItem().is(Items.BARRIER) && !m.clickMenuButton(p,apply)
                && !m.clickMenuButton(p,apply) && ItemStack.matches(before,target(m)) && p.experienceLevel==80
                && lapis(m)==6 && Ledger.read(dictionary(m)).isEmpty(),"incompatible placement settled");
        int fee=index+1;
        t.assertTrue(m.clickMenuButton(p,store) && !m.clickMenuButton(p,store) && !m.clickMenuButton(p,apply)
                && Ledger.read(dictionary(m)).size()==1 && Ledger.read(dictionary(m)).getInt("minecraft:silk_touch#1")==1
                && ItemStack.matches(before,target(m)) && p.experienceLevel==80-fee && lapis(m)==6-fee,
                "conflict filing moved the head or credited the wrong amount");
        p.closeContainer();
        m.removed(p);
        t.assertTrue(p.getInventory().countItem(before.getItem())==1
                && p.getInventory().items.stream().anyMatch(s -> ItemStack.matches(before,s))
                && p.getInventory().countItem(Enchanting.LEDGER.get())==1
                && p.getInventory().items.stream().anyMatch(s -> s.is(Enchanting.LEDGER.get())
                    && Ledger.read(s).getInt("minecraft:silk_touch#1")==1)
                && p.getInventory().countItem(Items.LAPIS_LAZULI)==6-fee, "conflict close conservation");
        t.succeed();
    }
}
