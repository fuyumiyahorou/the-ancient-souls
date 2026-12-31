package dev.theancientsouls.adventure.frontier;

import dev.theancientsouls.gallery.Gallery55;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Select with -Pgallery55=frontier_.* for an overview, the approach and the upper court of each plan. */
public final class FrontierGallery {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private FrontierGallery() {}

    public static void collect() {
        Gallery55.add("frontier_span", (level, c) -> build(level, c, 0),
                18,19,23, 0,5,0,   0,2.5,18, 0,3,8,   -7,9,1, 0,7,-6);
        Gallery55.add("frontier_belfry", (level, c) -> build(level, c, 1),
                19,19,24, 0,8,-3,   0,3,14, 0,8,0,   6,12.6,-4, 0,13,-4);
        Gallery55.add("frontier_loom", (level, c) -> build(level, c, 2),
                -19,19,23, 0,7,0,   0,3,14, 0,7,-6,   4.8,6.7,2.6, 1,9,-9);
        Gallery55.add("frontier_tide", (level, c) -> build(level, c, 3),
                17,22,23, 0,6,-2,   0,3,15, 0,7,-4,   0,6.6,2, 0,8,-10);
        Gallery55.add("frontier_signal", (level, c) -> build(level, c, 4),
                19,20,23, 0,6,-1,   0,3,15, 1,6,-5,   -5.5,8.2,-3.5, 0,11,-9);
        Gallery55.add("frontier_labyrinth", (level, c) -> build(level, c, 5),
                12,28,17, 0,3,0,   0,2.5,17, 0,2.5,8,   0,6.5,5.8, 0,5.5,0);
    }

    private static void build(ServerLevel level, BlockPos c, int kind) {
        var site = new FrontierSite(c, kind, 5, 56000L + kind);
        var piece = new FrontierPiece(site);
        Gallery55.pad(level, c, 24, FrontierSite.DEPTH + 1, Blocks.STONE);
        piece.prepare(site.bounds(), level, (p, state) -> level.setBlock(p, state, FLAGS));
        piece.draw(site.bounds(), new FrontierLayout.Sink() {
            @Override public void block(int x, int y, int z, BlockState state) {
                level.setBlock(c.offset(x, y, z), state, FLAGS);
            }

            @Override public void loot(int x, int y, int z, int index) {
                FrontierEncounter.loot(level, site, c.offset(x, y, z), index);
            }

            @Override public void guard(int x, int y, int z, int index) {
                FrontierEncounter.guard(level, site, c.offset(x, y, z), index);
            }
        });
    }
}
