package dev.theancientsouls.souls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SkillPreviewTests {
    private static FakePlayer player(GameTestHelper t) {
        return new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(),"skill_sample"));
    }

    private static int visit(GameTestHelper t, FakePlayer p, EquipmentTemplate type, List<List<ItemStack>> options,
                             List<ItemStack> selected, Map<String,Integer> maxima) {
        if (selected.size()<options.size()) {
            int count=0;
            for (ItemStack candidate : options.get(selected.size())) {
                selected.add(candidate);
                count+=visit(t,p,type,options,selected,maxima);
                selected.removeLast();
            }
            return count;
        }
        var stack=type.assemble(selected);
        t.assertTrue(!stack.isEmpty() && !Equipment.broken(stack),"invalid template sample "+type);
        if (type.storage()) {
            t.assertTrue(!Equipment.isEquipment(stack)
                    && dev.theancientsouls.accessories.Accessories.capacity(stack)
                    == (type == EquipmentTemplate.BACKPACK ? 9 : 4), "unexpected storage grade " + type);
            return 1;
        }
        int grade=Equipment.level(stack);
        var required=Equipment.skills(stack);
        t.assertTrue(grade>0 && !required.isEmpty(),"ungraded "+type);
        for (String skill:required) {
            int expected = type != EquipmentTemplate.DOUBLE_AXE ? grade : switch (skill) {
                case "gathering" -> Math.ceilDiv(grade * 3, 4);
                case "agility" -> Math.ceilDiv(grade, 2);
                default -> grade;
            };
            t.assertTrue(Equipment.requirement(stack,skill) == expected, "wrong requirement for " + type + "/" + skill);
            maxima.merge(skill,expected,Math::max);
        }
        if (Equipment.skillGap(p,stack)>0)
            t.fail("unreachable "+type+" grade="+grade+" skills="+required+" parts="+selected);
        return 1;
    }

    @GameTest(template="empty",batch="skill_previews")
    public static void everyTemplateCanReachFullPerformance(GameTestHelper t) {
        var player=player(t);
        for (int i=0;i<8;i++) PlayerState.setSkill(player,Souls.IDS.get(i),Souls.limit(false,i));
        Map<String,Integer> highest=new HashMap<>();
        int total=0;
        for (var type:EquipmentTemplate.values()) {
            var choices=new ArrayList<List<ItemStack>>();
            for(int i=0;i<type.size();i++) choices.add(type.options(i));
            int n=visit(t,player,type,choices,new ArrayList<>(),highest);
            t.assertTrue(n>0,"empty recipe list "+type);
            total+=n;
        }
        for(int i=0;i<6;i++) {
            String skill=Souls.IDS.get(i);
            t.assertTrue(highest.getOrDefault(skill,-1)==Souls.limit(false,i),"cap mismatch "+highest);
        }
        System.out.println("TAS_GROWTH_LIMITS templates="+EquipmentTemplate.values().length+" assemblies="+total+" maxima="+highest);
        t.succeed();
    }

    private static void check(GameTestHelper t,SkillPreview view,String key,int old,int next) {
        t.assertTrue(view.changes().stream().anyMatch(v->key.equals(v.key()) && v.before()==old && v.after()==next),
                "missing or wrong "+key+" in "+view.changes());
    }

    @GameTest(template="empty",batch="skill_previews")
    public static void penaltyCapAndWeakestRequiredSkill(GameTestHelper t) {
        var p=player(t);
        var axe=Equipment.create("axe","netherite");
        p.setItemSlot(EquipmentSlot.MAINHAND,axe);
        var original=axe.copy();
        int needed=Equipment.level(axe);
        var low=SkillPreview.of(p,0);
        t.assertTrue(low.gap()==needed-1 && low.gap()>10 && low.penalty()==10 && low.nextPenalty()==10,"hidden true gap");
        check(t,low,"damage",25,25);
        check(t,low,"speed",40,40);
        t.assertTrue(low.changes().stream().noneMatch(c->"heavy".equals(c.key())),"locked heavy cost");
        check(t,low,"mining",25,25);
        PlayerState.setSkill(p,"attack",needed-2);
        PlayerState.setSkill(p,"gathering",needed-4);
        PlayerState.setPerk(p,"attack",10);
        var attack=SkillPreview.of(p,0);
        var harvest=SkillPreview.of(p,4);
        t.assertTrue(attack.gap()==4 && attack.nextGap()==4 && harvest.nextGap()==3,"multi-skill bottleneck");
        check(t,attack,"damage",60,60);
        check(t,harvest,"mining",52,64);
        check(t,harvest,"damage",60,70);
        t.assertTrue(PlayerState.skill(p,"attack")==needed-2 && PlayerState.skill(p,"gathering")==needed-4
                && ItemStack.matches(original,axe),"preview committed changes");
        t.succeed();
    }

    @GameTest(template="empty",batch="skill_previews")
    public static void equipmentPriorityAndBrokenParts(GameTestHelper t) {
        var p=player(t);
        var reserve=Equipment.create("sword","copper");
        var spare=Equipment.create("sword","diamond");
        var active=Equipment.create("sword","iron");
        p.getInventory().setItem(14,reserve);
        p.getInventory().setItem(3,spare);
        t.assertTrue(SkillPreview.of(p,0).item()==spare,"hotbar should precede backpack");
        p.setItemSlot(EquipmentSlot.OFFHAND,reserve);
        t.assertTrue(SkillPreview.of(p,0).item()==reserve,"offhand should precede hotbar");
        p.setItemSlot(EquipmentSlot.MAINHAND,active);
        t.assertTrue(SkillPreview.of(p,0).item()==active,"main hand priority");
        active.setDamageValue(active.getMaxDamage()-1);
        var damaged=SkillPreview.of(p,0);
        t.assertTrue(damaged.changes().isEmpty() && !damaged.item().isEmpty(),"broken weapon promised damage");
        var helmet=EquipmentTemplate.HELMET.assemble(List.of(EquipmentTemplate.HELMET.options(0).getLast(),
                new ItemStack(Items.STICK),new ItemStack(Items.LEATHER)));
        p.setItemSlot(EquipmentSlot.HEAD,helmet);
        var defense=SkillPreview.of(p,1);
        t.assertTrue(defense.item()==helmet,"equipped helmet not found");
        check(t,defense,"armor",100-8*defense.penalty(),100-8*defense.nextPenalty());
        t.succeed();
    }

    @GameTest(template="empty",batch="skill_previews")
    public static void topRankAndIndependentPassives(GameTestHelper t) {
        var p=player(t);
        for(int i=0;i<8;i++) {
            String skill=Souls.IDS.get(i);
            PlayerState.setSkill(p,skill,Souls.limit(false,i));
            var view=SkillPreview.of(p,i);
            t.assertTrue(view.current()==view.next() && view.changes().stream().allMatch(c->c.before()==c.after()),
                    "max rank advertised a new level for "+skill);
        }
        check(t,SkillPreview.of(p,2),"dodge",10,10);
        check(t,SkillPreview.of(p,4),"skinning",20,20);
        PlayerState.setPerk(p,"gathering",10);
        check(t,SkillPreview.of(p,4),"skinning",70,70);
        check(t,SkillPreview.of(p,4),"load",156,156);
        check(t,SkillPreview.of(p,4),"fishing",40,40);
        check(t,SkillPreview.of(p,5),"fertilize",38,38);
        t.assertTrue(Accessories.limit(p)==156,"load differs from preview");
        PlayerState.setPerk(p,"crafting",10);
        check(t,SkillPreview.of(p,6),"repair",100,100);
        check(t,SkillPreview.of(p,6),"batch",18,18);
        PlayerState.setPerk(p,"enchanting",10);
        check(t,SkillPreview.of(p,7),"brew",20,20);
        check(t,SkillPreview.of(p,7),"recover",50,50);
        t.succeed();
    }
}
