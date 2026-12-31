package dev.theancientsouls.end.devourer;

import dev.theancientsouls.expedition.ThreatLedger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Stable section indices double as the links of the chain. A zero-health link stays broken. */
final class AstralBattle {
    static final int SIZE=16, GRACE=600, RANGE=96, OUTER=1024;
    static final class Part {
        final UUID id;
        Vec3 pos,direction;
        float hp=AstralDevourer.VITALITY,max=hp;
        // Transient views. Saving in both the level entity file and the fight would duplicate a split.
        AstralDevourer mob;
        Flight flight;

        Part(UUID id,Vec3 pos,Vec3 direction) {
            this.id=id;
            this.pos=pos;
            this.direction=direction;
        }

        void observe(AstralDevourer actor) {
            if (hp<=0 || !actor.isAlive()) return;
            hp=actor.getHealth();
            max=actor.getMaxHealth();
        }

        void retire() {
            if (mob!=null && !mob.isRemoved()) mob.discard();
            mob=null;
        }
    }

    final UUID id;
    final Vec3 center;
    final Part[] parts=new Part[SIZE];
    final LinkedHashSet<UUID> members=new LinkedHashSet<>();
    private final ServerBossEvent bar=new ServerBossEvent(Component.translatable("entity."+MOD_ID+".astral_devourer"),
            BossEvent.BossBarColor.PURPLE,BossEvent.BossBarOverlay.NOTCHED_20);
    int absent;
    long hit=-1;

    private AstralBattle(UUID id,Vec3 center) {
        this.id=id;
        this.center=center;
    }

    AstralBattle(Vec3 center) {
        this(UUID.randomUUID(),center);
        var out=new Vec3(center.x,0,center.z).normalize();
        var side=new Vec3(-out.z,0,out.x);
        Vec3 front=center.add(out.scale(11)).add(side.scale(7.5)).add(0,7,0);
        for (int i=0;i<SIZE;i++) parts[i]=new Part(UUID.randomUUID(),front.subtract(side.scale(i)),side);
    }

    static boolean outer(Vec3 p) { return p.horizontalDistanceSqr()>=OUTER*OUTER; }
    static long now(ServerLevel level) { return level.getServer().overworld().getGameTime(); }
    boolean alive(int i) { return i>=0 && i<SIZE && parts[i].hp>0; }
    int length(int head) {
        int i=head;
        while (alive(i)) i++;
        return i-head;
    }
    boolean lastBlow(int index) {
        // Removing the link can leave singletons on either side. Only a connected pair survives.
        for (int i=1;i<SIZE;i++)
            if (i!=index && i-1!=index && alive(i-1) && alive(i)) return false;
        return true;
    }

    void breakAt(int index) {
        if (!alive(index)) return;
        int first=index;
        while (alive(first-1)) first--;
        parts[first].flight=null;
        parts[index].hp=0;
        if (alive(index-1) && !alive(index-2)) parts[index-1].hp=0;
        if (alive(index+1) && !alive(index+2)) parts[index+1].hp=0;
        // Preserve the exact positions, current and maximum health of every survivor.
        for (int i=0;i<SIZE;i++) {
            var part=parts[i];
            if (!alive(i)) part.retire();
            else if (part.mob!=null) pose(i);
        }
    }

    float progress() {
        float current=0,maximum=0;
        for (var part:parts) { current+=part.hp; maximum+=part.max; }
        return current/maximum;
    }

    void contact(UUID player,long time) {
        members.remove(player);
        if (members.size()==64) members.removeFirst();
        members.add(player);
        hit=time;
    }

    boolean eligible(long time,boolean present) {
        if (members.isEmpty() || hit<0 || hit>time) return false;
        if (time-hit<GRACE) return true;
        return present && progress()<1;
    }

    private ServerPlayer nearby(ServerLevel level,AstralDevourer guard) {
        for (var id:members.reversed()) {
            var p=level.getServer().getPlayerList().getPlayer(id);
            if (ThreatLedger.validParticipant(p,level,guard) && inArena(p)) return p;
        }
        return null;
    }

    boolean inArena(ServerPlayer p) {
        return outer(p.position()) && center.distanceToSqr(p.position())<=RANGE*RANGE;
    }

    private AstralDevourer guard(ServerLevel level) {
        for (var part:parts) if (part.mob!=null && !part.mob.isRemoved()) return part.mob;
        // The entire fight may be unloaded. Use the same validity test before respawning any actors.
        return AstralDevourer.TYPE.get().create(level);
    }

    ServerPlayer recipient(ServerLevel level,AstralDevourer mob) { return nearby(level,mob); }

    private void pose(int i) {
        var part=parts[i];
        part.mob.poseAt(part,!alive(i-1),!alive(i+1),part.flight==null?0:part.flight.cast());
    }

    boolean place(ServerLevel level,int i) {
        var part=parts[i];
        BlockPos pos=BlockPos.containing(part.pos);
        if (level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null
                || !level.isPositionEntityTicking(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
            part.retire();
            return false;
        }
        if (part.mob!=null && !part.mob.isRemoved()) {
            pose(i);
            return true;
        }
        if (level.getEntity(part.id)!=null) return false;
        var mob=AstralDevourer.TYPE.get().create(level);
        if (mob==null) return false;
        part.mob=mob;
        mob.encounter=id;
        mob.section=i;
        mob.setUUID(part.id);
        pose(i);
        // EntityJoin refreshes pressure attributes. Transfer the ratio after it, including after restart.
        if (!level.addFreshEntity(mob) || mob.isRemoved()) {
            part.retire();
            return false;
        }
        mob.setHealth(part.hp/part.max*mob.getMaxHealth());
        part.observe(mob);
        return true;
    }

    boolean away(boolean empty) {
        absent=empty?absent+1:0;
        return absent>=GRACE;
    }

    boolean tick(ServerLevel level) {
        var candidates=level.players().stream().filter(this::inArena).toList();
        var guard=candidates.isEmpty()?null:guard(level);
        List<ServerPlayer> targets=new ArrayList<>();
        if (guard!=null) for (var p:candidates) if (ThreatLedger.validParticipant(p,level,guard)) targets.add(p);
        for (var p:List.copyOf(bar.getPlayers())) if (!candidates.contains(p)) bar.removePlayer(p);
        if (away(targets.isEmpty())) return false;
        if (targets.isEmpty()) return true;
        for (var p:candidates) bar.addPlayer(p);
        for (var part:parts) if (part.mob!=null && !part.mob.isRemoved()) part.observe(part.mob);
        if (!eligible(now(level),nearby(level,guard)!=null)) members.clear();
        for (int i=0;i<SIZE;i++) {
            if (!alive(i) || alive(i-1)) continue;
            var part=parts[i];
            int length=length(i);
            if (part.flight==null) part.flight=new Flight(parts,i,length);
            part.flight.advance(level,this,i,length,targets);
        }
        for (int i=0;i<SIZE;i++) {
            if (!alive(i) || !place(level,i)) continue;
            var mob=parts[i].mob;
            for (var p:targets) {
                if (mob.isRemoved() || !mob.isAlive()) break;
                if (p.getBoundingBox().intersects(mob.getBoundingBox()))
                    p.hurt(mob.damageSources().mobAttack(mob),mob.head()?12:5);
            }
        }
        bar.setProgress(progress());
        return true;
    }

    void close() {
        bar.removeAllPlayers();
        for (var part:parts) part.retire();
    }

    private static void put(CompoundTag tag,String name,Vec3 vec) {
        tag.putDouble(name+"X",vec.x);
        tag.putDouble(name+"Y",vec.y);
        tag.putDouble(name+"Z",vec.z);
    }

    private static Vec3 read(CompoundTag tag,String name) {
        return new Vec3(tag.getDouble(name+"X"),tag.getDouble(name+"Y"),tag.getDouble(name+"Z"));
    }

    CompoundTag save() {
        var tag=new CompoundTag();
        tag.putUUID("Encounter",id);
        put(tag,"Center",center);
        tag.putInt("Away",absent);
        tag.putLong("Hit",hit);
        tag.put("Players",players(members));
        var sections=new ListTag();
        for (var part:parts) {
            var section=new CompoundTag();
            section.putUUID("Id",part.id);
            put(section,"Pos",part.pos);
            put(section,"Dir",part.direction);
            section.putFloat("Hp",part.hp);
            section.putFloat("Max",part.max);
            sections.add(section);
        }
        tag.put("Sections",sections);
        return tag;
    }

    static ListTag players(Set<UUID> ids) {
        var list=new ListTag();
        for (var id:ids) {
            var member=new CompoundTag();
            member.putUUID("Id",id);
            list.add(member);
        }
        return list;
    }

    static LinkedHashSet<UUID> players(CompoundTag tag) {
        var ids=new LinkedHashSet<UUID>();
        var list=tag.getList("Players",Tag.TAG_COMPOUND);
        for (int i=0;i<Math.min(64,list.size());i++) {
            var member=list.getCompound(i);
            if (member.hasUUID("Id")) ids.add(member.getUUID("Id"));
        }
        return ids;
    }

    static AstralBattle load(CompoundTag tag) {
        var sections=tag.getList("Sections",Tag.TAG_COMPOUND);
        if (sections.size()!=SIZE || !tag.hasUUID("Encounter")) return null;
        var center=read(tag,"Center");
        if (!outer(center) || !(center.lengthSqr()<2.0e15) || !(Math.abs(center.y)<4096)) return null;
        var battle=new AstralBattle(tag.getUUID("Encounter"),center);
        battle.absent=tag.getInt("Away");
        if (battle.absent<0 || battle.absent>=GRACE) return null;
        battle.hit=tag.contains("Hit")?tag.getLong("Hit"):-1;
        battle.members.addAll(players(tag));
        var unique=new HashSet<UUID>();
        boolean active=false;
        for (int i=0;i<SIZE;i++) {
            var section=sections.getCompound(i);
            if (!section.hasUUID("Id") || !unique.add(section.getUUID("Id"))) return null;
            var pos=read(section,"Pos");
            var dir=read(section,"Dir");
            if (!outer(pos) || !(pos.distanceToSqr(center)<128*128)
                    || !(dir.lengthSqr()>.1 && dir.lengthSqr()<2)) return null;
            var part=new Part(section.getUUID("Id"),pos,dir.normalize());
            part.hp=section.getFloat("Hp");
            part.max=section.getFloat("Max");
            if (!(part.max>0 && part.max<=100000 && part.hp>=0 && part.hp<=part.max)) return null;
            battle.parts[i]=part;
            active|=part.hp>0;
        }
        for (int i=0;i<SIZE;i++) if (battle.alive(i) && !battle.alive(i-1) && !battle.alive(i+1)) return null;
        return active?battle:null;
    }
}
