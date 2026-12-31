package dev.theancientsouls.combat;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.PartGrades;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Values are relative to a vanilla block. Preserve a vanilla shield or a sword guard verbatim. */
public enum ShieldGuard {
    ROUND(140,14,.72f,1.18f,.12),
    KITE(180,10,1f,1f,0),
    TOWER(220,8,1.18f,.64f,-.28);

    public final int arc, precisionEnd;
    public final float cost, wear;
    public final double mobility;
    private final double threshold;
    private static final ResourceLocation MOVEMENT=ResourceLocation.fromNamespaceAndPath(MOD_ID,"shield_weight");

    ShieldGuard(int arc,int precisionEnd,float cost,float wear,double mobility) {
        this.arc=arc;
        this.precisionEnd=precisionEnd;
        this.cost=cost;
        this.wear=wear;
        this.mobility=mobility;
        threshold=Math.cos(Math.toRadians(arc*.5));
    }

    public static ShieldGuard of(ItemStack stack) {
        if (!(stack.getItem() instanceof ShieldItem) || !Fittings.fitted(stack)) return null;
        return switch (Fittings.shieldType(stack)) {
            case ROUND_SHIELD -> ROUND;
            case TOWER_SHIELD -> TOWER;
            default -> KITE;
        };
    }

    public static float staminaFactor(ItemStack stack) {
        var profile=of(stack);
        return profile==null?1:profile.cost*materialCost(stack);
    }

    public static float materialCost(ItemStack stack) {
        var parts=Equipment.parts(stack);
        if (parts.isEmpty()) return 1;
        return Math.clamp(1f+(8-PartGrades.grade(parts.getFirst()))*.014f,.75f,1.12f);
    }

    static void coverage(LivingShieldBlockEvent event,Player player) {
        if (!player.isBlocking()) return;
        var guard=of(player.getUseItem());
        if (guard==null || guard==KITE) return;
        DamageSource source=event.getDamageSource();
        if (source.is(DamageTypeTags.BYPASSES_SHIELD)
                || source.getDirectEntity() instanceof AbstractArrow arrow && arrow.getPierceLevel()>0) return;
        Vec3 pos=source.getSourcePosition();
        if (pos==null) return;
        var horizontal=pos.subtract(player.position()).multiply(1,0,1);
        if (horizontal.lengthSqr()<1.0e-8) return;
        var facing=Vec3.directionFromRotation(0,player.getYHeadRot());
        boolean covered=facing.dot(horizontal.normalize())>=guard.threshold;
        if (guard==ROUND && !covered) event.setBlocked(false);
        if (guard==TOWER && covered && !event.getOriginalBlock()) event.setBlocked(true);
    }

    static void movement(Player player) {
        var speed=player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed==null) return;
        var guard=!player.isSpectator() && player.isBlocking()?of(player.getUseItem()):null;
        double value=guard==null?0:guard.mobility;
        var old=speed.getModifier(MOVEMENT);
        if (value==0) {
            if (old!=null) speed.removeModifier(MOVEMENT);
        } else if (old==null || old.amount()!=value) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(MOVEMENT,value,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }
}
