package dev.theancientsouls.realms;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class RealmStructureTests {
    private static final List<String> IDS = List.of("tide_sanctum", "ember_citadel", "astral_court");

    private static ResourceLocation id(int kind) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, IDS.get(kind - 1));
    }

    /** Pre-terrain candidates only. Exercise negative coordinates with the actual registered placements. */
    @GameTest(template="empty",batch="realm_structure")
    public static void challengeSpacing(GameTestHelper t) {
        var sets=t.getLevel().registryAccess().registryOrThrow(Registries.STRUCTURE_SET);
        int[] expected={460,414,415,419};
        for (int kind=0;kind<=3;kind++) {
            var spread=(RandomSpreadStructurePlacement)sets.get(kind==0?ResourceLocation.fromNamespaceAndPath(MOD_ID,"ancient_delve"):id(kind)).placement();
            var candidates=new java.util.ArrayList<ChunkPos>();
            for (int a=-11;a<=10;a++) for (int b=-11;b<=10;b++) {
                var pos=spread.getPotentialStructureChunk(5291L,a*spread.spacing(),b*spread.spacing());
                if (pos.x< -256 || pos.x>=256 || pos.z< -256 || pos.z>=256) continue;
                for (var previous:candidates) if (Math.max(Math.abs(previous.x-pos.x),Math.abs(previous.z-pos.z))<=12)
                    t.fail("clustered starts "+kind);
                candidates.add(pos);
            }
            t.assertTrue(candidates.size()==expected[kind],"placement sample "+kind+" count "+candidates.size());
        }
        t.succeed();
    }

    @GameTest(template = "empty", batch = "realm_structure")
    public static void dimensionStageAndPlacement(GameTestHelper t) {
        var access = t.getLevel().registryAccess();
        var dims = List.of(Level.OVERWORLD, Level.NETHER, Level.END);
        var biomes = List.of(Biomes.DEEP_OCEAN, Biomes.NETHER_WASTES, Biomes.END_HIGHLANDS);
        var habitats = access.registryOrThrow(Registries.BIOME);
        for (int kind = 1; kind <= 3; kind++) {
            var entry = (RealmStructure)access.registryOrThrow(Registries.STRUCTURE).get(id(kind));
            var set = access.registryOrThrow(Registries.STRUCTURE_SET).get(id(kind));
            t.assertTrue(entry != null && set != null && set.structures().size() == 1
                    && set.structures().getFirst().structure().value() == entry
                    && set.placement() instanceof RandomSpreadStructurePlacement spread
                    && spread.spacing() == 25 && spread.separation() == 12
                    && !entry.biomes().contains(habitats.getHolderOrThrow(Biomes.THE_END))
                    && !entry.biomes().contains(habitats.getHolderOrThrow(Biomes.PLAINS))
                    && !entry.biomes().contains(habitats.getHolderOrThrow(Biomes.DEEP_FROZEN_OCEAN)),
                    "bad registry or habitat " + kind);
            for (int i = 0; i < dims.size(); i++) {
                var level = t.getLevel().getServer().getLevel(dims.get(i));
                t.assertTrue(level != null && entry.biomes().contains(habitats.getHolderOrThrow(biomes.get(i))) == (i + 1 == kind),
                        "wrong dimension or biome " + kind);
                for (int stage = 0; stage <= 6; stage++)
                    t.assertTrue(entry.unlocked(level, stage) == (i + 1 == kind && stage >= kind && stage <= 5),
                            "bad gate " + kind + "/" + i + "/" + stage);
            }
        }
        t.assertTrue(RealmStructure.fresh(ChunkStatus.EMPTY, false)
                && !RealmStructure.fresh(ChunkStatus.EMPTY, true)
                && !RealmStructure.fresh(ChunkStatus.STRUCTURE_STARTS, false)
                && !RealmStructure.fresh(ChunkStatus.FULL, false), "old chunks accepted");
        t.succeed();
    }

    @GameTest(template = "empty", batch = "realm_structure")
    public static void frozenRealmSlices(GameTestHelper t) {
        var ctx = StructurePieceSerializationContext.fromLevel(t.getLevel());
        for (int kind = 1; kind <= 3; kind++) for (int rank = kind; rank <= 3; rank++) {
            var structure = ctx.registryAccess().registryOrThrow(Registries.STRUCTURE).get(id(kind));
            var placement = ctx.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(id(kind)).placement();
            var start = new ChunkPos(-3, -1);
            var entry = start.getBlockAt(8, 64, 8);
            var site = new RealmSite(entry.offset(16, kind == 1 ? -49 : -8, 16), kind, rank, Long.MIN_VALUE + rank, entry);
            var piece = new RealmPiece(site,rank==3?5:rank);
            var original = new StructureStart(structure, start, 2, new PiecesContainer(List.of(piece)));
            var stored = original.createTag(ctx, start);
            var decoded = StructureStart.loadStaticStart(ctx, stored, 971321L);
            t.assertTrue(decoded != null && decoded.isValid() && decoded.getReferences() == 2
                    && decoded.getPieces().size() == 1 && decoded.getPieces().getFirst() instanceof RealmPiece
                    && placement.getLocatePos(start).atY(entry.getY()).equals(entry), "lost structure start or locate offset");
            var copy = (RealmPiece)decoded.getPieces().getFirst();
            var frozen=new CompoundTag();
            copy.writeSite(frozen);
            t.assertTrue(frozen.getInt("LayoutVersion")==1 && frozen.getInt("RewardStage")== (rank==3?5:rank),
                    "realm slice lost locked stage");
            t.assertTrue(site.equals(copy.site()) && entry.equals(copy.entrance())
                    && decoded.getBoundingBox().equals(original.getBoundingBox())
                    && decoded.getBoundingBox().minY() == site.center().getY() - (kind == 1 ? 3 : 6)
                    && decoded.getBoundingBox().maxY() == entry.getY() + 6, "reopen changed depth or seed");
            int area = 0, parts = 0;
            for (int x = -2; x <= 5; x++) for (int z = -2; z <= 5; z++) {
                var at = new ChunkPos(start.x + x, start.z + z);
                // Switch to the reloaded start halfway through a negative-coordinate boundary.
                var clip = (x < 2 ? piece : copy).slice(piece.getBoundingBox(), at);
                if (clip == null) continue;
                t.assertTrue(clip.minX() >= at.getMinBlockX() && clip.maxX() <= at.getMaxBlockX()
                        && clip.minZ() >= at.getMinBlockZ() && clip.maxZ() <= at.getMaxBlockZ(), "escaped target chunk");
                area += clip.getXSpan() * clip.getZSpan();
                parts++;
            }
            t.assertTrue(area == 57 * 57 && parts == 25, "lost or duplicated area " + area);
        }
        t.succeed();
    }

    @GameTest(template = "empty", batch = "realm_structure")
    public static void realmAttachmentLookup(GameTestHelper t) {
        var level = t.getLevel();
        var entry = t.absolutePos(BlockPos.ZERO);
        var chunk = level.getChunkAt(entry);
        var key = RealmStructure.SITE.get();
        var previous = chunk.getExistingDataOrNull(key);
        try {
            for (int kind = 1; kind <= 3; kind++) {
                var site = new RealmSite(entry.offset(16, -8, 16), kind, 3, 131L, entry);
                var stored = new CompoundTag();
                new RealmPiece(site).writeSite(stored);
                chunk.setData(key, stored.copy());
                t.assertTrue((kind == 1 ? site.equals(RealmStructure.find(level, entry))
                        : RealmStructure.find(level, entry) == null)
                        && RealmStructure.find(level, entry.above(7)) == null, "cross-dimensional lookup");
                stored.putInt("Stage", kind - 1);
                t.assertTrue(RealmPiece.readSite(stored) == null, "accepted locked stage");
                stored.putInt("Stage", kind);
                stored.putInt("EntryY", entry.getY() - 1);
                t.assertTrue(RealmPiece.readSite(stored) == null, "accepted broken shaft");
            }
        } finally {
            if (previous == null) chunk.removeData(key);
            else chunk.setData(key, previous);
        }
        t.succeed();
    }
}
