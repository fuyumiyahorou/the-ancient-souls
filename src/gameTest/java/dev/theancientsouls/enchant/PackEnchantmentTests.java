package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.workshop.WorkshopCodec;
import dev.theancientsouls.workshop.WorkshopFixture;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PackEnchantmentTests {
    private static final String BATCH = "pack_enchantments";
    private static final WorkshopRules CUSTOM = WorkshopCodec.decode("compat", """
            {"runes":{"compat_test:sharpness":{"shape":"hook","cap":6}}}
            """, WorkshopRules.DEFAULTS);

    private static Holder<Enchantment> rune(GameTestHelper test, String path) {
        return test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(ResourceLocation.fromNamespaceAndPath("compat_test",path)).orElseThrow();
    }

    private static ItemStack blade() {
        return Equipment.parts(Equipment.create("sword","iron")).getFirst();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void exactProductTargetsAndDefaultRune(GameTestHelper t) {
        var key = rune(t,"sharpness");
        var vanilla = t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SHARPNESS);
        t.assertTrue(Enchanting.cap(key)==3 && EnchantmentGrid.piece(key)==EnchantmentGrid.Piece.ELBOW
                && Enchanting.cap(vanilla)==10 && EnchantmentGrid.piece(vanilla)==EnchantmentGrid.Piece.HOOK,
                "workshop rule leaked across namespaces");
        var blade = blade();
        var book = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,3));
        var plan = new BookPlan(blade,book,Rules.DEFAULTS);
        var result = plan.output(null);
        t.assertTrue(plan.cost()==18 && !blade.isEnchanted() && result.getEnchantments().getLevel(key)==3
                && EnchantmentGrid.layout(result,result.getEnchantments()).get(key)==EnchantmentGrid.previewMask("elbow")
                && new BookPlan(result,book,Rules.DEFAULTS).issue()!=null,"custom anvil cost, shape or cap");
        var guard = Equipment.guard("iron");
        var grip = new ItemStack(Items.STICK);
        var string = new ItemStack(Items.STRING);
        t.assertTrue(Enchanting.put(guard,key,1)==1 && Enchanting.put(grip,key,1)==1
                && Enchanting.put(string,key,1)==1, "eligible generic parts or guard rejected");
        var sword = Equipment.create("sword","iron");
        t.assertTrue(Equipment.withParts(sword,List.of(result,grip,string)).getEnchantments().getLevel(key)==3,
                "sword reassembly lost custom rune");
        var core = Fittings.core("steel_bow");
        t.assertTrue(Enchanting.put(core,key,2)==2
                && Equipment.assemble(core,grip,string).getEnchantments().getLevel(key)==3,
                "steel bow target did not allow component combination");
        var other = Fittings.core("bow");
        t.assertTrue(Enchanting.put(other,key,1)==0 && Enchanting.conflict(List.of(other,grip,string))!=null
                && Equipment.assemble(other,grip,string).isEmpty(),"generic part bypassed exact product target");
        t.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void unconfiguredRuneUsesDeclaredLevelBeyondWorkshopRange(GameTestHelper t) {
        var key = rune(t,"legacy");
        var blade = blade();
        var book = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(key,180));
        var quote = new BookPlan(blade,book,Rules.DEFAULTS);
        t.assertTrue(Enchanting.cap(key)==180 && quote.issue()==null && quote.cost()==32767,
                "unconfigured enchantment capped like an explicit workshop override");
        var access = t.getLevel().registryAccess();
        var restored = ItemStack.parse(access,quote.output(null).save(access)).orElseThrow();
        t.assertTrue(restored.getEnchantments().getLevel(key)==180 && Enchanting.put(restored,key,180)==0,
                "high level was truncated or exceeded its registered maximum");
        var reduced = WorkshopCodec.decode("reduced","""
                {"runes":{"compat_test:legacy":{"shape":"line","cap":9}}}
                """,WorkshopRules.DEFAULTS);
        WorkshopFixture.run(reduced,() -> {
            t.assertTrue(!quote.matches(blade,book,Rules.DEFAULTS) && new BookPlan(blade,book,Rules.DEFAULTS).issue()!=null,
                    "reduced limit allowed a new high-level rune or a stale quote");
            var sword = Equipment.assemble(restored,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
            t.assertTrue(sword.getEnchantments().getLevel(key)==180
                    && EnchantmentGrid.layout(restored,restored.getEnchantments()).get(key)==EnchantmentGrid.previewMask("elbow"),
                    "reduced limit changed a saved high-level rune");
        });
        t.succeed();
    }

    @GameTest(template="empty", batch=BATCH)
    public static void savedShapeSurvivesRuleRemovalAndLedgerRecovery(GameTestHelper t) {
        var key = rune(t,"sharpness");
        var part = blade();
        int rotated = EnchantmentGrid.mask(EnchantmentGrid.Piece.HOOK,1,0,0,3,3);
        int edge = rotated << 7;
        WorkshopFixture.run(CUSTOM,() ->
                t.assertTrue(Enchanting.put(part,key,6,Map.of(key,edge))==6,"placing rotated hook"));
        var access = t.getLevel().registryAccess();
        var loaded = ItemStack.parse(access,part.save(access)).orElseThrow();
        var stick = new ItemStack(Items.STICK);
        var string = new ItemStack(Items.STRING);
        t.assertTrue(Equipment.assemble(loaded,stick,string).getEnchantments().getLevel(key)==6
                && EnchantmentGrid.layout(loaded,loaded.getEnchantments()).get(key)==edge
                && Enchanting.put(blade(),key,6)==0,"withdrawn workshop rule changed old or new parts");
        var p = new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"tas-pack-rune"));
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        p.getInventory().selected = 0;
        p.giveExperienceLevels(20);
        var pos = new BlockPos(2,1,2);
        t.setBlock(pos,Blocks.GRINDSTONE);
        var station = t.absolutePos(pos);
        p.setPos(station.south().getBottomCenter());
        var grind = new RuneMenu(1,p,station,true);
        p.containerMenu = grind;
        grind.getSlot(RuneMenu.TARGET).set(loaded);
        grind.getSlot(RuneMenu.DICTIONARY).set(Enchanting.LEDGER.toStack());
        t.assertTrue(RuneMenu.shownGlyph(grind.getContainer().getItem(RuneMenu.choiceSlot(0)))==rotated,
                "recovery icon showed the current rule instead of the rotated hook");
        WorkshopFixture.run(CUSTOM,() -> t.assertTrue(!grind.stillValid(p),"stale grindstone quote"));
        grind.clicked(RuneMenu.choiceSlot(0),0,ClickType.PICKUP,p);
        t.assertTrue(grind.clickMenuButton(p,grind.request(53)), "custom recovery rejected");
        var ledger = grind.getSlot(RuneMenu.DICTIONARY).remove(1);
        var recovered = grind.getSlot(RuneMenu.TARGET).remove(1);
        t.assertTrue(recovered.is(loaded.getItem()) && !recovered.isEnchanted()
                && Ledger.read(ledger).getInt("compat_test:sharpness#6")==1,
                "recovery changed custom enchantment identity or level");
        p.closeContainer();
        p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.BOOK));
        p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.parse(access,ledger.save(access)).orElseThrow());
        var menu = new Ledger(2,p.getInventory());
        p.containerMenu = menu;
        int request = menu.request(0);
        t.assertTrue(menu.clickMenuButton(p,request) && !menu.clickMenuButton(p,request)
                && EnchantmentHelper.getEnchantmentsForCrafting(p.getInventory().getItem(1)).getLevel(key)==6
                && Ledger.read(p.getMainHandItem()).isEmpty(),"ledger lost or duplicated a saved custom entry");
        t.succeed();
    }
}
