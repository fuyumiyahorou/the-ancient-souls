package dev.theancientsouls.events;

import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.mixin.SpawnBudgetAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A timed push towards a defended bed or a local wave of archers. No Raid or chunk ticket. */
@EventBusSubscriber(modid=MOD_ID)
public final class Incursion {
    private static final String KEY=MOD_ID+":incursion";
    private static final ResourceLocation NO_REINFORCEMENTS=ResourceLocation.fromNamespaceAndPath(MOD_ID,"no_reinforcements");
    private Incursion() {}

    static void pulse(ServerLevel level,SpawnBudgetAccess state) {
        var site=Incidents.current(level);
        if (site==null || !site.type().combat() || level.players().isEmpty()) return;
        long age=level.getGameTime()-site.start();
        int stage=WorldPressure.stage(level);
        int interval=100-(stage-2)*15;
        if (age<0 || age%interval!=1) return;
        var players=level.players();
        boolean siege=site.type()==Incidents.Type.SIEGE;
        for (int i=0;i<players.size();i++) {
            var p=players.get((int)((age/interval+i)%players.size()));
            if (!WorldEvents.eligible(p) || p.getAbilities().flying || p.isFallFlying()
                    || !(siege?site.defending(p.blockPosition()):site.contains(p.blockPosition()))) continue;
            if (level.getEntitiesOfClass(Mob.class,new AABB(site.center()).inflate(site.radius(),64,site.radius()),
                    m->m.getTags().contains(KEY) && m.isAlive()).size()>=stage+2) return;
            attempt(level,state,site,p,RandomSource.create(level.getSeed()^site.id()^age));
            return;
        }
    }

    static boolean outside(ServerLevel level,Incidents.Site site,BlockPos pos) {
        return site.contains(pos) && pos.distSqr(site.center())>=24*24 && level.isInWorldBounds(pos)
                && level.getWorldBorder().isWithinBounds(pos) && Incidents.exposed(level,pos)
                && !level.isCloseToVillage(pos,2)
                && level.getEntitiesOfClass(AbstractVillager.class,new AABB(pos).inflate(24)).isEmpty();
    }

    private static void attempt(ServerLevel level,SpawnBudgetAccess state,Incidents.Site site,
                                ServerPlayer player,RandomSource random) {
        boolean siege=site.type()==Incidents.Type.SIEGE;
        var origin=siege?site.center():player.blockPosition();
        var source=level.getChunkSource();
        for (int i=0;i<24;i++) {
            double angle=random.nextDouble()*Math.PI*2;
            int r=25+random.nextInt(14);
            int x=origin.getX()+(int)Math.round(Math.cos(angle)*r);
            int z=origin.getZ()+(int)Math.round(Math.sin(angle)*r);
            var chunk=source.getChunkNow(x>>4,z>>4);
            if (chunk==null || !level.isNaturalSpawningAllowed(chunk.getPos())
                    || !state.ancient$budget(MobCategory.MONSTER,chunk.getPos())) continue;
            var pos=new BlockPos(x,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)+1,z);
            var at=pos.getBottomCenter();
            if (player.distanceToSqr(at)>4096 || level.getSharedSpawnPos().closerToCenterThan(at,24)
                    || level.getNearestPlayer(at.x,at.y,at.z,24.01,false)!=null || !outside(level,site,pos)) continue;
            var table=source.getGenerator().getMobsAt(level.getBiome(pos),level.structureManager(),MobCategory.MONSTER,pos);
            EntityType<? extends Mob> type=null;
            for (var entry:EventHooks.getPotentialSpawns(level,MobCategory.MONSTER,pos,table).unwrap()) {
                if (entry.getWeight().asInt()<=0) continue;
                if (siege) {
                    if (entry.type==EntityType.HUSK) { type=EntityType.HUSK; break; }
                    if (entry.type==EntityType.ZOMBIE) type=EntityType.ZOMBIE;
                } else {
                    if (entry.type==EntityType.STRAY) { type=EntityType.STRAY; break; }
                    if (entry.type==EntityType.SKELETON) type=EntityType.SKELETON;
                }
            }
            if (type==null || !SpawnPlacements.isSpawnPositionOk(type,level,pos)
                    || !SpawnPlacements.checkSpawnRules(type,level,MobSpawnType.NATURAL,pos,level.random)
                    || !level.noCollision(type.getSpawnAABB(at.x,at.y,at.z))
                    || !state.ancient$potential(type,pos,chunk)) continue;
            var mob=type.create(level);
            if (mob==null) return;
            mob.moveTo(at.x,at.y,at.z,random.nextFloat()*360,0);
            if (!EventHooks.checkSpawnPosition(mob,level,MobSpawnType.NATURAL)) return;
            EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(pos),MobSpawnType.NATURAL,
                    siege?new Zombie.ZombieGroupData(false,false):null);
            if (mob.isSpawnCancelled() || mob.getSpawnType()!=MobSpawnType.NATURAL
                    || !mob.blockPosition().equals(pos) || mob.hasCustomName() || mob.isPersistenceRequired()
                    || !state.ancient$budget(MobCategory.MONSTER,chunk.getPos())
                    || !state.ancient$potential(type,pos,chunk)) return;
            enlist(mob,site);
            if (level.addFreshEntity(mob)) {
                state.ancient$account(mob,chunk);
                mob.setTarget(player);
            }
            return;
        }
    }

    static void enlist(Mob mob,Incidents.Site site) {
        mob.addTag(KEY);
        mob.getPersistentData().putLong(KEY,site.id());
        mob.setCanPickUpLoot(false);
        if (mob instanceof Zombie zombie) {
            zombie.setCanBreakDoors(false);
            // Explicitly suppress vanilla hard-mode reinforcements outside the live budget.
            var summons=zombie.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE);
            if (summons!=null) summons.addOrReplacePermanentModifier(new AttributeModifier(
                    NO_REINFORCEMENTS,-1,AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        } else if (mob instanceof AbstractSkeleton) {
            // No Flame arrows igniting TNT near a base.
            mob.setItemSlot(EquipmentSlot.MAINHAND,Items.BOW.getDefaultInstance());
        }
    }

    private static Incidents.Site live(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) return null;
        var site=Incidents.active(level,mob.blockPosition());
        return site!=null && site.type().combat() && site.id()==mob.getPersistentData().getLong(KEY)?site:null;
    }

    private static boolean allowed(Incidents.Site site,Mob mob,net.minecraft.world.entity.LivingEntity victim) {
        return site!=null && victim instanceof ServerPlayer p && mob.level()==p.level()
                && WorldEvents.eligible(p) && site.contains(p.blockPosition());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void grief(EntityMobGriefingEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.getTags().contains(KEY)) event.setCanGrief(false);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void targeting(LivingChangeTargetEvent event) {
        var next=event.getNewAboutToBeSetTarget();
        if (next!=null && event.getEntity() instanceof Mob mob && mob.getTags().contains(KEY)
                && !allowed(live(mob),mob,next)) event.setNewAboutToBeSetTarget(null);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void boundary(LivingIncomingDamageEvent event) {
        if (event.getSource().getEntity() instanceof Mob mob && mob.getTags().contains(KEY)
                && !allowed(live(mob),mob,event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent public static void tick(EntityTickEvent.Pre event) {
        if (event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel level
                && mob.getTags().contains(KEY)) maintain(level,mob);
    }

    static void maintain(ServerLevel level,Mob mob) {
        var site=live(mob);
        if (site==null) {
            mob.setTarget(null);
            mob.setLastHurtByMob(null);
            mob.getNavigation().stop();
            mob.removeTag(KEY);
            mob.getPersistentData().remove(KEY);
            return;
        }
        if (mob.getTarget()!=null && !allowed(site,mob,mob.getTarget())) mob.setTarget(null);
        if ((mob.tickCount+mob.getId())%20!=0) return;
        level.sendParticles(ParticleTypes.ANGRY_VILLAGER,mob.getX(),mob.getEyeY()+.35,mob.getZ(),1,0,0,0,0);
        if (mob.getTarget()!=null) return;
        ServerPlayer nearest=null;
        double distance=64*64;
        for (var player:level.players()) {
            if (!allowed(site,mob,player) || mob.distanceToSqr(player)>=distance) continue;
            nearest=player;
            distance=mob.distanceToSqr(player);
        }
        if (nearest!=null) mob.setTarget(nearest);
    }
}
