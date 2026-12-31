package dev.theancientsouls.combat;

import dev.theancientsouls.equipment.Equipment;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;

/** One server-selected motion. Angles are half-widths measured from the wielder's look vector. */
enum Stroke {
    CUT(58, 0, 2, 1, 7),
    RETURN(52, 0, 2, 1, 7),
    THRUST(12, 0, 0, 1.35f, 7),
    CLEAVE(32, 0.35, 1, 1, 9),
    CHOP(16, 0.35, 0, 1.25f, 10),
    HEAVY(12, 0, 0, 1.8f, 11),
    JAB(9, 0, 0, 1, 8),
    LUNGE(9, 0, 0, 1.15f, 9),
    DRIVE(9, 0, 0, 1.8f, 11),
    SLICE(35, 0, 0, 1, 5),
    RIPOSTE(25, 0, 0, 1.15f, 5),
    PLUNGE(12, 0, 0, 1.8f, 8);

    private final double cosine, reachPenalty;
    private final int bystanders;
    final float multiplier;
    final int ticks;

    Stroke(double halfAngle, double reachPenalty, int bystanders, float multiplier, int ticks) {
        this.cosine = Math.cos(Math.toRadians(halfAngle));
        this.reachPenalty = reachPenalty;
        this.bystanders = bystanders;
        this.multiplier = multiplier;
        this.ticks = ticks;
    }

    static Stroke next(ItemStack weapon, int step, boolean heavy) {
        if (Equipment.isSpear(weapon)) return heavy ? DRIVE : step % 2 == 0 ? JAB : LUNGE;
        if (Equipment.isDagger(weapon)) return heavy ? PLUNGE : step % 2 == 0 ? SLICE : RIPOSTE;
        if (heavy) return HEAVY;
        if (!weapon.canPerformAction(ItemAbilities.SWORD_SWEEP)) return step % 2 == 0 ? CLEAVE : CHOP;
        return switch (step % 3) {
            case 0 -> CUT;
            case 1 -> RETURN;
            default -> THRUST;
        };
    }

    boolean sweeps() { return bystanders > 0; }
    boolean finisher() { return multiplier > 1; }

    private double reach(double range) { return Math.max(0, range - reachPenalty); }

    LivingEntity aim(ServerPlayer p, double range) {
        Vec3 start = p.getEyePosition(), ray = p.getLookAngle().scale(reach(range));
        var hit = ProjectileUtil.getEntityHitResult(p.level(), p, start, start.add(ray),
            p.getBoundingBox().expandTowards(ray).inflate(1),
            e -> e instanceof LivingEntity && e.isAlive() && e.isPickable() && !e.isSpectator(), 0);
        return hit != null && hit.getEntity() instanceof LivingEntity target ? target : null;
    }

    boolean reaches(ServerPlayer p, LivingEntity target) {
        return reaches(p, target, p.entityInteractionRange());
    }

    boolean reaches(ServerPlayer p, LivingEntity target, double range) {
        if (target == p || target.level() != p.level() || !target.isAlive() || target.isSpectator() || !target.isAttackable()
                || !target.isPickable() || !p.canAttack(target) || p.isAlliedTo(target) || target.isAlliedTo(p)
                || target instanceof OwnableEntity pet && p.getUUID().equals(pet.getOwnerUUID())
                || target instanceof Player victim && !p.canHarmPlayer(victim)
                || !p.level().getWorldBorder().isWithinBounds(target.blockPosition())) return false;
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        double reach = reach(range);
        var box = target.getBoundingBox();
        if (box.contains(eye)) return true;
        if (box.distanceToSqr(eye) > reach * reach) return false;
        // A spear follows a single line, never a cone or a client-picked enemy
        // behind a nearer body. Even a friendly creature can obstruct the tip.
        if ((this == JAB || this == LUNGE || this == DRIVE) && aim(p, range) != target) return false;
        // Use the actual contact point for aimed hits, including short mobs and targets above/below.
        Vec3 contact = box.clip(eye, eye.add(look.scale(reach))).orElseGet(() -> {
            // A sweep may miss the aim ray. Measure reach along the same ray used for
            // the cover check, not to a nearer corner hidden behind another block.
            Vec3 center = new Vec3(target.getX(), Mth.clamp(eye.y, box.minY, box.maxY), target.getZ());
            return box.clip(eye, center).orElse(center);
        });
        if (eye.distanceToSqr(contact) > reach * reach || contact.subtract(eye).normalize().dot(look) < cosine)
            return false;
        // A fence or wall can extend half a block into a cell above its own.
        // Query world-space collision shapes, including those overhangs. Give
        // axis-aligned queries thickness but keep the actual contact ray exact.
        var bounds = new AABB(eye, contact).inflate(1.0E-6);
        for (var shape : p.level().getBlockCollisions(p, bounds))
            if (shape.clip(eye, contact, BlockPos.ZERO) != null) return false;
        return true;
    }

    List<LivingEntity> neighbors(ServerPlayer p, LivingEntity primary, double range) {
        return p.level().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(reach(range)),
                e -> e != primary && !(e instanceof ArmorStand) && reaches(p, e, range))
            .stream().sorted(Comparator.comparingDouble(e -> e.distanceToSqr(p))).limit(bystanders).toList();
    }
}
