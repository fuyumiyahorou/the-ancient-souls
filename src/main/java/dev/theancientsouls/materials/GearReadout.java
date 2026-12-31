package dev.theancientsouls.materials;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.combat.ShieldGuard;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.equipment.LocalArmor;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.traits.RangedTraits;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import static dev.theancientsouls.materials.AssemblyStats.number;

/** One projection for real stacks, including the assembly table result before it is taken. */
public final class GearReadout {
    private GearReadout() {}

    private static Component line(ChatFormatting color, String key, Object... args) {
        return Component.translatable("gear.the_ancient_souls." + key, args).withStyle(color);
    }

    private static Component fact(String key, Object... args) {
        return line(ChatFormatting.AQUA, key, args);
    }

    public static List<Component> describe(ItemStack stack, Player player, boolean full) {
        var result = new ArrayList<Component>();
        var template = EquipmentTemplate.forStack(stack);
        if (template == null) return result;
        if (template.storage()) {
            int size = Accessories.capacity(stack);
            int limit = template == EquipmentTemplate.BELT ? 8 : 27;
            var material = Accessories.mainMaterial(stack);
            if (size >= limit) result.add(fact("max", limit));
            else if (!material.isEmpty())
                result.add(fact("expand", material.getHoverName(), limit));
            return result;
        }
        var parts = Equipment.parts(stack);
        boolean broken = Equipment.broken(stack);
        int max = stack.getMaxDamage() - 1; // Reserve the final point to keep broken tools repairable.
        int left = Math.max(0, max - stack.getDamageValue());
        result.add(line(broken ? ChatFormatting.RED : 5L * left <= max ? ChatFormatting.YELLOW : ChatFormatting.GOLD,
                "summary", template.label(), PartGrades.level(parts), left, max));
        if (broken) result.add(Equipment.brokenReason(stack).withStyle(ChatFormatting.RED));
        var requirements = Component.empty();
        for (var skill : Equipment.skills(stack)) {
            if (!requirements.getSiblings().isEmpty()) requirements.append(" · ");
            int need = Equipment.requirement(stack, skill);
            var name = Component.translatable("souls.the_ancient_souls.skill." + skill);
            if (player == null) requirements.append(name).append(" " + need);
            else {
                int have = PlayerState.skill(player, skill);
                requirements.append(name.append(" " + have + "/" + need)
                        .withStyle(have < need ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
            }
        }
        int gap = player == null ? 0 : Equipment.skillGap(player, stack);
        if (!broken) performance(result, template, stack, player, gap, full);
        result.add(line(ChatFormatting.GRAY, player == null ? "required" : "skills", requirements));
        if (gap > 0) result.add(line(ChatFormatting.YELLOW, "gap", gap, SkillEffects.penalty(gap)));
        if (full) {
            for (int column = 0; column < template.size(); ++column) {
                int index = template.storageIndex(column);
                if (index >= parts.size()) continue; // Legacy sword with no guard.
                var part = parts.get(index);
                var material = PartGrades.material(part);
                String grid = material == null ? "—" : material.width()+"×"+material.height();
                result.add(line(Equipment.inactive(part) ? ChatFormatting.RED : ChatFormatting.GRAY,
                        "part", template.role(column), part.getHoverName(), PartGrades.grade(part),
                        PartGrades.weight(parts,index), grid));
            }
            result.add(AssemblyMenu.text("part_grid_hint").withStyle(ChatFormatting.GRAY));
        }
        return result;
    }

    private static void performance(List<Component> rows, EquipmentTemplate type, ItemStack stack,
                                    Player p, int gap, boolean full) {
        if (type.armor()) {
            if (gap > 0 && stack.getItem() instanceof ArmorItem armor) {
                var now = LocalArmor.describe(p,stack,armor.getEquipmentSlot());
                var trained = now.atFullSkill();
                rows.add(fact("armor_pair",number(now.reduction()*100,2,true),number(trained.reduction()*100,2,true),
                        number(now.toughness(),2,false),number(trained.toughness(),2,false)));
            }
            return;
        }
        var guard = ShieldGuard.of(stack);
        if (guard != null) {
            String cost = number(AssemblyStats.blockCost(p,stack,gap),0,true);
            rows.add(gap > 0 ? fact("guard_pair",guard.arc,cost,number(AssemblyStats.blockCost(p,stack,0),0,true),
                    guard.precisionEnd) : fact("guard",guard.arc,cost,guard.precisionEnd));
            rows.add(fact("precise"));
            if (full) rows.add(fact("shield", number(100*(1+guard.mobility),0,true),
                    number(100*guard.wear*ShieldGuard.materialCost(stack),0,true)));
            return;
        }
        if (Equipment.skills(stack).contains("attack")) {
            double reach = p == null ? 3 : p.getAttribute(Attributes.ENTITY_INTERACTION_RANGE).getBaseValue();
            String damage = number(AssemblyStats.combat(stack,gap,true),2,false);
            String speed = number(AssemblyStats.combat(stack,gap,false),2,false);
            rows.add(gap > 0 ? fact("melee_pair",damage,number(AssemblyStats.combat(stack,0,true),2,false),
                    speed,number(AssemblyStats.combat(stack,0,false),2,false)) : fact("melee",damage,speed));
            if (gap > 0) rows.add(line(ChatFormatting.YELLOW, type == EquipmentTemplate.TRIDENT || type == EquipmentTemplate.MACE
                    ? "effects_locked" : "weapon_locked"));
            rows.add(fact("reach",number(AssemblyStats.reach(stack,reach),2,false)));
            if (full && stack.canPerformAction(net.neoforged.neoforge.common.ItemAbilities.SHIELD_BLOCK))
                rows.add(fact("precise"));
            if (full && p != null) {
                double cost = AssemblyStats.heavyCost(Rules.forPlayer(p),gap,stack);
                if (Double.isFinite(cost)) rows.add(fact("heavy",number(cost,0,false)));
            }
            if (full && gap > 0) rows.add(fact("combat_scale",SkillEffects.damage(gap),SkillEffects.attackSpeed(gap)));
        }
        switch (type) {
            case BOW, CROSSBOW -> {
                int trained = RangedTraits.damagePercent(stack);
                String speed = number(AssemblyStats.shotSpeed(stack,0),0,true);
                if (gap > 0) {
                    rows.add(fact("ranged_pair",number(SkillEffects.damage(gap),0,true),number(trained,0,true),
                            number(AssemblyStats.shotSpeed(stack,gap),0,true),speed));
                    rows.add(line(ChatFormatting.YELLOW,"effects_locked"));
                } else rows.add(fact("ranged",trained,speed));
            }
            case AXE, DOUBLE_AXE, PICKAXE, SHOVEL, HOE, SHEARS -> {
                var block = switch (type) {
                    case AXE, DOUBLE_AXE -> Blocks.OAK_LOG;
                    case PICKAXE -> Blocks.STONE;
                    case SHOVEL -> Blocks.DIRT;
                    case SHEARS -> Blocks.OAK_LEAVES;
                    default -> Blocks.HAY_BLOCK;
                };
                if (p != null) {
                    String speed = number(AssemblyStats.mining(p,stack,gap,block.defaultBlockState()),2,false);
                    rows.add(gap > 0 ? fact("dig_pair",block.getName(),speed,
                            number(AssemblyStats.mining(p,stack,0,block.defaultBlockState()),2,false))
                            : fact("dig",block.getName(),speed,SkillEffects.mining(gap)));
                }
            }
            case FISHING_ROD -> rows.add(fact("fish"));
            case FLINT_AND_STEEL -> rows.add(fact("ignite"));
            case BRUSH -> rows.add(fact("brush"));
            default -> { }
        }
    }
}
