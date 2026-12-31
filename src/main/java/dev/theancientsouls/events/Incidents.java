package dev.theancientsouls.events;

import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.world.Climate;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;

/** Local incidents share the encounter clock and cooldown, but never create a bounty receipt. */
final class Incidents {
    private Incidents() {}

    enum Type {
        SIEGE(3), INVASION(2), COLD_SNAP(1), HEATWAVE(1), BLIZZARD(1), SANDSTORM(1);
        final int stage;
        final String id;
        Type(int stage) { this.stage=stage; id=name().toLowerCase(Locale.ROOT); }
        boolean combat() { return this==SIEGE || this==INVASION; }
    }

    record Site(long id,Type type,BlockPos center,int radius,long start,long end) {
        Site { center=center.immutable(); }

        boolean contains(BlockPos pos) {
            double dx=(double)pos.getX()-center.getX(), dz=(double)pos.getZ()-center.getZ();
            return dx*dx+dz*dz<=(double)radius*radius;
        }

        boolean defending(BlockPos pos) {
            return contains(pos) && pos.closerThan(center,32);
        }

        CompoundTag save(long deserted) {
            var tag=new CompoundTag();
            tag.putLong("Id",id);
            tag.putString("Kind",type.id);
            tag.putLong("Center",center.asLong());
            tag.putInt("Radius",radius);
            tag.putLong("Start",start);
            tag.putLong("End",end);
            tag.putLong("Deserted",deserted);
            return tag;
        }
    }

    static void restore(EventData ledger,CompoundTag tag) {
        long id=tag.getLong("Id"), start=tag.getLong("Start"), end=tag.getLong("End");
        int radius=tag.getInt("Radius");
        if (id>0 && id==ledger.serial && tag.contains("Center",Tag.TAG_LONG)
                && start>=0 && end>start && end-start<=24000 && ledger.next>=end
                && radius>=24 && radius<=192) {
            for (var type:Type.values()) if (type.id.equals(tag.getString("Kind"))) {
                ledger.incident=new Site(id,type,BlockPos.of(tag.getLong("Center")),radius,start,end);
                long since=tag.getLong("Deserted");
                if (since>=start && since<end) ledger.deserted=since;
                return;
            }
        }
        ledger.setDirty();
    }

    static boolean climate(Type type,Climate.Season season,boolean desert) {
        return switch (type) {
            case COLD_SNAP -> season==Climate.Season.WINTER || season==Climate.Season.LONG_WINTER;
            case HEATWAVE -> season==Climate.Season.SUMMER || season==Climate.Season.DRY;
            case BLIZZARD -> season==Climate.Season.LONG_WINTER;
            case SANDSTORM -> desert && season==Climate.Season.DRY;
            default -> false;
        };
    }

    private static boolean allowed(ServerLevel level,Type type) {
        return level.dimension()==Level.OVERWORLD && WorldEvents.enabled(level)
                && WorldPressure.stage(level)>=type.stage && (!type.combat() || level.isNight());
    }

    static boolean exposed(ServerLevel level,BlockPos pos) {
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null && chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,pos.getX(),pos.getZ())<pos.getY()
                && level.canSeeSky(pos);
    }

    private static boolean local(ServerLevel level,BlockPos pos,Type type) {
        return climate(type,Climate.season(level,pos),level.getBiome(pos).is(Biomes.DESERT));
    }

    static boolean validBed(ServerPlayer player,BlockPos pos) {
        var level=player.serverLevel();
        return pos!=null && player.getRespawnDimension()==Level.OVERWORLD && pos.equals(player.getRespawnPosition())
                && pos.closerThan(player.blockPosition(),32)
                && level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)!=null
                && level.getBlockState(pos).isBed(level,pos,player);
    }

    static boolean start(ServerPlayer player,Type type) {
        var level=player.serverLevel();
        if (!WorldEvents.eligible(player) || !allowed(level,type)) return false;
        var ledger=WorldEvents.data(level);
        if (ledger.readOnly() || ledger.serial==Long.MAX_VALUE || ledger.window!=null || ledger.incident!=null) return false;
        var at=type==Type.SIEGE?player.getRespawnPosition():player.blockPosition();
        if (at==null || !level.isInWorldBounds(at) || !level.getWorldBorder().isWithinBounds(at)
                || level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4)==null || level.isCloseToVillage(at,2))
            return false;
        if (type==Type.SIEGE) {
            if (!validBed(player,at)) return false;
        } else if (!exposed(level,at) || !type.combat() && !local(level,at,type)) return false;
        var rules=WorldEvents.rules();
        long begin=level.getGameTime()+rules.warning();
        var site=new Site(++ledger.serial,type,at,rules.radius(),begin,begin+rules.duration());
        ledger.incident=site;
        ledger.next=site.end()+rules.cooldown();
        ledger.deserted=-1;
        ledger.setDirty();
        WorldEvents.announce(level.getServer());
        return true;
    }

    static boolean roll(ServerPlayer player) {
        if (player.level().dimension()!=Level.OVERWORLD) return false;
        if (player.getRandom().nextDouble()>=.15+.007*Math.min(100,WorldPressure.points(player.serverLevel()))) return false;
        // Shuffle a copy. In winter both a blizzard and a cold snap can be legal at one site.
        var order=Type.values();
        var random=player.getRandom();
        for (int end=order.length;end>0;end--) {
            int index=random.nextInt(end);
            if (start(player,order[index])) return true;
            order[index]=order[end-1];
        }
        return false;
    }

    static Site current(ServerLevel level) {
        if (level.dimension()!=Level.OVERWORLD || !level.getServer().isSameThread()) return null;
        var site=WorldEvents.data(level).incident;
        long now=level.getGameTime();
        if (site==null || now>=site.end() || site.start()-now>24000 || !allowed(level,site.type())
                || !level.isInWorldBounds(site.center()) || !level.getWorldBorder().isWithinBounds(site.center())) return null;
        if (!site.type().combat() && level.getChunkSource().getChunkNow(site.center().getX()>>4,site.center().getZ()>>4)!=null
                && !local(level,site.center(),site.type())) return null;
        return site;
    }

    static Site active(ServerLevel level,BlockPos pos) {
        var site=current(level);
        if (site==null || level.getGameTime()<site.start() || !site.contains(pos)) return null;
        if (!site.type().combat() && (!exposed(level,pos) || !local(level,pos,site.type()))) return null;
        return site;
    }

    // Called by the normal thermal model before gear and gradual core temperature changes.
    static float air(ServerPlayer p) {
        if (!WorldEvents.eligible(p)) return 0;
        var site=active(p.serverLevel(),p.blockPosition());
        if (site==null) return 0;
        return switch (site.type()) {
            case BLIZZARD -> -14;
            case COLD_SNAP -> -10;
            case HEATWAVE -> 12;
            case SANDSTORM -> 5;
            default -> 0;
        };
    }

    static void retire(ServerLevel level,EventData ledger) {
        var site=ledger.incident;
        if (site==null) return;
        long now=level.getGameTime();
        if (current(level)!=null && (ledger.deserted<0 || now-ledger.deserted<600)) return;
        if (site.type()==Type.SIEGE) {
            for (var p:level.players()) if (WorldEvents.eligible(p) && site.contains(p.blockPosition())) {
                boolean won=now>=site.end() && site.defending(p.blockPosition()) && ledger.deserted<0;
                WorldEvents.siegeResult(p,site.id(),won);
            }
        }
        ledger.finish(now);
    }

    static void step(ServerLevel level,EventData ledger) {
        var site=ledger.incident;
        if (site==null) return;
        long now=level.getGameTime();
        boolean warning=now<site.start(), defended=false;
        for (var player:level.players()) {
            var pos=player.blockPosition();
            if (!WorldEvents.eligible(player) || !site.contains(pos)) continue;
            boolean guard=site.type()==Type.SIEGE && site.defending(pos);
            defended|=guard;
            if (!warning && !site.type().combat() && active(level,pos)!=null) weather(level,player,site.type());
        }
        if (site.type()==Type.SIEGE && !warning && defended==(ledger.deserted>=0)) {
            ledger.deserted=defended?-1:now;
            ledger.setDirty();
        }
    }

    private static void weather(ServerLevel level,ServerPlayer p,Type type) {
        var dust=switch (type) {
            case HEATWAVE -> ParticleTypes.SMALL_FLAME;
            case SANDSTORM -> ParticleTypes.ASH;
            default -> ParticleTypes.SNOWFLAKE;
        };
        boolean storm=type==Type.BLIZZARD || type==Type.SANDSTORM;
        level.sendParticles(p,dust,false,p.getX(),p.getEyeY(),p.getZ(),storm?44:12,3,1.6,3,.04);
        if (storm && !p.isBlocking()) p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,35,0,false,false,true));
    }
}
