package dev.theancientsouls.realms;

import dev.theancientsouls.delve.DelveBattle;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A sealed wing has one keeper. Its cast belongs to the live encounter, never to a player. */
@EventBusSubscriber(modid=MOD_ID)
public final class RealmWings {
    private static final String MARK = MOD_ID+":realm_keeper", CLOCK = MARK+"_clock", CAST = MARK+"_cast";
    static final String TEXT = "realm_wings."+MOD_ID+".";
    static final int REST = 16;

    private RealmWings() {}

    public static List<Mob> create(ServerLevel level,RealmSite site,int wing) {
        if (wing < 0 || wing > 2) return List.of();
        Mob guard = switch (site.kind()) {
            case 1 -> EntityType.DROWNED.create(level);
            case 2 -> EntityType.PIGLIN_BRUTE.create(level);
            default -> EntityType.ENDERMITE.create(level);
        };
        if (guard==null) return List.of();
        guard.getPersistentData().putBoolean(MARK,true);
        guard.getPersistentData().putBoolean(MOD_ID+":elite_checked",true);
        guard.setPersistenceRequired();
        guard.setCanPickUpLoot(false);
        guard.setCustomNameVisible(true);
        guard.setCustomName(Component.translatable(TEXT+"name."+site.kind()+"."+wing).withStyle(
                site.kind()==1 ? ChatFormatting.AQUA : site.kind()==2 ? ChatFormatting.GOLD : ChatFormatting.LIGHT_PURPLE));
        if (guard instanceof Drowned drowned) {
            // A dry chamber must not send the drowned looking for water or disable melee in daylight.
            drowned.goalSelector.removeAllGoals(goal -> true);
            drowned.targetSelector.removeAllGoals(goal -> true);
            drowned.goalSelector.addGoal(1,new MeleeAttackGoal(drowned,1,true));
            drowned.setCanBreakDoors(false);
            drowned.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE).setBaseValue(0);
            // Non-damageable sun cover. No modular armour or weapon can be salvaged.
            drowned.setItemSlot(EquipmentSlot.HEAD,Items.SEAGRASS.getDefaultInstance());
            drowned.setDropChance(EquipmentSlot.HEAD,0);
            drowned.updateSwimming();
        } else if (guard instanceof PiglinBrute brute) {
            brute.setImmuneToZombification(true);
        } else {
            guard.getAttribute(Attributes.SCALE).setBaseValue(1.75+.12*wing);
        }
        if (guard.getNavigation() instanceof GroundPathNavigation path) {
            path.setCanOpenDoors(false);
            path.setCanPassDoors(false);
        }
        guard.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING,-1,0,true,false));
        guard.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,-1,0,true,false));
        guard.getAttribute(Attributes.MAX_HEALTH).setBaseValue(19+site.stage()*5+wing*3+site.kind());
        guard.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(2+site.stage());
        guard.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(.205+.013*site.stage()+.008*wing);
        guard.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(.2+.1*site.stage());
        guard.setHealth(guard.getMaxHealth());
        return List.of(guard);
    }

    @SubscribeEvent
    public static void enderman(LivingChangeTargetEvent event) {
        if (event.getEntity() instanceof EnderMan enderman && event.getNewAboutToBeSetTarget() instanceof Mob target
                && target.getType()==EntityType.ENDERMITE && target.getPersistentData().getBoolean(MARK)) {
            event.setCanceled(true);
            // EnderMan sets its aggression flag and speed bonus before Mob posts the event.
            // Keep an existing unrelated target, or undo both side effects on an idle Enderman.
            if (enderman.getTarget()==null && event.getOriginalAboutToBeSetTarget()!=null) enderman.setTarget(null);
        }
    }

    public static void reset(Mob mob) {
        mob.getPersistentData().remove(CLOCK);
        mob.getPersistentData().remove(CAST);
    }

    static int approach(int stage) { return 56-5*stage; }
    static int warning(int stage) { return 46-2*stage; }

    private static boolean inside(ServerLevel level,Mob guard,BlockPos center,ServerPlayer player) {
        return player!=null && player.level()==level && !player.hasDisconnected() && DelveBattle.inside(player,center)
                && !player.isAlliedTo(guard) && !guard.isAlliedTo(player);
    }

    public static void tick(ServerLevel level,Mob mob,BlockPos center,RealmSite site,int wing,ServerPlayer target) {
        var data = mob.getPersistentData();
        if (!mob.isAlive() || mob.level()!=level || !data.getBoolean(MARK)) return;
        if (mob.isOnFire()) mob.clearFire();
        int time = data.getInt(CLOCK)+1;
        int windup = warning(site.stage()), left = approach(site.stage())+windup-time;
        if (left<=-REST) {
            reset(mob);
            mob.setNoAi(false);
            return;
        }
        data.putInt(CLOCK,time);
        if (left>windup || left<0) return;
        var art = RealmWingsArt.of(site.kind(),wing);
        boolean start=left==windup;
        if (start) {
            mob.getNavigation().stop();
            mob.lookAt(target,180,60);
            mob.setNoAi(true);
            mob.playSound(art.sound(),1,.68f);
            var cast = new CompoundTag();
            cast.putDouble("SourceX",mob.getX());
            cast.putDouble("SourceZ",mob.getZ());
            var roster = new ListTag();
            for (var player : level.players()) if (inside(level,mob,center,player)) {
                var mark = new CompoundTag();
                mark.putUUID("Player",player.getUUID());
                mark.putInt("Entity",player.getId());
                art.lock(mark,player.position(),center.getBottomCenter(),site.variant());
                roster.add(mark);
            }
            cast.put("Roster",roster);
            data.put(CAST,cast);
        }
        boolean pulse = start || left==24 || left==14 || left==5;
        boolean sample = art==RealmWingsArt.COALS && left%5==0 || art==RealmWingsArt.SONAR && left<14;
        if (!pulse && left!=0 && !sample) return;
        if (!data.contains(CAST)) return;
        var cast=data.getCompound(CAST);
        if (left==0) {
            data.remove(CAST);
            mob.swing(InteractionHand.MAIN_HAND,true);
            mob.playSound(SoundEvents.PLAYER_ATTACK_SWEEP,1,.9f);
        } else if (left==14) mob.playSound(art.sound(),1,1.7f);
        var origin=new Vec3(cast.getDouble("SourceX"),center.getY(),cast.getDouble("SourceZ"));
        for (var element : cast.getList("Roster",Tag.TAG_COMPOUND)) {
            if (!mob.isAlive()) break;
            var mark=(CompoundTag)element;
            if (!mark.hasUUID("Player") || mark.getBoolean("Gone")) continue;
            var player=level.getServer().getPlayerList().getPlayer(mark.getUUID("Player"));
            if (!inside(level,mob,center,player) || player.getId()!=mark.getInt("Entity")) {
                mark.putBoolean("Gone",true);
                continue;
            }
            art.sample(mark,player.position(),left);
            if (pulse) {
                art.show(level,player,mark,origin,center.getBottomCenter(),site.variant(),left);
            } else if (left==0 && !art.safe(mark,player,origin,site.variant())
                    && mob.hasLineOfSight(player) && level.clip(new ClipContext(mob.position().add(0,mob.getBbHeight()*.5,0),
                    player.position().add(0,.9,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mob)).getType()==HitResult.Type.MISS) {
                level.sendParticles(ParticleTypes.CRIT,player.getX(),player.getY(.5),player.getZ(),8,.3,.35,.3,.1);
                if (player.hurt(level.damageSources().mobAttack(mob),2+site.stage()) && player.isAlive())
                    art.effect(level,mob,player,origin,center);
            }
        }
    }
}
