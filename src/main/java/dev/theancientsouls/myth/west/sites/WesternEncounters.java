package dev.theancientsouls.myth.west.sites;

import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.myth.west.beasts.WesternBoss;
import dev.theancientsouls.myth.west.sites.WesternLedger.Key;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.EventHooks;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** All live terrain checks, entity creation and ownership changes run on the server thread. */
final class WesternEncounters {
    private static final Map<ServerPlayer,Notice> SHOWN=new WeakHashMap<>();
    private record Notice(Key key,String message,long tick) {}

    // A replay retains the historical clear. The current owner takes precedence for visitors.
    @Nullable static String notice(WesternLedger ledger,Key key,boolean inside) {
        if (ledger.active(key)) return "busy";
        if (ledger.cleared(key)) return "cleared";
        return inside ? null : "threshold";
    }

    static void started(ServerPlayer player,Key key,long now) {
        // Keep the altar's success message visible to the player who paid.
        SHOWN.put(player,new Notice(key,"busy",now));
    }

    private static void tell(ServerPlayer player,Key key,String message,long now) {
        var last=SHOWN.get(player);
        if (last!=null && last.key.equals(key) && last.message.equals(message)
                && (message.equals("busy") || now-last.tick<1200)) return;
        SHOWN.put(player,new Notice(key,message,now));
        player.displayClientMessage(message.equals("busy")?Component.translatable("rematch."+MOD_ID+".busy")
                :Component.translatable("western."+MOD_ID+"."+message,
                Component.translatable("entity."+MOD_ID+"."+key.id())),true);
    }

    static void visit(ServerPlayer player) {
        var level=player.serverLevel();
        var at=player.chunkPosition();
        var here=level.getChunkSource().getChunkNow(at.x,at.z);
        if (here==null) return;
        var site=WesternSite.read(here.getExistingDataOrNull(WesternSites.SITE.get()));
        long now=level.getServer().overworld().getGameTime();
        if (site!=null && site.bounds().isInside(player.blockPosition())) {
            var key=Key.of(site.id(),site.center());
            var ledger=WesternLedger.get(level);
            var message=notice(ledger,key,WesternSites.inside(site.center(),site.id(),player.position()));
            if (message!=null) tell(player,key,message,now);
            else if (level.getDifficulty()!=Difficulty.PEACEFUL && ledger.available(key,now) && assembled(level,site)
                    && spawn(level,site.center(),site.id(),true,now)!=null) started(player,key,now);
            return;
        }
        if (level.dimension()!=Level.OVERWORLD || level.getDifficulty()==Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        int bucket=Math.floorMod(player.getUUID().hashCode(),6);
        long clock=level.getServer().getTickCount()/10L;
        if (clock%6!=bucket) return;
        int stage=WorldPressure.generationStage(level);
        if (stage<1) return;
        // Rotate through the sixteen cells on the two-chunk ring, two probes per three seconds.
        for (int n=0;n<2;n++) {
            int index=Math.floorMod(clock/6+8*n,16);
            int side=index/4,offset=index%4-2;
            int x=at.x+switch(side) { case 0 -> offset; case 1 -> 2; case 2 -> -offset; default -> -2; };
            int z=at.z+switch(side) { case 0 -> -2; case 1 -> offset; case 2 -> 2; default -> -offset; };
            var candidate=wild(level,new ChunkPos(x,z),stage);
            if (candidate==null || candidate.pos.closerToCenterThan(player.position(),20)
                    || !candidate.pos.closerToCenterThan(player.position(),62)) continue;
            var key=Key.of(candidate.id,candidate.pos);
            if (!WesternLedger.get(level).available(key,now)) continue;
            if (!level.getEntitiesOfClass(WesternBoss.class,new AABB(candidate.pos).inflate(72)).isEmpty()) continue;
            if (spawn(level,candidate.pos,candidate.id,false,now)!=null) {
                tell(player,key,"wild",now);
                return;
            }
        }
    }

    static boolean assembled(ServerLevel level,WesternSite site) {
        for (int x=-16;x<=16;x+=16) for (int z=-16;z<=16;z+=16) {
            var at=site.center().offset(x,0,z);
            var chunk=level.getChunkSource().getChunkNow(at.getX()>>4,at.getZ()>>4);
            if (chunk==null || !site.equals(WesternSite.read(chunk.getExistingDataOrNull(WesternSites.SITE.get()))))
                return false;
        }
        return true;
    }

    record Candidate(BlockPos pos,String id) {}

    @Nullable static String species(Holder<Biome> biome,int stage) {
        String id=biome.is(BiomeTags.IS_DEEP_OCEAN)?"leviathan":
                biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP)?"hydra":
                biome.is(BiomeTags.IS_BADLANDS) || biome.is(Biomes.WINDSWEPT_SAVANNA)?"chimera":null;
        return WesternSites.open(id,stage)?id:null;
    }

    @Nullable static Candidate wild(ServerLevel level,ChunkPos chunk,int stage) {
        if (level.dimension()!=Level.OVERWORLD) return null;
        var data=level.getChunkSource().getChunkNow(chunk.x,chunk.z);
        if (data==null || data.hasAnyStructureReferences() || !data.getBlockEntitiesPos().isEmpty()) return null;
        int x=chunk.getMiddleBlockX(),z=chunk.getMiddleBlockZ();
        int y=level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z);
        var top=new BlockPos(x,y,z);
        if (!level.isPositionEntityTicking(top) || !level.getWorldBorder().isWithinBounds(top)
                || level.isOutsideBuildHeight(top.above(4)) || y<=level.getMinBuildHeight()+4) return null;
        String id=species(level.getBiome(top),stage);
        if (id==null) return null;
        int floor=level.getHeight(Heightmap.Types.OCEAN_FLOOR,x,z);
        if (id.equals("leviathan")) {
            if (y-floor<14 || Math.abs(level.getSeaLevel()-y)>2) return null;
            return new Candidate(top.below(8),id);
        }
        if (id.equals("hydra") && y-floor>3) return null;
        var ground=level.getBlockState(new BlockPos(x,floor-1,z));
        if (!ground.is(BlockTags.DIRT) && !ground.is(BlockTags.SAND) && !ground.is(BlockTags.TERRACOTTA)
                && !ground.is(BlockTags.BASE_STONE_OVERWORLD) && !ground.is(Blocks.MUD)
                && !ground.is(Blocks.GRAVEL) && !ground.is(Blocks.CLAY)) return null;
        return new Candidate(top.atY(floor),id);
    }

    @Nullable static WesternBoss spawn(ServerLevel level,BlockPos home,String id,boolean guardian,long now) {
        if (guardian!=WesternSites.guardian(id) || !WesternSites.open(id,5)
                || level.dimension()!=(id.equals("cerberus")?Level.NETHER:Level.OVERWORLD)
                || level.getDifficulty()==Difficulty.PEACEFUL || !level.getServer().isSameThread()
                || !level.isPositionEntityTicking(home)) return null;
        var ledger=WesternLedger.get(level);
        var key=Key.of(id,home);
        if (!ledger.available(key,now)) return null;
        var mob=WesternBoss.create(level,home,id,guardian);
        if (mob==null || mob.guardian()!=guardian || !id.equals(mob.species())) return null;
        EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(home),
                guardian?MobSpawnType.STRUCTURE:MobSpawnType.NATURAL,null);
        if (mob.isSpawnCancelled()) return null;
        mob.setPersistenceRequired();
        // Multiple landing pads avoid a player standing on the centre or an excavated throne.
        for (int i=0;i<(guardian?25:1);i++) {
            int slot=(12+i)%25;
            var pos=home.offset((slot%5-2)*4,0,(slot/5-2)*4);
            if (!safe(level,mob,pos)) continue;
            if (!ledger.reserve(key,mob.getUUID(),now)) return null;
            boolean added=false;
            try {
                added=level.addFreshEntity(mob);
                return added?mob:null;
            } finally {
                if (!added) ledger.finish(key,mob.getUUID(),now,false);
            }
        }
        return null;
    }

    private static boolean safe(ServerLevel level,WesternBoss mob,BlockPos pos) {
        boolean aquatic=mob.species().equals("kraken") || mob.species().equals("leviathan");
        mob.setPos(pos.getBottomCenter());
        var bounds=mob.getBoundingBox();
        if (!level.getWorldBorder().isWithinBounds(bounds) || !level.noCollision(mob)) return false;
        for (var player:level.players())
            if (!player.isSpectator() && player.getBoundingBox().intersects(bounds)) return false;
        var box=bounds.deflate(.001);
        for (var at:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),
                BlockPos.containing(box.maxX,box.maxY,box.maxZ))) {
            var fluid=level.getFluidState(at);
            if (aquatic) {
                if (!fluid.is(FluidTags.WATER)) return false;
            } else if (!fluid.isEmpty() && !(mob.species().equals("hydra") && fluid.is(FluidTags.WATER))) return false;
            if (!aquatic && at.getY()==pos.getY() && !level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP))
                return false;
        }
        return true;
    }

    private WesternEncounters() {}
}
