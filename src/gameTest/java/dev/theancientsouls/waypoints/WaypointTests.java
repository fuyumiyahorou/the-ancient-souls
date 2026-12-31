package dev.theancientsouls.waypoints;

import dev.theancientsouls.landmarks.RoadsideSites;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.waypoints.Waypoints.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WaypointTests {
    @GameTest(template="empty",batch="waypoints")
    public static void themesSpacingAndStage(GameTestHelper t) {
        var registries=t.getLevel().registryAccess();
        var biomes=registries.registryOrThrow(Registries.BIOME);
        var feature=registries.registryOrThrow(Registries.PLACED_FEATURE)
                .get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"waypoints"));
        var seen=EnumSet.noneOf(Kind.class);
        for (var key:List.of(Biomes.PLAINS,Biomes.DESERT,Biomes.SNOWY_PLAINS,Biomes.FOREST,Biomes.WINDSWEPT_HILLS,
                Biomes.OCEAN,
                Biomes.NETHER_WASTES,Biomes.END_HIGHLANDS)) {
            var biome=biomes.getHolderOrThrow(key);
            var dim=key==Biomes.NETHER_WASTES ? Level.NETHER : key==Biomes.END_HIGHLANDS ? Level.END : Level.OVERWORLD;
            var steps=biome.value().getGenerationSettings().features();
            int step=GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal();
            t.assertTrue(feature!=null && steps.size()>step && steps.get(step).stream().anyMatch(f->f.value()==feature),
                    "feature missing "+key);
            for (int stage=0;stage<=5;stage++) for (int i=0;i<12;i++) {
                var kind=choose(dim,biome,stage,i);
                if (key==Biomes.OCEAN && i%2!=0) {
                    t.assertTrue(kind==null,"excessive raft density");
                    continue;
                }
                t.assertTrue(kind!=null && (kind!=Kind.REDOUBT || stage>=1) && (kind!=Kind.SIPHON || stage>=2)
                        && (kind!=Kind.SLAG_RUN || stage>=2) && (kind!=Kind.BELLOWS || stage>=3)
                        && (kind!=Kind.SPIRE || stage>=3) && (kind!=Kind.FRACTURE || stage>=4),"stage "+kind);
                seen.add(kind);
            }
        }
        t.assertTrue(seen.equals(EnumSet.allOf(Kind.class)),"incomplete site pool "+seen);
        for (var dim:List.of(Level.NETHER,Level.END)) {
            int n=0;
            for (int x=-50;x<=50;x++) for (int z=70;z<95;z++) {
                if (!candidate(77113,dim,x,z)) continue;
                n++;
                for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++)
                    t.assertTrue(dx==0 && dz==0 || !candidate(77113,dim,x+dx,z+dz),"adjacent sites");
            }
            t.assertTrue(n>100 && n<330,"candidate density "+dim+" "+n);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="waypoints")
    public static void sharedOverworldSpacingAndLegacyCharts(GameTestHelper t) {
        for (long seed:new long[]{77113L,1L,-183762L}) {
            int old=0,sites=0,stops=0,small=0;
            for (int x=-48;x<48;x++) for (int z=-48;z<48;z++) {
                // Replay the two independent pre-0.56 grids, including their negative coordinates.
                long bits=RandomSupport.mixStafford13(seed + Math.floorDiv(x,6)*341873128712L
                        + Math.floorDiv(z,6)*132897987541L + 0x5741594641524552L);
                boolean court=Math.floorMod(x,6)==1+(bits&3) && Math.floorMod(z,6)==1+(bits>>>2&3);
                long previous=RandomSupport.mixStafford13(seed ^ ChunkPos.asLong(Math.floorDiv(x,3),Math.floorDiv(z,3))
                        ^ 0x4b5335859ff525adL);
                boolean legacy=Math.floorMod(x,3)==(previous&1) && Math.floorMod(z,3)==(previous>>>16&1);
                if (court || legacy) old++;
                boolean site=RoadsideSites.waypoint(seed,x,z);
                if (legacy || site) t.assertTrue(candidate(seed,Level.OVERWORLD,x,z),"chart omitted a site");
                boolean stop=RoadsideSites.stop(seed,x,z),compact=RoadsideSites.compact(seed,x,z);
                t.assertTrue(!stop || !compact && RoadsideSites.courtyard(seed,x,z),"conflicting fallbacks");
                if (!site) {
                    t.assertTrue(!stop && !compact && !RoadsideSites.courtyard(seed,x,z),"orphan site");
                    continue;
                }
                sites++;
                if (stop) stops++;
                if (compact) small++;
                for (int dx=-3;dx<=3;dx++) for (int dz=-3;dz<=3;dz++) {
                    if (dx==0 && dz==0 || !RoadsideSites.waypoint(seed,x+dx,z+dz)) continue;
                    // Even with both supply positions shifted to opposite extremes of [1,13].
                    int u=Math.max(0,16*Math.abs(dx)-12),v=Math.max(0,16*Math.abs(dz)-12);
                    t.assertTrue(u*u+v*v>=50*50,"roadside spacing "+x+","+z);
                }
            }
            t.assertTrue(sites*10>=old*2 && sites*10<=old*3,"density "+sites+"/"+old);
            t.assertTrue(stops>50 && stops<115 && small>25 && small<90,"fallback counts "+stops+"/"+small);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="waypoints")
    public static void footprintsAndRewards(GameTestHelper t) {
        var tables=t.getLevel().getServer().reloadableRegistries();
        var layouts=new HashSet<>();
        int challenges=0;
        for (var kind:Kind.ALL) {
            var plan=Layouts.plan(kind);
            t.assertTrue(layouts.add(plan.blocks) && !plan.blocks.containsKey(plan.cache)
                    && Math.abs(plan.cache.getX())<=kind.radius && Math.abs(plan.cache.getZ())<=kind.radius,
                    "duplicate plan or blocked cache "+kind);
            for (var p:plan.blocks.keySet()) t.assertTrue(Math.abs(p.getX())<=kind.radius
                    && Math.abs(p.getZ())<=kind.radius && p.getY()>=-kind.depth && p.getY()<=kind.height,
                    "unsafe build "+kind+" "+p);
            t.assertTrue(tables.getLootTable(kind.loot)!=LootTable.EMPTY,"missing loot "+kind);
            if (challenge(kind.loot.location().getPath())) challenges++;
        }
        t.assertTrue(layouts.size()==19 && challenges==8,"site count "+layouts.size()+" challenges "+challenges);
        for (var kind:List.of(Kind.PRESS,Kind.LOOM,Kind.PAVILION,Kind.FUNGUS,Kind.ORCHARD,Kind.KILN,
                Kind.SMOKEHOUSE,Kind.REDOUBT,Kind.SIPHON,Kind.RELIQUARY,Kind.SPIRE)) {
            var compact=Layouts.compact(kind);
            t.assertTrue(compact!=null && !compact.blocks.containsKey(compact.cache)
                    && compact.blocks.keySet().stream().allMatch(p->p.getY()>=-kind.depth && p.getY()<=kind.height
                    && Math.max(Math.abs(p.getX()),Math.abs(p.getZ()))<=(kind==Kind.SIPHON && p.getY()<=-4?2:1)),
                    "small site overflow "+kind);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="waypoints")
    public static void compactGuardsAndBuriedRoom(GameTestHelper t) {
        var level=t.getLevel();
        var base=new ChunkPos(t.absolutePos(BlockPos.ZERO)).getBlockAt(8,246,8);
        var chunk=level.getChunkAt(base);
        var plot=BlockPos.betweenClosed(base.offset(-2,-7,-2),base.offset(2,6,2));
        for (var p:plot) t.assertTrue(level.getBlockState(p).isAir(),"guard plot occupied");
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        for (var kind:List.of(Kind.REDOUBT,Kind.SIPHON,Kind.RELIQUARY,Kind.SPIRE)) try {
            var low=base.offset(-1,0,-1);
            var high=base.offset(1,0,1);
            if (kind==Kind.SIPHON) {
                low=base.offset(-2,-kind.depth,-2);
                high=base.offset(2,0,2);
            }
            for (var p:BlockPos.betweenClosed(low,high)) level.setBlock(p,Blocks.STONE.defaultBlockState(),FLAGS);
            var obstacle=base.offset(-2,-5,1);
            if (kind==Kind.SIPHON) {
                for (var block:List.of(Blocks.GOLD_ORE,Blocks.WATER,Blocks.CHEST)) {
                    level.setBlock(obstacle,block.defaultBlockState(),FLAGS);
                    t.assertTrue(!build(level,base,kind,true) && level.getBlockState(obstacle).is(block)
                            && level.getBlockState(base).is(Blocks.STONE),"underground overwrite "+block);
                }
                level.setBlock(obstacle,Blocks.STONE.defaultBlockState(),FLAGS);
                level.setBlock(obstacle.above(5),Blocks.GOLD_ORE.defaultBlockState(),FLAGS);
            }
            t.assertTrue(build(level,base,kind,true),"compact build "+kind);
            if (kind==Kind.SIPHON) {
                t.assertTrue(level.getBlockState(obstacle.above(5)).is(Blocks.GOLD_ORE),"surface cleared above chamber");
                for (int y=-6;y<=0;y++) {
                    var rung=base.offset(-1,y,0);
                    var state=level.getBlockState(rung);
                    t.assertTrue(state.is(Blocks.LADDER) && state.canSurvive(level,rung),"unsupported ladder "+y);
                }
            }
            var at=base.offset(Layouts.compact(kind).cache);
            var barrel=level.getBlockEntity(at);
            var target=WaypointCharts.unopened(barrel);
            t.assertTrue(target!=null && target.kind()==kind && barrel.getPersistentData().getBoolean(COMPACT),
                    "missing compact cache "+kind);
            player.setPos(base.getX()+.5,base.getY()+1-kind.depth,base.getZ()+(kind==Kind.SIPHON?.5:1.5));
            var mob=WaypointCharts.spawnGuard(level,chunk,barrel,target,player);
            try {
                t.assertTrue(mob!=null && mob.getType()==kind.guard && mob.getTarget()==player
                        && mob.blockPosition().getY()==base.getY()+1-kind.depth
                        && level.noCollision(mob) && !mob.getBoundingBox().intersects(player.getBoundingBox()),
                        "invalid guard position "+kind);
                t.assertTrue(WaypointCharts.spawnGuard(level,chunk,barrel,target,player)==null,"duplicate guard "+kind);
            } finally {
                if (mob!=null) mob.discard();
            }
        } finally {
            for (var p:plot) level.setBlock(p,Blocks.AIR.defaultBlockState(),FLAGS);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="waypoints")
    public static void compactSlopeAndRaftProtection(GameTestHelper t) {
        var level=t.getLevel();
        var base=new ChunkPos(t.absolutePos(BlockPos.ZERO)).getBlockAt(8,190,8);
        var plot=BlockPos.betweenClosed(base.offset(-3,-3,-3),base.offset(3,6,3));
        for (var p:plot) t.assertTrue(level.getBlockState(p).isAir(),"slope pad occupied");
        try {
            for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++)
                level.setBlock(base.offset(x,x-1,z),Blocks.STONE.defaultBlockState(),FLAGS);
            var ore=base.west().below();
            level.setBlock(ore,Blocks.GOLD_ORE.defaultBlockState(),FLAGS);
            t.assertTrue(!build(level,base,Kind.LOOM,true) && level.getBlockState(ore).is(Blocks.GOLD_ORE),
                    "cut through ore");
            level.setBlock(ore,Blocks.AIR.defaultBlockState(),FLAGS);
            t.assertTrue(build(level,base,Kind.LOOM,true) && level.getBlockState(ore).is(Blocks.COBBLESTONE),
                    "dry slope support");
            var supply=base.offset(Layouts.compact(Kind.LOOM).cache);
            t.assertTrue(level.getBlockState(supply).is(Blocks.LIGHT_BLUE_WOOL)
                    && level.getBlockEntity(supply)==null,"expected wool instead of a compact cache");
            level.setBlock(supply,Blocks.BARREL.defaultBlockState(),FLAGS);
            var old=(BarrelBlockEntity)level.getBlockEntity(supply);
            old.setLootTable(Kind.LOOM.loot,123L);
            old.getPersistentData().putString(MARK,Kind.LOOM.id);
            old.getPersistentData().putLong(ANCHOR,supply.asLong());
            old.getPersistentData().putBoolean(COMPACT,true);
            var target=WaypointCharts.unopened(old);
            t.assertTrue(target!=null && target.kind()==Kind.LOOM && target.pos().equals(supply),"legacy loom cache");
            for (var p:plot) level.setBlock(p,Blocks.AIR.defaultBlockState(),FLAGS);
            for (int x=-3;x<=3;x++) for (int z=-3;z<=3;z++)
                level.setBlock(base.offset(x,-1,z),Blocks.WATER.defaultBlockState(),FLAGS);
            level.setBlock(base,Blocks.CHEST.defaultBlockState(),FLAGS);
            t.assertTrue(!build(level,base,Kind.RAFT) && level.getBlockState(base).is(Blocks.CHEST),"raft overlap");
            level.setBlock(base,Blocks.AIR.defaultBlockState(),FLAGS);
            t.assertTrue(build(level,base,Kind.RAFT) && level.getBlockState(base.below()).is(Blocks.WATER)
                    && level.getBlockState(base.offset(Layouts.plan(Kind.RAFT).cache)).is(Blocks.BARREL),
                    "raft displaced water or lost cache");
        } finally {
            for (var p:plot) level.setBlock(p,Blocks.AIR.defaultBlockState(),FLAGS);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="waypoints")
    public static void realCacheOnlyAndChart(GameTestHelper t) {
        var level=t.getLevel();
        var owner=new ChunkPos(t.absolutePos(BlockPos.ZERO));
        var base=owner.getBlockAt(8,215,8);
        var low=base.offset(-4,-7,-4);
        var high=base.offset(4,4,4);
        var plot=BlockPos.betweenClosed(low,high);
        for (var p:plot) t.assertTrue(level.getBlockState(p).isAir(),"test pad occupied");
        try {
            for (var p:BlockPos.betweenClosed(low,base.offset(4,0,4)))
                level.setBlock(p,Blocks.STONE.defaultBlockState(),FLAGS);
            var obstacle=base.offset(3,-3,-1);
            level.setBlock(obstacle,Blocks.GOLD_BLOCK.defaultBlockState(),FLAGS);
            t.assertTrue(!build(level,base,Kind.CELLAR) && level.getBlockState(obstacle).is(Blocks.GOLD_BLOCK)
                    && level.getBlockState(base).is(Blocks.STONE),"overwrote buried obstacle");
            level.setBlock(obstacle,Blocks.STONE.defaultBlockState(),FLAGS);
            t.assertTrue(build(level,base,Kind.CELLAR) && !build(level,base,Kind.CELLAR),"overlapping cellar");
            var at=base.offset(Layouts.plan(Kind.CELLAR).cache);
            var barrel=(BarrelBlockEntity)level.getBlockEntity(at);
            var target=WaypointCharts.unopened(barrel);
            t.assertTrue(target!=null && target.pos().equals(at) && target.kind()==Kind.CELLAR,"missing real cache");
            var chart=WaypointCharts.draw(level,target);
            var marker=chart.get(DataComponents.MAP_DECORATIONS).decorations().get(MARK);
            var map=MapItem.getSavedData(chart,level);
            t.assertTrue(map!=null && map.dimension==level.dimension() && marker!=null
                    && marker.x()==at.getX() && marker.z()==at.getZ() && chart.has(DataComponents.LORE),
                    "wrong chart target");
            barrel.unpackLootTable(null);
            t.assertTrue(WaypointCharts.unopened(barrel)==null && !barrel.isEmpty(),"empty or stale cache");
        } finally {
            for (var p:plot) level.setBlock(p,Blocks.AIR.defaultBlockState(),FLAGS);
        }
        t.succeed();
    }
}
