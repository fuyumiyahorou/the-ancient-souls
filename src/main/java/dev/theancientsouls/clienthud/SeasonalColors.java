package dev.theancientsouls.clienthud;

import dev.theancientsouls.world.Climate;
import dev.theancientsouls.world.SeasonalTint;
import java.util.Collections;
import java.util.Iterator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class SeasonalColors {
    private static volatile SeasonalTint palette = SeasonalTint.NONE;
    private static ClientLevel world;
    private static int day;
    private static Iterator<BlockPos.MutableBlockPos> pending = Collections.emptyIterator();

    private SeasonalColors() {}

    public static int apply(int rgb, float temperature, boolean leaves) {
        return palette.apply(rgb, temperature, leaves);
    }

    private static boolean tinted(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK) || state.is(BlockTags.LEAVES) || state.is(Blocks.VINE)
                || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS) || state.is(Blocks.FERN)
                || state.is(Blocks.POTTED_FERN) || state.is(Blocks.LARGE_FERN) || state.is(Blocks.PINK_PETALS)
                || state.is(Blocks.SUGAR_CANE);
    }

    @SubscribeEvent
    public static void step(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null || level.dimension() != Level.OVERWORLD || mc.player == null) {
            world = null;
            palette = SeasonalTint.NONE;
            pending = Collections.emptyIterator();
            return;
        }
        int today = Climate.dayAt(level.getDayTime());
        if (level != world || today != day) {
            var next = SeasonalTint.at(level.getDayTime());
            if (level != world || !palette.equals(next)) {
                boolean changedWorld = level != world;
                world = level;
                palette = next;
                level.clearTintCaches();
                // On entry, new sections already build with this palette. On a transition, recompile
                // only potentially tinted sections, nearest first, without a synchronous world reload.
                var centre = mc.player.chunkPosition();
                pending = changedWorld ? Collections.emptyIterator()
                        : BlockPos.spiralAround(new BlockPos(centre.x, 0, centre.z), mc.options.getEffectiveRenderDistance(),
                                Direction.EAST, Direction.SOUTH).iterator();
            }
            day = today;
        }
        int budget = 4;
        for (int columns = 0; columns < 4 && budget > 0 && pending.hasNext(); columns++) {
            var cell = pending.next();
            var chunk = level.getChunkSource().getChunkNow(cell.getX(), cell.getZ());
            if (chunk == null) continue;
            var sections = chunk.getSections();
            for (int i = sections.length - 1; i >= 0; --i) {
                if (sections[i].hasOnlyAir() || !sections[i].maybeHas(SeasonalColors::tinted)) continue;
                mc.levelRenderer.setSectionDirty(cell.getX(), level.getSectionYFromSectionIndex(i), cell.getZ());
                budget--;
            }
        }
    }
}
