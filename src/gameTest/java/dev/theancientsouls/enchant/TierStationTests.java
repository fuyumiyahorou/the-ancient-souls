package dev.theancientsouls.enchant;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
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
import dev.theancientsouls.realms.RealmRunes;
import java.util.UUID;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.InteractionHand;
import net.minecraft.tags.EnchantmentTags;
import dev.theancientsouls.balance.Rules;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class TierStationTests {
    private TierStationTests() {}
    private static final String BATCH="tier_station";
    private static final List<String> FAMILIES=List.of("sharpness","power","efficiency","protection","unbreaking");
    private static Holder<Enchantment> key(GameTestHelper t,String family,int tier) {
        var id=tier==0 ? ResourceLocation.withDefaultNamespace(family) :
                ResourceLocation.fromNamespaceAndPath(MOD_ID,(tier==1 ? "advanced_" : "pinnacle_")+family);
        return t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(id).orElseThrow();
    }

    private static ItemStack part(String family) {
        return switch(family) {
            case "power" -> Fittings.core("bow");
            case "protection" -> Fittings.core("iron_chestplate");
            case "sharpness" -> Equipment.parts(Equipment.create("sword","diamond")).getFirst();
            default -> Equipment.parts(Equipment.create("pickaxe","diamond")).getFirst();
        };
    }

    private static FakePlayer player(GameTestHelper t) {
        var p=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"TierCheck"));
        p.setGameMode(GameType.SURVIVAL);
        p.giveExperienceLevels(40);
        p.setPos(t.absolutePos(new BlockPos(2,1,3)).getBottomCenter());
        return p;
    }

    private static ItemStack book(Holder<Enchantment> key) {
        var stack=Items.ENCHANTED_BOOK.getDefaultInstance();
        if (Enchanting.put(stack,key,1)!=1) throw new AssertionError("could not prepare "+key);
        return stack;
    }

    @GameTest(template="empty",batch=BATCH)
    public static void sharedGridAndExclusiveFamily(GameTestHelper t) {
        for (var family:FAMILIES) {
            var basic=key(t,family,0);
            Integer mask=null;
            for (int grade=0;grade<3;grade++) {
                var rune=key(t,family,grade);
                var source=part(family);
                int cap=switch(family) { case "protection" -> 8; case "unbreaking" -> 6; default -> 10; };
                t.assertTrue(Enchanting.cap(rune)==cap && RuneTiers.family(rune).equals(basic.getRegisteredName())
                        && RuneTiers.tier(rune).equals(List.of("standard","advanced","pinnacle").get(grade))
                        && EnchantmentGrid.piece(rune)==EnchantmentGrid.piece(basic) && Enchanting.put(source,rune,1)==1,
                        "family data mismatch "+rune);
                var cells=EnchantmentGrid.layout(source,source.getTagEnchantments()).get(rune);
                if (mask==null) mask=cells;
                t.assertTrue(mask.equals(cells),"changed mask "+rune);
                if (grade!=0) for (var tag:List.of(EnchantmentTags.IN_ENCHANTING_TABLE,EnchantmentTags.TRADEABLE,
                        EnchantmentTags.ON_RANDOM_LOOT,EnchantmentTags.ON_TRADED_EQUIPMENT,EnchantmentTags.ON_MOB_SPAWN_EQUIPMENT))
                    t.assertTrue(!rune.is(tag),"random pool "+tag+" "+rune);
                if (family.equals("sharpness") || family.equals("protection"))
                    t.assertTrue(!Enchantment.areCompatible(rune,key(t,family.equals("sharpness") ? "breach" : "blast_protection",0)),
                            "vanilla exclusivity lost "+rune);
                for (int other=0;other<3;other++) {
                    var target=key(t,family,other);
                    var saved=source.copy();
                    var plan=new BookPlan(source,book(target),Rules.server());
                    var out=plan.output("");
                    if (grade==other) {
                        t.assertTrue(plan.issue()==null && out.getTagEnchantments().getLevel(rune)==2
                                && EnchantmentGrid.layout(out,out.getTagEnchantments()).get(rune).equals(mask),"failed carry "+rune);
                    } else {
                        t.assertTrue(!Enchantment.areCompatible(rune,target) && !RuneTiers.compatible(rune,target)
                                && plan.issue()!=null && out.isEmpty() && Enchanting.put(source,target,1)==0,
                                "cross-grade merge "+rune+" "+target);
                    }
                    t.assertTrue(ItemStack.matches(saved,source),"preview mutated input");
                }
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void dormantConflictAcrossPartReload(GameTestHelper t) {
        var registry=t.getLevel().registryAccess();
        for (int grade=0;grade<3;grade++) {
            var old=key(t,"sharpness",grade);
            var next=key(t,"sharpness",(grade+1)%3);
            var guard=Equipment.guard("diamond");
            var blade=part("sharpness");
            var grip=Items.STICK.getDefaultInstance();
            var tie=Items.STRING.getDefaultInstance();
            t.assertTrue(Enchanting.put(guard,old,2)==2 && Enchanting.put(blade,next,2)==2,"inject");
            var mixed=List.of(blade,grip,guard,tie);
            t.assertTrue(EquipmentTemplate.SWORD.assemble(mixed).isEmpty() && Enchanting.conflict(mixed)!=null,"mixed grades");
            guard.setDamageValue(guard.getMaxDamage());
            var worn=EquipmentTemplate.SWORD.assemble(List.of(part("sharpness"),grip,guard,tie));
            var restored=ItemStack.parse(registry,worn.save(registry)).orElseThrow();
            var parts=Equipment.parts(restored);
            parts.set(0,blade);
            t.assertTrue(!restored.isEnchanted() && Equipment.withParts(restored,parts).isEmpty(),"inactive grade bypass");
            var replacement=part("sharpness");
            t.assertTrue(Enchanting.put(replacement,old,2)==2,"replacement");
            parts.set(0,replacement);
            var repaired=parts.stream().filter(Equipment::isGuard).findFirst().orElseThrow();
            repaired.setDamageValue(0);
            t.assertTrue(Equipment.withParts(restored,parts).getTagEnchantments().getLevel(old)==3,"same grade carry");
        }
        t.succeed();
    }

    private static int row(FakePlayer p,ItemStack ledger,String id) {
        var rows=Ledger.catalog(p,Ledger.read(ledger));
        for (int i=0;i<rows.size();i++) if (rows.get(i).id().equals(id)) return i;
        throw new AssertionError("missing "+id);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void exactGradeLedgerAndLegacyExcess(GameTestHelper t) {
        var p=player(t);
        var ledger=Enchanting.LEDGER.toStack();
        var high=key(t,"unbreaking",2);
        var mid=key(t,"unbreaking",1);
        var low=key(t,"unbreaking",0);
        for (var k:List.of(high,mid,low)) t.assertTrue(Ledger.add(ledger,k,5),"grade refused");
        for (int level:new int[]{6,6,12}) t.assertTrue(Ledger.add(ledger,high,level),"legacy data");
        t.assertTrue(Ledger.add(ledger,mid,5),"merge pair");
        String h=high.getRegisteredName()+"#",m=mid.getRegisteredName()+"#";
        p.setItemInHand(InteractionHand.MAIN_HAND,ledger);
        var menu=new Ledger(1,p.getInventory());
        p.containerMenu=menu;
        var initial=ledger.copy();
        for (int level:new int[]{5,6,12})
            t.assertTrue(!menu.clickMenuButton(p,menu.request(row(p,ledger,h+level),Ledger.Action.MERGE)),"unpaid or over cap");
        t.assertTrue(ItemStack.matches(initial,ledger) && !RealmRunes.knows(p,high),"preview changed ledger or unlock");
        int merge=menu.request(row(p,ledger,m+5),Ledger.Action.MERGE);
        t.assertTrue(menu.clickMenuButton(p,merge) && !menu.clickMenuButton(p,merge)
                && Ledger.read(ledger).getInt(m+6)==1 && Ledger.read(ledger).getInt(h+6)==2,"merge crossed grades");
        t.assertTrue(menu.clickMenuButton(p,menu.request(row(p,ledger,m+6),Ledger.Action.SPLIT))
                && ItemStack.matches(initial,ledger),"split failed to restore exact stock");
        int withdraw=menu.request(row(p,ledger,h+12));
        t.assertTrue(!menu.clickMenuButton(p,withdraw) && !RealmRunes.knows(p,high),"free book");
        p.setItemInHand(InteractionHand.OFF_HAND,Items.BOOK.getDefaultInstance());
        t.assertTrue(menu.clickMenuButton(p,withdraw) && RealmRunes.knows(p,high)
                && EnchantmentHelper.getEnchantmentsForCrafting(p.getInventory().getItem(1)).getLevel(high)==12
                && !Ledger.read(ledger).contains(h+12),"legacy book truncated or not learned");
        p.closeContainer();
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void grindThenReplaceAtRealAnvil(GameTestHelper t) {
        var p=player(t);
        var at=new BlockPos(2,1,2);
        t.setBlock(at.below(),Blocks.STONE);
        t.setBlock(at,Blocks.ANVIL);
        var station=t.absolutePos(at);
        var access=ContainerLevelAccess.create(t.getLevel(),station);
        var input=part("sharpness");
        var old=key(t,"sharpness",1);
        var next=key(t,"sharpness",2);
        var upgrade=book(next);
        t.assertTrue(Enchanting.put(input,old,2)==2,"advanced part");
        var blocked=new AnvilMenu(1,p.getInventory(),access);
        p.containerMenu=blocked;
        blocked.getSlot(0).set(input.copy());
        blocked.getSlot(1).set(upgrade.copy());
        blocked.createResult();
        blocked.clicked(2,0,ClickType.PICKUP,p);
        t.assertTrue(!blocked.getSlot(2).hasItem() && blocked.getCarried().isEmpty() && p.experienceLevel==40
                && ItemStack.matches(input,blocked.getSlot(0).getItem()) && ItemStack.matches(upgrade,blocked.getSlot(1).getItem()),
                "anvil bypassed exclusivity");
        blocked.getSlot(0).set(ItemStack.EMPTY);
        blocked.getSlot(1).set(ItemStack.EMPTY);
        p.closeContainer();
        t.setBlock(at,Blocks.GRINDSTONE);
        var grind=new RuneMenu(2,p,station,true);
        p.containerMenu=grind;
        grind.getSlot(RuneMenu.TARGET).set(input);
        grind.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        grind.clicked(RuneMenu.choiceSlot(0),0,ClickType.PICKUP,p);
        int request=grind.request(53);
        t.assertTrue(grind.clickMenuButton(p,request) && !grind.clickMenuButton(p,request)
                && Ledger.read(grind.getSlot(RuneMenu.DICTIONARY).getItem()).getInt(old.getRegisteredName()+"#2")==1,
                "grindstone altered old identity");
        var cleared=grind.getSlot(RuneMenu.TARGET).remove(1);
        t.assertTrue(!cleared.isEmpty() && !cleared.isEnchanted(),"old grade retained");
        p.closeContainer();
        t.setBlock(at,Blocks.ANVIL);
        var forge=new AnvilMenu(3,p.getInventory(),access);
        p.containerMenu=forge;
        forge.getSlot(0).set(cleared);
        forge.getSlot(1).set(upgrade);
        forge.createResult();
        int before=p.experienceLevel;
        forge.clicked(2,0,ClickType.PICKUP,p);
        var result=forge.getCarried();
        t.assertTrue(result.getTagEnchantments().getLevel(next)==1 && result.getTagEnchantments().getLevel(old)==0
                && !forge.getSlot(0).hasItem() && !forge.getSlot(1).hasItem() && before>p.experienceLevel,
                "paid replacement failed");
        p.closeContainer();
        t.succeed();
    }
}
