package dev.theancientsouls.illager.army;

import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.expedition.Visitor;
import dev.theancientsouls.illager.army.IllagerArmy.Unit;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class OfficerMarksTests {
    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(MOD_ID,name); }

    private static ItemStack craft(GameTestHelper t,String name,ItemStack... ingredients) {
        var grid=CraftingInput.of(ingredients.length,1,List.of(ingredients));
        var recipes=t.getLevel().getRecipeManager().getRecipesFor(RecipeType.CRAFTING,grid,t.getLevel());
        if (name==null) {
            t.assertTrue(recipes.isEmpty(),"consumed modified or incorrect equipment "+recipes);
            return ItemStack.EMPTY;
        }
        t.assertTrue(recipes.size()==1 && recipes.getFirst().id().equals(id("illager/"+name)),"recipe "+name+" "+recipes);
        return recipes.getFirst().value().assemble(grid,t.getLevel().registryAccess());
    }

    @GameTest(template="site",batch="officer_insignia")
    public static void manualsAndStampedCores(GameTestHelper t) {
        var level=t.getLevel();
        var cores=List.of("steel_axe_head","steel_spear_head","steel_dagger_blade","steel_sword_blade","core_steel_bow");
        var units=List.of(Unit.CAPTAIN,Unit.KNIGHT,Unit.TAMER,Unit.ARCHMAGE,Unit.GENERAL);
        for(int i=0;i<units.size();i++) {
            var kind=units.get(i);
            String name=kind.name().toLowerCase(java.util.Locale.ROOT);
            var badge=OfficerMarks.mark(kind);
            var blank=BuiltInRegistries.ITEM.get(id(cores.get(i))).getDefaultInstance();
            var stamped=craft(t,name+"_issue",badge,blank);
            t.assertTrue(stamped.is(blank.getItem()) && !stamped.isEnchanted(),"bypassed assembly or enchanting");
            var book=craft(t,name+"_manual",badge,new ItemStack(Items.BOOK),new ItemStack(Items.LAPIS_LAZULI));
            var runes=book.get(DataComponents.STORED_ENCHANTMENTS);
            t.assertTrue(book.is(Items.ENCHANTED_BOOK) && runes!=null && runes.keySet().size()==1,"no manual "+name);
            var rune=runes.keySet().iterator().next();
            t.assertTrue(runes.getLevel(rune)==1,"overleveled book");
            var fresh=blank.copy();
            fresh.setDamageValue(1);
            craft(t,null,badge,fresh);
            craft(t,null,badge,stamped);
            craft(t,null,OfficerMarks.mark(units.get((i+1)%units.size())),blank);
            var template=EquipmentTemplate.forHead(stamped);
            var parts=new ArrayList<ItemStack>();
            parts.add(stamped);
            for(int n=1;n<template.size();n++) parts.add(template.options(n).getFirst());
            var weapon=template.assemble(parts);
            t.assertTrue(!weapon.isEmpty() && OfficerMarks.active(weapon),"stamp lost "+name);
            var saved=Equipment.parts(weapon);
            saved.set(0,blank);
            t.assertFalse(OfficerMarks.active(Equipment.withParts(weapon,saved)),"ghost stamp "+name);
            saved.getFirst().enchant(rune,1);
            t.assertTrue(Enchanting.conflict(saved)==null && !Equipment.withParts(weapon,saved).isEmpty(),
                    "manual incompatible with its own core "+name);
        }
        t.succeed();
    }

    @GameTest(template="site",batch="officer_insignia")
    public static void stampPenaltyOrder(GameTestHelper t) {
        var level=t.getLevel();
        try(var hunter=new Visitor(level,"StampOrder")) {
            var player=hunter.p;
            for(boolean ranged:new boolean[]{false,true}) {
                var stamped=craft(t,ranged?"general_issue":"captain_issue",
                        OfficerMarks.mark(ranged?Unit.GENERAL:Unit.CAPTAIN),
                        BuiltInRegistries.ITEM.get(id(ranged?"core_steel_bow":"steel_axe_head")).getDefaultInstance());
                var template=EquipmentTemplate.forHead(stamped);
                var parts=new ArrayList<ItemStack>();
                parts.add(stamped);
                for(int n=1;n<template.size();n++) parts.add(template.options(n).getFirst());
                var weapon=template.assemble(parts);
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,weapon);
                for(var skill:Equipment.skills(weapon)) dev.theancientsouls.core.PlayerState.setSkill(player,skill,1);
                int gap=Equipment.deficit(player,weapon);
                t.assertTrue(gap>0 && OfficerMarks.active(weapon),"unpenalized stamped weapon");
                var shot=ranged ? new net.minecraft.world.entity.projectile.Arrow(level,player,
                        new ItemStack(Items.ARROW),weapon.copy()) : null;
                try {
                    if (ranged) {
                        t.assertTrue(level.addFreshEntity(shot),"launch");
                        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                        for(var skill:Equipment.skills(weapon)) dev.theancientsouls.core.PlayerState.setSkill(player,skill,32);
                    }
                    var source=ranged?level.damageSources().arrow(shot,player):level.damageSources().playerAttack(player);
                    var hit=new LivingIncomingDamageEvent(EntityType.PILLAGER.create(level),new DamageContainer(source,5));
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(hit);
                    float expected=5*dev.theancientsouls.souls.SkillEffects.damage(gap)/100f;
                    t.assertTrue(!hit.isCanceled() && Math.abs(hit.getAmount()-expected)<.0001f,
                            "locked stamp activated ranged="+ranged+" got "+hit.getAmount()+" expected "+expected);
                } finally {
                    if (shot!=null) shot.discard();
                }
            }
        }
        t.succeed();
    }

    @GameTest(template="site",batch="officer_insignia")
    public static void stampOnlyAgainstIllagers(GameTestHelper t) {
        var level=t.getLevel();
        try(var hunter=new Visitor(level,"ArmyStamp")) {
            var stamped=craft(t,"captain_issue",OfficerMarks.mark(Unit.CAPTAIN),
                    BuiltInRegistries.ITEM.get(id("steel_axe_head")).getDefaultInstance());
            var weapon=Equipment.assemble(stamped,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
            hunter.p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,weapon);
            for(var skill:Equipment.skills(weapon)) dev.theancientsouls.core.PlayerState.setSkill(hunter.p,skill,32);
            var source=level.damageSources().playerAttack(hunter.p);
            var hit=new LivingIncomingDamageEvent(EntityType.PILLAGER.create(level),new DamageContainer(source,5));
            OfficerMarks.strike(hit);
            t.assertTrue(hit.getAmount()==6,"no army bonus");
            hit=new LivingIncomingDamageEvent(EntityType.HUSK.create(level),new DamageContainer(source,5));
            OfficerMarks.strike(hit);
            t.assertTrue(hit.getAmount()==5,"bonus leaked to non-illager");
        }
        t.succeed();
    }
}
