package dev.theancientsouls.ecology;

import com.mojang.serialization.Codec;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.world.AetherCavern;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Ecology {
    private Ecology() {}

    // Keep the original packed position array on disk. Block identity is rebuilt
    // in memory so a replacement cannot inherit the origin of a former resource.
    private static final AttachmentType<Int2ObjectOpenHashMap<Block>> PLACED = AttachmentType
        .<Int2ObjectOpenHashMap<Block>>builder(() -> new Int2ObjectOpenHashMap<>())
        .serialize(Codec.INT_STREAM.xmap(values -> {
            var positions = new Int2ObjectOpenHashMap<Block>();
            values.forEach(key -> positions.put(key, Blocks.MOVING_PISTON));
            return positions;
        }, positions -> java.util.Arrays.stream(positions.keySet().toIntArray())), data -> !data.isEmpty()).build();

    // Transient, per-level bookkeeping. Only PLACED belongs in the save.
    private static final class HarvestTick {
        final Set<BlockPos> removed = new HashSet<>();
        final Set<BlockPos> dropping = new HashSet<>();
        final Set<PistonMovingBlockEntity> moved = new HashSet<>();
        final Set<ServerPlayer> rolled = new HashSet<>();
    }
    private static final AttachmentType<HarvestTick> TICK = AttachmentType.builder(HarvestTick::new).build();

    @EventBusSubscriber(modid = MOD_ID)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterEvent event) {
            event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,
                ResourceLocation.fromNamespaceAndPath(MOD_ID, "placed_resources"), () -> PLACED);
            event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,
                ResourceLocation.fromNamespaceAndPath(MOD_ID, "harvest_tick"), () -> TICK);
        }
    }

    private static int index(BlockPos pos) {
        return (pos.getY() << 8) | ((pos.getX() & 15) << 4) | (pos.getZ() & 15);
    }

    public static boolean isPlaced(ServerLevel level, BlockPos pos) {
        var chunk = loaded(level, pos);
        return chunk != null && isPlaced(chunk, pos);
    }

    static boolean isPlaced(LevelChunk chunk, BlockPos pos) {
        var positions = chunk.getExistingDataOrNull(PLACED);
        return positions != null && positions.containsKey(index(pos));
    }

    @Nullable
    private static LevelChunk loaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    @SubscribeEvent
    public static void reload(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        var positions = chunk.getExistingDataOrNull(PLACED);
        if (positions == null) return;
        // Read only recorded cells of this chunk. A save can occur before deferred
        // removal or while a piston is moving, before its block entity is ready.
        var it = positions.int2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var entry = it.next();
            int key = entry.getIntKey();
            var pos = chunk.getPos().getBlockAt((key >> 4) & 15, key >> 8, key & 15);
            var state = chunk.getBlockState(pos);
            if (state.is(Blocks.MOVING_PISTON) || resource(state) != Encounter.NONE) {
                entry.setValue(state.getBlock());
            } else {
                it.remove();
                chunk.setUnsaved(true);
            }
        }
    }

    /** The End ore must come from a persistent cavern vein, not a loose replacement block. */
    static boolean cavernOre(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.END) return false;
        var chunk = loaded(level, pos);
        return chunk != null && !isPlaced(chunk, pos) && AetherCavern.oreSite(chunk, pos);
    }

    private static void mark(ServerLevel level, BlockPos pos, @Nullable Block block) {
        var chunk = loaded(level, pos);
        if (chunk == null) return;
        if (block == null) {
            var positions = chunk.getExistingDataOrNull(PLACED);
            if (positions != null && positions.remove(index(pos)) != null) chunk.setUnsaved(true);
        } else {
            var tick = level.getExistingDataOrNull(TICK);
            if (tick != null) {
                tick.removed.remove(pos);
                tick.dropping.remove(pos);
            }
            if (chunk.getData(PLACED).put(index(pos), block) == null) chunk.setUnsaved(true);
        }
    }

    public static boolean isOre(BlockState state) {
        return state.is(Tags.Blocks.ORES) || state.is(Materials.TIN_ORE.get()) || state.is(Materials.FROST_IRON_ORE.get());
    }

    public enum Encounter {
        NONE(0), ORE(36), TREE(60), CROP(120), CRYSTAL(0);

        private final int denominator;
        Encounter(int denominator) { this.denominator = denominator; }
    }

    private static Encounter resource(BlockState state) {
        if (Chimeskate.crystal(state)) return Encounter.CRYSTAL;
        if (state.is(BlockTags.LOGS)) return Encounter.TREE;
        if (isOre(state)) return Encounter.ORE;
        if (state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)
                || state.is(Blocks.MELON) || state.is(Blocks.PUMPKIN) || state.is(Blocks.TORCHFLOWER)
                || state.is(Blocks.SWEET_BERRY_BUSH) && state.getValue(SweetBerryBushBlock.AGE) == 3
                || state.is(Blocks.NETHER_WART) && state.getValue(NetherWartBlock.AGE) == NetherWartBlock.MAX_AGE
                || state.is(Blocks.COCOA) && state.getValue(CocoaBlock.AGE) == CocoaBlock.MAX_AGE
                || state.is(Blocks.PITCHER_CROP) && state.getValue(PitcherCropBlock.AGE) == PitcherCropBlock.MAX_AGE)
            return Encounter.CROP;
        return Encounter.NONE;
    }

    public static Encounter encounter(ServerLevel level, BlockPos pos, BlockState harvested) {
        var kind = resource(harvested);
        // BlockDropsEvent holds the original ore state, while the chunk may already contain air.
        if (harvested.is(Materials.AETHER_ORE.get()))
            return kind == Encounter.CRYSTAL && cavernOre(level, pos) ? kind : Encounter.NONE;
        if (kind == Encounter.NONE) return kind;
        var chunk = loaded(level, pos);
        return chunk == null || isPlaced(chunk, pos) ? Encounter.NONE : kind;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void placed(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof Player)) return;
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) {
            var changes = multi.getReplacedBlockSnapshots();
            // Bone meal can snapshot the same position repeatedly, including the temporary
            // air left by a sapling. All logs belonging to that growth share the same origin.
            boolean growth = growing(changes.getFirst().getState());
            var visited = new HashSet<BlockPos>();
            for (var change : changes) {
                if (visited.add(change.getPos())) recordPlacement(level, change, growth);
            }
        } else {
            recordPlacement(level, event.getBlockSnapshot(), growing(event.getBlockSnapshot().getState()));
        }
    }

    private static boolean growing(BlockState old) {
        return old.is(BlockTags.SAPLINGS) || old.is(Blocks.CRIMSON_FUNGUS) || old.is(Blocks.WARPED_FUNGUS)
            || old.getBlock() instanceof CropBlock || old.is(Blocks.COCOA) || old.is(Blocks.PITCHER_CROP)
            || old.is(Blocks.SWEET_BERRY_BUSH) || old.is(Blocks.PUMPKIN_STEM) || old.is(Blocks.MELON_STEM);
    }

    private static void recordPlacement(ServerLevel level, BlockSnapshot change, boolean growth) {
        var current = change.getCurrentState();
        var now = resource(current);
        // Stripping logs and changing a block's properties must preserve both kinds of origin.
        if (now != Encounter.NONE && now == resource(change.getState())
                && sameResource(change.getState().getBlock(), current)) {
            if (isPlaced(level, change.getPos())) mark(level, change.getPos(), current.getBlock());
            return;
        }
        mark(level, change.getPos(), now != Encounter.NONE && !growth ? current.getBlock() : null);
    }

    private static boolean sameResource(Block old, BlockState current) {
        if (current.is(old)) return true;
        if (!current.is(BlockTags.LOGS)) return false;
        var stripped = AxeItem.getAxeStrippingState(old.defaultBlockState());
        return stripped != null && current.is(stripped.getBlock());
    }

    @SubscribeEvent
    public static void moved(PistonEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        // Before retraction the piston head still blocks the structure resolver. Follow
        // actual moving blocks after success, including branches attached to slime/honey.
        boolean extend = event.getPistonMoveType().isExtend;
        var facing = event.getDirection();
        var step = extend ? facing : facing.getOpposite();
        var seen = level.getData(TICK).moved;
        var queue = new ArrayDeque<BlockPos>();
        var clear = new HashSet<BlockPos>();
        var placed = new HashMap<BlockPos, Block>();
        queue.add(event.getPos().relative(facing, extend ? 2 : 1));
        int count = 0;
        while (!queue.isEmpty() && count < PistonStructureResolver.MAX_PUSH_DEPTH) {
            var to = queue.removeFirst();
            if (!level.hasChunkAt(to) || !level.getBlockState(to).is(Blocks.MOVING_PISTON)
                    || !(level.getBlockEntity(to) instanceof PistonMovingBlockEntity moving)
                    || moving.isSourcePiston() || moving.isExtending() != extend || moving.getDirection() != facing
                    || moving.getProgress(1) > 0 || !seen.add(moving)) continue;
            count++;
            var from = to.relative(step.getOpposite());
            if (isPlaced(level, from) && resource(moving.getMovedState()) != Encounter.NONE)
                placed.put(to, moving.getMovedState().getBlock());
            clear.add(from);
            clear.add(to);
            for (Direction side : Direction.values()) queue.add(to.relative(side));
        }
        // Snapshot every origin first, so mixed natural/placed trains can overlap.
        for (var pos : clear) mark(level, pos, null);
        placed.forEach((pos, block) -> mark(level, pos, block));
    }

    @SubscribeEvent
    public static void removed(BlockEvent.NeighborNotifyEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var state = event.getState();
        if (state.is(Blocks.MOVING_PISTON)) return;
        var pos = event.getPos();
        var chunk = loaded(level, pos);
        var positions = chunk == null ? null : chunk.getExistingDataOrNull(PLACED);
        var old = positions == null ? null : positions.get(index(pos));
        if (old == null) return;
        var tick = level.getData(TICK);
        if (resource(state) == Encounter.NONE) {
            // Player mining removes first. Level.destroyBlock drops first.
            if (tick.dropping.remove(pos)) mark(level, pos, null);
            else tick.removed.add(pos.immutable());
        } else if (tick.removed.contains(pos) || old != Blocks.MOVING_PISTON && !sameResource(old, state)) {
            mark(level, pos, null);
        } else if (old != state.getBlock()) {
            positions.put(index(pos), state.getBlock());
        }
    }

    @SubscribeEvent
    public static void endTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var tick = level.getExistingDataOrNull(TICK);
        if (tick == null) return;
        for (var pos : tick.removed) {
            var chunk = loaded(level, pos);
            if (chunk != null && !chunk.getBlockState(pos).is(Blocks.MOVING_PISTON)) mark(level, pos, null);
        }
        tick.removed.clear();
        tick.dropping.clear();
        tick.moved.clear();
        tick.rolled.clear();
    }

    @Nullable
    static ServerPlayer harvester(BlockDropsEvent event) {
        return !event.isCanceled() && event.getBreaker() instanceof ServerPlayer player
                && eligible(event.getLevel(), player) ? player : null;
    }

    private static boolean eligible(ServerLevel level, ServerPlayer player) {
        return !(player instanceof FakePlayer || player.isCreative() || player.isSpectator()
                || level.getDifficulty() == Difficulty.PEACEFUL
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING));
    }

    /** Right-click harvesting leaves an immature bush, so vanilla emits no BlockDropsEvent. */
    public static void pickedBush(ServerLevel level, BlockPos pos, BlockState original, Player player) {
        if (player instanceof ServerPlayer picker && eligible(level, picker)
                && original.is(Blocks.SWEET_BERRY_BUSH) && encounter(level, pos, original) == Encounter.CROP)
            tryEncounter(level, pos, picker, Encounter.CROP);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void harvested(BlockDropsEvent event) {
        if (event.isCanceled()) return;
        var level = event.getLevel();
        var pos = event.getPos();
        var state = event.getState();
        var kind = encounter(level, pos, state);
        if (kind == Encounter.NONE) {
            if (resource(state) == Encounter.NONE) return;
            var chunk = loaded(level, pos);
            if (chunk == null || !isPlaced(chunk, pos)) return;
            var current = chunk.getBlockState(pos);
            if (current.is(state.getBlock())) level.getData(TICK).dropping.add(pos.immutable());
            else if (!current.is(Blocks.MOVING_PISTON) && resource(current) == Encounter.NONE) mark(level, pos, null);
            return;
        }
        var player = harvester(event);
        if (player != null) tryEncounter(level, pos, player, kind);
    }

    // Triggered harvest mobs bypass the natural-spawn target hook. Check both ends
    // of the interaction and each prospective landing cell, including chain harvests.
    static boolean protectedHarvest(ServerLevel level, BlockPos pos, Player player) {
        return SpawnRefuge.protects(level, pos) || SpawnRefuge.protects(level, player.blockPosition());
    }

    private static void tryEncounter(ServerLevel level, BlockPos pos, ServerPlayer player, Encounter kind) {
        if (protectedHarvest(level, pos, player)) return;
        // Chain harvests receive one roll per player per tick, even if the first roll fails.
        // Crystal harvesting only alerts residents and must not consume that roll.
        if (kind.denominator > 0 && !level.getData(TICK).rolled.add(player)) return;
        // A shallow seam is resolved by noise and light, never a second independent roll.
        if (kind == Encounter.ORE && ShallowMining.mine(level, pos, player)) return;
        if (kind.denominator > 0 && level.random.nextInt(kind.denominator) != 0) return;
        disturb(level, pos, player, kind);
    }

    // A species shares its resource's single harvest roll. Do not reroll a blocked encounter.
    static void disturb(ServerLevel level, BlockPos pos, Player player, Encounter kind) {
        if (protectedHarvest(level, pos, player)) return;
        switch (kind) {
            case ORE -> {
                if (level.random.nextInt(4) == 0 && RockBeast.cave(level, pos) && RockBeast.alone(level, pos)) {
                    spawnNearby(level, pos, player, RockBeast.TYPE.get());
                } else {
                    Veinborer.disturb(level, pos, player);
                }
            }
            case TREE -> {
                if (level.dimension() == Level.OVERWORLD && level.getBiome(pos).is(BiomeTags.IS_FOREST)
                        && level.random.nextInt(3) == 0 && GnarledTreant.alone(level, pos)
                        && spawnNearby(level, pos, player, GnarledTreant.TYPE.get())) return;
                spawnNearby(level, pos, player, EntityType.HUSK);
            }
            case CROP -> {
                if (level.dimension() == Level.OVERWORLD) {
                    if (Grainweaver.alone(level, pos)) spawnNearby(level, pos, player, Grainweaver.TYPE.get());
                } else {
                    spawnNearby(level, pos, player, EntityType.SPIDER);
                }
            }
            case CRYSTAL -> {
                if (level.dimension() == Level.END) Chimeskate.disturbNearby(level, pos, player);
            }
            case NONE -> {}
        }
    }

    static boolean spawnNearby(ServerLevel level, BlockPos pos, Player player, EntityType<? extends Mob> type) {
        boolean beast = type == RockBeast.TYPE.get(), treant = type == GnarledTreant.TYPE.get();
        for (BlockPos at : BlockPos.withinManhattan(pos, 2, 1, 2)) {
            if (SpawnRefuge.protects(level, at) || !level.hasChunkAt(at)
                    || !level.getWorldBorder().isWithinBounds(at) || !level.isEmptyBlock(at)) continue;
            var floor = level.getBlockState(at.below());
            if (!floor.isFaceSturdy(level, at.below(), Direction.UP)
                    && !(type == Grainweaver.TYPE.get() && floor.is(Blocks.FARMLAND))) continue;
            if (beast && (!RockBeast.cave(level, at) || !floor.is(BlockTags.BASE_STONE_OVERWORLD)
                    || !RockBeast.alone(level, at))) continue;
            if (treant && (!floor.is(BlockTags.DIRT) || !GnarledTreant.alone(level, at))) continue;
            if (type == Grainweaver.TYPE.get() && !Grainweaver.alone(level, at)) continue;
            var box = type.getSpawnAABB(at.getX() + .5, at.getY(), at.getZ() + .5);
            if (!level.hasChunksAt((int)Math.floor(box.minX), (int)Math.floor(box.minZ),
                    (int)Math.floor(box.maxX), (int)Math.floor(box.maxZ))
                    || level.containsAnyLiquid(box) || !level.noCollision(box)
                    || !level.getEntities((net.minecraft.world.entity.Entity) null, box,
                        e -> e.isAlive() && e.isPickable()).isEmpty()) continue;
            Mob mob = type.create(level, null, at, MobSpawnType.TRIGGERED, false, false);
            if (mob == null || mob.isSpawnCancelled()) return false;
            if (!level.noCollision(mob) || !level.isUnobstructed(mob)) continue;
            if (type == EntityType.HUSK || type == EntityType.SPIDER) {
                mob.setCustomName(Component.translatable("encounter." + MOD_ID + "."
                        + (type == EntityType.HUSK ? "husk" : "spider")));
            }
            mob.setTarget(player);
            return level.tryAddFreshEntityWithPassengers(mob);
        }
        return false;
    }
}
