package dev.theancientsouls.expedition;

import dev.theancientsouls.events.EventEncounters;
import dev.theancientsouls.expedition.Hunters.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/** Idle motes identify the species independently of attacks. Keep vanilla movement and targeting. */
final class HunterTactics {
    private static final String READY = Hunters.HUNTER + "_ready";
    private static final String AIM = Hunters.HUNTER + "_aim";

    private HunterTactics() {}

    static void tick(Mob mob, ServerLevel level, Kind kind, long now) {
        var data = mob.getPersistentData();
        if (mob.tickCount % 20 < 5)
            level.sendParticles(kind.particle, mob.getX(), mob.getY(.72), mob.getZ(),
                    2, mob.getBbWidth() * .28, mob.getBbHeight() * .16, mob.getBbWidth() * .28, .02);
        long ready = data.getLong(READY);
        if (ready > now && ready - now <= kind.cooldown) return;
        if (!(mob.getTarget() instanceof Player player) || !player.isAlive() || player.isSpectator() || player.isCreative()
                || player.level() != level || player.distanceToSqr(mob) > kind.reach * kind.reach || !mob.hasLineOfSight(player)
                || EventEncounters.retreat(mob,player)) {
            if (data.contains(AIM)) {
                data.remove(AIM);
                data.putLong(READY, now + kind.cooldown);
            }
            return;
        }
        if (!data.contains(AIM)) {
            if (kind == Kind.NIGHT && (!mob.onGround() || player.distanceToSqr(mob) < 4 || lit(level, player))) return;
            var aim = new CompoundTag();
            aim.putUUID("Target", player.getUUID());
            aim.putLong("At", now + kind.windup);
            aim.putDouble("X", player.getX());
            aim.putDouble("Y", player.getY());
            aim.putDouble("Z", player.getZ());
            data.put(AIM, aim);
            return;
        }
        var aim = data.getCompound(AIM);
        long remain = aim.getLong("At") - now;
        boolean same = aim.hasUUID("Target") && player.getUUID().equals(aim.getUUID("Target"));
        if (same && remain > 0 && remain <= kind.windup) {
            mob.getLookControl().setLookAt(player, 20, 20);
            if (EventEncounters.id(mob)>0) {
                var from=player.getEyePosition();
                var path=mob.getEyePosition().subtract(from);
                for (int i=1;i<7;i++) {
                    double fraction=(i+1-(double)remain/kind.windup)/7;
                    var mote=from.add(path.scale(kind==Kind.RIFT ? fraction : 1-fraction));
                    level.sendParticles(kind.particle,mote.x,mote.y,mote.z,1,.05,.05,.05,.005);
                }
            }
            return;
        }
        data.remove(AIM);
        data.putLong(READY, now + kind.cooldown);
        // Unloaded fights cannot accumulate attacks or move an old cast onto a new target.
        if (!same || remain > 0 || remain < -4) return;
        var spot = new Vec3(aim.getDouble("X"), aim.getDouble("Y"), aim.getDouble("Z"));
        switch (kind) {
            case NIGHT -> {
                if (lit(level, player) || !mob.onGround()) return;
                var pounce = spot.subtract(mob.position()).multiply(1,0,1).normalize().scale(.72);
                mob.setDeltaMovement(pounce.x, .38, pounce.z);
                mob.hasImpulse = true;
            }
            case ECHO -> {
                if (player.position().distanceToSqr(spot) > 2.25) return;
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 45, 1), mob);
                player.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 80), mob);
            }
            case EMBER -> {
                if (player.isBlocking() || player.hasEffect(MobEffects.FIRE_RESISTANCE)
                        || player.fireImmune() || player.isInWaterOrRain()) return;
                player.igniteForSeconds(3);
            }
            case RIFT -> {
                if (player.isShiftKeyDown() || player.isPassenger() || player.isFallFlying()) return;
                var pull = mob.position().subtract(player.position()).multiply(1,0,1).normalize().scale(.34);
                if (EventEncounters.id(mob)>0 && !EventEncounters.safePull(level,player,pull)) return;
                var next = BlockPos.containing(player.position().add(pull.scale(4))).below();
                // Do not pull over a ledge or force a chunk load at an island edge.
                if (!level.hasChunkAt(next) || !level.getBlockState(next).isSolidRender(level, next)) return;
                player.push(pull.x, 0, pull.z);
                player.hurtMarked = true;
            }
        }
    }

    private static boolean lit(ServerLevel level, Player player) {
        return level.getBrightness(LightLayer.BLOCK, player.blockPosition()) >= 8;
    }

}
