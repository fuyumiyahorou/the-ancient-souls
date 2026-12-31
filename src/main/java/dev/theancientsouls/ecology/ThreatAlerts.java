package dev.theancientsouls.ecology;

import dev.theancientsouls.ecology.land.LandPredator;
import dev.theancientsouls.survival.NightPressure;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Personal notices only. Never change an attack, navigation, a spawn roll or a boss cue. */
@EventBusSubscriber(modid=MOD_ID)
public final class ThreatAlerts {
    private static final String[] CARDINAL={"e","se","s","sw","w","nw","n","ne"};
    private static final Map<ServerPlayer,Window> WINDOWS=new WeakHashMap<>();
    private ThreatAlerts() {}

    private enum Type {
        TRACK("hunt","footsteps",1), SEARCH("night","search",2), TARGET("hunt","spotted",3);
        final String prefix,key;
        final int priority;
        Type(String source,String name,int priority) {
            prefix=source+"."+MOD_ID+".";
            key=prefix+name;
            this.priority=priority;
        }
    }

    private record Candidate(WeakReference<Mob> source,Type type,long until) {}
    private record Live(Candidate event,Component name,Component bearing,int entity,long until) {}
    private static final class Window {
        final ArrayList<Candidate> approaching=new ArrayList<>(4);
        long quiet,target,night,mine,urgent;
        Live live;
    }

    private static boolean valid(ServerPlayer p) {
        return !(p instanceof FakePlayer) && p.isAlive() && !p.isRemoved() && !p.isCreative()
                && !p.isSpectator() && !p.isSleeping() && !p.hasDisconnected() && !p.isChangingDimension()
                && p.level().dimension()==Level.OVERWORLD && p.level().getDifficulty()!=Difficulty.PEACEFUL
                && p.serverLevel().getServer().getPlayerList().getPlayer(p.getUUID())==p;
    }

    static Component bearing(Vec3 from,Vec3 to) {
        var delta=to.subtract(from);
        if (delta.horizontalDistanceSqr()<.25)
            return Component.translatable("alerts."+MOD_ID+(delta.y>1?".above":delta.y<0?".below":".here"));
        return Component.translatable("listen."+MOD_ID+"."+CARDINAL[(int)Math.round(Math.atan2(delta.z,delta.x)*4/Math.PI)&7]);
    }

    private static boolean open(ServerLevel level,BlockPos pos) {
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null && chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX(),pos.getZ())<=pos.getY()+1;
    }

    private static boolean surface(ServerLevel level,BlockPos pos) {
        if (open(level,pos)) return true;
        int count=0;
        for (var dir:Direction.Plane.HORIZONTAL) if (open(level,pos.relative(dir)) && ++count>=3) return true;
        return false;
    }

    static boolean visible(ServerPlayer p,Mob mob) {
        if (p.level()!=mob.level() || p.distanceToSqr(mob)>16*16 || Math.abs(p.getY()-mob.getY())>5) return false;
        var level=p.serverLevel();
        if (!level.hasChunksAt(Math.min(p.getBlockX(),mob.getBlockX()),Math.min(p.getBlockZ(),mob.getBlockZ()),
                Math.max(p.getBlockX(),mob.getBlockX()),Math.max(p.getBlockZ(),mob.getBlockZ()))) return false;
        return surface(level,p.blockPosition()) && surface(level,mob.blockPosition()) && mob.hasLineOfSight(p);
    }

    private static boolean focused(ServerPlayer p,Mob mob,Type type) {
        if (mob==null || mob.level()!=p.level() || !mob.isAddedToLevel() || !mob.isAlive() || mob.isRemoved()
                || mob.isNoAi() || p.distanceToSqr(mob)>40*40 || !mob.canAttack(p)) return false;
        return switch(type) {
            case TARGET -> mob.getTarget()==p;
            case TRACK -> mob.getTarget()==null && mob instanceof LandPredator predator && predator.investigating(p);
            case SEARCH -> NightPressure.investigating(p,mob);
        };
    }

    public static boolean spotted(Mob mob,Player p) { return observe(mob,p,Type.TARGET); }
    public static boolean footsteps(Mob mob,Player p) { return observe(mob,p,Type.TRACK); }
    public static void search(Mob mob,ServerPlayer p) { observe(mob,p,Type.SEARCH); }

    private static boolean observe(Mob mob,Player player,Type type) {
        if (!(player instanceof ServerPlayer p) || !valid(p) || !focused(p,mob,type)) return false;
        long now=p.level().getGameTime();
        var w=WINDOWS.computeIfAbsent(p,key->new Window());
        if (w.target>now || w.live!=null && w.live.event.type.priority>=type.priority) return false;
        var candidate=new Candidate(new WeakReference<>(mob),type,now+200);
        if (visible(p,mob)) return announce(p,w,candidate,mob,now);
        // Targets can be selected 31 blocks out. Observe only the original approach, never
        // scan the world or reveal anything through terrain. An investigation cannot retarget.
        w.approaching.removeIf(c->c.source.get()==mob || c.source.get()==null);
        if (w.approaching.size()<4) w.approaching.add(candidate);
        return false;
    }

    private static void clear(ServerPlayer p,Window w) {
        var old=w.live;
        w.live=null;
        p.displayClientMessage(Component.translatable(old.event.type.prefix+"clear",old.name,old.bearing,old.entity),true);
    }

    private static boolean announce(ServerPlayer p,Window w,Candidate c,Mob mob,long now) {
        if (now<w.target || c.type!=Type.TARGET && now<w.quiet) return false;
        if (w.live!=null) {
            if (w.live.event.type.priority>=c.type.priority) return false;
            clear(p,w);
        }
        var name=mob.getType().getDescription();
        var dir=bearing(p.position(),mob.position());
        w.live=new Live(c,name,dir,mob.getId(),now+40);
        w.quiet=now+40;
        w.target=now+(c.type==Type.TARGET?120:0);
        p.displayClientMessage(Component.translatable(c.type.key,name,dir,mob.getId()),true);
        var sound=mob instanceof LandPredator predator ? switch(predator.kind) {
            case HOUND -> SoundEvents.WOLF_GROWL;
            case BOAR -> SoundEvents.PIG_AMBIENT;
            case BEETLE -> SoundEvents.SILVERFISH_AMBIENT;
            case LIZARD -> SoundEvents.FOX_SCREECH;
            default -> SoundEvents.SPIDER_AMBIENT;
        } : mob instanceof net.minecraft.world.entity.monster.Zombie ? SoundEvents.ZOMBIE_AMBIENT : SoundEvents.SPIDER_AMBIENT;
        p.playNotifySound(sound,SoundSource.HOSTILE,.65f,c.type==Type.TRACK?.76f:1);
        w.approaching.clear();
        return true;
    }

    public static boolean exposure(ServerPlayer p) {
        if (!valid(p)) return false;
        var w=WINDOWS.computeIfAbsent(p,k->new Window());
        long now=p.level().getGameTime();
        if (now<w.night || now<w.quiet) return false;
        w.night=now+200;
        w.quiet=now+20;
        p.displayClientMessage(Component.translatable("night."+MOD_ID+".warning"),true);
        return true;
    }

    static boolean mining(ServerPlayer p,BlockPos ore,boolean urgent) {
        if (!valid(p)) return false;
        var w=WINDOWS.computeIfAbsent(p,k->new Window());
        long now=p.level().getGameTime();
        if (urgent ? now<w.urgent || w.live!=null : now<w.mine || now<w.quiet) return false;
        if (urgent) w.urgent=now+80;
        w.mine=now+80;
        w.quiet=now+(urgent?40:20);
        p.displayClientMessage(Component.translatable("mining."+MOD_ID+(urgent?".urgent":".warning"),
                bearing(p.position(),ore.getCenter())),true);
        return true;
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && (p.tickCount+p.getId())%4==0) update(p);
    }

    static int activeSource(ServerPlayer p) {
        var w=WINDOWS.get(p);
        return w==null || w.live==null ? -1 : w.live.entity;
    }

    static void update(ServerPlayer p) {
        var w=WINDOWS.get(p);
        if (w==null) return;
        if (!valid(p)) { WINDOWS.remove(p); return; }
        long now=p.level().getGameTime();
        if (w.live!=null) {
            var event=w.live.event;
            var mob=event.source.get();
            if (now>=w.live.until || !focused(p,mob,event.type) || !visible(p,mob)) clear(p,w);
        }
        for (int i=w.approaching.size()-1;i>=0;i--) {
            var c=w.approaching.get(i);
            var mob=c.source.get();
            if (now>=c.until || !focused(p,mob,c.type)) w.approaching.remove(i);
            else if (now>=w.quiet && visible(p,mob) && announce(p,w,c,mob,now)) return;
        }
        if (w.live==null && w.approaching.isEmpty() && now>=Math.max(Math.max(w.target,w.quiet),Math.max(w.night,w.mine)))
            WINDOWS.remove(p);
    }

    @SubscribeEvent public static void leave(PlayerEvent.PlayerLoggedOutEvent e) { WINDOWS.remove(e.getEntity()); }
    @SubscribeEvent public static void move(PlayerEvent.PlayerChangedDimensionEvent e) { WINDOWS.remove(e.getEntity()); }
    @SubscribeEvent public static void replace(PlayerEvent.Clone e) { WINDOWS.remove(e.getOriginal()); }
}
