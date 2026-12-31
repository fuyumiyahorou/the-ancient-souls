package dev.theancientsouls.delve;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The battle owns the room and its roster. Only the marked leader drives its floor. */
public final class DelveWings {
    private static final String LEADER = MOD_ID+":wing_leader";
    private static final String CLOCK = MOD_ID+":wing_clock";
    private static final String PHASE = MOD_ID+":wing_phase";
    private static final String CAST = MOD_ID+":wing_cast";
    private static final String NOVICE = MOD_ID+":delve_novice";
    private static final String TEXT = "wings."+MOD_ID+".";
    static final int WINDUP = 32, RECOVERY = 16;

    private DelveWings() {}

    public static List<Mob> create(ServerLevel level, int rank, int wing) {
        return create(level,rank,wing,false);
    }

    static List<Mob> create(ServerLevel level,int rank,int wing,boolean training) {
        if (rank < 1 || rank > 3 || wing < 0 || wing > 2) return List.of();
        if (training && (rank!=1 || wing>1)) return List.of();
        var leader = guard(level,rank,wing,true);
        if (leader == null) return List.of();
        if (training) {
            leader.getPersistentData().putBoolean(NOVICE,true);
            leader.getAttribute(Attributes.MAX_HEALTH).setBaseValue(12+2*wing);
            leader.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(2);
            leader.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(.18);
            leader.setHealth(leader.getMaxHealth());
        }
        if (wing != 2) return List.of(leader);
        var escort = guard(level,rank,wing,false);
        return escort == null ? List.of() : List.of(leader,escort);
    }

    private static Mob guard(ServerLevel level, int rank, int wing, boolean leader) {
        // No FinalizeSpawn, default bow, generated armour, transformations or ranged AI.
        var type = switch (leader ? rank : rank == 1 ? 3 : rank-1) {
            case 1 -> EntityType.BOGGED;
            case 2 -> EntityType.WITHER_SKELETON;
            default -> EntityType.STRAY;
        };
        var mob = type.create(level);
        if (mob == null) return null;
        var data = mob.getPersistentData();
        data.putBoolean(MOD_ID+":elite_checked",true);
        data.putBoolean(LEADER,leader);
        mob.setCustomName(Component.translatable(TEXT+(leader ? "guard."+rank+"."+wing : "escort."+rank))
                .withStyle(!leader ? ChatFormatting.GRAY : rank==1 ? ChatFormatting.YELLOW :
                        rank==2 ? ChatFormatting.GOLD : ChatFormatting.LIGHT_PURPLE));
        mob.setCustomNameVisible(true);
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(leader ? 16+rank*6+wing*2 : 8+rank*2);
        mob.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(leader ? 2+rank : 2);
        mob.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(leader ? .20+.012*rank : .25);
        mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(leader ? .24+.08*rank : 0);
        mob.setHealth(mob.getMaxHealth());
        return mob;
    }

    public static void reset(Mob mob) {
        var data = mob.getPersistentData();
        data.remove(CLOCK);
        data.remove(CAST);
        data.remove(PHASE);
    }

    static int approach(int rank) { return 56-4*rank; }

    public static void tick(ServerLevel level, Mob mob, BlockPos center, int rank, int wing, ServerPlayer target) {
        var data = mob.getPersistentData();
        if (!data.getBoolean(LEADER) || !mob.isAlive() || mob.level()!=level) return;
        int time = data.getInt(CLOCK)+1;
        int warn = approach(rank)+(data.getBoolean(NOVICE)?24:0);
        if (time >= warn+WINDUP+RECOVERY) {
            data.remove(CLOCK);
            data.putBoolean(PHASE,!data.getBoolean(PHASE));
            mob.setNoAi(false);
            return;
        }
        data.putInt(CLOCK,time);
        if (time < warn || time > warn+WINDUP) return;
        int left = warn+WINDUP-time;
        if (left != WINDUP && left != 16 && left != 6 && left != 0) return;
        var pattern = DelveWingsPattern.choose(rank,wing,data.getBoolean(PHASE));
        if (left == WINDUP) {
            mob.getNavigation().stop();
            mob.lookAt(target,180,60);
            mob.setNoAi(true);
            mob.playSound(SoundEvents.AMETHYST_BLOCK_CHIME,1.1F,.72F);
            data.put(CAST,new CompoundTag());
        }
        if (!data.contains(CAST)) return;
        var roster = data.getCompound(CAST);
        if (left == 0) {
            // Retire before invoking damage hooks. They may change participation or kill the caster.
            data.remove(CAST);
            mob.swing(InteractionHand.MAIN_HAND,true);
            mob.playSound(SoundEvents.PLAYER_ATTACK_SWEEP,1.1F,.72F);
        } else if (left == 6) mob.playSound(SoundEvents.AMETHYST_BLOCK_CHIME,1.1F,1.65F);
        var base = center.getBottomCenter();
        // Damage hooks can teleport or disconnect a participant during this loop.
        for (var player : left == 0 ? List.copyOf(level.players()) : level.players()) {
            if (!mob.isAlive()) break;
            if (player.level()!=level || !DelveBattle.inside(player,center) || player.hasDisconnected()
                    || mob.isAlliedTo(player) || player.isAlliedTo(mob)) continue;
            String key = player.getStringUUID();
            var pos = player.position().subtract(base);
            if (left == WINDUP) {
                var mark = new CompoundTag();
                mark.putInt("Session",player.getId());
                mark.putDouble("X",pos.x);
                mark.putDouble("Z",pos.z);
                roster.put(key,mark);
            }
            var mark = roster.getCompound(key);
            if (!mark.contains("Session") || mark.getInt("Session") != player.getId()) continue;
            double x = mark.getDouble("X"), z = mark.getDouble("Z");
            if (left != 0) {
                pattern.trace(level,player,base,x,z,left);
            } else if (pattern.hit(pos.x,pos.y,pos.z,x,z) && mob.hasLineOfSight(player)
                    && level.clip(new ClipContext(mob.position().add(0,1,0),player.position().add(0,.9,0),
                            ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mob)).getType()==HitResult.Type.MISS) {
                strike(level,mob,player,rank,wing);
            }
        }
    }

    private static void strike(ServerLevel level, Mob mob, ServerPlayer player, int rank, int wing) {
        level.sendParticles(ParticleTypes.CRIT,player.getX(),player.getY(.5),player.getZ(),9,.3,.4,.3,.1);
        boolean novice=mob.getPersistentData().getBoolean(NOVICE);
        if (!player.hurt(level.damageSources().mobAttack(mob),novice?2:2+rank) || !player.isAlive() || novice) return;
        if (rank == 1) player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,30),mob);
        if (rank == 2 && !player.fireImmune() && !player.isInWaterOrRain() && !player.hasEffect(MobEffects.FIRE_RESISTANCE))
            player.igniteForSeconds(wing == 2 ? 3 : 2);
        if (rank == 3) player.addEffect(new MobEffectInstance(MobEffects.WEAKNESS,40),mob);
    }
}
