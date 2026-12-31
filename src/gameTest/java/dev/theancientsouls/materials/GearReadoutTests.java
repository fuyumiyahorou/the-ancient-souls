package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.ShieldGuard;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.equipment.PartGrades;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GearReadoutTests {
    private static List<TranslatableContents> find(List<Component> lines,String name) {
        return lines.stream().map(Component::getContents).filter(TranslatableContents.class::isInstance)
                .map(TranslatableContents.class::cast)
                .filter(t -> t.getKey().equals("gear.the_ancient_souls."+name)).toList();
    }

    private static ItemStack sample(EquipmentTemplate type) {
        var inputs = new ArrayList<ItemStack>();
        for (int i = 0; i < type.size(); ++i) inputs.add(type.options(i).getFirst());
        return type.assemble(inputs);
    }

    @GameTest(template="empty", batch="gear_readout")
    public static void blueprintAndWear(GameTestHelper test) {
        var p = AssemblyInputs.artisan(test,"reader");
        for (var type : EquipmentTemplate.values()) {
            var gear = sample(type);
            test.assertTrue(!gear.isEmpty() && EquipmentTemplate.forStack(gear)==type,"identity "+type);
            var copy = gear.copy();
            var brief = GearReadout.describe(gear,p,false);
            var detail = GearReadout.describe(gear,p,true);
            test.assertTrue(ItemStack.matches(copy,gear) && find(brief,"part").isEmpty(),"hover mutated "+type);
            if (type.storage()) {
                int limit = type == EquipmentTemplate.BELT ? 8 : 27;
                var material = Accessories.mainMaterial(gear);
                test.assertTrue(find(brief,"expand").size()==1,"missing upgrade "+type);
                for (int i=Accessories.capacity(gear);i<limit;i++) gear=Accessories.upgrade(gear,material);
                var full=GearReadout.describe(gear,p,true);
                test.assertTrue(Accessories.capacity(gear)==limit && find(full,"expand").isEmpty()
                        && find(full,"max").size()==1,"full "+type);
                continue;
            }
            var parts = Equipment.parts(gear);
            var rows = find(detail,"part");
            test.assertTrue(rows.size()==type.size() && find(brief,"skills").size()==1,"part count "+type);
            for (int i=0;i<rows.size();i++) {
                var args = rows.get(i).getArgs();
                test.assertTrue(args[0].equals(type.role(i)) && args[1].equals(parts.get(type.storageIndex(i)).getHoverName()),
                        "wrong role in "+type+" #"+i);
            }
            int max=parts.getFirst().getMaxDamage();
            test.assertTrue(find(brief,"summary").getFirst().getArgs()[3].equals(max),"reserved point "+type);
            gear.setDamageValue(max);
            var broken = GearReadout.describe(gear,p,false);
            test.assertTrue(find(broken,"summary").getFirst().getArgs()[2].equals(0)
                    && find(broken,"melee").isEmpty() && find(broken,"guard").isEmpty(),"broken "+type);
        }
        test.succeed();
    }

    @GameTest(template="empty", batch="gear_readout")
    public static void bowDamageMatchesWorkshop(GameTestHelper test) {
        var p=AssemblyInputs.artisan(test,"archer");
        for (var id : List.of("steel_bow","steel_crossbow")) {
            var old=Fittings.core(id);
            var next=Honing.preview(old,Honing.Improvement.REINFORCE).result();
            var work=Equipment.assemble(old,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
            var parts=Equipment.parts(work);
            parts.set(0,next);
            var result=Equipment.withParts(work,parts);
            for (int gap : new int[]{0,1}) {
                PlayerState.setSkill(p,"agility",Equipment.level(work)-gap);
                var rows=AssemblyStats.measures(p,work,result,old,next);
                var shot=rows.stream().filter(row->row.key().equals("shot_damage")).findFirst().orElseThrow();
                var lines=GearReadout.describe(result,p,false);
                if (gap==0) {
                    test.assertTrue(shot.before().equals("115%") && shot.after().equals("120%")
                            && find(lines,"ranged").getFirst().getArgs()[0].equals(120),"ranged preview "+id);
                } else {
                    var pair=find(lines,"ranged_pair").getFirst().getArgs();
                    test.assertTrue(shot.before().equals("90%") && shot.after().equals("90%")
                            && pair[0].equals("90%") && pair[1].equals("120%"),"locked preview "+id);
                }
            }
        }
        test.succeed();
    }

    @GameTest(template="empty", batch="gear_readout")
    public static void shieldCostsAndCaps(GameTestHelper test) {
        var p = AssemblyInputs.artisan(test,"defender");
        PlayerState.setPerk(p,"defense",12);
        for (var type:List.of(EquipmentTemplate.ROUND_SHIELD,EquipmentTemplate.SHIELD,EquipmentTemplate.TOWER_SHIELD)) {
            var stack = sample(type);
            var shield = ShieldGuard.of(stack);
            test.assertTrue(shield!=null && Math.abs(AssemblyStats.blockCost(p,stack,15)
                    -120*shield.cost*ShieldGuard.materialCost(stack))<.01,"guard cap "+type);
            int need=Equipment.requirement(stack,"defense");
            if (need>1) {
                PlayerState.setSkill(p,"defense",need-1);
                var pair=find(GearReadout.describe(stack,p,false),"guard_pair").getFirst().getArgs();
                test.assertTrue(pair[0].equals(shield.arc) && !pair[1].equals(pair[2])
                        && pair[3].equals(shield.precisionEnd),"paired arc/window "+type);
            }
            PlayerState.setSkill(p,"defense",need);
            var guard = find(GearReadout.describe(stack,p,false),"guard").getFirst().getArgs();
            test.assertTrue(guard[0].equals(shield.arc) && guard[2].equals(shield.precisionEnd),"arc/window "+type);
        }
        test.succeed();
    }

    @GameTest(template="empty", batch="gear_readout")
    public static void rawGapAndSpeedFloor(GameTestHelper test) {
        var p = AssemblyInputs.artisan(test,"miner");
        var type = EquipmentTemplate.PICKAXE;
        var inputs = new ArrayList<ItemStack>();
        for (int i=0;i<type.size();++i)
            inputs.add(type.options(i).stream().max(java.util.Comparator.comparingInt(PartGrades::grade)).orElseThrow());
        var gear=type.assemble(inputs);
        int grade=Equipment.level(gear);
        test.assertTrue(grade>11,"high-grade test pick "+grade);
        for (int gap:new int[]{8,9,10,11}) {
            PlayerState.setSkill(p,"mining",grade-gap);
            var lines=GearReadout.describe(gear,p,false);
            var args=find(lines,"gap").getFirst().getArgs();
            test.assertTrue(args[0].equals(gap) && args[1].equals(Math.min(gap,10)),"displayed gap "+gap);
            var speeds=find(lines,"dig_pair").getFirst().getArgs();
            double now=Double.parseDouble((String)speeds[1]), trained=Double.parseDouble((String)speeds[2]);
            test.assertTrue(now>0 && Math.abs(now-trained*.25)<.01,"speed "+gap);
        }
        var sword=Equipment.create("sword","iron");
        PlayerState.setSkill(p,"attack",Equipment.level(sword)-1);
        var lines=GearReadout.describe(sword,p,true);
        var pair=find(lines,"melee_pair").getFirst().getArgs();
        test.assertTrue(!pair[0].equals(pair[1]) && !pair[2].equals(pair[3])
                && !find(lines,"weapon_locked").isEmpty() && find(lines,"heavy").isEmpty(),"locked sword comparison");
        PlayerState.setSkill(p,"attack",Equipment.level(sword));
        lines=GearReadout.describe(sword,p,true);
        test.assertTrue(find(lines,"weapon_locked").isEmpty() && !find(lines,"heavy").isEmpty(),"trained sword locked");
        test.succeed();
    }
}
