package dev.theancientsouls.enchant;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.realms.RealmRunes;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.expedition.ExpeditionOres;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class TierAcquisitionTests {
    private TierAcquisitionTests() {}
    private static final List<String> FAMILIES=List.of("sharpness","power","efficiency","protection","unbreaking");
    private static final String BATCH="tier_supply";
    private static Holder<Enchantment> key(GameTestHelper t,String family,int tier) {
        var id=tier==0 ? ResourceLocation.withDefaultNamespace(family) :
                ResourceLocation.fromNamespaceAndPath(MOD_ID,(tier==1 ? "advanced_" : "pinnacle_")+family);
        return t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(id).orElseThrow();
    }
    private static final class Reader extends FakePlayer {
        int seed;
        Reader(GameTestHelper t) { this(t,new GameProfile(UUID.randomUUID(),"PinnacleBooks")); }
        Reader(GameTestHelper t, GameProfile profile) {
            super(t.getLevel(),profile);
            setGameMode(GameType.SURVIVAL);
        }
        @Override public int getEnchantmentSeed() { return seed; }
    }

    private static ItemStack craft(GameTestHelper t, Reader reader, Item... input) {
        var pos=new BlockPos(2,1,2);
        t.setBlock(pos,Blocks.CRAFTING_TABLE);
        var station=t.absolutePos(pos);
        reader.setPos(station.south().getBottomCenter());
        var menu=new CraftingMenu(1,reader.getInventory(),ContainerLevelAccess.create(t.getLevel(),station));
        reader.containerMenu=menu;
        for (int i=0;i<9;i++) if (i!=1) menu.getSlot(i+1).set(new ItemStack(input[i]));
        t.assertTrue(menu.getSlot(0).getItem().isEmpty(),"missing ingredient accepted");
        long revision=RealmRunes.revision(reader);
        menu.getSlot(2).set(new ItemStack(input[1]));
        if (input[0]==ExpeditionOres.RIME_GEM.get()) {
            menu.getSlot(1).set(new ItemStack(Items.LAPIS_LAZULI));
            t.assertTrue(menu.getSlot(0).getItem().isEmpty() && RealmRunes.revision(reader)==revision,
                    "legacy recipe bypassed expedition material");
            menu.getSlot(1).set(new ItemStack(input[0]));
        }
        var preview=menu.getSlot(0).getItem().copy();
        t.assertTrue(!preview.isEmpty() && RealmRunes.revision(reader)==revision,"missing recipe or preview taught book");
        menu.clicked(0,0,ClickType.PICKUP,reader);
        var result=menu.getCarried();
        t.assertTrue(ItemStack.matches(preview,result) && result.getCount()==1,"wrong paid output");
        for (int i=0;i<10;i++) t.assertTrue(!menu.getSlot(i).hasItem(),"ingredient left in "+i);
        menu.setCarried(ItemStack.EMPTY);
        reader.closeContainer();
        return result;
    }

    @GameTest(template="empty",batch=BATCH)
    public static void noBossCraftTransferAndDeath(GameTestHelper t) {
        var owner=new Reader(t);
        var friend=new Reader(t);
        RealmRunes.login(new PlayerEvent.PlayerLoggedInEvent(friend));
        var symbols=List.of(Items.FLINT,Items.FEATHER,Items.REDSTONE,Items.IRON_INGOT,Items.OBSIDIAN);
        var a=Items.AMETHYST_SHARD;
        var g=Items.GOLD_BLOCK;
        var e=Items.EMERALD;
        var l=Items.LAPIS_LAZULI;
        for (int i=0;i<5;i++) {
            var crystal=craft(t,owner,a,g,a,e,Items.GHAST_TEAR,e,a,g,a);
            t.assertTrue(crystal.is(Potential.CRYSTAL.get()),"renewable crystal recipe");
            var s=symbols.get(i);
            var book=craft(t,owner,ExpeditionOres.RIME_GEM.get(),crystal.getItem(),l,s,Items.BOOK,s,l,s,l);
            var key=key(t,FAMILIES.get(i),2);
            var runes=EnchantmentHelper.getEnchantmentsForCrafting(book);
            t.assertTrue(book.is(Items.ENCHANTED_BOOK) && runes.size()==1 && runes.getLevel(key)==1
                    && RealmRunes.knows(owner,key) && RealmRunes.revision(owner)==i+1 && !RealmRunes.knows(friend,key),
                    "crafted book identity or private learning "+key);
            friend.getInventory().setItem(i,book);
            friend.inventoryMenu.broadcastChanges();
            RealmRunes.observe(friend,book);
            t.assertTrue(RealmRunes.knows(friend,key) && RealmRunes.revision(friend)==i+1
                    && friend.getInventory().getItem(i)==book,"gift transfer or duplicate learning "+key);
        }
        var loaded=new Reader(t,friend.getGameProfile());
        loaded.load(friend.saveWithoutId(new CompoundTag()));
        var next=new Reader(t,friend.getGameProfile());
        next.restoreFrom(loaded,false);
        for (var family:FAMILIES)
            t.assertTrue(RealmRunes.knows(next,key(t,family,2)),"death or relog lost "+family);
        t.assertTrue(RealmRunes.learned(next)==0 && RealmRunes.revision(next)==5,"legacy bits polluted");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void seededCrystalChestSupply(GameTestHelper t) {
        var world=t.getLevel();
        var context=new LootParams.Builder(world).withParameter(LootContextParams.ORIGIN,
                t.absolutePos(new BlockPos(2,1,2)).getCenter()).create(LootContextParamSets.CHEST);
        for (String name:List.of("dungeon_supplies","sunken_city","sky_crossing")) {
            var table=world.getServer().reloadableRegistries().getLootTable(ResourceKey.create(
                    Registries.LOOT_TABLE,ResourceLocation.fromNamespaceAndPath(MOD_ID,"chests/"+name)));
            int paid=0;
            for (long seed=1;seed<=128;seed++) {
                int crystals=0,others=0;
                for (var stack:table.getRandomItems(context,seed)) {
                    if (stack.is(Potential.CRYSTAL.get())) crystals+=stack.getCount();
                    else if (!stack.isEmpty()) others++;
                }
                t.assertTrue(crystals<=1 && others>0,"removed ordinary rewards or duplicated crystal "+name);
                paid+=crystals;
            }
            t.assertTrue(paid>0 && paid<128,"absent or guaranteed crystal "+name+" "+paid);
        }
        t.succeed();
    }

    private static void offers(GameTestHelper t,Reader p,RuneMenu menu,int power,boolean learned) {
        var expected=new java.util.HashSet<Holder<Enchantment>>();
        for (var family:FAMILIES) {
            if (power>=8 && RealmRunes.knows(p,key(t,family,1))) expected.add(key(t,family,1));
            if (learned) expected.add(key(t,family,2));
        }
        for (int i=0;i<200 && (i<16 || !expected.isEmpty());i++) {
            p.seed=i;
            menu.broadcastChanges();
            for (int n=0;n<3;n++) {
                var book=menu.getSlot(RuneMenu.choiceSlot(n)).getItem();
                var offered=book.get(DataComponents.STORED_ENCHANTMENTS).keySet().iterator().next();
                t.assertTrue(RealmRunes.candidate(p,offered,power),"leaked "+offered+" power="+power);
                expected.remove(offered);
            }
        }
        t.assertTrue(expected.isEmpty(),"missing candidates "+expected);
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void actualShelfThresholdAndPrivatePinnacle(GameTestHelper t) {
        var p=new Reader(t);
        var at=new BlockPos(7,2,7);
        t.setBlock(at,Blocks.ENCHANTING_TABLE);
        p.setPos(t.absolutePos(at.south()).getBottomCenter());
        p.giveExperienceLevels(30);
        var menu=new RuneMenu(1,p,t.absolutePos(at),false);
        p.containerMenu=menu;
        menu.getSlot(RuneMenu.TARGET).set(new ItemStack(Items.BOOK));
        menu.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        menu.getSlot(RuneMenu.LAPIS).set(new ItemStack(Items.LAPIS_LAZULI,10));
        offers(t,p,menu,0,false);
        var offsets=List.of(at.east(2),at.west(2),at.south(2),at.north(2),
                at.east(2).above(),at.west(2).above(),at.south(2).above(),at.north(2).above());
        for(int i=0;i<7;i++) t.setBlock(offsets.get(i),Blocks.BOOKSHELF);
        offers(t,p,menu,7,false);
        t.setBlock(offsets.getLast(),Blocks.BOOKSHELF);
        offers(t,p,menu,8,false);
        for (int i=0;i<FAMILIES.size();i++) {
            var advanced=key(t,FAMILIES.get(i),1);
            var book=Items.ENCHANTED_BOOK.getDefaultInstance();
            t.assertTrue(Enchanting.put(book,advanced,1)==1 && !RealmRunes.candidate(p,advanced,15),
                    "shelves alone unlocked "+advanced);
            p.getInventory().setItem(i+9,book);
            RealmRunes.observe(p,book);
            t.assertTrue(RealmRunes.candidate(p,advanced,8) && !RealmRunes.candidate(p,advanced,7)
                    && !RealmRunes.candidate(p,key(t,FAMILIES.get(i),2),15),"advanced eligibility "+advanced);
        }
        offers(t,p,menu,8,false);
        offsets.forEach(pos->t.setBlock(pos,Blocks.AIR));
        menu.broadcastChanges();
        menu.clicked(RuneMenu.choiceSlot(0),0,ClickType.PICKUP,p);
        int old=menu.request(53);
        for (int i=0;i<5;i++) {
            var book=Items.ENCHANTED_BOOK.getDefaultInstance();
            var key=key(t,FAMILIES.get(i),2);
            t.assertTrue(Enchanting.put(book,key,1)==1 && !RealmRunes.candidate(p,key,15),"locked "+key);
            p.getInventory().setItem(i,book);
            RealmRunes.observe(p,book);
        }
        t.assertTrue(old>=0 && !menu.clickMenuButton(p,old) && p.experienceLevel==30,"old offer paid after learning");
        offers(t,p,menu,0,true);
        p.closeContainer();
        var legacy=new Reader(t);
        PlayerState.permanent(legacy).putInt("realm_runes",5);
        for (int i=1;i<=3;i++) {
            var rune=RealmRunes.book(t.getLevel(),i).get(DataComponents.STORED_ENCHANTMENTS).keySet().iterator().next();
            t.assertTrue(RealmRunes.candidate(legacy,rune,0)==(i!=2),"old three-realm mask");
        }
        t.succeed();
    }
}
