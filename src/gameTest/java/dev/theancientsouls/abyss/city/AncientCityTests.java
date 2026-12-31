package dev.theancientsouls.abyss.city;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AncientCityTests {
    private static final String BATCH="ancient_city";

    @GameTest(template="empty",batch=BATCH,timeoutTicks=900)
    public static void vanillaCentresOldAndNewKeepTheirHero(GameTestHelper t) {
        var level=t.getLevel();
        var city=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(BuiltinStructures.ANCIENT_CITY);
        var source=level.getChunkSource();
        var gen=source.getGenerator();
        var templates=level.getStructureManager();
        var context=StructurePieceSerializationContext.fromLevel(level);
        var fronts=new HashSet<Direction>();
        var heroes=new HashSet<Integer>();
        var centres=new HashSet<String>();
        // The disposable overworld is flat. Exercise the registered vanilla jigsaw generator
        // directly with the biome check admitted, never place test blocks in arbitrary terrain.
        for (int i=0;i<100 && (fronts.size()<4 || heroes.size()<8 || centres.size()<3);i++) {
            var pos=new ChunkPos(-37-i*19,60+i*23);
            var start=city.generate(level.registryAccess(),gen,gen.getBiomeSource(),source.randomState(),
                    templates,level.getSeed(),pos,0,level,biome->true);
            t.assertTrue(start.isValid() && start.getPieces().getLast() instanceof ArchivePiece,"missing extension "+pos);
            var root=(PoolElementStructurePiece)start.getPieces().getFirst();
            var site=((ArchivePiece)start.getPieces().getLast()).site;
            var expected=root.getPosition().offset(new BlockPos(13,17,20).rotate(root.getRotation()));
            var door=AncientCities.original(templates,root,level.getSeed());
            t.assertTrue(door!=null && door.anchor().equals(expected) && door.equals(site.door())
                    && root.getRotation().rotate(Direction.WEST)==door.front(),"transformed anchor "+pos);
            var template=root.createTag(context).getCompound("pool_element").getString("location");
            centres.add(template);
            heroes.add(site.hero());
            fronts.add(site.front());
            for (int n=-11;n<=12;n++) {
                var click=door.anchor().relative(door.front().getCounterClockWise(),n);
                t.assertTrue(AncientCities.contains(door,click)==(n>=-10 && n<=11)
                        && !AncientCities.contains(door,click.above()) && !AncientCities.contains(door,click.relative(door.front())),
                        "incorrect frame row "+n);
            }
            var tag=start.createTag(context,pos);
            var restored=StructureStart.loadStaticStart(context,tag,level.getSeed());
            t.assertTrue(((ArchivePiece)restored.getPieces().getLast()).site.equals(site),"changed city identity");
            // Strip only the appended piece from the test NBT to model a pre-extension save.
            var list=tag.getList("Children",net.minecraft.nbt.Tag.TAG_COMPOUND);
            list.remove(list.size()-1);
            var legacy=StructureStart.loadStaticStart(context,tag,level.getSeed());
            t.assertTrue(legacy.getPieces().size()+1==start.getPieces().size() && door.equals(
                    AncientCities.original(templates,legacy.getPieces().getFirst(),level.getSeed())),"rebuilt legacy city");
        }
        t.assertTrue(fronts.size()==4 && heroes.size()==8 && centres.size()==3,
                "coverage "+fronts+" "+heroes+" "+centres);
        t.succeed();
    }

    private static final class Grid implements ArchivePlan.Sink {
        final Map<BlockPos,Block> blocks=new HashMap<>();
        final Map<BlockPos,Integer> caches=new HashMap<>();
        @Override public void put(BlockPos p,Block block) { blocks.put(p,block); }
        @Override public void store(BlockPos p,int chapter) {
            if (caches.put(p,chapter)!=null) throw new AssertionError("duplicate archive loot");
            put(p,Blocks.BARREL);
        }
        boolean pass(BlockPos p) {
            return blocks.getOrDefault(p.below(),Blocks.AIR).defaultBlockState().isSolid()
                    && blocks.get(p)==Blocks.AIR && blocks.get(p.above())==Blocks.AIR;
        }

        boolean linked(ArchiveSite site) {
            var reached=new HashSet<BlockPos>();
            var queue=new java.util.ArrayDeque<BlockPos>();
            queue.add(site.at(0,0,13));
            while (!queue.isEmpty()) {
                var pos=queue.remove();
                if (!pass(pos) || !reached.add(pos)) continue;
                for (var direction:Direction.Plane.HORIZONTAL) queue.add(pos.relative(direction));
            }
            var targets=new HashSet<>(caches.keySet());
            targets.add(site.anvil());
            for (int i=0;i<3;i++) targets.add(site.rune(i));
            return targets.stream().allMatch(target->reached.stream().anyMatch(pos->pos.distSqr(target)==1));
        }
    }

    private static ArchiveSite site(int hero) {
        var center=new BlockPos(-53-hero*121,-57,-663);
        var facing=Direction.from2DDataValue(hero&3);
        return new ArchiveSite(center,center.relative(facing.getOpposite(),48).above(22),facing,hero,hero*65557L);
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=300)
    public static void eightHistoriesReassembleAndStoresNeverRefill(GameTestHelper t) {
        var motifs=new HashSet<Block>();
        for (int hero=0;hero<8;hero++) {
            var site=site(hero);
            motifs.add(ArchivePlan.motif(hero));
            var all=new Grid();
            new ArchivePlan(site).draw(site.bounds(),all);
            var pieces=new Grid();
            var box=site.bounds();
            var piece=new ArchivePiece(site);
            for (int x=box.maxX()>>4;x>=box.minX()>>4;x--) for (int z=box.maxZ()>>4;z>=box.minZ()>>4;z--) {
                var clip=piece.slice(box,new ChunkPos(x,z));
                if (clip!=null) new ArchivePlan(site).draw(clip,pieces);
            }
            t.assertTrue(all.blocks.equals(pieces.blocks) && all.caches.equals(pieces.caches) && all.caches.size()==4,
                    "cross-chunk mismatch "+hero);
            for (int i=0;i<3;i++) t.assertTrue(all.blocks.get(site.rune(i))==ArchivePlan.rune(i),"misplaced rune");
            for (int z=0;z<=23;z++) t.assertTrue(all.pass(site.at(0,Math.clamp(z-14,0,8),z)),"stair "+hero+" "+z);
            for (int x=-14;x<=14;x++) t.assertTrue(all.pass(site.at(x,0,0)),"hall "+x);
            t.assertTrue(all.blocks.get(site.anvil())==Blocks.ANVIL && all.blocks.containsValue(Blocks.SCULK_SHRIEKER)
                    && all.blocks.containsValue(Blocks.SCULK_SENSOR),"workshop lost");
            t.assertTrue(all.linked(site) && !all.blocks.containsKey(site.at(20,0,-20))
                    && all.blocks.get(site.at(2,0,14))==Blocks.DEEPSLATE_TILE_STAIRS
                    && all.blocks.get(site.at(0,12,22))==Blocks.OCHRE_FROGLIGHT
                    && all.blocks.get(site.at(1,11,23))==Blocks.POLISHED_BLACKSTONE_BRICKS
                    && all.blocks.get(site.at(1,7,23))==Blocks.CYAN_WOOL
                    && all.blocks.get(site.at(0,13,22))==ArchivePlan.motif(hero),
                    "disconnected vault, filled bedrock or missing stair gable "+hero);
            for (int i=0;i<4;i++) {
                var book=Chronicles.book(site,i).get(DataComponents.WRITTEN_BOOK_CONTENT);
                t.assertTrue(book!=null && book.pages().size()==3,"missing volume");
            }
        }
        t.assertTrue(motifs.size()==8,"repeated crest");
        var pos=t.absolutePos(new BlockPos(1,1,1));
        var writer=new ArchivePiece.Writer(t.getLevel(),site(3));
        writer.store(pos,1);
        var box=(BarrelBlockEntity)t.getLevel().getBlockEntity(pos);
        t.assertTrue(box!=null && box.getItem(0).has(DataComponents.WRITTEN_BOOK_CONTENT),"no actual archive book");
        box.clearContent();
        writer.store(pos,1);
        t.assertTrue(box.isEmpty(),"archive refilled");
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void workshopSequenceIsOptionalAndSingleUse(GameTestHelper t) {
        var puzzle=new ArchivePuzzle();
        var first=UUID.randomUUID();
        var other=UUID.randomUUID();
        var a=site(1);
        var b=site(4);
        var unchanged=a.door();
        t.assertTrue(puzzle.press(a,first,0,-1)==ArchivePuzzle.Result.KNOCK
                && puzzle.press(a,first,1,-1)==ArchivePuzzle.Result.WAIT
                && puzzle.press(a,first,100,-1)==ArchivePuzzle.Result.KNOCK
                && puzzle.press(a,first,110,-1)==ArchivePuzzle.Result.KNOCK
                && puzzle.press(a,first,120,-1)==ArchivePuzzle.Result.LISTEN,"knock timing");
        t.assertTrue(puzzle.press(a,other,130,Chronicles.symbol(a,0))==ArchivePuzzle.Result.WRONG,
                "borrowed another player's sequence");
        var symbols=new HashSet<Integer>();
        for (int i=0;i<3;i++) {
            int symbol=Chronicles.symbol(a,i);
            symbols.add(symbol);
            t.assertTrue(puzzle.press(a,first,140+10*i,symbol)==(i<2?ArchivePuzzle.Result.NEXT:ArchivePuzzle.Result.SOLVED),
                    "rune "+i);
        }
        var registry=t.getLevel().registryAccess();
        var restored=ArchivePuzzle.load(puzzle.save(new CompoundTag(),registry),registry);
        t.assertTrue(symbols.size()==3 && restored.press(a,other,220,-1)==ArchivePuzzle.Result.EMPTY
                && restored.press(b,other,220,-1)==ArchivePuzzle.Result.KNOCK && a.door().equals(unchanged),
                "shared city state, duplicate reward or gate coupling");
        t.succeed();
    }
}
