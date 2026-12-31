package dev.theancientsouls.abyss.gate;

import com.mojang.logging.LogUtils;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.travel.Travel;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.abyss.gate.AbyssGates.text;

/** Short-lived, cancellable FULL tickets only for an explicit trip. No synchronous terrain requests. */
final class Passage {
    private static final TicketType<UUID> TICKET=TicketType.create("the_ancient_souls:abyss_gate",UUID::compareTo,160);
    private static final int TIMEOUT=1200;
    final GateData.City city;
    final boolean entering;
    boolean committing;
    private final int started;
    private final UUID ticket=UUID.randomUUID();
    private final Set<ChunkPos> held=new HashSet<>();
    private int slot=-1;
    private ItemStack seal=ItemStack.EMPTY;

    private Passage(GateData.City city,boolean entering,int started) {
        this.city=city;
        this.entering=entering;
        this.started=started;
    }

    static boolean available(ServerPlayer p,ServerLevel abyss,GateData.City city) {
        if (abyss==null || AbyssGates.scene==null || AbyssGates.heroes==null || AbyssGates.fragment==null
                || AbyssGates.heroRewards==null || AbyssGates.fragmentRewards==null) {
            p.displayClientMessage(text("offline"),true);
            return false;
        }
        if (!city.fits(abyss)) {
            p.displayClientMessage(text("outside"),true);
            return false;
        }
        return true;
    }

    // Never take an item into escrow. A cold probe owns only the same short-lived FULL tickets
    // as a trip, and cancels if the player changes stacks, leaves, or loses the socket.
    static void prepareSeal(GateData data,ServerPlayer p,GateData.City city,int slot,ItemStack seal) {
        var server=p.serverLevel().getServer();
        var abyss=server.getLevel(AbyssGates.ABYSS);
        if (data.trips.containsKey(p.getUUID()) || !available(p,abyss,city)) return;
        var probe=new Passage(city,true,server.getTickCount());
        probe.slot=slot;
        probe.seal=seal;
        if (probe.checkSites(abyss,p,data)) probe.release(abyss);
        else {
            data.trips.put(p.getUUID(),probe);
            p.displayClientMessage(text("preparing"),true);
        }
    }

    private boolean checkSites(ServerLevel abyss,ServerPlayer p,GateData data) {
        var hero=city.origin.north(16);
        var fragment=city.origin.south(48);
        // Request all three in parallel. The return arch shares the arrival slice.
        boolean ready=loaded(abyss,new ChunkPos(city.entry()));
        ready&=loaded(abyss,new ChunkPos(hero));
        ready&=loaded(abyss,new ChunkPos(fragment));
        if (!ready) return false;
        // The scene supplies the floor at y-1, but does not clear existing obstructions.
        if (!clearance(abyss,city.entry(),0,2) || !clearance(abyss,city.exit(),0,2)
                || !clearance(abyss,hero,1,3) || !clearance(abyss,fragment,3,8)
                || landing(p.serverLevel(),city.door.anchor(),8,10)==null) {
            p.displayClientMessage(text("unsafe"),true);
        } else GateFrame.pay(data,p,city,slot,seal);
        return true;
    }

    private static boolean clearance(ServerLevel level,BlockPos at,int radius,int height) {
        for (var pos:BlockPos.betweenClosed(at.offset(-radius,0,-radius),at.offset(radius,height-1,radius)))
            if (!level.isEmptyBlock(pos)) return false;
        return true;
    }

    static void request(GateData data,ServerPlayer p,GateData.City city,boolean entering) {
        var level=p.serverLevel();
        if (!AbyssGates.player(p) || data.trips.containsKey(p.getUUID())) return;
        if (entering && (city==null || !city.open() || level!=level.getServer().overworld()
                || level.getGameTime()<p.getPersistentData().getLong(AbyssGates.READY))) return;
        if (!entering && level.dimension()!=AbyssGates.ABYSS) return;
        if (entering && !AbyssGates.permitted(data,p,city)) {
            if (p.tickCount%20<2) p.displayClientMessage(text(city.legacy?"legacy":"restricted"),true);
            return;
        }
        if (entering && !available(p,level.getServer().getLevel(AbyssGates.ABYSS),city)) return;
        data.trips.put(p.getUUID(),new Passage(city,entering,level.getServer().getTickCount()));
        p.displayClientMessage(text(entering?"preparing":"return"),true);
    }

    static void inside(GateData data,ServerPlayer p) {
        if (data.trips.containsKey(p.getUUID())) return;
        var city=AbyssGates.home(data,p);
        if (city==null || !city.ready() || (city.legacy && !AbyssGates.resident(data,p,city))
                || !city.fits(p.serverLevel()) || data.at(p.blockPosition())!=city) {
            request(data,p,city,false);
            return;
        }
        var pos=p.blockPosition();
        if (!city.inside(pos)) {
            // Fall back to the real city if even this city's own landing is unavailable.
            BlockPos safe=landing(p.serverLevel(),city.entry(),2,2);
            if (safe==null) request(data,p,city,false);
            else {
                move(p,p.serverLevel(),safe,0);
                p.displayClientMessage(text("boundary"),true);
            }
            return;
        }
        HeroAltar.approach(data,p,city);
        var back=city.exit();
        if (p.distanceToSqr(Vec3.atCenterOf(back))<2.2*2.2) {
            request(data,p,city,false);
            return;
        }
        if (p.tickCount%12==0 && pos.distSqr(back)<18*18) {
            p.serverLevel().sendParticles(p,ParticleTypes.REVERSE_PORTAL,false,back.getX()+.5,back.getY()+1.5,
                    back.getZ()+.5,32,.8,.85,.22,.02);
            if (p.tickCount%36==0 && pos.distSqr(back)<10*10)
                p.displayClientMessage(text("exit",back.getX(),back.getZ()),true);
        }
    }

    static void pump(MinecraftServer server,GateData data) {
        if (data.trips.isEmpty()) return;
        int builds=0;
        var working=new HashSet<Long>();
        for (var id:List.copyOf(data.trips.keySet())) {
            var trip=data.trips.get(id);
            if (trip==null) continue;
            var p=server.getPlayerList().getPlayer(id);
            var target=trip.entering?server.getLevel(AbyssGates.ABYSS):server.overworld();
            if (target==null || !trip.valid(server,p)) {
                trip.release(target);
                data.trips.remove(id);
                if (AbyssGates.player(p)) p.displayClientMessage(text("cancel"),true);
                continue;
            }
            if (trip.entering && !available(p,target,trip.city)) {
                trip.release(target);
                data.trips.remove(id);
                continue;
            }
            if (trip.slot>=0) {
                if (!trip.checkSites(target,p,data)) continue;
                trip.release(target);
                data.trips.remove(id);
                continue;
            }
            if (trip.entering && !trip.city.ready()) {
                if (builds>=2 || !working.add(trip.city.key())) continue;
                int piece=trip.city.nextPiece();
                var chunk=trip.city.piece(piece);
                if (server.getTickCount()%30==0) p.displayClientMessage(text("building",piece),true);
                if (!trip.loaded(target,chunk)) continue;
                try {
                    AbyssGates.scene.build(target,trip.city.origin,trip.city.door.hero(),chunk);
                    trip.city.built|=1L<<piece;
                    data.setDirty();
                } catch (RuntimeException error) {
                    LogUtils.getLogger().error("Could not build abyss region {} chunk {}",trip.city.number,chunk,error);
                    p.displayClientMessage(text("offline"),true);
                    data.trips.remove(id);
                }
                builds++;
                trip.release(target);
                if (data.trips.get(id)==trip) data.trips.putLast(id,trip);
                continue;
            }
            if (!trip.arrive(target,p,data)) continue;
            trip.release(target);
            data.trips.remove(id);
        }
    }

    private boolean valid(MinecraftServer server,ServerPlayer p) {
        if (!AbyssGates.player(p) || server.getTickCount()-started>TIMEOUT) return false;
        if (!entering) return p.level().dimension()==AbyssGates.ABYSS;
        if (slot>=0) return p.level()==server.overworld() && !city.filled(slot)
                && (p.getMainHandItem()==seal || p.getOffhandItem()==seal) && GateData.seal(seal)==slot
                && GateFrame.inReach(p,city,slot);
        return p.level()==server.overworld() && AbyssGates.permitted(GateData.get(server),p,city) && p.blockPosition().distSqr(city.door.anchor())<=13*13;
    }

    private boolean loaded(ServerLevel level,ChunkPos pos) {
        var source=level.getChunkSource();
        if (held.add(pos) || level.getServer().getTickCount()%60==0) source.addRegionTicket(TICKET,pos,0,ticket);
        return source.getChunkNow(pos.x,pos.z)!=null && level.areEntitiesLoaded(pos.toLong());
    }

    private void release(ServerLevel level) {
        if (level!=null) for (var pos:held) level.getChunkSource().removeRegionTicket(TICKET,pos,0,ticket);
        held.clear();
    }

    private boolean arrive(ServerLevel target,ServerPlayer p,GateData data) {
        boolean returnHome=!entering && city!=null && target.getWorldBorder().isWithinBounds(city.door.anchor());
        BlockPos at=entering?city.entry():returnHome?city.door.anchor():target.getSharedSpawnPos();
        Direction front=returnHome?city.door.front():Direction.SOUTH;
        if (!loaded(target,new ChunkPos(at))) return false;
        if (returnHome && !loaded(target,new ChunkPos(at.relative(front,2)))) return false;
        BlockPos safe=null;
        if (returnHome) {
            // Vanilla frames have a two-block lip at the height of the sill, then a deep drop.
            for (int i=1;i<=2;i++) {
                var candidate=at.relative(front,i);
                if (Travel.clear(target,candidate)) { safe=candidate; break; }
            }
        }
        if (safe==null) safe=landing(target,at,entering?2:8,entering?2:returnHome?10:32);
        if (safe==null && returnHome) {
            var spawn=target.getSharedSpawnPos();
            if (!loaded(target,new ChunkPos(spawn))) return false;
            safe=landing(target,spawn,8,32);
        }
        if (safe==null) {
            p.displayClientMessage(text("unsafe"),true);
            return true;
        }
        committing=true;
        try {
            move(p,target,safe,front.toYRot());
            if (p.level()!=target) {
                p.displayClientMessage(text("cancel"),true);
                return true;
            }
            if (entering) {
                // A first arrival backed by old personal evidence restores the installer role.
                // Existing guests keep their original role on every return, including after death.
                data.admit(city,p.getUUID(),city.legacy);
                PlayerState.permanent(p).putLong(AbyssGates.HOME,city.key());
                if (!data.visited) { data.visited=true; data.setDirty(); }
                p.sendSystemMessage(text("arrived",city.exit().getX(),city.exit().getZ(),city.won));
                HeroAltar.guide(p,city);
            } else {
                PlayerState.permanent(p).remove(AbyssGates.HOME);
                p.getPersistentData().putLong(AbyssGates.READY,target.getGameTime()+20);
            }
        } finally { committing=false; }
        return true;
    }

    static BlockPos landing(ServerLevel level,BlockPos at,int range,int vertical) {
        for (var pos:BlockPos.withinManhattan(at,range,vertical,range))
            if (Travel.clear(level,pos) && level.areEntitiesLoaded(ChunkPos.asLong(pos))) return pos.immutable();
        return null;
    }

    private static void move(ServerPlayer p,ServerLevel target,BlockPos feet,float yaw) {
        p.stopRiding();
        p.teleportTo(target,feet.getX()+.5,feet.getY(),feet.getZ()+.5,yaw,0);
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance=0;
    }
}
