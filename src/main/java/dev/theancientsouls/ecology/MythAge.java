package dev.theancientsouls.ecology;

import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Mob;

/** Only synchronize stage changes. The server counts loaded entity ticks and persists progress. */
public final class MythAge {
    private static final String KEY = "MythGrowingTicks";
    private static final int DAY = 24000;
    private int remaining, retry;

    public boolean change(Mob mob, EntityDataAccessor<Boolean> key, boolean baby) {
        var data = mob.getEntityData();
        if (data.get(key) == baby) return false;
        remaining = baby ? DAY : 0;
        retry = 0;
        data.set(key, baby);
        return true;
    }

    public void save(CompoundTag tag) {
        tag.putInt(KEY, remaining);
    }

    public void load(Mob mob, CompoundTag tag) {
        // Pre-growth saves used juvenile-sized bodies. Keep them until there is room to mature.
        int ticks = tag.contains(KEY, Tag.TAG_INT) ? Math.clamp(tag.getInt(KEY), 0, DAY) : DAY;
        mob.setBaby(ticks > 0);
        remaining = ticks;
        retry = 0;
    }

    public void tick(Mob mob, BooleanSupplier ready) {
        if (remaining == 0) return;
        if (remaining > 1) {
            --remaining;
            return;
        }
        if (retry > 0) {
            --retry;
            return;
        }
        retry = 19;
        if (mob.isPassenger() || mob.isVehicle() || !ready.getAsBoolean()) return;
        var level = mob.level();
        var box = mob.getType().getSpawnAABB(mob.getX(), mob.getY(), mob.getZ());
        if (box.minY < level.getMinBuildHeight() || box.maxY > level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(box)
                || !level.hasChunksAt(BlockPos.containing(box.minX - 1, box.minY, box.minZ - 1),
                        BlockPos.containing(box.maxX + 1, box.maxY, box.maxZ + 1))
                || !level.noCollision(mob, box)
                || !level.getEntities(mob, box, e -> e.isAlive() && e.isPickable() && !e.isSpectator()).isEmpty()) return;
        mob.setBaby(false);
    }
}
