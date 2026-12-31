package dev.theancientsouls.expedition;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

@EventBusSubscriber(modid=MOD_ID)
public final class WitherArts {
    private static final String READY=MOD_ID+":wither_ready";
    private static final String SOUL=MOD_ID+":soul_fire";
    private static final String VOID=MOD_ID+":void_skull";
    private static final String FUSE=MOD_ID+":void_fuse";

    private WitherArts() {}

    public static boolean allowRitual(ServerLevel level,BlockPos center) {
        if (level.dimension()!=Level.END || (double)center.getX()*center.getX()
                +(double)center.getZ()*center.getZ()>=1024*1024) return true;
        for (var player:level.getEntitiesOfClass(ServerPlayer.class,new AABB(center).inflate(8)))
            player.displayClientMessage(Component.translatable("message."+MOD_ID+".wither_outer_islands"),true);
        return false;
    }

    @SubscribeEvent
    public static void tick(EntityTickEvent.Post event) {
        var entity=event.getEntity();
        if (!(entity.level() instanceof ServerLevel level) || entity.isRemoved()) return;
        if (entity instanceof WitherBoss boss) advance(level,boss,level.getGameTime());
        else if (entity instanceof WitherSkull skull && skull.getPersistentData().contains(VOID))
            flight(level,skull,level.getGameTime());
        else if (entity instanceof SmallFireball fire && fire.getPersistentData().contains(SOUL)) {
            if (fire.getPersistentData().getLong(SOUL)<level.getGameTime()) fire.discard();
            else level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,fire.getX(),fire.getY(),fire.getZ(),2,.04,.04,.04,.01);
        }
    }

    static void advance(ServerLevel level,WitherBoss boss,long now) {
        if (boss.tickCount%5!=0 || !boss.isAlive() || boss.isNoAi() || boss.getInvulnerableTicks()>0) return;
        var data=boss.getPersistentData();
        long wait=data.getLong(READY)-now;
        if (wait>0 && wait<=160 || !(boss.getTarget() instanceof Player player)
                || !player.isAlive() || player.isSpectator() || player.isCreative() || player.level()!=level
                || boss.distanceToSqr(player)>20*20 || !boss.hasLineOfSight(player)) return;
        var kind=BossIdentities.of(boss);
        if (kind==null) return;
        var spot=player.getBoundingBox().getCenter();
        if (kind.dimension()==Level.NETHER && spot.subtract(boss.position()).horizontalDistanceSqr()<36) return;
        data.putLong(READY,now+(kind.dimension()==Level.OVERWORLD ? 160 : 120));
        launch(level,boss,kind.dimension(),spot);
    }

    static void launch(ServerLevel level,WitherBoss boss,ResourceKey<Level> form,Vec3 spot) {
        var from=boss.getEyePosition();
        var aim=spot.subtract(from).normalize();
        level.playSound(null,boss.blockPosition(),SoundEvents.WITHER_SHOOT,SoundSource.HOSTILE,1,1);
        if (form==Level.NETHER) {
            // At the minimum horizontal range (6), two adjacent paths are over 1.8 blocks apart.
            for (int i=-2;i<=2;i++) {
                var fire=new SmallFireball(level,boss,aim.yRot(i*.32f));
                fire.setPos(from);
                fire.getPersistentData().putLong(SOUL,level.getGameTime()+50);
                level.addFreshEntity(fire);
            }
        } else if (form==Level.END) {
            var skull=new WitherSkull(level,boss,aim);
            skull.setPos(from);
            skull.setDangerous(true);
            var lock=skull.getPersistentData();
            // A dangerous skull accelerates more slowly in air. Leave room for 20 blocks plus its fuse.
            lock.putLong(VOID,level.getGameTime()+160);
            lock.putDouble("VoidX",spot.x);
            lock.putDouble("VoidY",spot.y);
            lock.putDouble("VoidZ",spot.z);
            level.addFreshEntity(skull);
        } else {
            // Normal skulls keep their own impact, damage and block-protection rules.
            for (int i=-1;i<=1;i+=2) {
                var skull=new WitherSkull(level,boss,aim.yRot(i*.11f));
                skull.setPos(from);
                level.addFreshEntity(skull);
            }
        }
    }

    @SubscribeEvent
    public static void impact(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof WitherSkull skull) || !(skull.level() instanceof ServerLevel level)
                || !skull.getPersistentData().contains(VOID)) return;
        event.setCanceled(true);
        arm(skull,event.getRayTraceResult().getLocation(),level.getGameTime());
    }

    private static void arm(WitherSkull skull,Vec3 where,long now) {
        if (skull.getPersistentData().contains(FUSE)) return;
        skull.getPersistentData().putLong(FUSE,now+16);
        skull.setPos(where);
        skull.accelerationPower=0;
        skull.setDeltaMovement(Vec3.ZERO);
        skull.hurtMarked=true;
    }

    // Stop on an early collision or on reaching the original aim. Never retarget a moving player.
    static void flight(ServerLevel level,WitherSkull skull,long now) {
        var data=skull.getPersistentData();
        if (now>data.getLong(VOID)) {
            skull.discard();
            return;
        }
        if (!data.contains(FUSE)) {
            var spot=new Vec3(data.getDouble("VoidX"),data.getDouble("VoidY"),data.getDouble("VoidZ"));
            var gap=spot.subtract(skull.position());
            if (gap.lengthSqr()<.04 || gap.dot(skull.getDeltaMovement())<0)
                arm(skull,gap.lengthSqr()<2 ? spot : skull.position(),now);
            return;
        }
        skull.accelerationPower=0;
        skull.setDeltaMovement(Vec3.ZERO);
        if (now<data.getLong(FUSE)) {
            level.sendParticles(ParticleTypes.REVERSE_PORTAL,skull.getX(),skull.getY(),skull.getZ(),4,.15,.15,.15,.02);
            return;
        }
        skull.discard();
        level.explode(skull,skull.getX(),skull.getY(),skull.getZ(),1.8f,Level.ExplosionInteraction.NONE);
    }
}
