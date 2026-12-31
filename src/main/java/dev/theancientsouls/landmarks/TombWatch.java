package dev.theancientsouls.landmarks;

import dev.theancientsouls.ecology.Cairnguard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class TombWatch {
    static final String PENDING = MOD_ID + ":cairnguard_pending";
    private TombWatch() {}

    @SubscribeEvent
    public static void approach(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                && player.tickCount % 10 == 0) enter(player);
    }

    static boolean enter(net.minecraft.world.entity.player.Player player) {
        if (!(player.level() instanceof net.minecraft.server.level.ServerLevel level)) return false;
        if (level.dimension() != Level.OVERWORLD || player.isSpectator() || player.isCreative() || !player.isAlive()
                || level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return false;
        BlockPos feet = player.blockPosition();
        int x = feet.getX() & 15, z = feet.getZ() & 15;
        // All large tombs face south and occupy one chunk. Look only beneath the entrance.
        if (x < 7 || x > 9 || z < 8 || z > 14 || !level.hasChunkAt(feet)) return false;
        var at = feet.offset(8 - x, 0, 3 - z).mutable();
        for (int i = 0; i <= 7; i++, at.move(0, -1, 0)) {
            if (!level.getBlockState(at).is(Blocks.BARREL)
                    || !(level.getBlockEntity(at) instanceof BarrelBlockEntity cache)
                    || !cache.getPersistentData().getBoolean(PENDING)
                    || Landmarks.challengeOrigin(level, at) == null) continue;
            if (!Cairnguard.guardTomb(level, at.south(3))) return false;
            cache.getPersistentData().remove(PENDING);
            cache.setChanged();
            return true;
        }
        return false;
    }
}
