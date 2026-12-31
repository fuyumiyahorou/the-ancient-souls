package dev.theancientsouls.illager.raid;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

public final class SiegeTroops {
    private static final String ID=MOD_ID+":siege",CHIEF=ID+"_chief",ORIGIN=ID+"_center",EXIT=ID+"_exit";
    private SiegeTroops() {}

    static boolean member(Mob mob) { return mob.getTags().contains(ID) && mob.getPersistentData().hasUUID(ID); }
    static boolean commander(Mob mob) { return member(mob) && mob.getPersistentData().getBoolean(CHIEF); }
    static boolean retreating(Mob mob) { return member(mob) && mob.getPersistentData().contains(EXIT,Tag.TAG_INT); }

    static void enlist(Mob mob,SiegeData.Battle battle,boolean chief) {
        mob.addTag(ID);
        var tag=mob.getPersistentData();
        tag.putUUID(ID,battle.id);
        tag.putBoolean(CHIEF,chief);
        tag.putLong(ORIGIN,battle.center.asLong());
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        if (mob instanceof Raider raider) {
            raider.setCurrentRaid(null);
            raider.setCanJoinRaid(false);
        }
    }

    static boolean muster(ServerLevel level,SiegeData.Battle b,int command,BlockPos rally,List<? extends Mob> roots) {
        if (b.deployed() || b.warning!=0 || roots==null || roots.isEmpty() || roots.size()>24) return false;
        var all=new ArrayList<Mob>();
        Set<UUID> ids=new HashSet<>();
        for (var root:roots) {
            if (root==null || root.isPassenger()) return false;
            for (var entity:root.getSelfAndPassengers().toList()) {
                if (!(entity instanceof Mob mob) || !mob.isAlive() || mob.isSpawnCancelled()
                        || mob.level()!=level || mob.isAddedToLevel() || !ids.add(mob.getUUID())
                        || all.size()>=48) return false;
                all.add(mob);
            }
        }
        var formation=SiegeGround.formation(level,rally,roots);
        if (formation==null) return false;
        var leader=roots.getFirst();
        for (int i=0;i<roots.size();i++) {
            var root=roots.get(i);
            var pos=formation.get(i);
            float yaw=(float)Math.toDegrees(Math.atan2(pos.getX()-b.center.getX(),b.center.getZ()-pos.getZ()));
            root.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,yaw,0);
            root.getSelfAndPassengers().forEach(parent->parent.getPassengers().forEach(parent::positionRider));
        }
        for (var mob:all) enlist(mob,b,mob==leader);
        boolean complete=false;
        try {
            for (var root:roots) if (!level.tryAddFreshEntityWithPassengers(root)) return false;
            if (all.stream().anyMatch(mob->!mob.isAddedToLevel() || !mob.isAlive())) return false;
            b.deploy(command,formation.getFirst(),leader.getUUID(),ids);
            leader.restrictTo(b.rally,14);
            complete=true;
            return true;
        } finally {
            if (!complete) for (var mob:all) if (mob.isAddedToLevel()) mob.discard();
        }
    }

    static void withdraw(Mob mob,boolean celebrate) {
        if (retreating(mob) || !mob.isAlive()) return;
        mob.setTarget(null);
        mob.setAggressive(false);
        mob.getNavigation().stop();
        mob.setNoAi(true);
        mob.setGlowingTag(false);
        mob.getPersistentData().putInt(EXIT,celebrate ? 200 : 140);
        if (mob instanceof Raider raider) raider.setCelebrating(celebrate);
    }

    private static void depart(Mob mob) {
        var tag=mob.getPersistentData();
        int remaining=tag.getInt(EXIT)-1;
        if (remaining<=0) {
            mob.discard();
            return;
        }
        tag.putInt(EXIT,remaining);
        if (remaining>140 || mob.isPassenger()) return;
        if (mob instanceof Raider raider) raider.setCelebrating(false);
        var center=BlockPos.of(tag.getLong(ORIGIN)).getCenter();
        Vec3 away=mob.position().subtract(center).multiply(1,0,1).normalize();
        mob.setYRot((float)Math.toDegrees(Math.atan2(-away.x,away.z)));
        mob.setYBodyRot(mob.getYRot());
        mob.setDeltaMovement(away.x*.16,mob.getDeltaMovement().y,away.z*.16);
    }

    @SubscribeEvent
    public static void tick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !member(mob) || !mob.isAlive()) return;
        if (retreating(mob)) { depart(mob); return; }
        var tag=mob.getPersistentData();
        var battle=SiegeData.get(level).active.get(tag.getUUID(ID));
        if (battle==null || !battle.army.contains(mob.getUUID())) {
            // A remote unit can wake up after its commander fell, even across a restart.
            withdraw(mob,false);
            return;
        }
        if (mob.getUUID().equals(battle.leader)) {
            if (mob.tickCount%10==0) locate(level,battle,mob);
        } else if (!mob.isPassenger() && (mob.getId()+mob.tickCount)%40==0 && mob.getTarget()==null) {
            Villager nearest=null;
            double best=Double.MAX_VALUE;
            for (var id:battle.villagers) {
                if (!(level.getEntity(id) instanceof Villager v) || !v.isAlive() || !battle.nearby(v.blockPosition()))
                    continue;
                double d=mob.distanceToSqr(v);
                if (d<best) { nearest=v; best=d; }
            }
            if (nearest!=null && best<=24*24 && mob.canAttack(nearest)) mob.setTarget(nearest);
            if (nearest!=null) mob.getNavigation().moveTo(nearest,1);
            else if (level.isPositionEntityTicking(battle.center))
                mob.getNavigation().moveTo(battle.center.getX()+.5,battle.center.getY(),battle.center.getZ()+.5,1);
        }
    }

    static void locate(ServerLevel level,SiegeData.Battle battle,Mob chief) {
        var pos=chief.blockPosition();
        var surface=SiegeGround.surface(level,pos.getX(),pos.getZ());
        if (!battle.rally.closerThan(pos,24) || battle.center.closerThan(pos,28) || level.isVillage(pos)
                || surface==null || surface.getY()-pos.getY()>5 || pos.getY()-surface.getY()>8) {
            // Try neighbouring surface positions if a wall or player now occupies the original rally.
            var safe=SiegeGround.formation(level,battle.rally,List.of(chief));
            if (safe!=null) {
                var target=safe.getFirst();
                chief.getNavigation().stop();
                chief.moveTo(target.getX()+.5,target.getY(),target.getZ()+.5,chief.getYRot(),0);
                chief.setDeltaMovement(Vec3.ZERO);
                chief.resetFallDistance();
                pos=target;
            }
        }
        if (!pos.equals(battle.last)) {
            battle.last=pos.immutable();
            SiegeData.get(level).setDirty();
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void protect(EntityMobGriefingEvent event) {
        if (event.getEntity() instanceof Mob mob && member(mob)) event.setCanGrief(false);
    }

    @SubscribeEvent
    public static void portal(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof Mob mob && member(mob)) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void target(LivingChangeTargetEvent event) {
        if (event.getEntity() instanceof Mob mob && retreating(mob)) event.setNewAboutToBeSetTarget(null);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void damage(LivingIncomingDamageEvent event) {
        if (event.getSource().getEntity() instanceof Mob mob && retreating(mob)) event.setCanceled(true);
    }
}
