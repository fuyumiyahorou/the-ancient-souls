package dev.theancientsouls.expedition;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/** Isolate a complete delve run from the test world's actual milestones. */
public final class DelveBattlePressure implements AutoCloseable {
    private final ServerLevel level;
    private final PressureData previous;

    public DelveBattlePressure(ServerLevel level) {
        this.level = level;
        previous = WorldPressure.data(level);
        install(new PressureData());
    }

    private void install(PressureData data) {
        level.getServer().overworld().getDataStorage().set(WorldPressure.KEY,data);
        WorldPressure.refresh(level);
    }

    public int weight(int rank) {
        return WorldPressure.data(level).save(new CompoundTag(),level.registryAccess())
                .getCompound("boss").getInt("delve_" + rank);
    }

    public int realmWeight(int kind) {
        return WorldPressure.data(level).save(new CompoundTag(),level.registryAccess())
                .getCompound("boss").getInt("realm_" + kind);
    }

    @Override public void close() { install(previous); }
}
