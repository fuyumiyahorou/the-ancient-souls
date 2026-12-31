package dev.theancientsouls.myth.king;

import dev.theancientsouls.bosses.BossRecovery;
import dev.theancientsouls.expedition.WorldPressure;
import io.netty.buffer.ByteBuf;
import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only the overworld owns this encounter. Never look up an absent owner by loading its chunk. */
public final class DragonCourt extends SavedData {
    private static final Factory<DragonCourt> FACTORY=new Factory<>(DragonCourt::new,DragonCourt::load);
    static final int GRACE=BossRecovery.DELAY,COOLDOWN=72000;
    private BlockPos site;
    private UUID owner;
    private int generation;
    private long due,absent=-1;
    private boolean fighting;
    static DragonCourt data(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY,MOD_ID+"_dragon_court");
    }
    static void register(IEventBus bus) {
        bus.addListener(DragonCourt::network);
        var game=NeoForge.EVENT_BUS;
        game.addListener(DragonCourt::tick);
        game.addListener(DragonCourt::removed);
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST,true,LivingDropsEvent.class,DragonCourt::death);
        game.addListener((PlayerEvent.PlayerLoggedInEvent e)->sync(e));
        game.addListener((PlayerEvent.PlayerRespawnEvent e)->sync(e));
        game.addListener((PlayerEvent.PlayerChangedDimensionEvent e)->sync(e));
    }
    static boolean gate(Predicate<String> slain) {
        return slain.test("cataclysm_drake") && slain.test("permafrost_drake") && slain.test("tempest_drake");
    }
    private static void tick(ServerTickEvent.Post event) {
        var level=event.getServer().overworld();
        if (level.getGameTime()%20!=0) return;
        var court=data(level);
        if (court.advance(level,level.getGameTime(),id->WorldPressure.hasSlain(level,id))) court.broadcast(level,true);
        if (court.site==null) return;
        if (court.owner==null) court.arrive(level);
        else if (court.fighting && level.getEntity(court.owner)==null) {
            var site=court.site;
            court.absence(level.getGameTime(),level.players().stream().anyMatch(p->!(p instanceof FakePlayer)
                    && p.isAlive() && !p.isCreative() && !p.isSpectator() && site.closerToCenterThan(p.position(),DragonKing.RANGE)));
        }
    }
    boolean advance(ServerLevel level,long now,Predicate<String> slain) {
        if (site!=null || now<due || generation==0 && !gate(slain)) return false;
        var spawn=level.getSharedSpawnPos();
        var border=level.getWorldBorder();
        double angle=level.getSeed()%6283*.001+generation*2.399963;
        double range=Math.min(1200+Math.floorMod(level.getSeed()+generation*307,480),border.getSize()*.36);
        int x=(int)Math.floor(spawn.getX()+Math.cos(angle)*range);
        int z=(int)Math.floor(spawn.getZ()+Math.sin(angle)*range);
        var center=border.clampToBounds(x,0,z);
        // Keep the entire wing span inside a single chunk so reading the canopy never loads a neighbour.
        int cx=(center.getX()&~15)+8,cz=(center.getZ()&~15)+8;
        site=border.clampToBounds(cx,0,cz);
        generation++;
        setDirty();
        return true;
    }
    private void arrive(ServerLevel level) {
        if (level.getDifficulty()==Difficulty.PEACEFUL || level.players().stream().noneMatch(p->!(p instanceof FakePlayer)
                && !p.isSpectator() && p.isAlive() && p.distanceToSqr(site.getX()+.5,p.getY(),site.getZ()+.5)<80*80)) return;
        var chunk=level.getChunkSource().getChunkNow(site.getX()>>4,site.getZ()>>4);
        if (chunk==null || !level.areEntitiesLoaded(chunk.getPos().toLong())) return;
        int y=level.getMinBuildHeight();
        for(int dx=-6;dx<=6;dx++) for(int dz=-5;dz<=3;dz++)
            y=Math.max(y,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,site.getX()+dx,site.getZ()+dz)+1);
        var pos=new BlockPos(site.getX(),Math.max(level.getSeaLevel(),y),site.getZ());
        var king=DragonKing.TYPE.get().create(level);
        if (king==null) return;
        king.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
        king.placeParts();
        EventHooks.finalizeMobSpawn(king,level,level.getCurrentDifficultyAt(pos),MobSpawnType.EVENT,null);
        if (!king.isSpawnCancelled() && level.addFreshEntity(king)) bind(king);
    }
    void bind(DragonKing king) {
        site=king.blockPosition();
        owner=king.getUUID();
        setDirty();
    }
    boolean owns(DragonKing king) { return king.getUUID().equals(owner); }
    void provoke(DragonKing king) {
        if (owns(king) && (!fighting || absent>=0)) { fighting=true; absent=-1; setDirty(); }
    }
    boolean absence(long now,boolean occupied) {
        if (!fighting) return false;
        if (occupied && absent>=0 || !occupied && (absent<0 || absent>now)) {
            absent=occupied?-1:now;
            setDirty();
        }
        return !occupied && now-absent>=GRACE;
    }
    void checkRetreat(ServerLevel level,DragonKing king) {
        if (!king.engaged()) return;
        if (!fighting) provoke(king);
        long now=level.getGameTime();
        if (!absence(now,level.getDifficulty()!=Difficulty.PEACEFUL
                && level.players().stream().anyMatch(king::targetable))) return;
        // An unloaded court may have passed its deadline. Apply one pulse only.
        if (king.recoverCrowns()) {
            fighting=false;
            absent=-1;
        } else absent=now-GRACE+20;
        setDirty();
    }
    private static void death(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof DragonKing king) || !(king.level() instanceof ServerLevel level)) return;
        var court=data(level);
        if (court.defeat(king,level.getGameTime())) court.broadcast(level,false);
    }
    boolean defeat(DragonKing king,long now) {
        if (!owns(king) || !king.isDeadOrDying()) return false;
        due=now+COOLDOWN;
        site=null;
        owner=null;
        fighting=false;
        absent=-1;
        setDirty();
        return true;
    }
    private static void removed(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof DragonKing king) || !(event.getLevel() instanceof ServerLevel level)
                || king.getRemovalReason()==null || !king.getRemovalReason().shouldDestroy()) return;
        var court=data(level);
        if (court.owns(king)) {
            // A discard without a death must not pay out or move the marker.
            court.owner=null;
            court.fighting=false;
            court.absent=-1;
            court.setDirty();
        }
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        tag.putInt("Generation",generation);
        tag.putLong("Due",due);
        if (site!=null) tag.putLong("Site",site.asLong());
        if (owner!=null) tag.putUUID("Owner",owner);
        tag.putBoolean("Fighting",fighting);
        tag.putLong("Absent",absent);
        return tag;
    }
    static DragonCourt load(CompoundTag tag,HolderLookup.Provider registries) {
        var court=new DragonCourt();
        court.generation=tag.getInt("Generation");
        court.due=tag.getLong("Due");
        if (tag.contains("Site")) court.site=BlockPos.of(tag.getLong("Site"));
        if (tag.hasUUID("Owner")) court.owner=tag.getUUID("Owner");
        court.fighting=tag.getBoolean("Fighting");
        court.absent=tag.contains("Absent")?tag.getLong("Absent"):-1;
        return court;
    }

    // A login, respawn or dimension change replaces the entire marker, never a personal pin.
    record Crown(boolean visible,int x,int z) implements CustomPacketPayload {
        static final Type<Crown> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID,"dragon_court"));
        static final StreamCodec<ByteBuf,Crown> CODEC=StreamCodec.composite(ByteBufCodecs.BOOL,Crown::visible,
                ByteBufCodecs.VAR_INT,Crown::x,ByteBufCodecs.VAR_INT,Crown::z,Crown::new);
        @Override public Type<Crown> type() { return TYPE; }
    }
    private static WeakReference<Object> listener=new WeakReference<>(null);
    private static BlockPos marker;
    public static BlockPos marker(Object connection,Level level) {
        return connection!=null && listener.get()==connection && level!=null && level.dimension()==Level.OVERWORLD?marker:null;
    }
    private static void network(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Crown.TYPE,Crown.CODEC,(packet,ctx)->{
            if (!dev.theancientsouls.core.StateSync.current(ctx)) return;
            listener=new WeakReference<>(ctx.listener());
            marker=packet.visible?new BlockPos(packet.x,0,packet.z):null;
        });
    }
    Crown snapshot(Level world) {
        return site!=null && world.dimension()==Level.OVERWORLD?new Crown(true,site.getX(),site.getZ()):new Crown(false,0,0);
    }
    private static void sync(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !(p instanceof FakePlayer) && p.connection!=null
                && p.connection.hasChannel(Crown.TYPE))
            PacketDistributor.sendToPlayer(p,data(p.serverLevel()).snapshot(p.level()));
    }
    private void broadcast(ServerLevel level,boolean awakened) {
        for(var p:level.players()) if (!(p instanceof FakePlayer) && p.connection!=null && p.connection.hasChannel(Crown.TYPE)) {
            PacketDistributor.sendToPlayer(p,snapshot(level));
            if (awakened) p.sendSystemMessage(Component.translatable("map."+MOD_ID+".dragon_awake",site.getX(),site.getZ()));
        }
    }
}
