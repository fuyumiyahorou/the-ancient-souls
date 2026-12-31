package dev.theancientsouls;

import java.util.List;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.traits.MaterialTraits;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DrakeScaleTests {
    private static ItemStack plate(String name, ItemStack lining) {
        return Equipment.assemble(Fittings.core("copper_"+name), Items.STICK.getDefaultInstance(), lining);
    }

    @GameTest(template="empty", batch="scale_workshop")
    public static void lootAndRepair(GameTestHelper test) {
        var world = test.getLevel();
        var at = test.absolutePos(new BlockPos(1,2,1));
        RedcragDrake dragon = RedcragDrake.TYPE.get().create(world);
        dragon.moveTo(at,0,0);
        dragon.bindNest(at,false);
        dragon.setNoAi(true);
        test.assertTrue(world.addFreshEntity(dragon), "could not create drake");
        dragon.hurt(dragon.damageSources().genericKill(),Float.MAX_VALUE);
        var drops = world.getEntitiesOfClass(ItemEntity.class,new AABB(at).inflate(3),
            e -> e.getItem().is(Materials.REDCRAG_SCALE.get()));
        int count = drops.stream().mapToInt(e->e.getItem().getCount()).sum();
        test.assertTrue(count>=1 && count<=2, "drake scale drop count "+count);
        var scale = drops.getFirst().getItem().copyWithCount(1);
        var recipe = EquipmentTemplate.CHESTPLATE;
        test.assertTrue(recipe.options(2).stream().anyMatch(i -> i.is(scale.getItem())), "lining missing from preview");
        var chest = recipe.assemble(List.of(Fittings.core("copper_chestplate"),Items.STICK.getDefaultInstance(),scale));
        test.assertTrue(Equipment.level(chest)==5 && !chest.isEnchanted(), "weighted scale or innate trait");
        var parts = Equipment.parts(chest);
        var lining = parts.get(2);
        test.assertTrue(lining.getMaxDamage()==480 && EnchantmentGrid.width(lining)==4 &&
            EnchantmentGrid.height(lining)==4, "unexpected lining stats");
        var wearer=EntityType.HUSK.create(world);
        wearer.setItemSlot(EquipmentSlot.CHEST,chest);
        test.assertTrue(MaterialTraits.outfit(wearer).heat()==1,"hot armor");
        lining.setDamageValue(lining.getMaxDamage());
        wearer.setItemSlot(EquipmentSlot.CHEST,Equipment.withParts(chest,parts));
        test.assertTrue(MaterialTraits.outfit(wearer).heat()==0,"broken scale is still active");
        var anvil = new AnvilUpdateEvent(lining,new ItemStack(Items.LEATHER,2),"",0,test.makeMockPlayer(GameType.SURVIVAL));
        NeoForge.EVENT_BUS.post(anvil);
        test.assertTrue(!anvil.getOutput().isEmpty() && !anvil.getOutput().isDamaged() &&
            anvil.getMaterialCost()==2,"leather repair");
        wearer.setItemSlot(EquipmentSlot.CHEST,plate("chestplate",anvil.getOutput()));
        test.assertTrue(MaterialTraits.outfit(wearer).heat()==1,"repaired lining");
        test.succeed();
    }

    @GameTest(template="empty", batch="scale_cap")
    public static void mixedLinings(GameTestHelper test) {
        var wearer=EntityType.HUSK.create(test.getLevel());
        var scale = Materials.REDCRAG_SCALE.toStack();
        var pick=Equipment.assemble(Equipment.parts(Equipment.create("pickaxe","copper")).getFirst(),Items.STICK.getDefaultInstance(),scale);
        test.assertTrue(Equipment.level(pick)==5,"tool and armor weighting disagree");
        wearer.setItemSlot(EquipmentSlot.MAINHAND,pick);
        test.assertTrue(MaterialTraits.outfit(wearer).heat()==0,"held tool cools wearer");
        wearer.setItemSlot(EquipmentSlot.CHEST,plate("chestplate",Bosses.EMBER.toStack()));
        wearer.setItemSlot(EquipmentSlot.HEAD,plate("helmet",scale));
        wearer.setItemSlot(EquipmentSlot.LEGS,plate("leggings",scale));
        wearer.setItemSlot(EquipmentSlot.FEET,plate("boots",scale));
        var outfit=MaterialTraits.outfit(wearer);
        test.assertTrue(outfit.heat()==3 && Math.abs(outfit.adjustBody(39)-38.94f)<.001f &&
                outfit.adjustBody(36)==36 && outfit.adjustBody(37.01f)==37,"heat cap or overshoot");
        test.succeed();
    }
}
