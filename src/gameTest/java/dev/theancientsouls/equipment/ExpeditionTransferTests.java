package dev.theancientsouls.equipment;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.Visitor;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.souls.SkillEffects;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.entity.EquipmentSlot.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class ExpeditionTransferTests {
    private static final String BATCH="expedition_transfer";

    private static void place(GameTestHelper t,ServerPlayer a,ServerPlayer b) {
        var at=t.absolutePos(new BlockPos(4,3,4)).getBottomCenter();
        a.setPos(at);
        b.setPos(at.add(.4,0,0));
        a.getInventory().selected=b.getInventory().selected=0;
        t.assertTrue(a!=b && !a.isCreative() && !b.isCreative() && a.connection!=null && b.connection!=null,
                "two survival sessions required");
    }

    /** Exercise the item entity pickup path with one physical stack, including all pickup listeners. */
    private static ItemStack pass(GameTestHelper t,ServerPlayer from,ServerPlayer to,EquipmentSlot slot) {
        var stack=from.getItemBySlot(slot);
        t.assertTrue(!stack.isEmpty() && to.getMainHandItem().isEmpty(),"missing sender or busy receiver");
        var original=stack.save(from.registryAccess());
        var item=stack.getItem();
        int owned=from.getInventory().countItem(item),received=to.getInventory().countItem(item);
        from.setItemSlot(slot,ItemStack.EMPTY);
        var loose=from.drop(stack,false,true);
        t.assertTrue(loose!=null && loose.isAddedToLevel(),"drop refused");
        loose.setNoPickUpDelay();
        loose.playerTouch(to);
        t.assertTrue(loose.isRemoved() && from.getInventory().countItem(item)==owned-1
                && to.getInventory().countItem(item)==received+1 && to.getMainHandItem().is(item)
                && original.equals(to.getMainHandItem().save(to.registryAccess())),"lost stack, duplicate or component mutation "+item);
        return to.getMainHandItem();
    }

    private static double stat(ItemStack gear,Holder<Attribute> key) {
        return gear.getAttributeModifiers().modifiers().stream().filter(m->m.attribute().equals(key))
                .mapToDouble(m->m.modifier().amount()).sum();
    }

    private static ItemStack seasoned(ServerPlayer p,ItemStack head) {
        for(int i=0;i<20;i++) Honing.practice(head,p);
        head=Honing.preview(head,Honing.Improvement.KEEN).result();
        head=Honing.preview(head,Honing.Improvement.REINFORCE).result();
        for(int i=0;i<7;i++) Honing.practice(head,p);
        head.enchant(p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS),2);
        head.setDamageValue(13);
        return head;
    }

    @GameTest(template="site",batch=BATCH)
    public static void upgradedWeaponsSurviveTwoPickups(GameTestHelper t) {
        try(var veteran=new Visitor(t.getLevel(),"OldSmith");var novice=new Visitor(t.getLevel(),"NewHand")) {
            var a=veteran.p; var b=novice.p;
            place(t,a,b);
            PlayerState.setSkill(a,"attack",30);
            for(String type:List.of("spear","dagger")) {
                PlayerState.setSkill(b,"attack",1);
                boolean spear=type.equals("spear");
                var low=Equipment.create(type,"iron");
                var parts=Equipment.parts(low);
                var grip=parts.get(1).copy();
                var tie=parts.get(2).copy();
                parts.set(0,seasoned(a,Equipment.head(type,"regal")));
                var advanced=Equipment.withParts(low,parts);
                t.assertTrue(advanced.is(low.getItem()) && advanced.isEnchanted()
                        && stat(advanced,Attributes.ATTACK_DAMAGE)>stat(low,Attributes.ATTACK_DAMAGE)
                        && stat(advanced,Attributes.ENTITY_INTERACTION_RANGE)==stat(low,Attributes.ENTITY_INTERACTION_RANGE)
                        && Equipment.level(advanced)>Equipment.level(low) && Equipment.gripWeight(advanced)==0,
                        "head-only upgrade "+type);
                var history=advanced.save(a.registryAccess());
                a.setItemSlot(MAINHAND,advanced);
                var received=pass(t,a,b,MAINHAND);
                var saved=Equipment.parts(received);
                var core=saved.getFirst();
                t.assertTrue(core.getDamageValue()==13 && Honing.rank(core)==1 && Honing.choices(core)==1
                        && Math.abs(Honing.practiceFraction(core)-7/40d)<1e-6 && core.isEnchanted()
                        && ItemStack.matches(grip,saved.get(1)) && ItemStack.matches(tie,saved.get(2)),
                        "part history "+type);
                int gap=Equipment.skillGap(b,received);
                t.assertTrue(gap>10 && Equipment.deficit(b,received)==10 && Equipment.deficit(a,received)==0
                        && SkillEffects.damage(gap)==25 && SkillEffects.attackSpeed(gap)==40
                        && SkillEffects.mining(gap)==25 && SkillEffects.blockCost(gap)==200,"novice penalty "+type);
                saved.set(1,WeaponGrip.create(spear?"steel_long_shaft":"steel_short_grip"));
                var steel=Equipment.withParts(received,saved);
                var replaced=Equipment.parts(steel);
                t.assertTrue(Equipment.gripWeight(steel)==3 && Equipment.skillGap(b,steel)>gap
                        && ItemStack.matches(core,replaced.getFirst()) && ItemStack.matches(tie,replaced.get(2))
                        && stat(steel,Attributes.ENTITY_INTERACTION_RANGE)==(spear?1.75:-.5)
                        && stat(steel,Attributes.ATTACK_SPEED)<stat(received,Attributes.ATTACK_SPEED),
                        "grip-only upgrade "+type);
                replaced.set(1,grip);
                var restored=Equipment.withParts(steel,replaced);
                b.setItemSlot(MAINHAND,restored);
                PlayerState.setSkill(b,"attack",Equipment.level(restored));
                t.assertTrue(Equipment.deficit(b,restored)==0 && PlayerState.skill(a,"attack")==30
                        && history.equals(pass(t,b,a,MAINHAND).save(a.registryAccess())),"history after return "+type);
                a.setItemSlot(MAINHAND,ItemStack.EMPTY);
            }
        }
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void mixedBattleAxeUsesCurrentHolder(GameTestHelper t) {
        try(var veteran=new Visitor(t.getLevel(),"OldAxer");var novice=new Visitor(t.getLevel(),"NewAxer")) {
            var a=veteran.p; var b=novice.p;
            place(t,a,b);
            var axe=EquipmentTemplate.DOUBLE_AXE.assemble(List.of(seasoned(a,Equipment.head("axe","regal")),
                    Equipment.head("axe","diamond"),WeaponGrip.create("steel_grip"),new ItemStack(Items.STRING)));
            t.assertTrue(Equipment.isBattleAxe(axe) && Equipment.parts(axe).size()==4,"battle axe assembly");
            for(var skill:Equipment.skills(axe)) PlayerState.setSkill(a,skill,30);
            a.setItemSlot(MAINHAND,axe);
            var lent=pass(t,a,b,MAINHAND);
            int grade=Equipment.level(lent);
            int gather=Math.ceilDiv(grade*3,4),agility=Math.ceilDiv(grade,2);
            PlayerState.setSkill(b,"attack",grade-2);
            PlayerState.setSkill(b,"gathering",gather-5);
            PlayerState.setSkill(b,"agility",agility-3);
            t.assertTrue(Equipment.deficit(b,lent)==5 && SkillEffects.damage(Equipment.deficit(b,lent))==50
                    && SkillEffects.mining(Equipment.deficit(b,lent))==40 && Equipment.deficit(a,lent)==0,
                    "skill debts were added instead of taking maximum");
            PlayerState.setSkill(b,"attack",30);
            t.assertTrue(Equipment.deficit(b,lent)==5 && SkillEffects.heavyCost(Rules.server(),5,lent)
                    ==Math.min(100,Math.ceilDiv(Rules.server().heavyCost()*150,100)+3),"surplus attack cancelled debt");
            PlayerState.setSkill(b,"gathering",gather);
            t.assertTrue(Equipment.deficit(b,lent)==3,"ignored agility");
            PlayerState.setSkill(b,"agility",agility);
            t.assertTrue(Equipment.deficit(b,lent)==0 && Equipment.deficit(a,pass(t,b,a,MAINHAND))==0
                    && PlayerState.skill(a,"agility")==30 && PlayerState.skill(b,"agility")==agility,
                    "qualification or return");
        }
        t.succeed();
    }

    private static ItemStack armor(String core,boolean heavy) {
        return Equipment.assemble(Fittings.core(core),heavy?Materials.HARD_HORN.toStack():new ItemStack(Items.STICK),
                new ItemStack(Items.LEATHER));
    }

    private static void wear(ServerPlayer player,EquipmentSlot slot,ItemStack item) {
        player.setItemSlot(MAINHAND,ItemStack.EMPTY);
        player.setItemSlot(slot,item);
    }

    @GameTest(template="site",batch=BATCH)
    public static void exchangeMixedSuitWithoutGhostBonuses(GameTestHelper t) {
        try(var veteran=new Visitor(t.getLevel(),"OldGuard");var novice=new Visitor(t.getLevel(),"NewGuard")) {
            var a=veteran.p; var b=novice.p;
            place(t,a,b);
            for(var p:List.of(a,b)) {
                p.setItemSlot(HEAD,armor("iron_helmet",false));
                p.setItemSlot(CHEST,armor("iron_chestplate",true));
            }
            a.setItemSlot(LEGS,armor("iron_leggings",true));
            a.setItemSlot(FEET,armor("iron_boots",true));
            // Transfer an old suit against two explicit blueprints whose frames imply the opposite weight.
            b.setItemSlot(LEGS,EquipmentTemplate.LEGGINGS.assemble(List.of(Fittings.core("steel_leggings"),
                    Materials.HARD_HORN.toStack(),Items.LEATHER.getDefaultInstance())));
            b.setItemSlot(FEET,EquipmentTemplate.HEAVY_BOOTS.assemble(List.of(Fittings.core("steel_boots"),
                    Items.STICK.getDefaultInstance(),Items.LEATHER.getDefaultInstance())));
            var first=ArmorSets.inspect(a);
            var second=ArmorSets.inspect(b);
            t.assertTrue(!first.head().heavy() && first.chest().heavy() && first.legs().heavy()
                    && first.feet().heavy() && first.tier("iron")==4 && first.dodgeDelta()==2
                    && first.total()==ArmorSets.bonus("iron",4),"one light and three heavy");
            t.assertTrue(!second.legs().heavy() && second.feet().heavy() && second.dodgeDelta()==0
                    && second.total()==ArmorSets.bonus("iron",2)+ArmorSets.bonus("steel",2),"two explicit templates");
            String skill=Fittings.skill(b.getItemBySlot(LEGS));
            PlayerState.setSkill(a,skill,30);
            PlayerState.setSkill(b,skill,1);
            for(var slot:List.of(LEGS,FEET)) {
                var weak=LocalArmor.describe(b,b.getItemBySlot(slot),slot);
                var steel=pass(t,b,a,slot);
                var iron=pass(t,a,b,slot);
                t.assertTrue(steel.has(Equipment.HEAVY_PLATE.get()) && !iron.has(Equipment.HEAVY_PLATE.get())
                        && EquipmentTemplate.forStack(steel)==(slot==LEGS?EquipmentTemplate.LEGGINGS:EquipmentTemplate.HEAVY_BOOTS)
                        && ArmorSets.piece(iron).heavy(),"weight identity after first transfer");
                var legacy=Equipment.parts(iron);
                legacy.set(1,Items.STICK.getDefaultInstance());
                iron=Equipment.withParts(iron,legacy);
                t.assertTrue(iron.getOrDefault(Equipment.HEAVY_PLATE.get(),false)
                        && Equipment.parts(iron).get(1).is(Items.STICK),"legacy weight changed on frame swap");
                wear(a,slot,steel);
                wear(b,slot,iron);
                t.assertTrue(LocalArmor.describe(a,steel,slot).efficiency()==100 && weak.efficiency()<100
                        && LocalArmor.describe(b,iron,slot).efficiency()==SkillEffects.armor(Equipment.deficit(b,iron)),
                        "armor penalty persisted from donor");
                var mixed=ArmorSets.inspect(a);
                t.assertTrue(mixed.tier("iron")==2 && mixed.tier("steel")==(slot==LEGS?0:2)
                        && mixed.count("iron")==(slot==LEGS?3:2) && mixed.dodgeDelta()==0
                        && mixed.total()==(slot==LEGS?ArmorSets.bonus("iron",2):second.total()),
                        "missing mixed bonuses "+slot);
            }
            for(var slot:List.of(FEET,LEGS)) {
                var steel=pass(t,a,b,slot);
                var iron=pass(t,b,a,slot);
                wear(a,slot,iron);
                wear(b,slot,steel);
            }
            t.assertTrue(ArmorSets.inspect(a).equals(first) && ArmorSets.inspect(b).equals(second)
                    && a.getItemBySlot(LEGS).has(Equipment.HEAVY_PLATE.get())
                    && a.getItemBySlot(FEET).has(Equipment.HEAVY_PLATE.get()),
                    "set effects not restored");
        }
        t.succeed();
    }
}
