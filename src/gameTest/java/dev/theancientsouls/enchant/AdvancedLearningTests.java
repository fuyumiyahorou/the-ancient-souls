package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.realms.RealmRunes;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AdvancedLearningTests {
    private static final class Reader extends FakePlayer {
        int seed;
        Reader(GameTestHelper t) { this(t,new GameProfile(UUID.randomUUID(),"Reader")); }
        Reader(GameTestHelper t,GameProfile id) {
            super(t.getLevel(),id);
            setGameMode(GameType.SURVIVAL);
        }
        @Override public int getEnchantmentSeed() { return seed; }
        void login() { RealmRunes.login(new PlayerEvent.PlayerLoggedInEvent(this)); }
    }

    private static Holder<Enchantment> rune(GameTestHelper t,String id) {
        return t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(ResourceLocation.fromNamespaceAndPath(MOD_ID,id)).orElseThrow();
    }

    @GameTest(template="empty",batch="advanced_learning")
    public static void cursorPickupNotChestPreview(GameTestHelper t) {
        var owner=new Reader(t);
        owner.login();
        var table=new SimpleContainer(27);
        var book=Items.ENCHANTED_BOOK.getDefaultInstance();
        var key=rune(t,"advanced_efficiency");
        t.assertTrue(Enchanting.put(book,key,1)==1,"advanced book");
        table.setItem(0,book.copy());
        var chest=ChestMenu.threeRows(1,owner.getInventory(),table);
        owner.containerMenu=chest;
        RealmRunes.opened(new net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Open(owner,chest));
        t.assertTrue(!RealmRunes.knows(owner,key),"learned merely by opening a chest");
        chest.clicked(0,0,ClickType.PICKUP,owner);
        chest.broadcastChanges();
        chest.clicked(1,0,ClickType.PICKUP,owner);
        chest.broadcastChanges();
        t.assertTrue(RealmRunes.knows(owner,key) && RealmRunes.revision(owner)==1 && chest.getCarried().isEmpty()
                && table.getItem(0).isEmpty() && ItemStack.matches(table.getItem(1),book),"cursor transfer or duplicate");
        owner.closeContainer();
        t.succeed();
    }

    @GameTest(template="empty",batch="advanced_learning")
    public static void advancedLegacyOnce(GameTestHelper t) {
        var previous=new Reader(t);
        var data=PlayerState.permanent(previous);
        Milestone.ADVANCED.mark(previous);
        data.putLong("pinnacle_revision",19);
        data.putInt("realm_runes",5);
        previous.login();
        for (var id:List.of("sharpness","power","efficiency","protection","unbreaking"))
            t.assertTrue(RealmRunes.knows(previous,rune(t,"advanced_"+id)),"missing old eligibility "+id);
        var newRune=rune(t,"advanced_curse_slayer");
        t.assertTrue(!RealmRunes.knows(previous,newRune) && data.getLong("pinnacle_revision")==19
                && RealmRunes.revision(previous)==24 && RealmRunes.learned(previous)==5,"migration changed unrelated records");

        var gearOwner=new Reader(t);
        var blade=Equipment.parts(Equipment.create("sword","iron")).getFirst();
        var sharp=rune(t,"advanced_sharpness");
        blade.enchant(sharp,2);
        var sword=Equipment.assemble(blade,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
        sword.setDamageValue(sword.getMaxDamage()-1);
        var before=sword.copy();
        gearOwner.getInventory().setItem(2,sword);
        gearOwner.login();
        t.assertTrue(Equipment.broken(sword) && ItemStack.matches(before,sword)
                && RealmRunes.knows(gearOwner,sharp) && RealmRunes.revision(gearOwner)==1,"broken old blade lost");
        Milestone.ADVANCED.mark(gearOwner);
        var loaded=new Reader(t,gearOwner.getGameProfile());
        loaded.load(gearOwner.saveWithoutId(new CompoundTag()));
        loaded.login();
        t.assertTrue(RealmRunes.revision(loaded)==1 && !RealmRunes.knows(loaded,rune(t,"advanced_power")),
                "new milestone replayed legacy grant");
        t.succeed();
    }

    private static RuneMenu open(GameTestHelper t,Reader reader,BlockPos table) {
        reader.login();
        reader.setPos(table.south().getBottomCenter());
        reader.giveExperienceLevels(30);
        var menu=new RuneMenu(1,reader,table,false);
        reader.containerMenu=menu;
        menu.getSlot(RuneMenu.TARGET).set(new ItemStack(Items.BOOK));
        menu.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        menu.getSlot(RuneMenu.LAPIS).set(new ItemStack(Items.LAPIS_LAZULI,10));
        menu.broadcastChanges();
        t.assertTrue(menu.stillValid(reader),"shared table unavailable");
        return menu;
    }

    private static int find(GameTestHelper t,Reader reader,RuneMenu menu,Holder<Enchantment> wanted,boolean available) {
        for (int i=1;i<=160;i++) {
            reader.seed=i;
            menu.broadcastChanges();
            for (int slot=0;slot<3;slot++) {
                var runes=menu.getSlot(RuneMenu.choiceSlot(slot)).getItem().get(DataComponents.STORED_ENCHANTMENTS);
                var key=runes.keySet().iterator().next();
                t.assertTrue(RealmRunes.candidate(reader,key,8),"unlearned offer "+key);
                if (key.equals(wanted)) {
                    t.assertTrue(available,"locked advanced leaked");
                    return slot;
                }
            }
        }
        t.assertTrue(!available,"learned advanced absent "+wanted);
        return -1;
    }

    @GameTest(template="den_site",batch="advanced_learning")
    public static void threeReadersSameTable(GameTestHelper t) {
        var at=new BlockPos(7,2,7);
        t.setBlock(at,Blocks.ENCHANTING_TABLE);
        for (var shelf:List.of(at.east(2),at.west(2),at.south(2),at.north(2))) {
            t.setBlock(shelf,Blocks.BOOKSHELF);
            t.setBlock(shelf.above(),Blocks.BOOKSHELF);
        }
        var station=t.absolutePos(at);
        var a=new Reader(t);
        var b=new Reader(t);
        var c=new Reader(t);
        var ma=open(t,a,station);
        var mb=open(t,b,station);
        var mc=open(t,c,station);
        var advanced=rune(t,"advanced_sharpness");
        var peak=rune(t,"pinnacle_sharpness");
        var book=new ItemStack(Items.ENCHANTED_BOOK);
        t.assertTrue(Enchanting.put(book,advanced,1)==1,"book fixture");
        RealmRunes.observe(c,ma.getSlot(RuneMenu.DICTIONARY).getItem());
        find(t,c,mc,advanced,false);
        mc.getSlot(RuneMenu.TARGET).set(Equipment.parts(Equipment.create("sword","diamond")).getFirst());
        find(t,c,mc,advanced,false);
        a.getInventory().setItem(12,book);
        a.inventoryMenu.broadcastChanges();
        t.assertTrue(RealmRunes.knows(a,advanced) && !RealmRunes.knows(b,advanced)
                && !RealmRunes.knows(a,peak),"unrelated learning");
        for (var recipient:List.of(b,a,b)) {
            var giver=recipient==a ? b : a;
            recipient.getInventory().setItem(12,giver.getInventory().removeItemNoUpdate(12));
            giver.inventoryMenu.broadcastChanges();
            recipient.inventoryMenu.broadcastChanges();
        }
        for (var menu:List.of(ma,mb,mc))
            t.assertTrue(Ledger.read(menu.getSlot(RuneMenu.DICTIONARY).getItem()).isEmpty(),"gift copied stock");
        t.assertTrue(RealmRunes.revision(a)==1 && RealmRunes.revision(b)==1 && RealmRunes.revision(c)==0
                && b.getInventory().getItem(12)==book && a.getInventory().getItem(12).isEmpty(),"duplicate gift or shared credit");
        mb.getSlot(RuneMenu.TARGET).set(Equipment.parts(Equipment.create("sword","iron")).getFirst());
        int slotA=find(t,a,ma,advanced,true);
        int slotB=find(t,b,mb,advanced,true);
        ma.clicked(RuneMenu.choiceSlot(slotA),0,ClickType.PICKUP,a);
        mb.clicked(RuneMenu.choiceSlot(slotB),0,ClickType.PICKUP,b);
        int paymentA=ma.request(53);
        int paymentB=mb.request(53);
        t.assertTrue(!ma.clickMenuButton(b,paymentA) && !mb.clickMenuButton(b,paymentA)
                && ma.clickMenuButton(a,paymentA) && !ma.clickMenuButton(a,paymentA)
                && mb.clickMenuButton(b,paymentB),"cross-menu or repeated payment");
        t.assertTrue(a.experienceLevel==29-slotA && b.experienceLevel==29-slotB && c.experienceLevel==30
                && ma.getSlot(RuneMenu.LAPIS).getItem().getCount()==9-slotA
                && mb.getSlot(RuneMenu.LAPIS).getItem().getCount()==9-slotB
                && mc.getSlot(RuneMenu.LAPIS).getItem().getCount()==10,"shared payment");
        ma.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        a.closeContainer();
        b.closeContainer();
        c.closeContainer();
        var reloaded=new Reader(t,a.getGameProfile());
        reloaded.load(a.saveWithoutId(new CompoundTag()));
        var reborn=new Reader(t,a.getGameProfile());
        reborn.restoreFrom(reloaded,false);
        reborn.login();
        t.assertTrue(RealmRunes.candidate(reborn,advanced,8) && !RealmRunes.candidate(reborn,advanced,7)
                && !RealmRunes.candidate(reborn,peak,15) && !RealmRunes.candidate(c,advanced,15),
                "lost personal eligibility on death or inventory reset");
        t.succeed();
    }

    @GameTest(template="empty",batch="advanced_learning")
    public static void expeditionSupply(GameTestHelper t) {
        var world=t.getLevel();
        var params=new LootParams.Builder(world).withParameter(LootContextParams.ORIGIN,
                t.absolutePos(new BlockPos(2,1,2)).getCenter()).create(LootContextParamSets.CHEST);
        for (var name:List.of("dungeon_supplies","sunken_city","sky_crossing")) {
            var registry=world.getServer().reloadableRegistries();
            var table=registry.getLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                    ResourceLocation.fromNamespaceAndPath(MOD_ID,"chests/"+name+"_advanced")));
            var seen=new HashSet<String>();
            int empty=0,dual=0;
            for (int seed=1;seed<=384;seed++) {
                int books=0,ordinary=0;
                for (var item:table.getRandomItems(params,seed)) {
                    if (!item.is(Items.ENCHANTED_BOOK)) { if (!item.isEmpty()) ordinary++; continue; }
                    var entries=item.get(DataComponents.STORED_ENCHANTMENTS);
                    var key=entries.keySet().iterator().next();
                    t.assertTrue(entries.size()==1 && entries.getLevel(key)==1 && RuneTiers.ADVANCED.equals(RuneTiers.tier(key)),
                            "unexpected book "+key);
                    seen.add(key.getRegisteredName());
                    books++;
                }
                t.assertTrue(ordinary>0 && books<=(name.equals("sky_crossing")?2:1),"removed normal rewards or overpaid "+name);
                if (books==0) empty++;
                if (books==2) dual++;
            }
            t.assertTrue(seen.size()==12 && empty>0 && (!name.equals("sky_crossing") || dual>0),
                    "incomplete expedition pool "+name+" "+seen+" double="+dual);
        }
        t.succeed();
    }
}
