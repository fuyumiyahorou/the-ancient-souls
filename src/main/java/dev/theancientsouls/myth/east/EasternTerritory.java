package dev.theancientsouls.myth.east;

import dev.theancientsouls.myth.east.EasternMyths.Kind;
import dev.theancientsouls.myth.MythAltars;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.myth.east.EasternMyths.SITE;

/** The central chunk owns one identity, separately from the server's first-kill ledger. */
@EventBusSubscriber(modid=MOD_ID)
public final class EasternTerritory {
    private static final int ABSENT=200;
    private EasternTerritory() {}

    static CompoundTag create(Kind kind,BlockPos home) {
        var record=new CompoundTag();
        record.putString("Kind",kind.id);
        record.putLong("Home",home.asLong());
        return record;
    }

    static boolean owns(CompoundTag record,Kind kind,BlockPos home,UUID id) {
        return record!=null && record.getString("Kind").equals(kind.id)
                && record.getLong("Home")==home.asLong() && !record.getBoolean("Spent")
                && record.hasUUID("Resident") && id.equals(record.getUUID("Resident"));
    }

    static boolean ready(CompoundTag record,long now) {
        return !record.getBoolean("Spent") && !record.contains("Resident") && now>=record.getLong("Ready");
    }

    static boolean defeat(CompoundTag record,Kind kind,BlockPos home,UUID id,long now) {
        if (!owns(record,kind,home,id)) return false;
        record.remove("Resident");
        record.remove("Absent");
        if (kind.cooldown==0) record.putBoolean("Spent",true);
        record.putLong("Ready",now+(kind.cooldown==0?MythAltars.COOLDOWN:kind.cooldown));
        return true;
    }

    public static boolean altar(ServerLevel level,BlockPos pos) {
        if (level.dimension()!=Level.OVERWORLD) return false;
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk==null) return false;
        var data=chunk.getExistingDataOrNull(SITE.get());
        if (data==null || !data.contains("Home",Tag.TAG_LONG) || !data.getBoolean("Spent")
                || data.contains("Resident") || data.getLong("Ready")>level.getGameTime()) return false;
        var kind=Kind.parse(data.getString("Kind"));
        if (kind==null || kind.cooldown!=0) return false;
        var floor=BlockPos.of(data.getLong("Home")).below(kind==Kind.ZHU?3:1);
        return pos.getY()==floor.getY() && Math.abs(pos.getX()-floor.getX())<=1 && Math.abs(pos.getZ()-floor.getZ())<=1;
    }

    public static void challenge(PlayerInteractEvent.RightClickBlock event,ServerPlayer p) {
        var level=p.serverLevel();
        var chunk=level.getChunkAt(event.getPos());
        var data=chunk.getExistingDataOrNull(SITE.get());
        if (data==null || !data.contains("Home",Tag.TAG_LONG)) return;
        var kind=Kind.parse(data.getString("Kind"));
        if (kind==null || kind.cooldown!=0) return;
        var home=BlockPos.of(data.getLong("Home"));
        long ready=data.getBoolean("Spent") && !data.contains("Resident") ? data.getLong("Ready") : -1;
        MythAltars.attempt(event,p,home.below(kind==Kind.ZHU?3:1),ready,()->{
            if (!level.isPositionEntityTicking(home)) return false;
            data.remove("Spent");
            if (wake(level,chunk,home,kind)!=null) return true;
            data.putBoolean("Spent",true);
            return false;
        });
    }

    static LevelChunk loaded(EasternBeast beast) {
        if (!(beast.level() instanceof ServerLevel level) || level.dimension()!=Level.OVERWORLD || beast.home==null)
            return null;
        return level.getChunkSource().getChunkNow(beast.home.getX()>>4,beast.home.getZ()>>4);
    }

    static boolean current(EasternBeast beast) {
        var chunk=loaded(beast);
        return chunk!=null && owns(chunk.getExistingDataOrNull(SITE.get()),beast.kind,beast.home,beast.getUUID());
    }

    static void finish(EasternBeast beast) {
        var chunk=loaded(beast);
        if (chunk!=null && defeat(chunk.getExistingDataOrNull(SITE.get()),beast.kind,beast.home,
                beast.getUUID(),beast.level().getGameTime())) chunk.setUnsaved(true);
    }

    @SubscribeEvent public static void approach(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || (p.tickCount+p.getId())%40!=0
                || p instanceof FakePlayer || !p.isAlive() || p.isRemoved() || p.isSpectator()) return;
        var level=p.serverLevel();
        if (level.dimension()!=Level.OVERWORLD || level.getDifficulty()==Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        var at=p.chunkPosition();
        for (int x=at.x-1;x<=at.x+1;x++) for (int z=at.z-1;z<=at.z+1;z++) {
            var chunk=level.getChunkSource().getChunkNow(x,z);
            if (chunk==null) continue;
            var record=chunk.getExistingDataOrNull(SITE.get());
            if (record==null || record.getBoolean("Spent") || !record.contains("Home",Tag.TAG_LONG)) continue;
            var home=BlockPos.of(record.getLong("Home"));
            if (!home.equals(chunk.getPos().getBlockAt(8,home.getY(),8)) || level.isOutsideBuildHeight(home)
                    || p.distanceToSqr(home.getBottomCenter())>20*20 || !level.isNaturalSpawningAllowed(chunk.getPos())) continue;
            var kind=Kind.parse(record.getString("Kind"));
            if (kind!=null) wake(level,chunk,home,kind);
        }
    }

    static EasternBeast wake(ServerLevel level,LevelChunk chunk,BlockPos home,Kind kind) {
        var data=chunk.getExistingDataOrNull(SITE.get());
        if (data==null || data.getBoolean("Spent") || !data.getString("Kind").equals(kind.id)
                || data.getLong("Home")!=home.asLong() || !home.equals(chunk.getPos().getBlockAt(8,home.getY(),8))
                || level.dimension()!=Level.OVERWORLD) return null;
        long now=level.getGameTime();
        if (data.hasUUID("Resident")) {
            if (level.getEntity(data.getUUID("Resident"))!=null) {
                if (data.contains("Absent")) {
                    data.remove("Absent");
                    chunk.setUnsaved(true);
                }
                return null;
            }
            // Entity data is loaded separately. Never treat a missing entity as a victory.
            if (!data.contains("Absent")) {
                data.putLong("Absent",now);
                chunk.setUnsaved(true);
                return null;
            }
            if (now-data.getLong("Absent")<ABSENT) return null;
            data.remove("Resident");
            data.remove("Absent");
            chunk.setUnsaved(true);
        }
        if (!ready(data,now)) return null;
        var beast=kind.type().create(level);
        if (beast==null) return null;
        beast.bind(home);
        var pos=home.getBottomCenter();
        beast.moveTo(pos.x,pos.y,pos.z,level.random.nextFloat()*360,0);
        if (!level.getWorldBorder().isWithinBounds(beast.getBoundingBox()) || !level.noCollision(beast)
                || !level.isUnobstructed(beast) || kind.aquatic()!=level.containsAnyLiquid(beast.getBoundingBox())
                || kind.aquatic() && !beast.inWaterAt(home)) return null;
        data.putUUID("Resident",beast.getUUID());
        if (!level.addFreshEntity(beast)) {
            data.remove("Resident");
            return null;
        }
        chunk.setUnsaved(true);
        return beast;
    }
}
