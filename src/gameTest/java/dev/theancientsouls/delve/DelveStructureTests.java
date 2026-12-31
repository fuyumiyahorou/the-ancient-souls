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
    public static void onlyNewLandFromFirstAge(GameTestHelper t) {
        var access = t.getLevel().registryAccess();
        var entry = access.registryOrThrow(Registries.STRUCTURE).get(DelveStructure.ID);
        var set = access.registryOrThrow(Registries.STRUCTURE_SET).get(DelveStructure.ID);
        var habitats = access.registryOrThrow(Registries.BIOME);
        t.assertTrue(entry instanceof DelveStructure && set != null && set.structures().size() == 1
                && set.structures().getFirst().structure().value() == entry
                && set.placement() instanceof RandomSpreadStructurePlacement spread && spread.spacing() == 24
                && spread.separation() == 12 && entry.biomes().contains(habitats.getHolderOrThrow(Biomes.PLAINS))
                && entry.biomes().contains(habitats.getHolderOrThrow(Biomes.CHERRY_GROVE))
                && entry.biomes().contains(habitats.getHolderOrThrow(Biomes.DESERT))
                && !entry.biomes().contains(habitats.getHolderOrThrow(Biomes.OCEAN))
                && !entry.biomes().contains(habitats.getHolderOrThrow(Biomes.DEEP_FROZEN_OCEAN)),
                "bad structure registry or habitats");
        for (int i = -1; i <= 6; i++)
            t.assertTrue(DelveStructure.fresh(i, ChunkStatus.EMPTY, false) == (i >= 0 && i <= 5)
                    && !DelveStructure.fresh(i, ChunkStatus.STRUCTURE_STARTS, false)
                    && !DelveStructure.fresh(i, ChunkStatus.FULL, false)
                    && !DelveStructure.fresh(i, ChunkStatus.EMPTY, true), "invalid start gate " + i);
        t.succeed();
    }

    @GameTest(template = "empty", batch = "delve_structure")
    public static void terracesMatchTerrainAndSurviveReload(GameTestHelper t) {
        var ctx=StructurePieceSerializationContext.fromLevel(t.getLevel());
        var structure=ctx.registryAccess().registryOrThrow(Registries.STRUCTURE).get(DelveStructure.ID);
        var start=new ChunkPos(-9,-4);
        var entry=start.getBlockAt(8,77,8);
        var plain=DelveApproach.survey(76,63,(x,z)->76);
        var hillside=DelveApproach.survey(76,63,(x,z)->76-Math.max(0,x/7));
        t.assertTrue(new DelveApproach(10,10).equals(plain)
                && new DelveApproach(17,0).equals(hillside),"flat lantern or terraced descent");
        t.assertTrue(DelveApproach.survey(76,63,(x,z)->x>=40?62:76)==null
                && DelveApproach.survey(64,63,(x,z)->z==-7?61:64)==null
                && DelveApproach.survey(76,63,(x,z)->z==40?98:76)==null,"cliff, flooded entrance or ridge");
        for (int age=0;age<=5;age++) {
            var approach=age%2==0 ? plain : hillside;
            var site=new DelveSite(entry.offset(24,-approach.depth(),24),Math.clamp(age,1,3),7234);
            var piece=new DelvePiece(site,entry,age,approach);
            var original=new StructureStart(structure,start,0,new PiecesContainer(List.of(piece)));
            var copy=StructureStart.loadStaticStart(ctx,original.createTag(ctx,start),773L);
            t.assertTrue(copy!=null && copy.isValid() && copy.getBoundingBox().equals(original.getBoundingBox()),
                    "lost terrace bounds");
            var decoded=(DelvePiece)copy.getPieces().getFirst();
            var saved=new CompoundTag();
            decoded.writeSite(saved);
            t.assertTrue(saved.getInt("Crown")==approach.crown() && saved.getInt("LayoutVersion")==2
                    && DelvePiece.initialStage(saved)==age && DelvePiece.beginner(saved)==(age==0)
                    && decoded.site().equals(site) && decoded.entrance().equals(entry),"changed first-age metadata");
        }
        t.succeed();
    }

    @GameTest(template = "empty", batch = "delve_structure")
    public static void everySwitchbackHasClearHeadroom(GameTestHelper t) {
        for (int depth=10;depth<=17;depth++) {
            var design=new DelveApproach(depth,depth<=12?depth:0);
            for (int z=2;z<=3;z++) {
                for (int x=6;x>=-3;x--) stair(t,design,x,x-7,z,Direction.EAST);
                for (int x=-3;x<=depth-14;x++) stair(t,design,x,-14-x,-z,Direction.WEST);
            }
            for (int x=-5;x<=-4;x++) for (int z=-3;z<=3;z++) {
                t.assertTrue(design.gateBlock(x,-11,z,0).isSolid()
                        && design.gateBlock(x,-10,z,0).isAir()
                        && design.gateBlock(x,-9,z,0).isAir(),"blocked lower landing");
            }
            for (int y=-depth;y<=0;y++)
                t.assertTrue(design.gateBlock(0,y,0,0)==null && design.gateBlock(0,y,1,0)==null,"walled-in ladder");
            for (int z=-7;z<0;z++)
                t.assertTrue(design.gateBlock(0,-1,z,1).isSolid() && design.gateBlock(0,0,z,1).isAir()
                        && design.gateBlock(0,1,z,1).isAir(),"front path blocked at "+z);
        }
        t.assertTrue(DelveApproach.lanternBlock(1,-1,1).is(GLASS)
                && DelveApproach.lanternBlock(1,-2,1).isAir()
                && DelveApproach.lanternBlock(5,0,2).isSolid(),"unsealed eye or unsupported pier");
        t.succeed();
    }

    private static void stair(GameTestHelper t,DelveApproach design,int x,int y,int z,Direction up) {
        var step=design.gateBlock(x,y,z,0);
        t.assertTrue(step.is(TUFF_BRICK_STAIRS)
                && step.getValue(net.minecraft.world.level.block.StairBlock.FACING)==up
                && design.gateBlock(x,y-1,z,0).isSolid(),"unsupported or reversed stair at "+x+","+z);
        for (int h=1;h<=3;h++)
            t.assertTrue(design.gateBlock(x,y+h,z,0).isAir(),"low lintel at "+x+","+z);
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
    public static void hillsideStairAndLadderShareDryLanding(GameTestHelper t) {
        var level=t.getLevel();
        var entry=t.absolutePos(new BlockPos(16,17,16));
        var base=entry.below(14);
        var site=new DelveSite(base.offset(24,0,24),1,7788);
        var piece=new DelvePiece(site,entry,0,new DelveApproach(14,0));
        var clip=BoundingBox.fromCorners(base.offset(-6,-1,-7),entry.offset(7,10,6));
        var untouched=entry.west(7);
        level.setBlock(untouched,OBSIDIAN.defaultBlockState(),2);
        // The stair must remove terrain (including water) and leave the vertical escape open.
        for (int y=-13;y<=-1;y++) {
            level.setBlock(entry.offset(0,y,2),STONE.defaultBlockState(),2);
            level.setBlock(entry.offset(-4,y,1),WATER.defaultBlockState(),2);
            level.setBlock(entry.offset(0,y,-2),STONE.defaultBlockState(),2);
        }
        piece.shaft(level,clip);
        for (int y=-14;y<=0;y++) {
            var pos=entry.above(y);
            var rung=level.getBlockState(pos);
            t.assertTrue(rung.is(LADDER) && rung.getFluidState().isEmpty()
                    && rung.canSurvive(level,pos),"new approach lost ladder "+y);
        }
        t.assertTrue(level.getBlockState(untouched).is(OBSIDIAN)
                && level.getBlockState(entry.offset(0,-7,2)).is(TUFF_BRICK_STAIRS)
                && level.isEmptyBlock(entry.offset(0,-6,2))
                && level.isEmptyBlock(entry.offset(-4,-10,1)) && level.isEmptyBlock(entry.offset(-4,-9,1))
                && level.getBlockState(base.offset(0,0,-2)).is(TUFF_BRICK_STAIRS)
                && level.isEmptyBlock(base.offset(0,1,-2)) && level.isEmptyBlock(base.offset(0,2,-2)),
                "stair did not cut through terrain or escaped slice");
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
