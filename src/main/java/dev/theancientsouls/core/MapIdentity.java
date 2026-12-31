package dev.theancientsouls.core;

import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

/** Opaque save identity shared across dimensions; never exposes the seed or local file name. */
public final class MapIdentity extends SavedData {
    private static final Factory<MapIdentity> FACTORY = new Factory<>(MapIdentity::create,
            (tag, lookup) -> tag.hasUUID("id") ? new MapIdentity(tag.getUUID("id")) : create());
    private final UUID id;

    private MapIdentity(UUID id) { this.id = id; }

    private static MapIdentity create() {
        var data = new MapIdentity(UUID.randomUUID());
        data.setDirty();
        return data;
    }

    public static UUID id(ServerPlayer player) {
        return player.serverLevel().getServer().overworld().getDataStorage()
                .computeIfAbsent(FACTORY, "the_ancient_souls_map_identity").id;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        tag.putUUID("id", id);
        return tag;
    }
}
