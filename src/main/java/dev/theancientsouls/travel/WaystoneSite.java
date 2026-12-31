package dev.theancientsouls.travel;

import dev.theancientsouls.landmarks.WayfarerRuin;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Identify a landmark once, while its owner is standing at the stone.
 * No remote terrain, loot or permanent activation is read from a map. */
final class WaystoneSite {
    private WaystoneSite() {}

    static final Set<String> VANILLA = Set.of("igloo","jungle_pyramid","desert_pyramid",
            "ancient_city","bastion_remnant","fortress","end_city");

    static boolean known(String id) {
        return switch (id) {
            case "village", "wayfarer_ruin", "snow_tomb", "ruined_foundry", "crystal_hollow" -> true;
            default -> VANILLA.contains(id);
        };
    }

    static String identify(ServerLevel level, BlockPos position) {
        var chunk = level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4);
        if (chunk == null) return "";
        // Only inspect barrel markers in this same loaded chunk. Never unpack a loot table.
        for (var pos : chunk.getBlockEntitiesPos()) {
            if (Math.abs(pos.getY()-position.getY()) > 18 || !chunk.getBlockState(pos).is(Blocks.BARREL)) continue;
            var barrel = chunk.getBlockEntity(pos);
            if (barrel == null) continue;
            if (WayfarerRuin.isCache(barrel)) return "wayfarer_ruin";
            var shrine = barrel.getPersistentData().getString(MOD_ID + ":shrine");
            switch (shrine) {
                case "snow_tomb", "ruined_foundry", "crystal_hollow" -> { return shrine; }
                case "crystal_hollow_dungeon" -> { return "crystal_hollow"; }
            }
        }
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (var entry : chunk.getAllStarts().entrySet()) {
            var id = registry.getKey(entry.getKey());
            if (id == null || !entry.getValue().isValid() || !id.getNamespace().equals("minecraft")) continue;
            if (id.getPath().startsWith("village_")) return "village";
            if (VANILLA.contains(id.getPath())) return id.getPath();
        }
        return "";
    }
}
