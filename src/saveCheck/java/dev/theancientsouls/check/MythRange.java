package dev.theancientsouls.check;

import dev.theancientsouls.ecology.Mistkirin;
import dev.theancientsouls.ecology.Tidecoil;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/** Observe live populations without placing or deleting any mobs. One fresh world per seed. */
final class MythRange {
    private static final int SITES = 12, DURATION = 300;
    private static CompletableFuture<Boolean> job;
    private static final Set<UUID> counted = new HashSet<>();
    private static final Set<BlockPos> visited = new HashSet<>();
    private static int site, start, young, adults, first, lastSample, peak;
    private static BlockPos center;

    static boolean tick(Minecraft mc) {
        if (job != null) {
            if (!job.isDone()) return false;
            if (job.join()) return true;
        }
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        job=server.submit(() -> observe(server.getPlayerList().getPlayer(id)));
        return false;
    }

    private static boolean fits(Holder<Biome> biome) {
        return switch (site % 3) {
            case 0 -> biome.is(BiomeTags.IS_DEEP_OCEAN);
            case 1 -> biome.is(Biomes.MEADOW);
            default -> biome.is(Biomes.CHERRY_GROVE);
        };
    }

    private static boolean observe(ServerPlayer p) {
        var world=p.serverLevel();
        var source=world.getChunkSource();
        int now=world.getServer().getTickCount();
        if (center==null) {
            if (site==0) {
                SaveCheck.expect(world.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING),"spawning off");
                p.setGameMode(GameType.CREATIVE);
                p.getAbilities().flying=true;
                p.onUpdateAbilities();
            }
            var rng=RandomSource.create(77113L+site);
            var biomes=source.getGenerator().getBiomeSource();
            for(int tries=0;tries<200000;tries++) {
                int x=rng.nextInt(1024)-512, z=rng.nextInt(1024)-512;
                if (!fits(biomes.getNoiseBiome(x*4+2,site%3==0?13:27,z*4+2,source.randomState().sampler()))) continue;
                int bx=16*x+8,bz=16*z+8;
                // Level.getHeight returns the minimum height outside loaded terrain.
                var chunk=world.getChunk(x,z);
                var at=new BlockPos(bx,site%3==0 ? world.getSeaLevel()-9 :
                        chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,8,8)+1,bz);
                if (visited.stream().anyMatch(v->v.distSqr(at)<512*512) || !fits(world.getBiome(at))
                        || site%3!=0 && at.getY()<80) continue;
                center=at;
                visited.add(at);
                break;
            }
            SaveCheck.expect(center!=null,"no biome "+site);
            p.teleportTo(world,center.getX()+.5,center.getY()+14,center.getZ()+.5,0,60);
            start=now;
            young=adults=peak=0;
            lastSample=now;
            first=-1;
            return false;
        }
        int elapsed=now-start;
        if (now-lastSample>=5 || elapsed>=DURATION) {
            lastSample=now;
            int alive=0;
            for (var mob:world.getEntitiesOfClass(Mob.class,new AABB(center).inflate(80),
                    m->m.isAlive() && (site%3==0 ? m instanceof Tidecoil : m instanceof Mistkirin))) {
                ++alive;
                if (!counted.add(mob.getUUID())) continue;
                if (first<0) first=elapsed;
                if (mob.isBaby()) young++; else adults++;
                System.out.println("TAS_WILD_SEEN site="+site+" at="+mob.blockPosition().toShortString()
                        +" age="+(mob.isBaby()?"young":"adult")+" tick="+elapsed);
            }
            peak=Math.max(peak,alive);
        }
        if (elapsed<DURATION) return false;
        System.out.println("TAS_WILD_SITE "+world.getSeed()+","+site+","+world.getBiome(center).unwrapKey().orElseThrow().location()
                +","+center.getX()+","+center.getY()+","+center.getZ()+","+elapsed+","+first+","+adults+","+young+","+peak);
        center=null;
        if (++site<SITES) return false;
        System.out.println("TAS_WILD_OK sites="+site+" unique="+counted.size());
        return true;
    }
}
