package dev.theancientsouls.souls;

import dev.theancientsouls.core.PlayerState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.CampfireBlock;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** The client finds a candidate only while the skill page is open. A purchase
 * checks one block in the player's current level, without loading a chunk. */
@EventBusSubscriber(modid = MOD_ID)
public final class CampRest {
    private static final String LAST_HIT = "camp_last_hit";
    private static final int RADIUS = 5, HEIGHT = 3, RECOVERY = 100;

    private CampRest() {}

    @SubscribeEvent
    public static void hurt(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player && event.getNewDamage() > 0)
            PlayerState.vitals(player).putLong(LAST_HIT, player.level().getGameTime());
    }

    static boolean recovering(Player player) {
        var state = PlayerState.vitals(player);
        return state.contains(LAST_HIT) && player.level().getGameTime() - state.getLong(LAST_HIT) < RECOVERY;
    }

    static boolean lit(Player player, BlockPos pos) {
        double dx = pos.getX() + .5 - player.getX(), dz = pos.getZ() + .5 - player.getZ();
        if (dx * dx + dz * dz > RADIUS * RADIUS || Math.abs(pos.getY() - player.getBlockY()) > HEIGHT)
            return false;
        var chunk = player.level().getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && CampfireBlock.isLitCampfire(chunk.getBlockState(pos));
    }

    static BlockPos find(Player player) {
        var feet = player.blockPosition();
        for (var pos : BlockPos.betweenClosed(feet.offset(-RADIUS, -HEIGHT, -RADIUS),
                feet.offset(RADIUS, HEIGHT, RADIUS)))
            if (lit(player, pos)) return pos.immutable();
        return null;
    }
}
