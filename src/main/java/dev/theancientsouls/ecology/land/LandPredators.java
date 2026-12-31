package dev.theancientsouls.ecology.land;

import dev.theancientsouls.ecology.SpawnRefuge;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.mixin.SpawnBudgetAccess;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.IntPredicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** One surface opportunity from vanilla's active monster budget. No second biome spawn path. */
public final class LandPredators {
    private static final DeferredRegister<EntityType<?>> MOBS=DeferredRegister.create(Registries.ENTITY_TYPE,MOD_ID);
    private static final EntityTypeTest<Entity,Mob> LOCAL=EntityTypeTest.forClass(Mob.class);
    static final int DAY_COLUMNS=16, NIGHT_COLUMNS=6, MAX_ENEMIES=8;
    static final int DAY_PREDATORS=6, NIGHT_PREDATORS=4, MAX_SIGHT_CHECKS=5;
    private static final double GOLDEN_ANGLE=Math.PI*(3-Math.sqrt(5));

    private LandPredators() {}

    public enum Kind {
        HOUND("sunmane",.82f,.96f,18,4,.29,31,8),
        SCORPION("reedstinger",.75f,.53f,12,2,.26,13,6),
        PLANT("snarebloom",.93f,.94f,16,4,0,3,10),
        BOAR("bristleboar",.98f,1.04f,22,4,.255,31,13),
        BEETLE("barkbeetle",.94f,.68f,16,3,.246,31,12),
        LIZARD("sunfrill",.84f,.70f,13,2,.285,31,15);

        public final String id;
        public final int windup;
        final int health,power,range;
        final double speed;
        private final Supplier<EntityType<LandPredator>> type;

        Kind(String id,float width,float height,int health,int power,double speed,int range,int windup) {
            this.id=id;
            this.health=health;
            this.power=power;
            this.range=range;
            this.speed=speed;
            this.windup=windup;
            type=MOBS.register(id,key->EntityType.Builder.<LandPredator>of(
                    (entity,level)->new LandPredator(entity,level,this),MobCategory.MONSTER)
                    .sized(width,height).eyeHeight(height*.72f).clientTrackingRange(6)
                    .updateInterval(2).build(key.toString()));
        }

        public int primeStage() {
            return switch (this) {
                case BEETLE -> 1;
                case HOUND, SCORPION, PLANT -> 2;
                case BOAR -> 3;
                case LIZARD -> 4;
            };
        }
        public boolean hasRelentless() { return this==BOAR || this==BEETLE || this==LIZARD; }

        public EntityType<LandPredator> type() { return type.get(); }
    }

    public static void register(IEventBus bus) {
        Kind[] kinds=Kind.values();
        MOBS.register(bus);
        bus.addListener((EntityAttributeCreationEvent event)->{
            for (var kind:kinds) event.put(kind.type(),Monster.createMonsterAttributes()
                    .add(Attributes.MAX_HEALTH,kind.health).add(Attributes.MOVEMENT_SPEED,kind.speed)
                    .add(Attributes.FOLLOW_RANGE,kind.range+6).add(Attributes.ATTACK_DAMAGE,kind.power)
                    .add(Attributes.KNOCKBACK_RESISTANCE,kind==Kind.PLANT?1:0).build());
        });
    }

    enum Habitat { FIELD, WOOD, BANK, DRY }

    static Habitat habitat(Holder<Biome> biome,boolean water,boolean night) {
        if (biome.is(BiomeTags.IS_OCEAN) || biome.is(Biomes.MUSHROOM_FIELDS)) return null;
        if (water || biome.is(BiomeTags.IS_RIVER) || biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP))
            return Habitat.BANK;
        if (biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_JUNGLE)
                || biome.is(Biomes.CHERRY_GROVE)) return Habitat.WOOD;
        if (biome.is(Biomes.PLAINS) || biome.is(Biomes.SUNFLOWER_PLAINS) || biome.is(Biomes.MEADOW)
                || biome.is(Biomes.SNOWY_PLAINS) || biome.is(Biomes.SAVANNA) || biome.is(Biomes.SAVANNA_PLATEAU))
            return Habitat.FIELD;
        if (night) return null;
        if (biome.is(BiomeTags.IS_BEACH) || biome.is(Biomes.STONY_SHORE)) return Habitat.BANK;
        if (biome.is(Biomes.SNOWY_SLOPES) || biome.is(Biomes.STONY_PEAKS) || biome.is(Biomes.JAGGED_PEAKS)
                || biome.is(Biomes.FROZEN_PEAKS) || biome.is(Biomes.ICE_SPIKES)) return Habitat.FIELD;
        if (biome.is(Biomes.DESERT) || biome.is(BiomeTags.IS_BADLANDS)) return Habitat.DRY;
        if (biome.is(Biomes.WINDSWEPT_FOREST) || biome.is(Biomes.GROVE)) return Habitat.WOOD;
        if (biome.is(Biomes.WINDSWEPT_HILLS) || biome.is(Biomes.WINDSWEPT_GRAVELLY_HILLS)
                || biome.is(Biomes.WINDSWEPT_SAVANNA)) return Habitat.FIELD;
        return null;
    }

    static Kind species(Habitat habitat,boolean night,int roll) {
        // One shared roll per daylight opportunity. New hunters replace, never add to, existing slots.
        if (night) return switch (habitat) {
            case FIELD -> roll<55 ? Kind.HOUND : Kind.SCORPION;
            case WOOD -> roll<40 ? Kind.PLANT : roll<76 ? Kind.HOUND : Kind.SCORPION;
            case BANK -> roll<85 ? Kind.SCORPION : Kind.PLANT;
            case DRY -> roll<75 ? Kind.SCORPION : Kind.HOUND;
        };
        return switch (habitat) {
            case FIELD -> roll<40 ? Kind.BOAR : roll<70 ? Kind.HOUND : roll<90 ? Kind.BEETLE : Kind.SCORPION;
            case WOOD -> roll<35 ? Kind.BEETLE : roll<60 ? Kind.BOAR : roll<85 ? Kind.HOUND : Kind.PLANT;
            case BANK -> roll<30 ? Kind.LIZARD : roll<50 ? Kind.BEETLE : roll<60 ? Kind.BOAR
                    : roll<90 ? Kind.SCORPION : Kind.PLANT;
            case DRY -> roll<60 ? Kind.LIZARD : roll<90 ? Kind.SCORPION : Kind.HOUND;
        };
    }

    // WorldPressure preserves older unlocks. Total difficulty (including time) only scales combat.
    static boolean prime(Kind kind,int stage,int roll) {
        return stage>=kind.primeStage() && roll<(stage>=4?25:12);
    }
    static boolean relentless(Kind kind,int stage,int roll) {
        return kind.hasRelentless() && stage>=5 && roll<6;
    }
    static boolean night(long time) {
        long phase=Math.floorMod(time,24000);
        return phase>=13000 && phase<23000;
    }

    // Runtime state only. Weak keys release closed worlds; no server or player references in the values.
    private static final Map<ServerLevel,Window> WINDOWS=Collections.synchronizedMap(new WeakHashMap<>());

    static final class Window {
        private long spent=Long.MIN_VALUE;

        int selected(long time,int players,boolean night) {
            long second=Math.floorDiv(time,20);
            if (spent==second || players==0 || night && Math.floorMod(time,20)!=7) return -1;
            int index=Math.floorMod(second,Math.max(night?7:1,players));
            return index<players?index:-1;
        }

        // Caves can occupy the entire monster cap for most of a second. Wait for a real vacancy
        // during this player's turn, then spend it before surveying even if all columns fail.
        boolean claim(long time,boolean available) {
            long second=Math.floorDiv(time,20);
            if (!available || spent==second) return false;
            spent=second;
            return true;
        }
    }

    static int survey(boolean night,IntPredicate attempt) {
        int cap=night?NIGHT_COLUMNS:DAY_COLUMNS;
        for (int i=0;i<cap;i++) if (attempt.test(i)) return i+1;
        return cap;
    }

    static boolean room(ServerLevel level,BlockPos center,boolean night) {
        int cap=night?NIGHT_PREDATORS:DAY_PREDATORS;
        var entities=new ArrayList<Mob>(MAX_ENEMIES);
        level.getEntities(LOCAL,new AABB(center).inflate(48,16,48),mob->mob instanceof Enemy && mob.isAlive(),
                entities,MAX_ENEMIES);
        if (entities.size()>=MAX_ENEMIES) return false;
        int count=0;
        for (var mob:entities) if (mob instanceof LandPredator && ++count>=cap) return false;
        return true;
    }

    // A covered site is still valid. Look for a clearer lane before using it, without
    // spawning test entities, targeting a hidden player or surveying a second time.
    record Site(BlockPos pos,Kind kind,LevelChunk chunk) {}

    static boolean clearLane(ServerLevel level,Player player,BlockPos pos,Kind kind) {
        var from=player.blockPosition();
        if (!level.hasChunksAt(Math.min(from.getX(),pos.getX()),Math.min(from.getZ(),pos.getZ()),
                Math.max(from.getX(),pos.getX()),Math.max(from.getZ(),pos.getZ()))) return false;
        var eyes=pos.getBottomCenter().add(0,kind.type().getDimensions().eyeHeight(),0);
        return level.clip(new ClipContext(player.getEyePosition(),eyes,ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,player)).getType()==HitResult.Type.MISS;
    }

    static final class DaylightChoice {
        Site site;
        int checks;

        boolean offer(ServerLevel level,Player player,Site candidate) {
            if (site==null) site=candidate;
            if (candidate.kind()==Kind.PLANT || player.isShiftKeyDown()) return true;
            checks++;
            if (clearLane(level,player,candidate.pos(),candidate.kind())) {
                site=candidate;
                return true;
            }
            return checks>=MAX_SIGHT_CHECKS;
        }
    }

    static boolean nearHome(ServerLevel level,BlockPos pos) {
        for (var owner:level.players()) {
            var home=owner.getRespawnPosition();
            if (home!=null && owner.getRespawnDimension()==Level.OVERWORLD && home.distSqr(pos)<=16*16) return true;
        }
        return false;
    }

    private static boolean spawn(ServerLevel level,SpawnBudgetAccess budget,Site site) {
        var mob=prepare(level,site.pos(),site.kind(),WorldPressure.stage(level),level.random.nextInt(100));
        if (mob==null || !level.addFreshEntity(mob)) return false;
        budget.ancient$account(mob,site.chunk());
        return true;
    }

    public static void pulse(ServerLevel level,NaturalSpawner.SpawnState state) {
        if (level.dimension()!=Level.OVERWORLD || level.getDifficulty()==Difficulty.PEACEFUL
                || level.players().isEmpty() || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        boolean night=night(level.getDayTime());
        long time=level.getGameTime();
        var window=WINDOWS.computeIfAbsent(level,ignored->new Window());
        int index=window.selected(time,level.players().size(),night);
        if (index<0) return;
        var player=level.players().get(index);
        if (player instanceof FakePlayer || player.isCreative() || player.isSpectator() || player.isSleeping()
                || !player.isAlive() || player.hasDisconnected() || player.getAbilities().flying || player.isFallFlying()) return;
        var budget=(SpawnBudgetAccess)state;
        if (!window.claim(time,night || budget.ancient$budget(MobCategory.MONSTER,player.chunkPosition()))) return;
        var origin=player.blockPosition();
        if (SpawnRefuge.protects(level,origin) || !room(level,origin,night)) return;
        var choice=night?null:new DaylightChoice();
        // Sample successive sectors instead of repeatedly probing the same trunk or hillside.
        // The daylight ring fits inside mobile hunters' normal sight range.
        var random=level.random;
        double bearing=random.nextDouble()*Math.PI*2;
        int speciesRoll=night?0:random.nextInt(100);
        survey(night,i->{
            double angle=night && i!=0?random.nextDouble()*Math.PI*2:bearing+i*GOLDEN_ANGLE;
            double distance=25+random.nextInt(night?10:4);
            int x=origin.getX()+(int)Math.round(Math.cos(angle)*distance);
            int z=origin.getZ()+(int)Math.round(Math.sin(angle)*distance);
            var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
            if (chunk==null || !level.isNaturalSpawningAllowed(chunk.getPos())
                    || !budget.ancient$budget(MobCategory.MONSTER,chunk.getPos())) return false;
            var pos=new BlockPos(x,chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)+1,z);
            var at=pos.getBottomCenter();
            if (Math.abs(pos.getY()-origin.getY())>(night?7:9) || level.getSharedSpawnPos().closerToCenterThan(at,24)
                    || SpawnRefuge.protects(level,pos)
                    || level.getNearestPlayer(at.x,at.y,at.z,24,false)!=null
                    || !ground(level,chunk,pos,night) || level.isCloseToVillage(pos,2) || !night && nearHome(level,pos)) return false;
            var habitat=habitat(chunk.getNoiseBiome(x>>2,pos.getY()>>2,z>>2),bank(level,pos),night);
            if (habitat==null || !room(level,pos,night)) return false;
            var kind=species(habitat,night,night?random.nextInt(100):speciesRoll);
            var type=kind.type();
            if (!budget.ancient$potential(type,pos,chunk)) return false;
            var site=new Site(pos,kind,chunk);
            return night?spawn(level,budget,site):choice.offer(level,player,site);
        });
        if (!night && choice.site!=null) spawn(level,budget,choice.site);
    }

    static LandPredator prepare(ServerLevel level,BlockPos pos,Kind kind,int stage,int roll) {
        var mob=kind.type().create(level);
        if (mob==null) return null;
        var at=pos.getBottomCenter();
        mob.moveTo(at.x,at.y,at.z,level.random.nextFloat()*360,0);
        if (!EventHooks.checkSpawnPosition(mob,level,MobSpawnType.NATURAL)) return null;
        EventHooks.finalizeMobSpawn(mob,level,level.getCurrentDifficultyAt(pos),MobSpawnType.NATURAL,null);
        if (mob.isSpawnCancelled() || mob.getSpawnType()!=MobSpawnType.NATURAL || !mob.blockPosition().equals(pos))
            return null;
        if (kind==Kind.SCORPION && !night(level.getDayTime())) {
            // Daylight stingers need enough pathfinding range to reach the edge of their sight.
            mob.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(37);
        }
        if (relentless(kind,stage,roll)) mob.becomeRelentless();
        else if (prime(kind,stage,roll)) mob.mature();
        return mob;
    }

    private static boolean surface(LevelChunk chunk,BlockPos pos,boolean night) {
        var base=chunk.getBlockState(pos.below());
        if (base.is(Blocks.FARMLAND)) return false;
        if (base.is(BlockTags.DIRT) || base.is(Blocks.MOSS_BLOCK) || base.is(Blocks.MUD)
                || base.is(Blocks.SAND) || base.is(Blocks.RED_SAND) || base.is(Blocks.GRAVEL)) return true;
        if (night) return false;
        if (base.is(Blocks.SNOW_BLOCK)) return true;
        var biome=chunk.getNoiseBiome(pos.getX()>>2,pos.getY()>>2,pos.getZ()>>2);
        if (base.is(Blocks.PACKED_ICE)) return biome.is(Biomes.ICE_SPIKES) || biome.is(Biomes.FROZEN_PEAKS);
        if (base.is(Blocks.STONE)) return biome.is(Biomes.STONY_SHORE) || biome.is(BiomeTags.IS_MOUNTAIN)
                || biome.is(Biomes.WINDSWEPT_HILLS) || biome.is(Biomes.WINDSWEPT_GRAVELLY_HILLS);
        return base.is(BlockTags.BADLANDS_TERRACOTTA) && biome.is(BiomeTags.IS_BADLANDS);
    }

    static boolean ground(ServerLevel level,LevelChunk chunk,BlockPos pos,boolean night) {
        if (!surface(chunk,pos,night)
                || !level.getWorldBorder().isWithinBounds(pos) || level.getBrightness(LightLayer.BLOCK,pos)>4
                || chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX(),pos.getZ())+1!=pos.getY())
            return false;
        var feet=chunk.getBlockState(pos);
        var head=chunk.getBlockState(pos.above());
        if (!night && feet.is(Blocks.SNOW) && feet.getValue(SnowLayerBlock.LAYERS)==1) return head.isAir();
        if (feet.is(Blocks.TALL_GRASS) || feet.is(Blocks.LARGE_FERN)) return head.is(feet.getBlock());
        return (feet.isAir() || feet.is(Blocks.SHORT_GRASS) || feet.is(Blocks.FERN)
                || feet.is(Blocks.DEAD_BUSH) || feet.is(BlockTags.SMALL_FLOWERS) && !feet.is(Blocks.WITHER_ROSE))
                && head.isAir();
    }

    private static boolean bank(ServerLevel level,BlockPos pos) {
        for (var d:net.minecraft.core.Direction.Plane.HORIZONTAL) for (int i=1;i<=3;i++) {
            var edge=pos.relative(d,i).below();
            var chunk=level.getChunkSource().getChunkNow(edge.getX()>>4,edge.getZ()>>4);
            if (chunk==null) break;
            if (chunk.getFluidState(edge).is(FluidTags.WATER) || chunk.getFluidState(edge.below()).is(FluidTags.WATER))
                return true;
        }
        return false;
    }
}
