package dev.theancientsouls.golden.tribe;

import dev.theancientsouls.golden.court.Succession;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.BossEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Keep the brute's brain and hostility. A chieftain marks a fixed attack footprint before striking. */
final class TribalChief extends PiglinBrute {
    final Tribe tribe;
    private final ServerBossEvent bar;
    private final Set<ServerPlayer> tracking=new HashSet<>();
    private int rest=35,windup;
    private Vec3 start,axis,mark;

    TribalChief(EntityType<? extends TribalChief> type,Level level,Tribe tribe) {
        super(type,level);
        this.tribe=tribe;
        setPersistenceRequired();
        setCanPickUpLoot(false);
        getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        xpReward=36;
        equip(EquipmentSlot.HEAD,Tribe.kit("golden_helmet"));
        equip(EquipmentSlot.CHEST,Tribe.kit(tribe.armor+"_chestplate"));
        equip(EquipmentSlot.MAINHAND,tribe.weapon(true));
        equip(EquipmentSlot.OFFHAND,new ItemStack(tribe.post));
        bar=level.isClientSide ? null : new ServerBossEvent(getDisplayName(),switch (tribe) {
            case REDGOLD -> BossEvent.BossBarColor.YELLOW;
            case BLOODFANG -> BossEvent.BossBarColor.RED;
            case ASH -> BossEvent.BossBarColor.GREEN;
            case BLACKROCK -> BossEvent.BossBarColor.BLUE;
            case FURNACE -> BossEvent.BossBarColor.PURPLE;
        },BossEvent.BossBarOverlay.PROGRESS);
    }

    private void equip(EquipmentSlot slot,ItemStack stack) {
        setItemSlot(slot,stack);
        setDropChance(slot,0);
    }

    @Override public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        tracking.add(player);
    }

    @Override public void stopSeenByPlayer(ServerPlayer player) {
        tracking.remove(player);
        super.stopSeenByPlayer(player);
        bar.removePlayer(player);
    }

    @Override public void onRemovedFromLevel() {
        if (bar!=null) bar.removeAllPlayers();
        tracking.clear();
        super.onRemovedFromLevel();
    }

    @Override protected void customServerAiStep() {
        var seat=Succession.home(this);
        if (seat!=null && !getBrain().hasMemoryValue(MemoryModuleType.HOME))
            getBrain().setMemory(MemoryModuleType.HOME,GlobalPos.of(level().dimension(),seat));
        super.customServerAiStep();
        ServerLevel level=(ServerLevel)level();
        bar.setProgress(getHealth()/getMaxHealth());
        if (tickCount%10==0) {
            bar.setName(getDisplayName());
            for (var player:tracking) {
                if (distanceToSqr(player)<18*18 && hasLineOfSight(player)) bar.addPlayer(player);
                else bar.removePlayer(player);
            }
        }
        if (seat!=null && !seat.closerToCenterThan(position(),14)) {
            getNavigation().moveTo(seat.getX()+.5,seat.getY(),seat.getZ()+.5,1.1);
            getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
            windup=0;
            rest=30;
            return;
        }
        if (rest>0) { rest--; return; }
        if (windup==0) {
            if (!(getTarget() instanceof Player target) || !valid(target) || distanceToSqr(target)>81) return;
            start=position();
            mark=target.position();
            axis=mark.subtract(start).multiply(1,0,1).normalize();
            if (axis.lengthSqr()<.5) axis=new Vec3(0,0,1);
            windup=tribe==Tribe.BLOODFANG ? 22 : 32;
            playSound(SoundEvents.PIGLIN_BRUTE_ANGRY,1,.8f);
        }
        getNavigation().stop();
        getBrain().setMemoryWithExpiry(MemoryModuleType.ATTACK_COOLING_DOWN,true,12);
        getLookControl().setLookAt(mark.x,mark.y+1,mark.z);
        if (windup%5==2) warn(level);
        if (--windup>0) return;
        rest=getHealth()<=getMaxHealth()/2 ? 43 : 68;
        if (distanceToSqr(start)>9) return;
        swing(InteractionHand.MAIN_HAND);
        playSound(SoundEvents.ANVIL_LAND,.65f,1.4f);
        for (var p:level.getEntitiesOfClass(Player.class,getBoundingBox().inflate(14,4,14),this::valid)) {
            if (!catches(tribe,p.position().subtract(start),axis,mark.subtract(start))) continue;
            if (!p.hurt(damageSources().mobAttack(this),tribe.grade+4)) continue;
            switch (tribe) {
                case REDGOLD -> p.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN,60,0),this);
                case BLOODFANG -> heal(3);
                case ASH -> p.addEffect(new MobEffectInstance(MobEffects.BLINDNESS,36,0),this);
                case BLACKROCK -> p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,60,1),this);
                case FURNACE -> p.igniteForSeconds(3);
            }
        }
    }

    private boolean valid(Player p) {
        return p.isAlive() && !p.isCreative() && !p.isSpectator() && canAttack(p) && hasLineOfSight(p);
    }

    static boolean catches(Tribe tribe,Vec3 d,Vec3 axis,Vec3 mark) {
        double along=d.dot(axis),side=Math.abs(d.x*axis.z-d.z*axis.x);
        if (Math.abs(d.y)>2.25) return false;
        return switch (tribe) {
            case REDGOLD -> along>=0 && along<=6 && side<=1.9;
            case BLOODFANG -> along>=0 && along<=10 && side<=.95;
            case ASH -> d.subtract(mark).horizontalDistanceSqr()<=2.25*2.25;
            case BLACKROCK -> d.horizontalDistanceSqr()<=25 && Math.min(side,Math.abs(along))<=.9;
            case FURNACE -> d.horizontalDistanceSqr()>=4 && d.horizontalDistanceSqr()<=36;
        };
    }

    private void warn(ServerLevel level) {
        // Sparse grid is sampled with the exact hit test. Neither particles nor the attack modify blocks.
        Vec3 lateral=new Vec3(axis.z,0,-axis.x);
        int back=tribe==Tribe.BLACKROCK || tribe==Tribe.FURNACE ? -6 : 0;
        for (int u=back;u<=11;u++) for (int v=-6;v<=6;v++) {
            if (tribe==Tribe.FURNACE && u*u+v*v>6 && u*u+v*v<25) continue;
            var d=axis.scale(u).add(lateral.scale(v));
            if (!catches(tribe,d,axis,mark.subtract(start))) continue;
            var at=start.add(d);
            level.sendParticles(switch (tribe) {
                case REDGOLD -> ParticleTypes.CRIT;
                case BLOODFANG -> ParticleTypes.CRIMSON_SPORE;
                case ASH -> ParticleTypes.WARPED_SPORE;
                case BLACKROCK -> ParticleTypes.SOUL_FIRE_FLAME;
                case FURNACE -> ParticleTypes.FLAME;
            },at.x,at.y+.2,at.z,1,.05,.04,.05,.01);
        }
    }
}
