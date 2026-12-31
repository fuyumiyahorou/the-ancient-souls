package dev.theancientsouls.ecology.land;

import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.ecology.land.LandPredators.Habitat;
import dev.theancientsouls.ecology.land.LandPredators.Kind;
import java.util.ArrayList;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class LandPredatorsTests {
    private static final String BATCH="land_predators";

    @GameTest(template="den_site",batch=BATCH)
    public static void dayOneSurfaceAndNightWeights(GameTestHelper t) {
        var biomes=t.getLevel().registryAccess().registryOrThrow(Registries.BIOME);
        var plains=biomes.getHolderOrThrow(Biomes.PLAINS);
        t.assertTrue(LandPredators.habitat(plains,false,false)==Habitat.FIELD
                && LandPredators.habitat(plains,true,false)==Habitat.BANK
                && LandPredators.habitat(biomes.getHolderOrThrow(Biomes.FOREST),false,false)==Habitat.WOOD
                && LandPredators.habitat(biomes.getHolderOrThrow(Biomes.RIVER),false,false)==Habitat.BANK
                && LandPredators.habitat(biomes.getHolderOrThrow(Biomes.OCEAN),true,false)==null,"habitats");
        for(var dark:new boolean[]{false,true}) {
            for(var key:java.util.List.of(Biomes.FOREST,Biomes.DARK_FOREST,Biomes.TAIGA,Biomes.JUNGLE))
                t.assertTrue(LandPredators.habitat(biomes.getHolderOrThrow(key),false,dark)==Habitat.WOOD,"forest "+key);
            t.assertTrue(LandPredators.habitat(biomes.getHolderOrThrow(Biomes.MUSHROOM_FIELDS),true,dark)==null
                    && LandPredators.habitat(biomes.getHolderOrThrow(Biomes.DESERT),false,dark)==(dark?null:Habitat.DRY)
                    && LandPredators.habitat(biomes.getHolderOrThrow(Biomes.BADLANDS),false,dark)==(dark?null:Habitat.DRY)
                    && LandPredators.habitat(biomes.getHolderOrThrow(Biomes.WINDSWEPT_HILLS),false,dark)==(dark?null:Habitat.FIELD),
                    "new dry and hillside coverage, safe mushroom fields");
        }
        for (long day:new long[]{0,10000}) {
            t.assertTrue(!LandPredators.night(day*24000+12999) && LandPredators.night(day*24000+13000)
                    && LandPredators.night(day*24000+22999) && !LandPredators.night(day*24000+23000),"day boundary");
            for (boolean dark:new boolean[]{false,true}) {
                int hounds=0,plants=0,stingers=0,forestHunters=0,bankHunters=0;
                for (int i=0;i<100;i++) {
                    if (LandPredators.species(Habitat.FIELD,dark,i)==Kind.HOUND) hounds++;
                    if (LandPredators.species(Habitat.WOOD,dark,i)==Kind.PLANT) plants++;
                    if (LandPredators.species(Habitat.WOOD,dark,i)==Kind.HOUND) forestHunters++;
                    if (LandPredators.species(Habitat.BANK,dark,i)==Kind.HOUND) bankHunters++;
                    if (LandPredators.species(Habitat.BANK,dark,i)==Kind.SCORPION) stingers++;
                    t.assertTrue(!LandPredators.prime(Kind.HOUND,0,i) && !LandPredators.prime(Kind.HOUND,1,i)
                            && LandPredators.prime(Kind.HOUND,2,i)==(i<12) && LandPredators.prime(Kind.HOUND,5,i)==(i<25),"adventure unlock");
                }
                t.assertTrue(hounds==(dark?55:30) && plants==(dark?40:15) && stingers==(dark?85:30)
                        && forestHunters==(dark?36:25) && bankHunters==0,"habitat weights");
            }
        }
        var level=t.getLevel();
        // The test structure is enclosed in a barrier shell. Probe an exposed column above it.
        var p=t.absolutePos(new BlockPos(12,6,12)).atY(120);
        var chunk=level.getChunkAt(p);
        var below=level.getBlockState(p.below());
        var feet=level.getBlockState(p);
        var head=level.getBlockState(p.above());
        var above=level.getBlockState(p.above(2));
        try {
            level.setBlock(p.below(),Blocks.GRASS_BLOCK.defaultBlockState(),2);
            t.assertTrue(LandPredators.ground(level,chunk,p,false),"daylight grass rejected");
            for (var kind:Kind.values()) {
                var first=LandPredators.prepare(level,p,kind,0,0);
                var later=LandPredators.prepare(level,p,kind,kind.primeStage(),0);
                t.assertTrue(first!=null && !first.prime() && later!=null && later.prime()
                        && !first.isAddedToLevel() && !later.isAddedToLevel(),"surface spawn event "+kind);
                var rare=LandPredators.prepare(level,p,kind,5,5);
                var common=LandPredators.prepare(level,p,kind,5,25);
                t.assertTrue(rare!=null && rare.prime() && rare.relentless()==kind.hasRelentless()
                        && common!=null && !common.prime() && !common.relentless(),"stage VI coexistence "+kind);
            }
            level.setBlock(p.above(2),Blocks.OAK_LEAVES.defaultBlockState(),2);
            var fern=Blocks.LARGE_FERN.defaultBlockState();
            level.setBlock(p,fern,2);
            level.setBlock(p.above(),fern.setValue(net.minecraft.world.level.block.DoublePlantBlock.HALF,
                    net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER),2);
            t.assertTrue(LandPredators.ground(level,chunk,p,false),"natural undergrowth under canopy");
            var hunter=LandPredators.prepare(level,p,Kind.HOUND,0,0);
            t.assertTrue(hunter!=null && level.getBlockState(p).is(Blocks.LARGE_FERN)
                    && level.getBlockState(p.above()).is(Blocks.LARGE_FERN),"predator damaged or rejected fern");
            level.setBlock(p.above(),Blocks.AIR.defaultBlockState(),2);
            level.setBlock(p,Blocks.WITHER_ROSE.defaultBlockState(),2);
            t.assertTrue(!LandPredators.ground(level,chunk,p,false),"wither rose");
            level.setBlock(p,Blocks.AIR.defaultBlockState(),2);
            level.setBlock(p.below(),Blocks.RED_SAND.defaultBlockState(),2);
            t.assertTrue(LandPredators.ground(level,chunk,p,false),"badlands ground");
            level.setBlock(p.below(),Blocks.SNOW_BLOCK.defaultBlockState(),2);
            level.setBlock(p,Blocks.SNOW.defaultBlockState(),2);
            t.assertTrue(LandPredators.ground(level,chunk,p,false) && !LandPredators.ground(level,chunk,p,true),
                    "daylight snow surface");
            level.setBlock(p,Blocks.AIR.defaultBlockState(),2);
            level.setBlock(p.below(),Blocks.RED_SAND.defaultBlockState(),2);
            level.setBlock(p.above(2),Blocks.GLASS.defaultBlockState(),2);
            t.assertTrue(!LandPredators.ground(level,chunk,p,false),"spawn inside shelter");
            level.setBlock(p.above(2),Blocks.AIR.defaultBlockState(),2);
            level.setBlock(p.below(),Blocks.OAK_PLANKS.defaultBlockState(),2);
            t.assertTrue(!LandPredators.ground(level,chunk,p,false),"spawn on building");
        } finally {
            level.setBlock(p.above(2),above,2);
            level.setBlock(p.below(),below,2);
            level.setBlock(p,feet,2);
            level.setBlock(p.above(),head,2);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void predatorWallsEvasionAndVenom(GameTestHelper t) {
        var level=t.getLevel();
        var c=t.absolutePos(new BlockPos(12,6,12));
        for (var kind:Kind.values()) {
            var mob=kind.type().create(level);
            mob.setPos(c.getBottomCenter());
            var player=t.makeMockPlayer(GameType.SURVIVAL);
            player.setPos(c.getBottomCenter().add(0,0,1.3));
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            player.setHealth(100);
            t.assertTrue(mob.range(false,true)<mob.range(false,false)
                    && (kind==Kind.PLANT || mob.range(true,false)>mob.range(false,false))
                    && !mob.canTrample(Blocks.FARMLAND.defaultBlockState(),c,9),"evasion "+kind);
            mob.setTarget(player);
            for (int i=1;i<kind.windup;i++) mob.advance(false);
            t.assertTrue(mob.pose()==kind.windup-1 && player.getHealth()==100,"windup "+kind);
            for (int i=0;i<=1;i++) level.setBlock(c.south().above(i),Blocks.STONE.defaultBlockState(),2);
            mob.advance(false);
            t.assertTrue(mob.getTarget()==null && mob.pose()==0 && player.getHealth()==100
                    && level.getBlockState(c.south()).is(Blocks.STONE),"wall "+kind);
            for (int i=0;i<=1;i++) level.setBlock(c.south().above(i),Blocks.AIR.defaultBlockState(),2);
            mob.setTarget(player);
            for (int i=0;i<kind.windup;i++) mob.advance(false);
            t.assertTrue(player.getHealth()<100 && player.hasEffect(MobEffects.POISON)==(kind==Kind.SCORPION || kind==Kind.LIZARD)
                    && player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)==(kind==Kind.PLANT),"attack "+kind);
            t.assertTrue(!mob.canAttack(t.makeMockPlayer(GameType.CREATIVE)),"creative "+kind);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void predatorPopulationAndSurveyBudget(GameTestHelper t) {
        for(boolean night:new boolean[]{false,true}) {
            int period=night?7:1;
            t.assertTrue(new LandPredators.Window().selected(7,0,night)==-1,"empty level");
            for (int size:new int[]{1,2,3,4,7,24,105}) {
                var turns=new LandPredators.Window();
                var visits=new int[size];
                for (int tick=0;tick<20*Math.max(period,size);tick++) {
                    int n=turns.selected(tick,size,night);
                    if (n>=0) {
                        t.assertTrue(tick%20==(night?7:0) && turns.claim(tick,true),"more than one opportunity per second");
                        visits[n]++;
                    }
                }
                for (int v:visits) t.assertTrue(v==1,"uneven turns "+size);
            }
            int[] attempts={0};
            int columns=LandPredators.survey(night,i->{ attempts[0]++; return false; });
            t.assertTrue(columns==(night?6:16) && attempts[0]==columns && LandPredators.survey(night,i->i==1)==2,
                    "column cap and stop after first accepted placement");
        }
        var level=t.getLevel();
        var c=t.absolutePos(new BlockPos(12,6,12));
        var mobs=new ArrayList<LandPredator>();
        try {
            for (int i=0;i<6;i++) {
                t.assertTrue(LandPredators.room(level,c,false) && LandPredators.room(level,c,true)==(i<4),
                        "pre-spawn cap "+i);
                var mob=Kind.HOUND.type().create(level);
                mob.setNoAi(true);
                mob.setPos(c.east(i*2).getBottomCenter());
                t.assertTrue(level.addFreshEntity(mob),"fixture");
                mobs.add(mob);
            }
            t.assertTrue(!LandPredators.room(level,c,false) && !LandPredators.room(level,c,true),"shared local predator cap");
        } finally {
            mobs.forEach(LandPredator::discard);
        }
        System.out.println("TAS_LAND_BUDGET dayColumns=16 sightRays=5 nightColumns=6 maxPerSecond=1 day=6 night=4");
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void daylightVacancyWindow(GameTestHelper t) {
        var turns=new LandPredators.Window();
        var otherLevel=new LandPredators.Window();
        for(int tick=0;tick<18;tick++) {
            t.assertTrue(turns.selected(tick,2,false)==0 && !turns.claim(tick,false),"full budget consumed turn");
        }
        t.assertTrue(turns.selected(18,2,false)==0 && turns.claim(18,true)
                && turns.selected(19,2,false)<0 && !turns.claim(19,true),"late vacancy or double survey");
        t.assertTrue(otherLevel.selected(18,2,false)==0 && otherLevel.claim(18,true),"shared level state");
        t.assertTrue(turns.selected(20,2,false)==1 && turns.claim(20,true)
                && turns.selected(27,2,true)<0 && turns.selected(29,4,false)<0,"player or day transition double claim");
        t.assertTrue(turns.selected(40,2,false)==0 && turns.selected(60,2,false)==1,"day rotation");
        var dark=new LandPredators.Window();
        t.assertTrue(dark.selected(6,1,true)<0 && dark.selected(7,1,true)==0
                && dark.selected(8,1,true)<0 && dark.selected(27,1,true)<0,"night timing");
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void daylightLanesAndWarning(GameTestHelper t) {
        var level=t.getLevel();
        var biomes=level.registryAccess().registryOrThrow(Registries.BIOME);
        for (var key:java.util.List.of(Biomes.BEACH,Biomes.SNOWY_BEACH,Biomes.STONY_SHORE,Biomes.ICE_SPIKES,
                Biomes.SNOWY_SLOPES,Biomes.FROZEN_PEAKS,Biomes.JAGGED_PEAKS,Biomes.STONY_PEAKS)) {
            var biome=biomes.getHolderOrThrow(key);
            t.assertTrue(LandPredators.habitat(biome,false,false)!=null
                    && LandPredators.habitat(biome,false,true)==null,"day-only coverage "+key);
        }
        var c=t.absolutePos(new BlockPos(8,6,8));
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(c.getBottomCenter());
        var wall=c.east(3);
        level.setBlock(wall,Blocks.OAK_LOG.defaultBlockState(),2);
        level.setBlock(wall.above(),Blocks.OAK_LOG.defaultBlockState(),2);
        var blocked=new LandPredators.Site(c.east(6),Kind.HOUND,level.getChunkAt(c.east(6)));
        var open=new LandPredators.Site(c.south(6),Kind.SCORPION,level.getChunkAt(c.south(6)));
        var choice=new LandPredators.DaylightChoice();
        t.assertTrue(!choice.offer(level,player,blocked) && choice.site==blocked && choice.checks==1,
                "lost fallback under canopy");
        t.assertTrue(choice.offer(level,player,open) && choice.site==open && choice.checks==2,
                "clear lane skipped");
        var dense=new LandPredators.DaylightChoice();
        for (int i=1;i<=5;i++) t.assertTrue(dense.offer(level,player,blocked)==(i==5),"sight budget "+i);
        var sneaking=new LandPredators.DaylightChoice();
        player.setShiftKeyDown(true);
        t.assertTrue(sneaking.offer(level,player,blocked) && sneaking.checks==0,"searched for sneaking player");
        player.setShiftKeyDown(false);
        var stinger=Kind.SCORPION.type().create(level);
        stinger.setPos(open.pos().getBottomCenter());
        net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(stinger,level,level.getCurrentDifficultyAt(c),
                net.minecraft.world.entity.MobSpawnType.NATURAL,null);
        t.assertTrue(stinger.range(false,false)>=30 && stinger.range(true,false)==17 && stinger.range(false,true)==5,
                "stinger day reach, night or stealth changed");
        stinger.acquire(java.util.List.of(player),false,false);
        // Rate limiting now belongs to ThreatAlerts and is exercised with connected players.
        t.assertTrue(stinger.getTarget()==player,"daylight stinger did not acquire target");
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void forestFootsteps(GameTestHelper t) {
        var level=t.getLevel();
        var start=t.absolutePos(new BlockPos(8,6,12));
        var wall=start.east(3);
        var heard=start.east(6);
        var hound=Kind.HOUND.type().create(level);
        hound.setPos(start.getBottomCenter());
        hound.setOnGround(true);
        hound.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(10);
        net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(hound,level,level.getCurrentDifficultyAt(start),
                net.minecraft.world.entity.MobSpawnType.NATURAL,null);
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(heard.getBottomCenter());
        player.setOnGround(true);
        var players=java.util.List.of(player);
        var spawning=level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING);
        boolean prior=spawning.get();
        try {
            spawning.set(true,level.getServer());
            for (var p:BlockPos.betweenClosed(start.offset(-1,-1,-3),heard.offset(1,2,3))) {
                level.setBlock(p,(p.getY()<start.getY()?Blocks.GRASS_BLOCK:Blocks.AIR).defaultBlockState(),2);
            }
            level.setBlock(wall,Blocks.OAK_LOG.defaultBlockState(),2);
            level.setBlock(wall.above(),Blocks.OAK_LOG.defaultBlockState(),2);
            t.assertTrue(!hound.hasLineOfSight(player) && !hound.audible(player),"idle footsteps");
            player.setDeltaMovement(.18,0,0);
            player.setShiftKeyDown(true);
            t.assertTrue(!hound.audible(player),"sneaking footstep");
            player.setShiftKeyDown(false);
            t.assertTrue(hound.audible(player),"walking footstep");
            hound.acquire(players,false,true);
            t.assertTrue(!hound.audible(player) && hound.getTarget()==null && hound.investigating(player)
                    && !hound.investigating(t.makeMockPlayer(GameType.SURVIVAL)),"cooldown, owner or blind target");
            player.setPos(heard.south(2).getBottomCenter());
            for (int tick=1;tick<20;tick++) hound.investigate(level,false);
            t.assertTrue(hound.getNavigation().isDone(),"moved before warning");
            hound.investigate(level,false);
            var path=hound.getNavigation().getPath();
            t.assertTrue(path!=null && path.canReach() && path.getTarget().equals(heard)
                    && hound.getTarget()==null && level.getBlockState(wall).is(Blocks.OAK_LOG),
                    "old footstep path, target or wall");
            hound.investigate(level,true);
            t.assertTrue(hound.getNavigation().isDone(),"night search continued");
            for (int i=21;i<240;i++) hound.investigate(level,false);
            t.assertTrue(hound.audible(player),"cooldown not released");
            player.setPos(heard.getBottomCenter());
            hound.acquire(players,false,true);
            spawning.set(false,level.getServer());
            hound.investigate(level,false);
            spawning.set(true,level.getServer());
            for (int i=0;i<25;i++) hound.investigate(level,false);
            t.assertTrue(hound.getNavigation().isDone() && hound.getTarget()==null,"disabled search restarted");
            level.setBlock(wall,Blocks.AIR.defaultBlockState(),2);
            level.setBlock(wall.above(),Blocks.AIR.defaultBlockState(),2);
            hound.acquire(players,false,false);
            t.assertTrue(hound.getTarget()==player,"normal sight lost");
        } finally {
            spawning.set(prior,level.getServer());
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void daylightPredatorRespectsSpawnRefuge(GameTestHelper t) {
        var level=t.getLevel();
        var spawn=level.getLevelData().getSpawnPos();
        var visitor=t.makeMockPlayer(GameType.SURVIVAL);
        var hound=Kind.HOUND.type().create(level);
        hound.setPos(spawn.east(27).getBottomCenter());
        visitor.setPos(spawn.east(24).getBottomCenter());
        t.assertTrue(hound.canAttack(visitor),"scripted hunter must not inherit natural grace");
        net.neoforged.neoforge.event.EventHooks.finalizeMobSpawn(hound,level,level.getCurrentDifficultyAt(spawn),
                net.minecraft.world.entity.MobSpawnType.NATURAL,null);
        t.assertTrue(!hound.canAttack(visitor),"natural hunter entered spawn refuge");
        visitor.setPos(spawn.east(25).getBottomCenter());
        t.assertTrue(hound.canAttack(visitor),"refuge outside opening radius");
        hound.setTarget(visitor);
        visitor.setPos(spawn.east(24).getBottomCenter());
        t.assertTrue(hound.canAttack(visitor),"returning to spawn broke an active fight");
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void predatorPrimePersistenceAndLoot(GameTestHelper t) {
        var level=t.getLevel();
        var player=t.makeMockPlayer(GameType.SURVIVAL);
        for (var kind:Kind.values()) {
            var table=level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                    ResourceLocation.fromNamespaceAndPath(MOD_ID,"entities/"+kind.id)));
            var bonus=switch(kind) {
                case HOUND -> Items.LEATHER;
                case SCORPION -> Items.SLIME_BALL;
                case PLANT -> Items.GLOW_BERRIES;
                case BOAR -> Items.BONE;
                case BEETLE -> Items.FLINT;
                case LIZARD -> Items.SPIDER_EYE;
            };
            var mob=kind.type().create(level);
            t.assertTrue(Affinity.of(mob).equals(Set.of(Affinity.NATURE)),"affinity "+kind);
            for (boolean primary:new boolean[]{false,true}) {
                if (primary) mob.mature();
                var copy=kind.type().create(level);
                copy.load(mob.saveWithoutId(new CompoundTag()));
                t.assertTrue(copy.prime()==primary && copy.getMaxHealth()==kind.health+(primary?8:0)
                        && copy.getAttributeBaseValue(Attributes.ATTACK_DAMAGE)==kind.power+(primary?1:0),
                        "reload "+kind);
                var context=new LootParams.Builder(level).withParameter(LootContextParams.THIS_ENTITY,copy)
                        .withParameter(LootContextParams.ORIGIN,copy.position())
                        .withParameter(LootContextParams.LAST_DAMAGE_PLAYER,player)
                        .withParameter(LootContextParams.DAMAGE_SOURCE,player.damageSources().playerAttack(player))
                        .create(LootContextParamSets.ENTITY);
                var loot=table.getRandomItems(context,77L);
                t.assertTrue(!loot.isEmpty() && loot.stream().anyMatch(stack->stack.is(bonus))==primary,
                        "variant loot "+kind+" "+loot);
            }
        }
        t.succeed();
    }
}
