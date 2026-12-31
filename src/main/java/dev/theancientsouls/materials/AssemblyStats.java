package dev.theancientsouls.materials;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.equipment.LocalArmor;
import dev.theancientsouls.equipment.Specialization;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.traits.MaterialTraits;
import dev.theancientsouls.traits.RangedTraits;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.ItemAbilities;
import static dev.theancientsouls.materials.AssemblyMenu.text;

/** Same projections in the workshop summary and the comparison tooltip. */
final class AssemblyStats {
    static int grade(ItemStack stack) {
        return Equipment.isEquipment(stack) ? Equipment.level(stack) : PartGrades.grade(stack);
    }

    static Component largestGap(Player player, ItemStack gear) {
        int gap=Equipment.skillGap(player,gear);
        if (gap==0) return text("modify_met");
        var names=Component.empty();
        for (String skill : Equipment.skills(gear)) {
            if (Equipment.requirement(gear,skill)-PlayerState.skill(player,skill)!=gap) continue;
            if (!names.getSiblings().isEmpty()) names.append(" / ");
            names.append(Component.translatable("souls.the_ancient_souls.skill."+skill));
        }
        return text("modify_gap",names,gap);
    }

    // Keep one numeric projection for the compact panel and the full hover comparison.
    record Change(String key, Component label, String before, String after, int trend) {
        Component line() {
            return text("modify_compare",label,before,after).withStyle(trend==0 ? ChatFormatting.GRAY :
                    trend>0 ? ChatFormatting.GREEN : ChatFormatting.RED);
        }
    }

    private static Change value(String key, double before, double after, int digits, boolean percent, boolean lower) {
        var a=number(before,digits,percent);
        var b=number(after,digits,percent);
        int trend=a.equals(b) || Double.isNaN(before) || Double.isNaN(after) ? 0 :
                Double.compare(after,before)*(lower ? -1 : 1);
        return new Change(key,text(key.equals("modify_action_4") ? "modify_path_rank" : key),a,b,trend);
    }

    static String number(double n, int digits, boolean percent) {
        if (Double.isNaN(n)) return "—";
        return (digits==0 ? Long.toString(Math.round(n)) : String.format(Locale.ROOT,"%."+digits+"f",n))+(percent?"%":"");
    }

    private static int life(ItemStack part) { return Math.max(0,part.getMaxDamage()-part.getDamageValue()); }

    static List<Change> measures(Player p, ItemStack work, ItemStack result, ItemStack old, ItemStack next) {
        var values=new ArrayList<Change>();
        if (result.isEmpty() || next.isEmpty() || old.isEmpty()) return values;
        if (Equipment.isEquipment(work)) {
            int a=Equipment.skillGap(p,work), b=Equipment.skillGap(p,result);
            if (Equipment.skills(work).contains("attack")) {
                values.add(value("modify_damage",combat(work,a,true),combat(result,b,true),2,false,false));
                values.add(value("modify_speed",combat(work,a,false),combat(result,b,false),2,false,false));
                if (Equipment.isSpear(work) || Equipment.isDagger(work)) {
                    double base=p.getAttribute(Attributes.ENTITY_INTERACTION_RANGE).getBaseValue();
                    values.add(value("reach",reach(work,base),reach(result,base),2,false,false));
                }
                var rules=Rules.forPlayer(p);
                double cost=heavyCost(rules,a,work), nextCost=heavyCost(rules,b,result);
                if (!Double.isNaN(cost) || !Double.isNaN(nextCost))
                    values.add(value("modify_heavy",cost,nextCost,0,false,true));
            }
            if (work.getItem() instanceof ArmorItem armor) {
                var from=LocalArmor.describe(p,work,armor.getEquipmentSlot());
                var to=LocalArmor.describe(p,result,armor.getEquipmentSlot());
                values.add(value("reduction",from.reduction()*100,to.reduction()*100,1,true,false));
                values.add(value("toughness",from.toughness(),to.toughness(),2,false,false));
                values.add(value("modify_defense",from.efficiency(),to.efficiency(),0,true,false));
            }
            if (work.getItem() instanceof ShieldItem)
                values.add(value("modify_block",blockCost(p,work,a),blockCost(p,result,b),0,true,true));
            if (work.getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem) {
                values.add(value("shot_damage",shotDamage(work,a),shotDamage(result,b),0,true,false));
                values.add(value("shot_speed",shotSpeed(work,a),shotSpeed(result,b),0,true,false));
            }
            var template=EquipmentTemplate.forParts(Equipment.parts(result));
            if (template==EquipmentTemplate.AXE || template==EquipmentTemplate.DOUBLE_AXE || template==EquipmentTemplate.PICKAXE) {
                var block=template==EquipmentTemplate.PICKAXE ? Blocks.STONE : Blocks.OAK_LOG;
                var state=block.defaultBlockState();
                values.add(value(block==Blocks.STONE?"stone_speed":"wood_speed",
                        mining(p,work,a,state),mining(p,result,b,state),2,false,false));
            } else if (work.has(net.minecraft.core.component.DataComponents.TOOL) || result.has(net.minecraft.core.component.DataComponents.TOOL))
                values.add(value("modify_dig",SkillEffects.mining(a)*Specialization.mining(work),
                        SkillEffects.mining(b)*Specialization.mining(result),0,true,false));
            values.add(value("gap",a,b,0,false,true));
        }
        values.add(value("durability",life(old),life(next),0,false,false));
        values.add(value("modify_rank",Honing.rank(old),Honing.rank(next),0,false,false));
        values.add(value("modify_power",Honing.power(old),Honing.power(next),0,true,false));
        values.add(value("modify_protection",Honing.protection(old),Honing.protection(next),0,true,false));
        values.add(value("modify_action_4",Honing.specialty(old),Honing.specialty(next),0,false,false));
        // A higher material level can raise requirements, so do not present it as an unconditional gain.
        values.add(new Change("level",text("level"),Integer.toString(grade(work)),Integer.toString(grade(result)),0));
        values.sort(java.util.Comparator.comparing(c -> c.before().equals(c.after())));
        return values;
    }

    static List<Component> details(Player p, ItemStack work, ItemStack result, ItemStack next, List<Change> measures) {
        var lines=new ArrayList<Component>();
        if (measures.isEmpty()) return lines;
        for (var row : measures) lines.add(row.line());
        if (Honing.specialty(next)>0) lines.add(Specialization.of(next).description(Honing.specialty(next)));
        if (!Equipment.isEquipment(work)) return lines;
        for (String skill : Equipment.skills(result)) {
            int have=PlayerState.skill(p,skill), need=Equipment.requirement(result,skill);
            lines.add(text("modify_skill",Component.translatable("souls.the_ancient_souls.skill."+skill),
                    have,Equipment.requirement(work,skill),need)
                    .withStyle(need>have ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
        }
        lines.add(largestGap(p,result).copy().withStyle(ChatFormatting.GOLD));
        if (Equipment.broken(result)) lines.add(Equipment.brokenReason(result).withStyle(ChatFormatting.RED));
        return lines;
    }

    // Match Combat.melee: not every item governed by the attack skill supports a heavy blow.
    static double heavyCost(Rules rules, int gap, ItemStack gear) {
        if (gap > 0 || Equipment.broken(gear) || !(Equipment.isSpear(gear) || Equipment.isDagger(gear)
                || gear.canPerformAction(ItemAbilities.SWORD_SWEEP) || gear.canPerformAction(ItemAbilities.AXE_DIG)))
            return Double.NaN;
        return SkillEffects.heavyCost(rules,gap,gear);
    }

    private static int shotDamage(ItemStack gear, int gap) {
        return gap > 0 ? SkillEffects.damage(gap) : RangedTraits.damagePercent(gear);
    }

    static double shotSpeed(ItemStack gear, int gap) {
        return gap > 0 ? 100 : Specialization.velocity(gear) * 100;
    }

    // Normal guard relative to two stamina per point blocked. A precise guard halves that cost.
    static double blockCost(Player p, ItemStack gear, int gap) {
        if (Equipment.broken(gear)) return Double.NaN;
        float defense = p == null ? 1 : 1 - .04f * Math.min(10, PlayerState.perk(p,"defense"));
        return SkillEffects.blockCost(gap) * defense * Specialization.guard(gear)
                * dev.theancientsouls.combat.ShieldGuard.staminaFactor(gear);
    }

    static double mining(Player p, ItemStack gear, int gap, BlockState state) {
        if (Equipment.broken(gear)) return Double.NaN;
        double speed=gear.getDestroySpeed(state)*SkillEffects.mining(gap)/100*MaterialTraits.harvestMultiplier(gear,p,state)
                *Specialization.mining(gear);
        return speed;
    }

    static double reach(ItemStack gear,double base) {
        if (Equipment.broken(gear)) return Double.NaN;
        for (var modifier : gear.getAttributeModifiers().modifiers())
            if (modifier.attribute().equals(Attributes.ENTITY_INTERACTION_RANGE)
                    && modifier.slot().test(EquipmentSlot.MAINHAND)) base+=modifier.modifier().amount();
        return base;
    }

    static double combat(ItemStack gear,int gap,boolean damage) {
        if (Equipment.broken(gear)) return Double.NaN;
        var attribute=damage ? Attributes.ATTACK_DAMAGE : Attributes.ATTACK_SPEED;
        double value=damage ? 1 : 4;
        for (var modifier : gear.getAttributeModifiers().modifiers())
            if (modifier.attribute().equals(attribute) && modifier.slot().test(EquipmentSlot.MAINHAND))
                value+=modifier.modifier().amount();
        return value*(damage ? SkillEffects.damage(gap) : SkillEffects.attackSpeed(gap))/100;
    }
}
