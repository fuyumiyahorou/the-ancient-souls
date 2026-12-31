package dev.theancientsouls.ecology;

import dev.theancientsouls.survival.NightPressure;
import java.util.ArrayDeque;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Ecology has already selected one natural ore drop for this player and tick. */
@EventBusSubscriber(modid=MOD_ID)
public final class ShallowMining {
    private static final int GRACE=40, QUIET=600, REST=1800;
    private static final int SEAM=12, AREA=24;
    private static final WeakHashMap<ServerPlayer,Noise> MINERS=new WeakHashMap<>();
    private static final WeakHashMap<ServerLevel,ArrayDeque<Rest>> AREAS=new WeakHashMap<>();
    private record Rest(BlockPos pos,long until) {}
    private record Noise(BlockPos start,long first,long last,int count) {}
    private ShallowMining() {}

    static boolean dark(ServerLevel level,BlockPos pos) {
        return level.hasChunkAt(pos) && level.getBrightness(LightLayer.BLOCK,pos)<6
                && level.getBrightness(LightLayer.SKY,pos)<6 && !NightPressure.nearLight(level,pos,6);
    }

    static boolean shallow(ServerLevel level,BlockPos pos) {
        if (level.dimension()!=Level.OVERWORLD || !level.hasChunkAt(pos)) return false;
        int depth=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX(),pos.getZ())-pos.getY();
        return depth>=6 && depth<=48 && !level.canSeeSky(pos);
    }

    private static boolean quiet(ServerPlayer player,ServerLevel level,Noise noise,long now) {
        return !player.isAlive() || player.isSpectator() || player.isCreative() || player.isShiftKeyDown()
                || level.dimension()!=Level.OVERWORLD || level.getDifficulty()==Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || now-noise.last>=QUIET || noise.start.distSqr(player.blockPosition())>SEAM*SEAM
                || Ecology.protectedHarvest(level,noise.start,player)
                || !dark(level,player.blockPosition()) || !dark(level,noise.start);
    }

    // Recheck only miners with an active warning. Movement never triggers a spawn.
    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount%10!=0 || MINERS.isEmpty()) return;
        var noise=MINERS.get(player);
        if (noise==null) return;
        long now=player.serverLevel().getGameTime();
        if (noise.count==0 ? now-noise.last>=REST : quiet(player,player.serverLevel(),noise,now))
            MINERS.remove(player);
    }

    static boolean resting(ServerLevel level,BlockPos pos,ServerPlayer player,boolean shallow,long now) {
        var recent=AREAS.get(level);
        var noise=MINERS.get(player);
        if (noise!=null && noise.count==0 && now-noise.last<REST
                && (shallow || noise.start.distSqr(pos)<=SEAM*SEAM)) return true;
        if (recent==null) return false;
        while (!recent.isEmpty() && recent.getFirst().until<=now) recent.removeFirst();
        int radius=shallow?AREA:SEAM;
        for (var area:recent) if (area.pos.distSqr(pos)<=radius*radius) {
            if (noise!=null && noise.count>0) MINERS.remove(player);
            return true;
        }
        return false;
    }

    // Check the same physical seam before letting an adjacent deep block take the old roll.
    static boolean mine(ServerLevel level,BlockPos pos,ServerPlayer player) {
        if (level.dimension()!=Level.OVERWORLD) return false;
        boolean shallow=shallow(level,pos);
        long now=level.getGameTime();
        if (resting(level,pos,player,shallow,now)) return true;
        if (!shallow) return false;
        var noise=MINERS.get(player);
        if (noise!=null && (noise.count==0 || quiet(player,level,noise,now) || noise.start.distSqr(pos)>SEAM*SEAM))
            noise=null;
        var next=new Noise(noise==null?pos.immutable():noise.start,noise==null?now:noise.first,now,
                noise==null?1:Math.min(3,noise.count+1));
        if (pos.distSqr(player.blockPosition())>SEAM*SEAM || !dark(level,pos) || quiet(player,level,next,now)) {
            MINERS.remove(player);
            return true;
        }
        MINERS.put(player,next);
        if (next.count<3) {
            boolean urgent=next.count==2;
            if (ThreatAlerts.mining(player,pos,urgent))
                player.playNotifySound(urgent?SoundEvents.SILVERFISH_AMBIENT:SoundEvents.TUFF_HIT,
                    SoundSource.HOSTILE,urgent?.75f:.55f,urgent?.85f:1.2f);
            return true;
        }
        if (now-next.first<GRACE) return true;
        // Never retry a sealed or saturated seam. Bound both recent area records
        // and the number of nearby enemies before delegating to the old encounter.
        var recent=AREAS.computeIfAbsent(level,l->new ArrayDeque<>());
        if (recent.size()>=128) {
            // Full global budget: no encounter and no personal rest. A fresh sequence
            // needs both warnings again when room becomes available.
            MINERS.remove(player);
            return true;
        }
        MINERS.put(player,new Noise(pos.immutable(),now,now,0));
        recent.addLast(new Rest(pos.immutable(),now+REST));
        if (!level.hasChunksAt(pos.getX()-3,pos.getZ()-3,pos.getX()+3,pos.getZ()+3)
                || !Veinborer.alone(level,pos) || !RockBeast.alone(level,pos)) return true;
        if (level.getEntitiesOfClass(Monster.class,new AABB(pos).inflate(16),Monster::isAlive).size()>=5) return true;
        Ecology.disturb(level,pos,player,Ecology.Encounter.ORE);
        return true;
    }
}
