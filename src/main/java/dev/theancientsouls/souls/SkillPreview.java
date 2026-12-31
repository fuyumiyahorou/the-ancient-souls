package dev.theancientsouls.souls;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.neoforged.neoforge.common.ItemAbilities;

/** A read-only, one-level projection. No temporary changes to a player's skills or gear. */
public record SkillPreview(ItemStack item, int current, int next, int gap, int nextGap, List<Change> changes) {
    public record Change(String key, int before, int after, boolean percent) {}
    public int penalty() { return SkillEffects.penalty(gap); }
    public int nextPenalty() { return SkillEffects.penalty(nextGap); }

    private static boolean matches(ItemStack item, String skill) {
        return !item.isEmpty() && Equipment.isEquipment(item) && Equipment.skills(item).contains(skill)
                && Equipment.level(item)>0;
    }

    private static ItemStack find(Player p, String skill) {
        if (matches(p.getMainHandItem(), skill)) return p.getMainHandItem();
        if (matches(p.getOffhandItem(), skill)) return p.getOffhandItem();
        for (ItemStack armor : p.getArmorSlots()) if (matches(armor, skill)) return armor;
        for (ItemStack item : p.getInventory().items) if (matches(item, skill)) return item;
        return ItemStack.EMPTY;
    }

    public static SkillPreview of(Player p, int index) {
        String id = Souls.IDS.get(index);
        int level = PlayerState.skill(p, id);
        int next = level < Souls.limit(false,index) ? level+1 : level;
        ItemStack item = find(p,id);
        int gap = Equipment.skillGap(p,item);
        int after = Equipment.skillGap(p,item,id,next);
        var values = new ArrayList<Change>(5);
        if (!item.isEmpty() && !Equipment.broken(item)) {
            boolean chopping = item.canPerformAction(ItemAbilities.AXE_DIG);
            boolean combat = Equipment.skills(item).contains("attack");
            if (combat || id.equals("agility")) {
                values.add(factor("damage", gap, after, SkillEffects::damage));
                if (combat && item.getAttributeModifiers().modifiers().stream().anyMatch(e ->
                        e.attribute().equals(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED)
                        && e.slot().test(EquipmentSlot.MAINHAND))) {
                    values.add(factor("speed", gap, after, SkillEffects::attackSpeed));
                }
                if (gap == 0 && (chopping || item.canPerformAction(ItemAbilities.SWORD_SWEEP)
                        || Equipment.isSpear(item) || Equipment.isDagger(item))) {
                    var rules = Rules.forPlayer(p);
                    values.add(new Change("heavy", SkillEffects.heavyCost(rules, gap, item),
                            SkillEffects.heavyCost(rules, after, item), false));
                }
            }
            if (chopping || id.equals("mining") || id.equals("farming") || item.canPerformAction(ItemAbilities.SHEARS_DIG))
                values.add(factor("mining", gap, after, SkillEffects::mining));
            if (item.getItem() instanceof ArmorItem) values.add(factor("armor",gap,after,SkillEffects::armor));
            if (item.getItem() instanceof ShieldItem) values.add(factor("block",gap,after,SkillEffects::blockCost));
        }
        int perk = PlayerState.perk(p,id);
        switch (id) {
            case "agility" -> values.addFirst(new Change("dodge", SkillEffects.dodgeCooldown(level),
                    SkillEffects.dodgeCooldown(next), false));
            case "gathering" -> {
                values.addFirst(new Change("load",SkillEffects.loadLimit(level),SkillEffects.loadLimit(next),false));
                values.add(factor("fishing",level,next,SkillEffects::baitReduction));
                values.add(factor("skinning",level,next,n -> SkillEffects.skinChance(n,perk)));
            }
            case "farming" -> values.addFirst(factor("fertilize",level,next,SkillEffects::growthChance));
            case "crafting" -> {
                values.add(new Change("batch",SkillEffects.batchLimit(level),SkillEffects.batchLimit(next),false));
                values.add(factor("repair",level,next,n -> SkillEffects.repairPercent(n,perk)));
            }
            case "enchanting" -> {
                values.add(factor("recover",level,next,SkillEffects::recoveryDiscount));
                values.add(new Change("brew",SkillEffects.brewTicks(level,perk),SkillEffects.brewTicks(next,perk),false));
            }
        }
        return new SkillPreview(item,level,next,gap,after,List.copyOf(values));
    }

    private static Change factor(String key, int before, int after, IntUnaryOperator effect) {
        return new Change(key,effect.applyAsInt(before),effect.applyAsInt(after),true);
    }
}
