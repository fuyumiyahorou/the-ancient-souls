package dev.theancientsouls.check;

import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.landmarks.Landmarks;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Locate candidates by replaying only the placement filter. All terrain and loot must come
 * from normal chunk generation. This check never places a structure or edits terrain. */
final class ExploreCheck {
    private record Site(String id, ResourceKey<Level> dimension, int chance, EntityType<?> type, BlockPos offset) {}
    private static final List<Site> SITES = List.of(
        new Site("snow_tomb",Level.OVERWORLD,22,EntityType.STRAY,new BlockPos(0,-6,-5)),
        new Site("ruined_foundry",Level.NETHER,13,EntityType.BLAZE,new BlockPos(2,0,-4)),
        new Site("crystal_hollow",Level.END,47,EntityType.PHANTOM,new BlockPos(0,0,-5)));
    private static int phase, wait, index;
    private static CompletableFuture<Boolean> task;
    private static BlockPos cache;
    private static Mob boss;
    private static Search search;
    private static int entranceTick = -1;
    private static final java.util.ArrayList<BlockPos> sites = new java.util.ArrayList<>();

    static boolean tick(Minecraft mc) {
        if (task != null) {
            if (!task.isDone()) return false;
            if (task.join()) {
                ++phase;
                wait = phase == 2 ? 65 : phase == 4 ? 28 : 0;
            }
            task = null;
        }
        if (wait > 0) {
            if (wait == 5) {
                mc.getToasts().clear();
                mc.gui.getChat().clearMessages(false);
            }
            --wait;
            return false;
        }
        if (phase == 5) {
            if (++index == SITES.size()) return true;
            phase = 1;
            search = null;
        }
        var site = SITES.get(index);
        if (phase == 2) {
            expect(mc.level.dimension() == site.dimension, "client dimension " + site.id);
            net.minecraft.client.Screenshot.grab(mc.gameDirectory,site.id+".png",mc.getMainRenderTarget(),msg -> {});
            ++phase;
        }
        var server = mc.getSingleplayerServer();
        var uuid = mc.player.getUUID();
        task = server.submit(() -> {
            var p = server.getPlayerList().getPlayer(uuid);
            var level = server.getLevel(site.dimension);
            switch (phase) {
                case 0 -> {
                    p.setGameMode(GameType.SPECTATOR);
                    level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
                    level.setDayTime(1000);
                    if (System.getProperty("tas.legacyRelease") == null && level.getSeed() == 77113L)
                        checkOldCluster(level);
                    ForageCheck.survey(level);
                    WetlandSurvey.survey(level);
                    return true;
                }
                case 1 -> {
                    if (search == null) search = new Search(level,site);
                    cache = search.next();
                    if (cache == null) return false;
                    if (index==0 && Boolean.getBoolean("tas.surveyTombs")) {
                        if (sites.stream().noneMatch(old -> old.closerThan(cache,700))) sites.add(cache);
                        if (sites.size()<3) return false;
                        System.out.println("TAS_CHECK_TOMBS "+sites);
                        cache=sites.getFirst();
                    }
                    var center = cache.subtract(site.offset);
                    p.setGameMode(GameType.SPECTATOR);
                    p.teleportTo(level, center.getX()+7.5,center.getY()+6,center.getZ()+14.5,153,22);
                    return true;
                }
                case 3 -> {
                    if (index == 0 && !inspectEntrance(p, cache)) return false;
                    var origin = Landmarks.challengeOrigin(level,cache);
                    var stand = cache.south();
                    expect(level.isEmptyBlock(stand) && level.isEmptyBlock(stand.above()),"cache approach " + stand);
                    p.teleportTo(level,stand.getX()+.5,stand.getY(),stand.getZ()+.5,180,35);
                    p.setGameMode(GameType.SURVIVAL);
                    if (index == 0) checkSurvey(p, cache);
                    p.setShiftKeyDown(true);
                    p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.AMETHYST_SHARD,3));
                    var area = new AABB(origin).inflate(12);
                    summon(p);
                    summon(p);
                    var active = level.getEntitiesOfClass(Mob.class,area,m -> m.getType()==site.type && m.isAlive());
                    expect(active.size()==1 && p.getMainHandItem().getCount()==2, "summon " + site.id + " count=" + active.size());
                    boss = active.getFirst();
                    expect(boss.getPersistentData().getBoolean("the_ancient_souls:boss") && boss.getTarget()==p, "missing target");
                    if (site.type==EntityType.STRAY) expect(Equipment.isEquipment(boss.getMainHandItem()),"guardian gear");
                    boss.hurt(level.damageSources().playerAttack(p),10_000);
                    var trophy = index==0 ? Bosses.FROST.get() : index==1 ? Bosses.EMBER.get() : Bosses.WIND.get();
                    expect(!boss.isAlive() && level.getEntitiesOfClass(ItemEntity.class,area,
                            e -> e.getItem().is(trophy)).size()==1,"missing or duplicated trophy " + site.id);
                    return true;
                }
                case 4 -> {
                    summon(p);
                    var guards = level.getEntitiesOfClass(Mob.class,new AABB(cache).inflate(16),m -> m.getType()==site.type && m.isAlive());
                    expect(p.getMainHandItem().getCount()==1 && guards.size()==1 && guards.getFirst()!=boss,"rematch " + site.id);
                    guards.getFirst().discard();
                    p.setShiftKeyDown(false);
                    System.out.println("TAS_CHECK_CHALLENGE_OK " + site.id + " at " + cache + " single fee, trophy, rematch");
                    return true;
                }
                default -> throw new IllegalStateException();
            }
        });
        return false;
    }

    private static void checkSurvey(ServerPlayer p, BlockPos pos) {
        var level = p.serverLevel();
        var barrel = (net.minecraft.world.level.block.entity.BarrelBlockEntity) level.getBlockEntity(pos);
        barrel.unpackLootTable(p);
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            var map = barrel.getItem(i);
            if (!map.is(Items.FILLED_MAP)) continue;
            var decorations = map.get(net.minecraft.core.component.DataComponents.MAP_DECORATIONS);
            var mark = decorations.decorations().get("the_ancient_souls:frost_iron_ore");
            var at = BlockPos.containing(mark.x(), 80, mark.z());
            var biome = level.getBiome(at);
            var feature = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE)
                    .get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("the_ancient_souls", "frost_iron_ore"));
            expect(feature != null && level.getChunkSource().getGenerator().getBiomeGenerationSettings(biome).hasFeature(feature),
                    "map without matching ore biome");
            System.out.println("TAS_CHECK_MAP_OK " + at + " " + biome.unwrapKey().orElseThrow().location());
            return;
        }
        // Maps are optional only where the survey itself cannot find any matching terrain.
        expect(dev.theancientsouls.exploration.ResourceMaps.chart(level, pos,
                dev.theancientsouls.exploration.ResourceMaps.Ore.FROST).isEmpty(), "missing survey in cache");
        System.out.println("TAS_CHECK_MAP no matching land near " + pos);
    }

    private static boolean inspectEntrance(ServerPlayer p, BlockPos at) {
        var level = p.serverLevel();
        var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(
                ResourceLocation.fromNamespaceAndPath("the_ancient_souls","cairnguard"));
        if (type.isEmpty()) return true; // Reference run with 0.4.1.
        var data = level.getBlockEntity(at).getPersistentData();
        var rule = level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        String pending = "the_ancient_souls:cairnguard_pending";
        if (entranceTick < 0) {
            expect(data.getBoolean(pending), "missing sentry marker in natural tomb " + at);
            var stair = at.south(10).above(5);
            p.teleportTo(level, stair.getX()+.5, stair.getY(), stair.getZ()+.5, 180, 34);
            p.setGameMode(GameType.SURVIVAL);
            entranceTick = p.tickCount;
            rule.set(true,level.getServer());
            return false;
        }
        if (p.tickCount - entranceTick < 23) return false;
        rule.set(false,level.getServer());
        var sentries = level.getEntitiesOfClass(Mob.class,new AABB(at).inflate(12),
                e -> e.getType()==type.get() && e.isAlive() && e.isPersistenceRequired());
        expect(!data.getBoolean(pending) && sentries.size()==1,"natural gate did not issue one sentry "+sentries.size());
        var sentry = sentries.getFirst();
        expect(Equipment.isEquipment(sentry.getMainHandItem()) && Equipment.isEquipment(sentry.getOffhandItem()),
                "missing sword or shield at natural stair");
        sentry.discard();
        System.out.println("TAS_CHECK_GATE " + at + " natural single spawn, sword, shield");
        return true;
    }

    private static void summon(ServerPlayer p) {
        var hit = new BlockHitResult(cache.getCenter(),Direction.UP,cache,false);
        Bosses.summon(new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,cache,hit));
    }

    private static void checkOldCluster(ServerLevel level) {
        var coords = List.of(new BlockPos(-312,65,4963), new BlockPos(-328,65,4979), new BlockPos(-312,64,4979));
        var kept = coords.stream().filter(pos -> {
            var chunk = level.getChunkAt(pos);
            return chunk.getBlockEntity(pos) instanceof BarrelBlockEntity && Landmarks.challengeOrigin(level,pos) != null;
        }).toList();
        expect(kept.equals(List.of(coords.get(1))), "unexpected snow tomb cluster " + kept);
        System.out.println("TAS_CHECK_SPACING seed=77113 before=3 now=" + kept);
    }

    private static final class Search {
        private final Site site;
        private final ServerLevel level;
        private final int step = GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal();
        private final int feature;
        private final WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(77113L));
        private final RandomSource samples = RandomSource.create(301L);
        private int tries;

        Search(ServerLevel level, Site site) {
            this.level = level;
            this.site = site;
            var generator = level.getChunkSource().getGenerator();
            var ordered = FeatureSorter.buildFeaturesPerStep(List.copyOf(generator.getBiomeSource().possibleBiomes()),
                holder -> generator.getBiomeGenerationSettings(holder).features(),true);
            var id = ResourceLocation.fromNamespaceAndPath("the_ancient_souls",site.id + "_dungeon");
            var placed = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE).get(id);
            feature = ordered.get(step).features().indexOf(placed);
            expect(feature>=0,"placement not on generator " + id);
        }

        BlockPos next() {
            expect(++tries<=(Boolean.getBoolean("tas.surveyTombs") ? 90 : 22),"no natural candidate survived for " + site.id);
            for (int i=0; i<100000; ++i) {
                int cx = samples.nextInt(800)-400, cz = samples.nextInt(800)-400;
                int x = cx*16+8, z = cz*16+8;
                long seed = random.setDecorationSeed(level.getSeed(),cx*16,cz*16);
                random.setFeatureSeed(seed,feature,step);
                if (random.nextFloat() >= 1f/site.chance) continue;
                if (System.getProperty("tas.legacyRelease") == null &&
                        !dev.theancientsouls.landmarks.DungeonSpacing.allows(level.getSeed(),cx,cz,feature,site.chance)) continue;
                var biome = level.getUncachedNoiseBiome(x>>2,16,z>>2);
                if (site.dimension == Level.OVERWORLD && !biome.is(Biomes.SNOWY_PLAINS)) continue;
                if (site.dimension == Level.NETHER && !(biome.is(Biomes.NETHER_WASTES) || biome.is(Biomes.SOUL_SAND_VALLEY))) continue;
                if (site.dimension == Level.END && !biome.is(Biomes.END_HIGHLANDS)) continue;
                if (site.dimension != Level.NETHER && !flat(x,z)) continue;
                var chunk = level.getChunk(cx,cz);
                for (var pos : chunk.getBlockEntitiesPos()) {
                    if (pos.getX()!=x+site.offset.getX() || pos.getZ()!=z+site.offset.getZ()) continue;
                    if (Landmarks.challengeOrigin(level,pos)==null) continue;
                    long barrels = chunk.getBlockEntitiesPos().stream().filter(at -> level.getBlockEntity(at) instanceof BarrelBlockEntity).count();
                    if (barrels < 3) continue;
                    System.out.println("TAS_CHECK_FOUND " + site.id + " candidate=" + tries + " cache=" + pos + " barrels=" + barrels);
                    return pos.immutable();
                }
                System.out.println("TAS_CHECK_REJECT " + site.id + " " + tries + " ("+x+","+z+")");
                return null;
            }
            throw new IllegalStateException("No target biome in search " + site.id);
        }

        private boolean flat(int x, int z) {
            var chunks = level.getChunkSource();
            int first = 0;
            for (int k=0; k<5; ++k) {
                int h = chunks.getGenerator().getBaseHeight(x+(k==0?0:k%2==0?-6:6),
                        z+(k==0?0:k<=2?-6:6),Heightmap.Types.WORLD_SURFACE_WG,level,chunks.randomState());
                if (k==0) first = h;
                if (h < (site.dimension == Level.END ? 53 : 65) || Math.abs(h-first)>1) return false;
            }
            return true;
        }
    }
}
