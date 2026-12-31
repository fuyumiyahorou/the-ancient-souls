package dev.theancientsouls.illager.raid;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.illager.army.IllagerArmy;
import dev.theancientsouls.illager.raid.SiegeData.Battle;
import dev.theancientsouls.illager.raid.SiegeData.Outcome;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class VillageSieges {
    private static final String TEXT="siege."+MOD_ID+".";
    private static Factory factory;
    private VillageSieges() {}

    @FunctionalInterface
    public interface Factory {
        /** First root is the commander. Mounted units return only their saddled root. */
        List<? extends Mob> create(ServerLevel level,BlockPos rally,int command);
    }

    public static void army(Factory creator) { factory=creator; }
    public static void register(IEventBus bus) {
        NeoForge.EVENT_BUS.register(VillageSieges.class);
        NeoForge.EVENT_BUS.register(SiegeTroops.class);
    }

    public static boolean member(Mob mob) { return SiegeTroops.member(mob); }
    public static boolean commander(Mob mob) { return SiegeTroops.commander(mob); }
    public static boolean retreating(Mob mob) { return SiegeTroops.retreating(mob); }

    private static boolean allowed(ServerLevel level) {
        return level.dimension()==Level.OVERWORLD && level.dimensionType().hasRaids()
                && level.getDifficulty()!=Difficulty.PEACEFUL && !level.getGameRules().getBoolean(GameRules.RULE_DISABLE_RAIDS);
    }

    private static boolean present(ServerPlayer p) {
        return !(p instanceof FakePlayer) && !p.isSpectator() && p.isAlive() && !p.hasDisconnected();
    }

    /** The vanilla Bad Omen conversion and the 600-tick, milk-cancellable Raid Omen remain intact. */
    public static void omen(ServerPlayer player,BlockPos pos) {
        var level=player.serverLevel();
        if (!present(player) || !player.hasEffect(MobEffects.RAID_OMEN) || !allowed(level)
                || !pos.equals(player.getRaidOmenPosition())) return;
        if (start(level,pos,false)!=null) {
            player.awardStat(Stats.RAID_TRIGGER);
            CriteriaTriggers.RAID_OMEN.trigger(player);
        }
    }

    /** Stop saved wave timers when loading a pre-rework world. Do not convert old waves to new rewards. */
    public static void retireOld(Raid raid) {
        for (var raider:raid.getAllRaiders()) {
            raider.setCurrentRaid(null);
            raider.setCanJoinRaid(false);
            raider.setCelebrating(false);
        }
        raid.stop();
    }

    // Uses the occupied vanilla village POIs, rather than counting decorative beds or player buildings.
    @Nullable static BlockPos village(ServerLevel level,BlockPos pos) {
        if (!level.isPositionEntityTicking(pos) || !level.isVillage(pos)) return null;
        var points=level.getPoiManager().getInRange(type->type.is(PoiTypeTags.VILLAGE),pos,64,
                PoiManager.Occupancy.IS_OCCUPIED).toList();
        if (points.isEmpty()) return null;
        Vec3 sum=Vec3.ZERO;
        for (var record:points) {
            var at=record.getPos();
            sum=sum.add(at.getX(),at.getY(),at.getZ());
        }
        var center=BlockPos.containing(sum.scale(1.0/points.size()));
        return level.isPositionEntityTicking(center) ? center : null;
    }

    static Set<UUID> residents(ServerLevel level,BlockPos center) {
        var villagers=new HashSet<UUID>();
        for (var v:level.getEntitiesOfClass(Villager.class,new AABB(center).inflate(64),
                v->v.isAlive() && center.closerThan(v.blockPosition(),64)))
            villagers.add(v.getUUID());
        return villagers;
    }

    @Nullable static Battle start(ServerLevel level,BlockPos pos,boolean natural) {
        if (!allowed(level) || factory==null) return null;
        var center=village(level,pos);
        if (center==null) return null;
        var data=SiegeData.get(level);
        long now=level.getGameTime();
        if (!data.available(center,natural,now)) return null;
        var b=data.begin(center,natural,now,residents(level,center));
        if (b==null) return null;
        if (natural) horn(level,center);
        else muster(level,data,b);
        show(level,b);
        return b;
    }

    static int chance(double difficulty) {
        return difficulty<15 ? 0 : Math.clamp((int)(4+(difficulty-15)*.6),4,50);
    }

    // Time can raise the danger of a siege, independently of the resource unlock gates.
    static int command(double difficulty,RandomSource random) {
        int band=0;
        while (band<5 && difficulty>=WorldPressure.threshold(band+1)) band++;
        return switch (IllagerArmy.choose(band,random)) {
            case CAPTAIN -> 0;
            case KNIGHT -> 1;
            case TAMER -> 2;
            case ARCHMAGE -> 3;
            case GENERAL -> 4;
            default -> throw new IllegalStateException("A soldier cannot command an army");
        };
    }

    private static void natural(ServerLevel level) {
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        int chance=chance(WorldPressure.points(level));
        if (chance==0) return;
        var visited=new ArrayList<BlockPos>();
        for (var p:level.players()) {
            if (!present(p) || p.isCreative() || !level.isVillage(p.blockPosition())) continue;
            var center=village(level,p.blockPosition());
            if (center==null || visited.stream().anyMatch(q->q.closerThan(center,SiegeData.SEPARATION))) continue;
            visited.add(center);
            if (level.random.nextInt(100)<chance) start(level,p.blockPosition(),true);
        }
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var level=event.getServer().overworld();
        var data=SiegeData.get(level);
        long now=level.getGameTime();
        if (now%1200==0) {
            data.expire(now);
            if (allowed(level)) natural(level);
        }
        if (data.active.isEmpty()) return;
        for (var battle:List.copyOf(data.active.values())) {
            if (!allowed(level)) {
                resolve(level,battle,data.finish(battle,Outcome.DISMISSED));
                continue;
            }
            if (level.isPositionEntityTicking(battle.center)) {
                if (now%40==0 && battle.villagers.addAll(residents(level,battle.center))) data.setDirty();
                if (battle.warning>0) {
                    battle.warning--;
                    data.setDirty();
                }
                if (!battle.deployed() && battle.warning==0) muster(level,data,battle);
            }
            if (now%10==0 && data.active.get(battle.id)==battle) show(level,battle);
        }
    }

    static void muster(ServerLevel level,SiegeData data,Battle battle) {
        if (battle.deployed() || battle.warning>0 || data.active.get(battle.id)!=battle) return;
        data.setDirty();
        if (battle.retry>0 && --battle.retry>0) return;
        var point=SiegeGround.rally(level,battle.center,battle.failedMusters);
        if (point!=null && factory!=null) {
            int command=command(WorldPressure.points(level),level.random);
            if (SiegeTroops.muster(level,battle,command,point,factory.create(level,point,command))) {
                horn(level,battle.rally);
                return;
            }
        }
        if (++battle.failedMusters<SiegeData.MAX_MUSTERS) {
            battle.retry=SiegeData.RETRY_TICKS;
        } else if (data.finish(battle,Outcome.DISMISSED)==Outcome.DISMISSED) {
            var message=Component.translatable(TEXT+"blocked");
            for (var player:level.players())
                if (present(player) && battle.nearby(player.blockPosition())) player.sendSystemMessage(message);
        }
    }

    private static void horn(ServerLevel level,BlockPos pos) {
        level.playSound(null,pos,SoundEvents.RAID_HORN.value(),SoundSource.HOSTILE,5f,1f);
    }

    static void show(ServerLevel level,Battle b) {
        var bar=b.bar;
        if (!b.deployed()) {
            bar.setName(b.warning>0 ? Component.translatable(TEXT+"warning",(b.warning+19)/20,
                    b.center.getX(),b.center.getZ()) : Component.translatable(TEXT+"assembling",b.center.getX(),b.center.getZ()));
            bar.setProgress((float)b.warning/SiegeData.WARNING);
        } else if (level.getEntity(b.leader) instanceof Mob chief && chief.isAlive()) {
            var pos=chief.blockPosition();
            bar.setName(Component.translatable(TEXT+"leader",chief.getDisplayName(),pos.getX(),pos.getY(),pos.getZ()));
            bar.setProgress(Math.clamp(chief.getHealth()/chief.getMaxHealth(),0f,1f));
        } else {
            bar.setName(Component.translatable(TEXT+"missing",b.last.getX(),b.last.getY(),b.last.getZ()));
        }
        for (var viewer:List.copyOf(bar.getPlayers()))
            if (viewer.level()!=level || !present(viewer) || !b.nearby(viewer.blockPosition())) bar.removePlayer(viewer);
        for (var p:level.players()) if (present(p) && b.nearby(p.blockPosition())) bar.addPlayer(p);
    }

    private static void resolve(ServerLevel level,Battle b,Outcome outcome) {
        if (outcome==Outcome.NONE) return;
        for (var id:b.army)
            if (level.getEntity(id) instanceof Mob mob) SiegeTroops.withdraw(mob,outcome==Outcome.LOST);
        if (outcome==Outcome.DISMISSED) return;
        boolean won=outcome==Outcome.VICTORY;
        var announcement=Component.translatable(TEXT+(won ? "victory" : "lost"));
        for (var player:level.players()) {
            if (!present(player) || !b.nearby(player.blockPosition())) continue;
            player.sendSystemMessage(announcement);
            if (won && b.heroes.contains(player.getUUID())) {
                player.addEffect(new MobEffectInstance(MobEffects.HERO_OF_THE_VILLAGE,48000,0,false,false,true));
                player.awardStat(Stats.RAID_WIN);
                CriteriaTriggers.RAID_WIN.trigger(player);
            }
        }
    }

    @SubscribeEvent
    public static void help(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || !member(mob) || retreating(mob)
                || !(mob.level() instanceof ServerLevel level) || !(event.getNewDamage()>0)
                || !(event.getSource().getEntity() instanceof ServerPlayer p) || !present(p)
                || p.isCreative() || p.level()!=level) return;
        var data=SiegeData.get(level);
        for (var b:data.active.values())
            if (b.army.contains(mob.getUUID()) && b.nearby(p.blockPosition()) && b.heroes.add(p.getUUID())) data.setDirty();
    }

    // Drops follow a confirmed death even with doMobLoot disabled. A cancelled LivingDeathEvent
    // or a missing level entity can therefore never settle the siege.
    @SubscribeEvent(receiveCanceled=true)
    public static void death(LivingDropsEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.isDeadOrDying()) casualty(mob);
    }

    @SubscribeEvent
    public static void conversion(LivingConversionEvent.Post event) {
        if (event.getEntity() instanceof Villager v) casualty(v);
    }

    @SubscribeEvent
    public static void removed(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.getRemovalReason()==Entity.RemovalReason.KILLED) casualty(mob);
    }

    static void casualty(Mob mob) {
        if (!(mob instanceof Villager) && !member(mob) || !(mob.level() instanceof ServerLevel level)
                || level.dimension()!=Level.OVERWORLD || !level.getServer().isSameThread()) return;
        var data=SiegeData.get(level);
        if (data.active.isEmpty()) return;
        for (var b:List.copyOf(data.active.values())) {
            if (mob instanceof Villager && b.villagers.size()==1 && b.villagers.contains(mob.getUUID()))
                b.villagers.addAll(residents(level,b.center));
            resolve(level,b,data.casualty(b,mob.getUUID()));
        }
    }
}
