package dev.theancientsouls.enchant;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquippedRunes;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.traits.Linings;
import dev.theancientsouls.traits.MaterialTraits;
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
public final class QuietRuneTests {
    private static final WorkshopRules CONFLICT=WorkshopCodec.decode("low wear","""
        {"runes":{
          "minecraft:knockback":{"tier":"advanced","family":"minecraft:fire_aspect"},
          "the_ancient_souls:regulation":{"tier":"advanced","family":"minecraft:respiration"}
        }}
        """,WorkshopRules.DEFAULTS);

    @GameTest(template="empty",batch="quiet_runes")
    public static void liningReloadAndRollback(GameTestHelper t) {
        var holder=EntityType.HUSK.create(t.getLevel());
        var registry=t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var respiration=registry.getHolderOrThrow(Enchantments.RESPIRATION);
        var regulation=registry.getHolderOrThrow(MaterialTraits.REGULATION);
        var protection=registry.getHolderOrThrow(Enchantments.PROTECTION);
        var core=Fittings.core("iron_helmet");
        var lining=Linings.FUR.toStack();
        var frame=new ItemStack(Items.STICK);
        t.assertTrue(Enchanting.put(core,respiration,1)==1 && Enchanting.put(lining,regulation,2)==2
                && Enchanting.put(frame,protection,2)==2,"initial helmet runes");
        var helmet=Equipment.assemble(core,frame,lining);
        var original=helmet.copy();
        holder.setItemSlot(EquipmentSlot.HEAD,helmet);
        t.assertTrue(MaterialTraits.outfit(holder).regulation()==4,"inactive original lining");
        WorkshopFixture.run(CONFLICT,()->{
            t.assertTrue(MaterialTraits.outfit(holder).regulation()==0 && helmet.getEnchantmentLevel(respiration)==0
                    && helmet.getEnchantmentLevel(protection)==2 && ItemStack.matches(original,helmet),"stale gameplay view");
            EquippedRunes.refresh(holder);
            t.assertTrue(helmet.getTagEnchantments().size()==1 && helmet.getTagEnchantments().getLevel(protection)==2
                    && ItemStack.matches(lining,Equipment.parts(helmet).get(2)),"reload mutated lining");
        });
        t.assertTrue(MaterialTraits.outfit(holder).regulation()==4,"lost regulation before equipment tick");
        EquippedRunes.refresh(holder);
        t.assertTrue(ItemStack.matches(original,helmet),"rollback altered helmet or wear");
        t.succeed();
    }

    @GameTest(template="empty",batch="quiet_runes")
    public static void offhandSwitchAndTrigger(GameTestHelper t) {
        var holder=EntityType.HUSK.create(t.getLevel());
        var registry=t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var fire=registry.getHolderOrThrow(Enchantments.FIRE_ASPECT);
        var knock=registry.getHolderOrThrow(Enchantments.KNOCKBACK);
        var core=Equipment.parts(Equipment.create("sword","iron")).getFirst();
        var grip=new ItemStack(Items.STICK);
        t.assertTrue(Enchanting.put(core,fire,2)==2 && Enchanting.put(grip,knock,1)==1,"initial sword runes");
        var sword=Equipment.assemble(core,grip,new ItemStack(Items.STRING));
        var original=sword.copy();
        t.assertTrue(!sword.isEmpty() && sword.getEnchantmentLevel(fire)==2,"missing sword");
        WorkshopFixture.run(CONFLICT,()->{
            holder.setItemSlot(EquipmentSlot.OFFHAND,sword);
            t.assertTrue(EquippedRunes.level(sword,Enchantments.FIRE_ASPECT)==0
                    && sword.getAllEnchantments(registry.asLookup()).isEmpty(),"offhand effect before first tick");
            holder.tick();
            t.assertTrue(sword.getTagEnchantments().isEmpty() && sword.getDamageValue()==0,"did not suspend on equip");
        });
        t.assertTrue(sword.getEnchantmentLevel(fire)==2 && sword.getEnchantmentLevel(knock)==1,"restoration requires wear");
        holder.setItemSlot(EquipmentSlot.OFFHAND,ItemStack.EMPTY);
        holder.setItemSlot(EquipmentSlot.MAINHAND,sword);
        holder.tick();
        t.assertTrue(ItemStack.matches(original,sword),"switch lost runes or masks");
        t.succeed();
    }
}
