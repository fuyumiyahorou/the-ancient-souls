package dev.theancientsouls.souls;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.core.PlayerState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** Resolve the real opponent once, before armour and body-part allocation. */
final class SlayerSkills {
    static final int MAX_RANK = 5;
    static final int OFFENSE = 3;
    static final int DEFENSE = 2;

    private SlayerSkills() {}

    static String id(Affinity affinity) {
        return switch (affinity) {
            case ILLAGER -> "slayer_illager";
            case CURSE -> "slayer_curse";
            case MYTH -> "slayer_myth";
            case NATURE -> "slayer_nature";
            case ENDER -> "slayer_ender";
            case GOLD -> "slayer_gold";
            case AQUATIC -> "slayer_aquatic";
        };
    }

    private static int ranks(ServerPlayer player, LivingEntity opponent) {
        int total = 0;
        for (var affinity : Affinity.of(opponent))
            total += Math.min(MAX_RANK, PlayerState.perk(player, id(affinity)));
        return total;
    }

    private static LivingEntity attacker(DamageSource source) {
        if (source.getEntity() instanceof LivingEntity cause) return cause;
        var direct = source.getDirectEntity();
        if (direct instanceof Projectile projectile && projectile.getOwner() instanceof LivingEntity shooter)
            return shooter;
        if (direct instanceof EvokerFangs fangs) return fangs.getOwner();
        if (direct instanceof AreaEffectCloud cloud) return cloud.getOwner();
        return direct instanceof LivingEntity living ? living : null;
    }

    static void apply(LivingIncomingDamageEvent event) {
        var target = event.getEntity();
        if (target.level().isClientSide || event.getAmount() <= 0) return;
        var attacker = attacker(event.getSource());
        if (attacker == null || attacker == target) return;
        int percent;
        if (attacker instanceof ServerPlayer player && !player.isSpectator())
            percent = OFFENSE * ranks(player, target);
        else if (target instanceof ServerPlayer player && !player.isSpectator())
            percent = -DEFENSE * ranks(player, attacker);
        else return;
        if (percent != 0) event.setAmount(event.getAmount() * ((100 + percent) / 100f));
    }
}
