package dev.theancientsouls.enchant;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.workshop.WorkshopCodec;
import dev.theancientsouls.workshop.WorkshopFixture;
import dev.theancientsouls.workshop.WorkshopRules;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorkshopWearTests {
    private static final WorkshopRules GROUPED = WorkshopCodec.decode("regroup", """
        {"runes":{
          "minecraft:knockback":{"tier":"advanced","family":"minecraft:fire_aspect"},
          "minecraft:aqua_affinity":{"tier":"advanced","family":"minecraft:respiration"}
        }}
        """,WorkshopRules.DEFAULTS);

    @GameTest(template="empty",batch="workshop_wear")
    public static void legacySword(GameTestHelper t) { verify(t,false); }

    @GameTest(template="empty",batch="workshop_wear")
    public static void fittedHelmet(GameTestHelper t) { verify(t,true); }

    private static void verify(GameTestHelper t,boolean armor) {
        var registry=t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var first=registry.getHolderOrThrow(armor ? Enchantments.RESPIRATION : Enchantments.FIRE_ASPECT);
        var second=registry.getHolderOrThrow(armor ? Enchantments.AQUA_AFFINITY : Enchantments.KNOCKBACK);
        var retained=registry.getHolderOrThrow(armor ? Enchantments.PROTECTION : Enchantments.SHARPNESS);
        var core=armor ? Fittings.core("iron_helmet") : Equipment.parts(Equipment.create("sword","iron")).getFirst();
        var handle=new ItemStack(Items.STICK);
        var tie=new ItemStack(Items.STRING);
        t.assertTrue(Enchanting.put(core,first,2)==2 && Enchanting.put(handle,second,1)==1
                && Enchanting.put(tie,retained,1)==1,"could not set up old pieces");
        var stack=Equipment.assemble(core,handle,tie);
        var original=Equipment.parts(stack);
        t.assertTrue(original.size()==3 && stack.getTagEnchantments().size()==3,"initial assembly");
        var holder=EntityType.ZOMBIE.create(t.getLevel());
        Runnable wear=() -> stack.hurtAndBreak(1,holder,armor ? EquipmentSlot.HEAD : EquipmentSlot.MAINHAND);
        WorkshopFixture.run(GROUPED,()->{
            t.assertTrue(Enchanting.conflict(original)!=null && Equipment.assemble(core,handle,tie).isEmpty(),
                    "new assembly ignored conflict");
            var swap=Equipment.parts(stack);
            swap.set(2,new ItemStack(Items.STRING));
            t.assertTrue(Equipment.withParts(stack,swap).isEmpty(),"unrelated swap bypassed conflict");
            wear.run();
            wear.run();
            var active=stack.getTagEnchantments();
            t.assertTrue(stack.getDamageValue()==2 && active.size()==1 && active.getLevel(retained)==1,
                    "regrouped equipment lost wear or unrelated effect");
            var detached=Equipment.parts(stack);
            for (int i=0;i<3;i++) {
                var expected=original.get(i).copy();
                expected.setDamageValue(2);
                t.assertTrue(ItemStack.matches(expected,detached.get(i)),"changed masks or lost part wear "+i);
            }
            detached.set(1,new ItemStack(Items.STICK));
            var resolved=Equipment.withParts(stack,detached);
            t.assertTrue(!resolved.isEmpty() && resolved.getTagEnchantments().getLevel(first)==2,
                    "replacing the conflicting part did not restore its counterpart");
        });
        wear.run();
        var restored=stack.getTagEnchantments();
        t.assertTrue(stack.getDamageValue()==3 && restored.size()==3 && restored.getLevel(first)==2
                && restored.getLevel(second)==1 && restored.getLevel(retained)==1,"withdrawal lost levels or wear");
        t.succeed();
    }
}
