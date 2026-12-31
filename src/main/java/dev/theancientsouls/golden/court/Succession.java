package dev.theancientsouls.golden.court;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.world.Climate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

/** One office per Nether throne, including the five tribal capitals. An unloaded ruler still holds office. */
@EventBusSubscriber(modid = MOD_ID)
public final class Succession extends SavedData {
    static final long SEASON = Climate.DAYS_PER_YEAR * 24000L / 4;
    private static final String KEY = MOD_ID + "_nether_succession";
    private static final String HOME = MOD_ID + ":succession_home";
    private static final Factory<Succession> FACTORY = new Factory<>(Succession::new, Succession::load);
    private record Reign(@Nullable UUID ruler, long fell, long gameTick,boolean rewound) {}
    private final Map<Long,Reign> seats = new HashMap<>();

    private static Succession data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY,KEY);
    }

    private static long calendar(ServerLevel level) {
        return level.getServer().overworld().getDayTime();
    }

    boolean ready(BlockPos seat, long now) {
        return ready(seat,now,-1);
    }

    boolean ready(BlockPos seat,long now,long gameTick) {
        var reign = seats.get(seat.asLong());
        if (reign==null) return true;
        if (reign.ruler!=null) return false;
        if (reign.fell<=Long.MAX_VALUE-SEASON && now>=reign.fell+SEASON) return true;
        if (gameTick<0 || (!reign.rewound && now>=reign.fell)) return false;
        // Remember an observed rollback even after the sun reaches the old death date.
        if (!reign.rewound) {
            reign=new Reign(null,reign.fell,reign.gameTick<0 ? gameTick : reign.gameTick,true);
            seats.put(seat.asLong(),reign);
            setDirty();
        }
        return gameTick>=reign.gameTick && gameTick-reign.gameTick>=SEASON;
    }

    boolean take(BlockPos seat, UUID ruler, long now) {
        return take(seat,ruler,now,-1);
    }

    private boolean take(BlockPos seat, UUID ruler,long now,long gameTick) {
        if (!ready(seat,now,gameTick)) return false;
        seats.put(seat.asLong(),new Reign(ruler,0,-1,false));
        setDirty();
        return true;
    }

    boolean vacate(BlockPos seat, UUID ruler, long now, boolean died) {
        return vacate(seat,ruler,now,died,-1);
    }

    boolean vacate(BlockPos seat, UUID ruler,long now,boolean died,long gameTick) {
        var key = seat.asLong();
        var reign = seats.get(key);
        if (reign == null || !ruler.equals(reign.ruler)) return false;
        if (died) seats.put(key,new Reign(null,now,gameTick,false));
        else seats.remove(key);
        setDirty();
        return true;
    }

    @Nullable public static BlockPos home(Mob mob) {
        var tag = mob.getPersistentData();
        return tag.contains(HOME,Tag.TAG_LONG) ? BlockPos.of(tag.getLong(HOME)) : null;
    }

    /** Call near a loaded palace. The factory creates an unadded, fully configured ruler. */
    @Nullable public static Mob summon(ServerLevel level, BlockPos seat, Function<ServerLevel,? extends Mob> factory) {
        if (level.dimension() != Level.NETHER || !level.getServer().isSameThread()
                || level.getDifficulty() == Difficulty.PEACEFUL || !level.isPositionEntityTicking(seat)
                || !level.getWorldBorder().isWithinBounds(seat)) return null;
        var succession = data(level);
        long now = calendar(level);
        long tick=level.getGameTime();
        if (!succession.ready(seat,now,tick)) return null;
        // The fallback positions let a visitor stand on the spawn point. Never load a neighbour
        // from an AI or collision query and never clear player blocks to make room.
        for (int dx : new int[]{-6,6}) for (int dz : new int[]{-6,6})
            if (level.getChunkSource().getChunkNow((seat.getX()+dx)>>4,(seat.getZ()+dz)>>4)==null) return null;
        var mob = factory.apply(level);
        if (mob == null || mob.level()!=level || mob.isAddedToLevel() || !mob.isAlive()) return null;
        for (int step=0;step<9;step++) {
            int index = (step + 4) % 9;
            var pos = seat.offset((index%3-1)*3,0,(index/3-1)*3);
            if (!level.isPositionEntityTicking(pos) || !level.getBlockState(pos.below()).isSolid()
                    || !level.getFluidState(pos).isEmpty()) continue;
            mob.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            if (!level.noCollision(mob) || !level.getWorldBorder().isWithinBounds(mob.getBoundingBox())) continue;
            mob.setPersistenceRequired();
            mob.getPersistentData().putLong(HOME,seat.asLong());
            // Reserve before EntityJoinLevelEvent: a nested summon must not claim the same office.
            if (!succession.take(seat,mob.getUUID(),now,tick)) return null;
            boolean joined = false;
            try {
                joined = level.addFreshEntity(mob);
                return joined ? mob : null;
            } finally {
                if (!joined) succession.vacate(seat,mob.getUUID(),now,false);
            }
        }
        return null;
    }

    @SubscribeEvent(receiveCanceled=true)
    public static void death(LivingDropsEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel level
                && level.dimension()==Level.NETHER && mob.isDeadOrDying() && mob.isAddedToLevel()) {
            var seat = home(mob);
            if (seat!=null) data(level).vacate(seat,mob.getUUID(),calendar(level),true,level.getGameTime());
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension()!=Level.NETHER) return;
        var reason = mob.getRemovalReason();
        if (reason!=Entity.RemovalReason.DISCARDED && reason!=Entity.RemovalReason.KILLED) return;
        var seat = home(mob);
        if (seat != null) data(level).vacate(seat,mob.getUUID(),calendar(level),reason==Entity.RemovalReason.KILLED,level.getGameTime());
    }

    @SubscribeEvent
    public static void portal(EntityTravelToDimensionEvent event) {
        if (event.getEntity() instanceof Mob mob && mob.level().dimension()==Level.NETHER && home(mob)!=null)
            event.setCanceled(true);
    }

    static Succession load(CompoundTag tag, HolderLookup.Provider access) {
        var data = new Succession();
        var offices = tag.getList("Offices",Tag.TAG_COMPOUND);
        for (int i=0;i<offices.size();i++) {
            var entry = offices.getCompound(i);
            if (!entry.contains("Seat",Tag.TAG_LONG)) continue;
            long id = entry.getLong("Seat");
            if (entry.hasUUID("Ruler")) data.seats.put(id,new Reign(entry.getUUID("Ruler"),0,-1,false));
            else if (entry.contains("Fell",Tag.TAG_LONG)) data.seats.putIfAbsent(id,new Reign(null,entry.getLong("Fell"),
                    entry.contains("FellTick",Tag.TAG_LONG)?entry.getLong("FellTick"):-1,
                    entry.contains("FellTick",Tag.TAG_LONG) && entry.getBoolean("Rewound")));
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
        var offices = new ListTag();
        seats.forEach((seat,reign) -> {
            var entry = new CompoundTag();
            entry.putLong("Seat",seat);
            if (reign.ruler!=null) entry.putUUID("Ruler",reign.ruler);
            else {
                entry.putLong("Fell",reign.fell);
                if (reign.gameTick>=0) entry.putLong("FellTick",reign.gameTick);
                if (reign.rewound) entry.putBoolean("Rewound",true);
            }
            offices.add(entry);
        });
        tag.put("Offices",offices);
        return tag;
    }
}
