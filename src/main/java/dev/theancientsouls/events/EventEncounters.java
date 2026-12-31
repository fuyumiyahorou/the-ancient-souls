package dev.theancientsouls.events;

import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.expedition.Hunters;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Changes only natural selection. No extra spawn attempts, persistent AI or terrain changes. */
@EventBusSubscriber(modid=MOD_ID)
public final class EventEncounters {
    static final String KEY=MOD_ID+":world_event";
    // NaturalSpawner checks contains(data) again at the pack's actual spawn position.
    // Keep a common instance per weight even when the event list itself is rebuilt.
    private static final Map<Integer,SpawnerData> EXTRA = new HashMap<>();

    private EventEncounters() {}

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void mountain(LevelEvent.PotentialSpawns event) {
        if (event.getMobCategory()!=MobCategory.MONSTER || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension()!=Level.OVERWORLD || !level.getServer().isSameThread()) return;
        var pos=event.getPos();
        if (pos.getY()<96 || WorldEvents.active(level,pos)==null) return;
        long total=0, base=0;
        for (var entry:event.getSpawnerDataList()) {
            total+=entry.getWeight().asInt();
            if (entry.type==RimeLurker.TYPE.get()) {
                if (EXTRA.containsValue(entry)) return;
                base+=entry.getWeight().asInt();
            }
        }
        if (base<=0 || base>=total || total>=Integer.MAX_VALUE || !WorldEvents.habitat(level,pos,EventKind.HUNT)) return;
        // Scale the probability rather than the whole monster budget. Round fractional
        // weights reproducibly at this location without consuming any spawn RNG.
        var rules=WorldEvents.rules();
        double p=Math.min(rules.cap(),rules.multiplier()*base/total);
        double extra=(p*total-base)/(1-p);
        int limit=(int)Math.min(Integer.MAX_VALUE-total,Math.floor((rules.cap()*total-base)/(1-rules.cap())));
        int add=Math.min(limit,(int)Math.floor(extra+Math.floorMod(Mth.getSeed(pos),10_000)/10_000d));
        if (add>0) event.addSpawnerData(EXTRA.computeIfAbsent(add,w -> new SpawnerData(RimeLurker.TYPE.get(),w,1,1)));
    }

    /** Basis points; keep each hunter's original UUID roll, including the fractional band. */
    public static int threshold(Mob mob,int base) {
        if (!(mob.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) return base;
        var pos=mob.blockPosition();
        var window=WorldEvents.active(level,pos);
        if (window==null || !WorldEvents.habitat(level,pos,window.kind())) return base;
        var rules=WorldEvents.rules();
        return Math.min((int)Math.floor(rules.cap()*10_000),(int)Math.round(base*rules.multiplier()));
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void spawn(FinalizeSpawnEvent event) {
        if (!event.isSpawnCancelled() && event.getSpawner()==null && event.getLevel() instanceof ServerLevel)
            mark(event.getEntity(),event.getSpawnType());
    }

    private static boolean species(Mob mob) {
        return mob instanceof RimeLurker || (mob.getType()==EntityType.MAGMA_CUBE || mob.getType()==EntityType.ENDERMAN)
                && mob.hasCustomName() && Hunters.eventSpecies(mob);
    }

    public static boolean mark(Mob mob,MobSpawnType source) {
        if (source!=MobSpawnType.NATURAL || !(mob.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || !species(mob) || mob.isNoAi() || mob.isPersistenceRequired()
                || mob.isPassenger() || mob.getPersistentData().contains(KEY)) return false;
        var pos=mob.blockPosition();
        var window=WorldEvents.active(level,pos);
        var kind=mob instanceof RimeLurker ? EventKind.HUNT : mob instanceof EnderMan ? EventKind.DRIFT : EventKind.TIDE;
        if (window==null || window.kind()!=kind || !WorldEvents.habitat(level,pos,kind)) return false;
        var state=new CompoundTag();
        state.putLong("Id",window.id());
        state.putString("Dimension",level.dimension().location().toString());
        state.put("Damage",new CompoundTag());
        mob.getPersistentData().put(KEY,state);
        return true;
    }

    public static long id(Mob mob) {
        var data=mob.getPersistentData();
        return data.contains(KEY,Tag.TAG_COMPOUND) ? data.getCompound(KEY).getLong("Id") : 0;
    }

    static WorldEvents.Window live(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level) || id(mob)<=0) return null;
        var state=mob.getPersistentData().getCompound(KEY);
        var window=WorldEvents.active(level,mob.blockPosition());
        return window!=null && window.id()==state.getLong("Id")
                && level.dimension().location().toString().equals(state.getString("Dimension")) ? window : null;
    }

    public static boolean retreat(Mob mob,Player player) {
        if (id(mob)<=0) return false;
        var window=live(mob);
        if (window==null || !player.isAlive() || player.isSpectator() || player.isCreative()
                || player.level()!=mob.level() || !window.contains(player.blockPosition())) return true;
        if (window.kind()!=EventKind.HUNT) return false;
        return player.blockPosition().getY()<96 || atCamp(player.level(),player.blockPosition());
    }

    static boolean atCamp(net.minecraft.world.level.Level level,BlockPos pos) {
        for (var at:BlockPos.betweenClosed(pos.offset(-3,-3,-3),pos.offset(3,3,3))) {
            if (pos.distSqr(at)>9) continue;
            if (level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4)!=null
                    && CampfireBlock.isLitCampfire(level.getBlockState(at))) return true;
        }
        return false;
    }

    // Slime.playerTouch attacks independently of the AI target. Cancel before shields,
    // armor wear or post-attack effects, even with one body straddling the boundary.
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void boundary(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof Player p && p.level() instanceof ServerLevel
                && event.getSource().getEntity() instanceof Mob mob && species(mob) && retreat(mob,p))
            event.setCanceled(true);
    }

    private static void clear(Mob mob) {
        if (mob instanceof EnderMan ender) ender.stopBeingAngry();
        else mob.setTarget(null);
        mob.setLastHurtByMob(null);
        mob.getNavigation().stop();
        if (mob instanceof RimeLurker lizard) lizard.breakPursuit();
        else Hunters.interrupt(mob);
    }

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void targeting(LivingChangeTargetEvent event) {
        if (event.getEntity() instanceof Mob mob && event.getNewAboutToBeSetTarget() instanceof Player p
                && mob.level() instanceof ServerLevel && species(mob) && retreat(mob,p)) {
            event.setNewAboutToBeSetTarget(null);
            clear(mob);
        }
    }

    @SubscribeEvent public static void tick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || !species(mob) || id(mob)<=0 || !mob.isAlive()) return;
        if (live(mob)==null) {
            var window=WorldEvents.current(level);
            if (window==null || window.id()!=id(mob)) {
                clear(mob);
                mob.getPersistentData().remove(KEY);
            } else if (mob.getTarget()!=null) clear(mob);
            return;
        }
        if (mob.getTarget() instanceof Player p && retreat(mob,p)) clear(mob);
        if (mob instanceof RimeLurker && (mob.tickCount+mob.getId())%12==0)
            level.sendParticles(ParticleTypes.SNOWFLAKE,mob.getX(),mob.getY()+.12,mob.getZ(),3,.33,.04,.33,.01);
    }

    /** Additional ambient air before insulation and gradual body response. */
    public static float heat(ServerPlayer player) {
        var level=player.serverLevel();
        if (level.dimension()==Level.OVERWORLD) return Incidents.air(player);
        var pos=player.blockPosition();
        if (level.dimension()!=Level.NETHER || WorldEvents.active(level,pos)==null || player.isBlocking()
                || player.fireImmune() || player.hasEffect(MobEffects.FIRE_RESISTANCE)
                || !WorldEvents.habitat(level,pos,EventKind.TIDE)) return 0;
        for (int dy=2;dy<=4;dy++) if (level.getBlockState(pos.above(dy)).canOcclude()) return 0;
        return 8;
    }

    @SubscribeEvent public static void clues(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || (p.tickCount+p.getId())%20!=0
                || p instanceof FakePlayer || p.isSpectator() || p.isCreative() || !p.isAlive()) return;
        var level=p.serverLevel();
        var window=WorldEvents.current(level);
        if (window==null || !window.contains(p.blockPosition()) || !WorldEvents.habitat(level,p.blockPosition(),window.kind())) return;
        var spot=p.position().add(Vec3.directionFromRotation(0,p.getYRot()).scale(2.8));
        switch (window.kind()) {
            case HUNT -> {
                level.sendParticles(p,ParticleTypes.SNOWFLAKE,false,spot.x,spot.y+1.4,spot.z,9,1.7,.7,1.7,.02);
                var forward=Vec3.directionFromRotation(0,p.getYRot()+50);
                for (int step=-1;step<=1;step++) {
                    var trail=spot.add(forward.scale(step*.7));
                    var floor=BlockPos.containing(trail).below();
                    if (level.hasChunkAt(floor) && level.getBlockState(floor).isFaceSturdy(level,floor,Direction.UP))
                        level.sendParticles(p,ParticleTypes.WHITE_ASH,false,trail.x,trail.y+.08,trail.z,4,.11,.01,.07,0);
                }
            }
            case TIDE -> level.sendParticles(p,ParticleTypes.SMALL_FLAME,false,spot.x,spot.y+.4,spot.z,9,1.7,.35,1.7,.025);
            case DRIFT -> level.sendParticles(p,ParticleTypes.REVERSE_PORTAL,false,spot.x,spot.y+1.2,spot.z,12,1.6,.55,1.6,.04);
        }
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void impact(LivingDamageEvent.Post event) {
        if (event.getNewDamage()>0 && event.getEntity() instanceof EnderMan mob && event.getSource().is(DamageTypes.ARROW)
                && event.getSource().getDirectEntity() instanceof AbstractArrow arrow && shoot(arrow,mob)) {
            Hunters.interrupt(mob);
            ((ServerLevel)mob.level()).sendParticles(ParticleTypes.END_ROD,mob.getX(),mob.getEyeY(),mob.getZ(),8,.4,.3,.4,.02);
        }
    }

    /** An open firing lane is the ranged counter. Only an event walker loses its arrow dodge. */
    public static boolean shoot(AbstractArrow arrow,EnderMan mob) {
        if (!(mob.level() instanceof ServerLevel level) || arrow.level()!=level || !mob.isAlive() || arrow.isRemoved()
                || arrow.getType()!=EntityType.ARROW && arrow.getType()!=EntityType.SPECTRAL_ARROW
                || !(arrow.getOwner() instanceof ServerPlayer shooter) || shooter instanceof FakePlayer
                || shooter.distanceToSqr(mob)<64 || shooter.distanceToSqr(mob)>4096
                || !Hunters.eventSpecies(mob) || id(mob)<=0 || retreat(mob,shooter) || shooter.isAlliedTo(mob)
                || !level.hasChunksAt(BlockPos.min(shooter.blockPosition(),mob.blockPosition()),BlockPos.max(shooter.blockPosition(),mob.blockPosition()))
                || !shooter.hasLineOfSight(mob)) return false;
        return true;
    }

    public static boolean safePull(ServerLevel level,Player player,Vec3 pull) {
        if (player.level()!=level || !player.onGround() || player.isPassenger() || player.isFallFlying()
                || player.getAbilities().flying || player.isInFluidType() || pull.y!=0 || !(pull.lengthSqr()<=.11561)
                || !settled(player.getDeltaMovement()) || !settled(player.getKnownMovement())) return false;
        // On ordinary ground drag is at most .60 * .91. With initial speed <= .365
        // the entire unassisted displacement is below .81 blocks. Reserve over two
        // blocks at full force and check the entire swept footprint including edges.
        var box=player.getBoundingBox().expandTowards(pull.scale(6)).inflate(.12,0,.12);
        var low=BlockPos.containing(box.minX,box.minY,box.minZ);
        var high=BlockPos.containing(box.maxX,box.minY,box.maxZ);
        if (!level.hasChunksAt(low,high)) return false;
        for (var at:BlockPos.betweenClosed(low,high)) {
            var floor=at.below();
            var state=level.getBlockState(floor);
            if (!level.getWorldBorder().isWithinBounds(at) || !state.isFaceSturdy(level,floor,Direction.UP)
                    || !(state.getFriction(level,floor,player)<=.60f) || state.is(Blocks.MAGMA_BLOCK)
                    || state.is(Blocks.SLIME_BLOCK) || state.is(Blocks.CACTUS) || !level.getFluidState(at).isEmpty()
                    || level.getBlockState(at).is(net.minecraft.tags.BlockTags.FIRE)) return false;
        }
        return level.noCollision(player,box);
    }

    private static boolean settled(Vec3 motion) {
        return motion.horizontalDistanceSqr()<=.025*.025 && motion.y>=-.1 && motion.y<=.001;
    }
}
