package dev.theancientsouls.abyss.gate;

import dev.theancientsouls.expedition.ThreatLedger;
import dev.theancientsouls.travel.Travel;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.abyss.gate.AbyssGates.text;

/** One attempt per active city. No player roster is needed to enter, reinforce or recover a grave. */
@EventBusSubscriber(modid=MOD_ID)
public final class Encounter {
    private static final String OWNER=MOD_ID+":abyss_attempt";
    private static final ResourceLocation FINALE=ResourceLocation.fromNamespaceAndPath(MOD_ID,"abyss/fragment");
    final GateData.City city;
    final int stage,kind;
    final BlockPos center;
    final Mob boss;
    final Set<UUID> hits=new HashSet<>();

    private Encounter(GateData.City city,Mob boss,int kind) {
        this.city=city;
        this.boss=boss;
        stage=city.won;
        this.kind=kind;
        center=kind==8?city.arena():city.court();
    }

    static Encounter of(GateData data,Mob mob) {
        var tag=mob.getPersistentData();
        if (!tag.contains(OWNER)) return null;
        var battle=data.current.get(tag.getLong(OWNER));
        return battle!=null && battle.boss==mob?battle:null;
    }

    boolean engaged(GateData data,ServerPlayer p) {
        return p!=null && boss.level() instanceof ServerLevel level && ThreatLedger.validParticipant(p,level,boss)
                && AbyssGates.home(data,p)==city && city.inside(p.blockPosition())
                && p.distanceToSqr(Vec3.atCenterOf(center))<=36*36;
    }

    private boolean active(GateData data,ServerLevel level) {
        for (var player:level.players()) if (engaged(data,player)) return true;
        return false;
    }

    static void tick(GateData data,ServerLevel level) {
        if (!data.current.isEmpty()) for (var fight:List.copyOf(data.current.values())) {
            var mob=fight.boss;
            if (level.getDifficulty()==Difficulty.PEACEFUL || !fight.city.fits(level) || !mob.isAlive() || mob.isRemoved()
                    || fight.city.won!=fight.stage || !fight.active(data,level)) {
                data.current.remove(fight.city.key(),fight);
                if (!mob.isRemoved()) mob.discard();
            } else if (mob.distanceToSqr(Vec3.atCenterOf(fight.center))>39*39
                    && level.isPositionEntityTicking(fight.center)) {
                mob.setPos(Vec3.atBottomCenterOf(fight.center));
                mob.setDeltaMovement(Vec3.ZERO);
                mob.fallDistance=0;
            }
        }
        if (level.getDifficulty()==Difficulty.PEACEFUL || level.getGameTime()%10!=0) return;
        for (var p:level.players()) {
            if (!AbyssGates.player(p) || p.isCreative()) continue;
            var city=AbyssGates.home(data,p);
            if (city==null || !city.ready() || city.won>=2 || data.current.containsKey(city.key())
                    || !city.inside(p.blockPosition()) || p.distanceToSqr(Vec3.atCenterOf(city.arena()))>24*24) continue;
            deploy(data,level,city,p);
        }
    }

    static boolean deploy(GateData data,ServerLevel level,GateData.City city,ServerPlayer player) {
        return city.won<2 && deploy(data,level,city,player,city.won==0?city.door.hero():8);
    }

    static boolean deploy(GateData data,ServerLevel level,GateData.City city,ServerPlayer player,int kind) {
        boolean hero=kind!=8;
        var at=hero?city.court():city.arena();
        if (level.dimension()!=AbyssGates.ABYSS || !city.ready() || !city.fits(level) || data.current.containsKey(city.key())
                || data.cities.get(city.key())!=city || !level.isPositionEntityTicking(at)
                || level.getDifficulty()==Difficulty.PEACEFUL) return false;
        if (hero ? city.won==0 ? kind!=city.door.hero() : !city.available(kind) : city.won!=1) return false;
        if (hero?AbyssGates.heroes==null || AbyssGates.heroRewards==null:
                AbyssGates.fragment==null || AbyssGates.fragmentRewards==null) return false;
        var mob=hero?AbyssGates.heroes.create(level,at,kind):AbyssGates.fragment.create(level,at);
        if (mob==null || mob.level()!=level || mob.isAddedToLevel() || !mob.isAlive()) return false;
        var fight=new Encounter(city,mob,kind);
        if (!fight.engaged(data,player)) return false;
        for (var spot:BlockPos.withinManhattan(at,5,1,5)) {
            if (!Travel.clear(level,spot) || !level.isPositionEntityTicking(spot)) continue;
            mob.moveTo(spot.getX()+.5,spot.getY(),spot.getZ()+.5,180,0);
            if (!level.noCollision(mob) || !level.getWorldBorder().isWithinBounds(mob.getBoundingBox())) continue;
            mob.setPersistenceRequired();
            mob.setHealth(mob.getMaxHealth());
            var tag=mob.getPersistentData();
            tag.putLong(OWNER,city.key());
            tag.putBoolean(MOD_ID+":boss",true);
            tag.putBoolean(MOD_ID+":elite_checked",true);
            if (data.current.putIfAbsent(city.key(),fight)!=null) return false;
            if (!level.tryAddFreshEntityWithPassengers(mob) || !mob.isAddedToLevel() || mob.isRemoved()) {
                data.current.remove(city.key(),fight);
                if (mob.isAddedToLevel()) mob.discard();
                return false;
            }
            return true;
        }
        return false;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void stale(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(event.getLevel() instanceof ServerLevel level)) return;
        if (mob.getPersistentData().contains(OWNER)) {
            if (level.dimension()!=AbyssGates.ABYSS || of(GateData.get(level.getServer()),mob)==null)
                event.setCanceled(true);
            return;
        }
        // Native guards and bosses are supplied by the scene and encounter factories. Friendly
        // equipment summons remain usable. Foreign monsters cannot be farmed inside an empty city.
        if (level.dimension()==AbyssGates.ABYSS && dev.theancientsouls.expedition.PressureCombat.hostile(mob)
                && !(mob instanceof dev.theancientsouls.abyss.scene.AbyssWard)
                && !(mob instanceof dev.theancientsouls.abyss.heroes.ExpeditionHero)
                && !(mob instanceof dev.theancientsouls.abyss.fragment.SoulFragment))
            event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void hit(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || level.dimension()!=AbyssGates.ABYSS || !mob.isAddedToLevel() || mob.isRemoved()
                || !(event.getSource().getEntity() instanceof ServerPlayer p)) return;
        float loss=event.getNewDamage();
        if (!(loss>0) || !Float.isFinite(loss) || mob.getHealth()+loss==mob.getHealth()) return;
        var data=GateData.get(level.getServer());
        var fight=of(data,mob);
        if (fight!=null && fight.engaged(data,p)) fight.hits.add(p.getUUID());
    }

    @SubscribeEvent
    public static void receive(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && p.tickCount%40==0 && AbyssGates.player(p))
            GateData.get(p.serverLevel().getServer()).rewards.claim(p);
    }

    // Drops run once after a confirmed, non-cancelled death. Claim the phase before any external hooks.
    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public static void death(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || level.dimension()!=AbyssGates.ABYSS || !mob.isAddedToLevel() || mob.isRemoved() || !mob.isDeadOrDying()) return;
        var data=GateData.get(level.getServer());
        var fight=of(data,mob);
        if (fight==null || !data.current.remove(fight.city.key(),fight)) return;
        if (fight.hits.isEmpty() || !fight.active(data,level) || !data.victory(fight.city,fight.stage,fight.kind)) return;
        var players=level.players().stream().filter(p->fight.engaged(data,p) && fight.hits.contains(p.getUUID())).toList();
        boolean loot=!event.isCanceled() && level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
        // Keep the absent contributors of this attempt, even if only reinforcements remain.
        dev.theancientsouls.bestiary.BestiaryLedger.victory(mob,players);
        data.rewards.defer(fight.kind,fight.hits,players,loot);
        for (var p:level.players()) if (AbyssGates.home(data,p)==fight.city) {
            if (fight.kind==8) p.sendSystemMessage(text("complete"));
            else if (fight.stage==0) {
                p.sendSystemMessage(text("hero"));
                HeroAltar.guide(p,fight.city);
            } else p.sendSystemMessage(text("victory",HeroAltar.name(fight.kind),Integer.bitCount(fight.city.defeated)));
        }
        if (fight.kind==8) {
            var achievement=level.getServer().getAdvancements().get(FINALE);
            if (achievement!=null) for (var p:players) p.getAdvancements().award(achievement,"victory");
        }
        if (!loot) return;
        if (fight.kind!=8) AbyssGates.heroRewards.grant(mob,fight.kind,players);
        else AbyssGates.fragmentRewards.grant(mob,8,players);
    }
}
