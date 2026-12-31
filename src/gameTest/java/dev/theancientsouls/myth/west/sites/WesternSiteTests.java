package dev.theancientsouls.myth.west.sites;

import dev.theancientsouls.myth.west.beasts.WesternBoss;
import dev.theancientsouls.myth.west.sites.WesternLedger.Key;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WesternSiteTests {
    private static final String BATCH="western_sites";
    private static final String[] STRUCTURES={"cyclops_cavern","medusa_temple","minotaur_labyrinth","kraken_wrecks","cerberus_ruins"};

    @GameTest(template="empty",batch=BATCH)
    public static void habitatsAndFirstEligibleStage(GameTestHelper t) {
        var level=t.getLevel();
        var nether=level.getServer().getLevel(Level.NETHER);
        var biomes=level.registryAccess().registryOrThrow(Registries.BIOME);
        var swamp=biomes.getHolderOrThrow(Biomes.SWAMP);
        var desert=biomes.getHolderOrThrow(Biomes.DESERT);
        var badlands=biomes.getHolderOrThrow(Biomes.BADLANDS);
        var ocean=biomes.getHolderOrThrow(Biomes.DEEP_OCEAN);
        for (int i=0;i<=5;i++) {
            t.assertTrue(WesternEncounters.species(desert,i)==null
                    && "chimera".equals(WesternEncounters.species(badlands,i))==(i>=1)
                    && "hydra".equals(WesternEncounters.species(swamp,i))==(i>=2)
                    && "leviathan".equals(WesternEncounters.species(ocean,i))==(i>=3),"wild gate "+i);
            for (String name:STRUCTURES) {
                int gate=name.startsWith("cyclops")?1:name.startsWith("cerberus")?3:2;
                var structure=(WesternSites)level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                        .get(ResourceLocation.fromNamespaceAndPath(MOD_ID,name));
                t.assertTrue(structure!=null && structure.unlocked(level,i)==(gate!=3 && i>=gate)
                        && structure.unlocked(nether,i)==(gate==3 && i>=gate),"dimension "+name+" "+i);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void guardVolumeAndOwnershipPersist(GameTestHelper t) {
        var level=t.getLevel();
        var center=t.absolutePos(new BlockPos(1,1,1));
        var middle=center.getBottomCenter();
        for (String name:STRUCTURES) {
            var id=name.split("_")[0];
            var guard=WesternBoss.create(level,center,id,true);
            var restored=WesternBoss.create(level,center,id,false);
            restored.load(guard.saveWithoutId(new CompoundTag()));
            t.assertTrue(restored.guardian() && restored.inDomain(middle) && !restored.inDomain(middle.add(13.6,0,0))
                    && !restored.inDomain(middle.add(0,10,0)) && !restored.inDomain(middle.add(0,-3,0))
                    && restored.inDomain(middle.add(0,-1,0))==id.equals("kraken"),"guard bounds "+id);
        }
        for (var id:new String[]{"chimera","hydra","leviathan"}) {
            var wild=WesternBoss.create(level,center,id,false);
            t.assertTrue(!wild.guardian() && !WesternSites.inside(center,id,middle)
                    && wild.inDomain(middle.add(25,0,0)) && !wild.inDomain(middle.add(33,0,0)),"wild acquired site "+id);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void independentSitesAndThreeDayRespawn(GameTestHelper t) {
        var ledger=new WesternLedger();
        var registry=t.getLevel().registryAccess();
        var origin=new BlockPos(-30,66,478);
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        var first=Key.of("cerberus",origin);
        var second=Key.of("cerberus",origin.east(600));
        t.assertTrue("threshold".equals(WesternEncounters.notice(ledger,first,false))
                && WesternEncounters.notice(ledger,first,true)==null,"wrong first visit");
        t.assertTrue(ledger.reserve(first,a,0) && ledger.reserve(second,b,0) && !ledger.reserve(first,b,0),"duplicate");
        t.assertTrue("busy".equals(WesternEncounters.notice(ledger,first,false)),"active first visit showed threshold");
        ledger=WesternLedger.load(ledger.save(new CompoundTag(),registry),registry);
        t.assertTrue(!ledger.available(first,100000) && !ledger.cleared(first) && !ledger.finish(first,b,1,true)
                && ledger.finish(first,a,100001,true) && !ledger.finish(first,a,100001,false),"foreign death or withdrawal");
        for (String id:new String[]{"chimera","hydra","leviathan"}) {
            var wild=Key.of(id,origin);
            t.assertTrue(ledger.reserve(wild,a,1) && !ledger.reserve(Key.of(id,origin.west(10).above(6)),b,2)
                    && ledger.reserve(Key.of(id,origin.east(256)),b,2) && ledger.finish(wild,a,345,true),"wild collision "+id);
            ledger=WesternLedger.load(ledger.save(new CompoundTag(),registry),registry);
            t.assertTrue(!ledger.available(wild,345+71999) && ledger.reserve(wild,b,345+72000)
                    && !ledger.finish(wild,a,345+72001,true),"bad cooldown "+id);
        }
        t.assertTrue(ledger.cleared(first) && !ledger.reserve(first,b,Long.MAX_VALUE)
                && !ledger.cleared(second) && ledger.finish(second,b,110000,false) && ledger.available(second,110001),
                "reloaded site state or cancellation");
        var retry=ledger;
        t.assertTrue(!retry.retry(first,124000,()->true) && !retry.retry(second,124001,()->true)
                && !retry.retry(first,124001,()->false) && retry.cleared(first),"early, uncleared or blocked rematch");
        t.assertTrue(retry.retry(first,124001,()->retry.reserve(first,b,124001))
                && !retry.retry(first,200000,()->true),"duplicate rematch");
        var loaded=WesternLedger.load(retry.save(new CompoundTag(),registry),registry);
        t.assertTrue(loaded.cleared(first) && "busy".equals(WesternEncounters.notice(loaded,first,false))
                && "busy".equals(WesternEncounters.notice(loaded,first,true)), "active rematch shown as defeated");
        t.assertTrue(!loaded.finish(first,a,124002,true)
                && loaded.finish(first,b,124002,true) && loaded.ready(first)==148002,
                "reloaded rematch lost its owner or cooldown");
        t.assertTrue("cleared".equals(WesternEncounters.notice(loaded,first,true)), "stale rematch after victory");
        t.succeed();
    }

    static final class Grid implements WesternPlan.Sink {
        final Block[] blocks=new Block[59*67*38];
        final Map<BlockPos,Boolean> stores=new HashMap<>();
        final Set<BlockPos> escorts=new HashSet<>();
        private int index(BlockPos p) { return ((p.getY()+7)*67+p.getZ()+29)*59+p.getX()+29; }
        @Override public void put(BlockPos p,Block block) { blocks[index(p)]=block; }
        @Override public void store(BlockPos p,boolean workshop) {
            if (stores.put(p,workshop)!=null) throw new AssertionError("duplicated stock");
            put(p,Blocks.BARREL);
        }
        @Override public void escort(BlockPos p) {
            if (!escorts.add(p)) throw new AssertionError("duplicate guard");
        }
        boolean pass(BlockPos p) {
            var floor=blocks[index(p.below())];
            return floor!=null && floor.defaultBlockState().isSolid() && blocks[index(p)]==Blocks.AIR
                    && blocks[index(p.above())]==Blocks.AIR;
        }
        boolean path(BlockPos start) {
            if (!pass(start)) return false;
            var queue=new ArrayDeque<BlockPos>();
            var seen=new HashSet<BlockPos>();
            queue.add(start);
            seen.add(start);
            while (!queue.isEmpty()) {
                var next=queue.remove();
                if (next.equals(BlockPos.ZERO)) return true;
                for (var dir:Direction.Plane.HORIZONTAL) for (int dy=-1;dy<=1;dy++) {
                    var p=next.relative(dir).above(dy);
                    if (Math.abs(p.getX())>26 || p.getZ()<-26 || p.getZ()>37 || p.getY()<0 || p.getY()>16
                            || seen.contains(p) || !pass(p)) continue;
                    seen.add(p);
                    queue.add(p);
                }
            }
            return false;
        }
    }

    @GameTest(template="empty",batch=BATCH,timeoutTicks=400)
    public static void independentWingsMazeRoutesAndWreckDepth(GameTestHelper t) {
        var context=StructurePieceSerializationContext.fromLevel(t.getLevel());
        for (String name:STRUCTURES) {
            var id=name.split("_")[0];
            var variants=new HashSet<Integer>();
            for (int seed=0;seed<4;seed++) {
                var site=new WesternSite(BlockPos.ZERO,id,4,seed);
                var grid=new Grid();
                new WesternPlan(site).draw(site.bounds(),grid);
                var piece=new WesternPiece(context,new WesternPiece(site).createTag(context));
                var reversed=new Grid();
                for (int x=1;x>=-2;x--) for (int z=2;z>=-2;z--) {
                    var slice=piece.slice(site.bounds(),new ChunkPos(x,z));
                    if (slice!=null) new WesternPlan(piece.site).draw(slice,reversed);
                }
                t.assertTrue(piece.site.equals(site) && Arrays.equals(grid.blocks,reversed.blocks)
                        && grid.stores.equals(reversed.stores) && grid.stores.size()==2
                        && grid.escorts.equals(reversed.escorts) && grid.escorts.size()==2,"slice split "+id);
                variants.add(Arrays.hashCode(grid.blocks));
                if (site.water()) {
                    t.assertTrue(grid.blocks[grid.index(new BlockPos(21,9,seed%2==0?-4:4))]==Blocks.SEA_LANTERN,
                            "broken mast "+id);
                    for (int x=-13;x<=13;x++) for (int z=-13;z<=13;z++) for (int y=-2;y<9;y++)
                        if (grid.blocks[grid.index(new BlockPos(x,y,z))]!=Blocks.WATER) t.fail("air pocket or debris");
                } else {
                    t.assertTrue(grid.path(new BlockPos(0,site.rise(),site.buried()?37:29)),"no route "+id+" seed "+seed);
                    var landmark=site.buried()?new BlockPos(0,24,37):id.equals("medusa")
                            ?new BlockPos(0,10,22):new BlockPos(2,8,23);
                    t.assertTrue(grid.blocks[grid.index(landmark)]==(id.equals("cerberus")?Blocks.SHROOMLIGHT:Blocks.GLOWSTONE),
                            "missing entrance marker "+id);
                    for (var post:grid.escorts) t.assertTrue(grid.pass(post),"blocked side guard "+id);
                    for (int x=-12;x<=12;x++) for (int z=-12;z<=12;z++)
                        t.assertTrue(grid.pass(new BlockPos(x,0,z)),"bad guardian floor "+id);
                }
            }
            t.assertTrue(variants.size()>1,"no layout variation "+id);
        }
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(1,1,1));
        new WesternPiece.Writer(level,new WesternSite(pos,"cyclops",1,1)).store(pos,true);
        var box=(BarrelBlockEntity)level.getBlockEntity(pos);
        t.assertTrue(!box.isEmpty() && box.getLootTable()==null,"missing cargo");
        box.clearContent();
        new WesternPiece.Writer(level,new WesternSite(pos,"cyclops",5,1)).store(pos,true);
        t.assertTrue(box.isEmpty(),"restocked on reentry");
        t.succeed();
    }
}
