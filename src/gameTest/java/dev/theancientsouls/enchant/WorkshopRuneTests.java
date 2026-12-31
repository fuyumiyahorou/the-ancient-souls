package dev.theancientsouls.enchant;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.workshop.*;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorkshopRuneTests {
    private static final String BATCH = "workshop_rules";
    private static final WorkshopRules BASE = WorkshopRules.DEFAULTS;
    private static final WorkshopRules WIDE = WorkshopCodec.decode("wide","""
            {"materials":{"iron":{"width":5,"height":5}},
             "runes":{"minecraft:sharpness":{"cap":12,"shape":"cross"}}}
            """,BASE);

    @GameTest(template="empty",batch=BATCH)
    public static void workshopSnapshotIsStrictAndLayered(GameTestHelper t) {
        var next = WorkshopCodec.decode("second","""
                {"materials":{"iron":{"width":3}},"weights":{"sword":{"guard":20,"tie":5}},
                 "runes":{"demo:extra":{"cap":127,"shape":"square"},"minecraft:sharpness":{"cap":1}}}
                """,WIDE);
        String saved = WorkshopCodec.encode(next);
        var copy = WorkshopCodec.decode("roundtrip",saved,BASE);
        t.assertTrue(next.equals(copy) && WorkshopCodec.encode(copy).equals(saved),"unstable save");
        t.assertTrue(copy.materials().get("iron").height()==5 && copy.materials().get("iron").width()==3
                && copy.weights().get("sword").get("blade")==60 && copy.runes().get("minecraft:sharpness").shape().equals("cross")
                && BASE.materials().get("iron").height()==4 && WIDE.materials().get("iron").width()==5,"bad overlay");
        String invalid = """
                {}
                {"weights":{"sword":{"blade":30}}}
                {"weights":{"sword":{"tie":10,"tie":10}}}
                {"weights":{"sword":{"primary":10}}}
                {"weights":{"sword":{"blade":70,"tie":0}}}
                {"materials":{"iron":{"level":8.0}}}
                {"materials":{"iron":{"level":"8"}}}
                {"materials":{"iron":{"level":33}}}
                {"materials":{"iron":{"width":2}}}
                {"materials":{"wood":{"height":3}}}
                {"runes":{"minecraft:sharpness":{"shape":"unknown"}}}
                {"runes":{"minecraft:sharpness":{"cap":128}}}
                {"runes":{"demo:extra":{"cap":1}}}
                {"runes":{"bad key":{"cap":1,"shape":"cross"}}}
                {"materials":{"iron":{"level":1}}} {}
                """;
        for (var json : invalid.lines().toList()) {
            try {
                WorkshopCodec.decode("bad-layer",json,BASE);
                t.fail("accepted "+json);
            } catch (IllegalArgumentException error) {
                t.assertTrue(error.getMessage().contains("bad-layer $"),"missing path "+error);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void oldCrossKeepsItsLevelAndCellsOutsideTheNewGrid(GameTestHelper t) {
        var registry = t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var sharp = registry.getHolderOrThrow(Enchantments.SHARPNESS);
        var unbreaking = registry.getHolderOrThrow(Enchantments.UNBREAKING);
        var sword = Equipment.create("sword","iron");
        var parts = Equipment.parts(sword);
        var blade = parts.getFirst();
        int edge = EnchantmentGrid.previewMask("cross") << 12;
        WorkshopFixture.run(WIDE,() -> {
            t.assertTrue(Enchanting.put(blade,sharp,12,Map.of(sharp,edge))==12,"place on edge");
            t.assertTrue(Enchanting.put(blade,sharp,12)==0,"cap ignored");
        });
        var small = WorkshopCodec.decode("narrow","""
                {"materials":{"iron":{"width":3,"height":3}},"runes":{"minecraft:sharpness":{"cap":2}}}
                """,BASE);
        WorkshopFixture.run(small,() -> {
            t.assertTrue(EnchantmentGrid.visibleWidth(blade)==5 && EnchantmentGrid.width(blade)==3
                    && EnchantmentGrid.visibleHeight(blade)==5 && EnchantmentGrid.height(blade)==3,"invisible overhang");
            t.assertTrue(!EnchantmentGrid.save(blade,Map.of(sharp,edge>>1)),"moved outside grid");
            t.assertTrue(!EnchantmentGrid.save(blade,Map.of(sharp,39)),"replaced old geometry");
            t.assertTrue(Enchanting.put(blade,unbreaking,1)==1,"could not fill a valid row");
            t.assertTrue(EnchantmentGrid.layout(blade,blade.getEnchantments()).get(sharp)==edge,"old cells changed");
            t.assertTrue(Equipment.withParts(sword,parts).getEnchantments().getLevel(sharp)==12,"reassembly");
            var fresh=Equipment.parts(Equipment.create("sword","iron")).getFirst();
            t.assertTrue(Enchanting.put(fresh,sharp,3)==0 && Enchanting.put(fresh,sharp,2)==2
                    && EnchantmentGrid.layout(fresh,fresh.getEnchantments()).get(sharp)==39,"new rules ignored");
        });
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void staleAnvilPreviewAndUnstampedHighLevelAreRejected(GameTestHelper t) {
        var sharp=t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        var parts=Equipment.parts(Equipment.create("sword","iron"));
        var blade=parts.getFirst();
        var book=EnchantedBookItem.createForEnchantment(new EnchantmentInstance(sharp,12));
        WorkshopFixture.run(WIDE,() -> {
            var plan=new BookPlan(blade,book,Rules.DEFAULTS);
            t.assertTrue(!plan.output(null).isEmpty() && plan.matches(blade,book,Rules.DEFAULTS),"wide plan");
            WorkshopFixture.run(BASE,() -> {
                t.assertTrue(!plan.matches(blade,book,Rules.DEFAULTS)
                        && new BookPlan(blade,book,Rules.DEFAULTS).issue()!=null,"stale rules");
            });
        });
        blade.enchant(sharp,12);
        t.assertTrue(Enchanting.conflict(parts)!=null && !EnchantmentGrid.save(blade,Map.of(sharp,39)),"unstamped level");
        t.succeed();
    }
}
