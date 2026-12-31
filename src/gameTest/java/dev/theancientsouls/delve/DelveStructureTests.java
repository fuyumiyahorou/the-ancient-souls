package dev.theancientsouls.delve;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.level.block.Blocks.*;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DelveStructureTests {
    @GameTest(template = "empty", batch = "delve_structure")
    public static void onlyNewLandAfterMilestone(GameTestHelper t) {
        var access = t.getLevel().registryAccess();
        var entry = access.registryOrThrow(Registries.STRUCTURE).get(DelveStructure.ID);
        var set = access.registryOrThrow(Registries.STRUCTURE_SET).get(DelveStructure.ID);
        var habitats = access.registryOrThrow(Registries.BIOME);
        t.assertTrue(entry instanceof DelveStructure && set != null && set.structures().size() == 1
                && set.structures().getFirst().structure().value() == entry
                && set.placement() instanceof RandomSpreadStructurePlacement spread && spread.spacing() == 28
                && spread.separation() == 12 && entry.biomes().contains(habitats.getHolderOrThrow(Biomes.PLAINS))
                && !entry.biomes().contains(habitats.getHolderOrThrow(Biomes.OCEAN))
                && !entry.biomes().contains(habitats.getHolderOrThrow(Biomes.DEEP_FROZEN_OCEAN)),
                "bad structure registry or habitats");
        for (int i = 0; i <= 6; i++)
            t.assertTrue(DelveStructure.fresh(i, ChunkStatus.EMPTY, false) == (i >= 1 && i <= 5)
                    && !DelveStructure.fresh(i, ChunkStatus.STRUCTURE_STARTS, false)
                    && !DelveStructure.fresh(i, ChunkStatus.FULL, false)
                    && !DelveStructure.fresh(i, ChunkStatus.EMPTY, true), "invalid start gate " + i);
        t.succeed();
    }

    @GameTest(template = "empty", batch = "delve_structure")
    public static void frozenStartAndExactChunkPartition(GameTestHelper t) {
        var ctx = StructurePieceSerializationContext.fromLevel(t.getLevel());
        var structure = ctx.registryAccess().registryOrThrow(Registries.STRUCTURE).get(DelveStructure.ID);
        var placement = ctx.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(DelveStructure.ID).placement();
        for (int rank = 1; rank <= 3; rank++) {
            var start = new ChunkPos(-3, -1);
            var site = new DelveSite(start.getBlockAt(32, 40, 32), rank, Long.MIN_VALUE + rank);
            var entry = start.getBlockAt(8, 83, 8);
            var piece = new DelvePiece(site, entry,rank==3?5:rank);
            var original = new StructureStart(structure, start, 2, new PiecesContainer(List.of(piece)));
            var stored = original.createTag(ctx, start);
            var decoded = StructureStart.loadStaticStart(ctx, stored, 971321L);
            t.assertTrue(decoded != null && decoded.isValid() && decoded.getReferences() == 2
                    && decoded.getPieces().size() == 1 && decoded.getPieces().getFirst() instanceof DelvePiece
                    && placement.getLocatePos(start).atY(entry.getY()).equals(entry), "lost structure start or locate offset");
            var copy = (DelvePiece)decoded.getPieces().getFirst();
            var frozen=new CompoundTag();
            copy.writeSite(frozen);
            t.assertTrue(DelvePiece.initialStage(frozen)==(rank==3?5:rank),"wrong reward stage");
            frozen.remove("LayoutVersion");
            t.assertTrue(DelvePiece.initialStage(frozen)==0 && site.equals(DelvePiece.readSite(frozen)),
                    "unversioned piece gained new rooms");
            t.assertTrue(site.equals(copy.site()) && entry.equals(copy.entrance())
                    && decoded.getBoundingBox().equals(original.getBoundingBox())
                    && decoded.getBoundingBox().minY() == site.floor(rank).getY() - 1, "reopen changed depth or seed");
            int area = 0, parts = 0;
            for (int x = -1; x <= 5; x++) for (int z = -1; z <= 5; z++) {
                var at = new ChunkPos(start.x + x, start.z + z);
                // Switch to the reloaded start halfway through a negative-coordinate boundary.
                var clip = (x < 2 ? piece : copy).slice(piece.getBoundingBox(), at);
                if (clip == null) continue;
                t.assertTrue(clip.minX() >= at.getMinBlockX() && clip.maxX() <= at.getMaxBlockX()
                        && clip.minZ() >= at.getMinBlockZ() && clip.maxZ() <= at.getMaxBlockZ(), "escaped target chunk");
                area += clip.getXSpan() * clip.getZSpan();
                parts++;
            }
            t.assertTrue(area == 65 * 65 && parts == 25, "lost or duplicated area " + area);
        }
        t.succeed();
    }

    @GameTest(template = "den_site", batch = "delve_structure")
    public static void dryLadderLocalLookup(GameTestHelper t) {
        var level = t.getLevel();
        var entry = t.absolutePos(new BlockPos(16, 16, 16));
        var base = entry.below(12);
        var site = new DelveSite(base.offset(24, 0, 24), 1, 77113L);
        var piece = new DelvePiece(site, entry);
        var clip = BoundingBox.fromCorners(base.offset(-3, 0, -3), entry.offset(3, 5, 3));
        var chunk = level.getChunkAt(entry);
        var type = DelveStructure.SITE.get();
        t.assertTrue(chunk.getExistingDataOrNull(type) == null, "nonempty fixture");
        var outside = entry.east(4);
        level.setBlock(outside, OBSIDIAN.defaultBlockState(), 2);
        for (int y = 6; y <= 10; y++) level.setBlock(base.above(y), WATER.defaultBlockState(), 2);
        piece.shaft(level, clip);
        var stored = new CompoundTag();
        piece.writeSite(stored);
        chunk.setData(type, stored.copy());
        try {
            t.assertTrue(site.equals(DelveStructure.find(level, entry))
                    && site.equals(DelveStructure.find(level, base))
                    && DelveStructure.find(level, base.below(2)) == null
                    && level.getBlockState(outside).is(OBSIDIAN), "lookup or shaft boundary");
            for (int y = 0; y <= 12; y++) {
                var pos = base.above(y);
                var rung = level.getBlockState(pos);
                t.assertTrue(rung.is(LADDER) && rung.getValue(LadderBlock.FACING) == Direction.NORTH
                        && rung.getFluidState().isEmpty() && rung.canSurvive(level, pos), "bad rung " + y);
            }
            for (int z = 1; z <= 3; z++) {
                var exit = entry.north(z);
                t.assertTrue(level.isEmptyBlock(exit) && level.isEmptyBlock(exit.above())
                        && level.getBlockState(exit.below()).isSolid(), "blocked north exit");
            }
            stored.putInt("Stage", 0);
            t.assertTrue(DelvePiece.readSite(stored) == null, "accepted invalid stage");
        } finally {
            chunk.removeData(type);
        }
        t.succeed();
    }
}
