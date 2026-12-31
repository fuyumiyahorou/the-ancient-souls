package dev.theancientsouls.expedition.deposits;

import com.mojang.serialization.Codec;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.expedition.WorldPressure;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DropExperienceBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only the decorating chunk owns the record. No global vein index, block entities or section scans. */
@EventBusSubscriber(modid=MOD_ID)
public final class DormantVeins {
    public interface Mineral {
        ResourceKey<Level> dimension();
        int stage();
        int minY();
        int maxY();
        boolean habitat(Holder<Biome> biome);
        boolean accepts(BlockState host);
        DeferredBlock<DropExperienceBlock> ore();
        DeferredItem<Item> product();
    }

    private static final DeferredRegister<AttachmentType<?>> DATA =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, MOD_ID);
    static final Supplier<AttachmentType<int[]>> SITES = DATA.register("dormant_veins",
            () -> AttachmentType.builder(() -> new int[0])
                    .serialize(Codec.INT_STREAM.xmap(IntStream::toArray, Arrays::stream)).build());
    private static final Map<Mineral,DeferredBlock<Block>> ROCKS = new LinkedHashMap<>();
    // Server thread only. Each loaded chunk waits in just its earliest unlock bucket.
    private static final Map<ServerLevel,Pending> QUEUES = new WeakHashMap<>();
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private DormantVeins() {}

    static void register(DeferredRegister.Blocks blocks,IEventBus bus) {
        DATA.register(bus);
        // Highest stage first for resonance at overlapping depths.
        for (var seam : ExpeditionDeposits.Seam.values()) {
            var host = switch (seam) {
                case ASTRAL -> Blocks.END_STONE;
                case SKYHEART -> Blocks.STONE;
                case ANCIENT -> Blocks.DEEPSLATE;
                case INFERNO -> Blocks.NETHERRACK;
            };
            register(blocks,seam,host);
        }
        for (var seam : ExpeditionOres.Seam.values()) {
            var host = switch (seam) {
                case RIME -> Blocks.STONE;
                case PYRE -> Blocks.NETHERRACK;
                case CHIME -> Blocks.END_STONE;
            };
            register(blocks,seam,host);
        }
    }

    private static void register(DeferredRegister.Blocks blocks,Mineral mineral,Block host) {
        // No item, XP or ore tags. Even silk touch, explosions and other loot paths use the host table.
        ROCKS.put(mineral,blocks.register("dormant_"+mineral.ore().getId().getPath(),
                () -> new Block(BlockBehaviour.Properties.ofFullCopy(host)
                        .lootFrom(() -> host).pushReaction(PushReaction.BLOCK))));
    }

    static Iterable<Mineral> minerals() { return ROCKS.keySet(); }

    static BlockState state(Mineral mineral,int stage) {
        return stage >= mineral.stage() ? mineral.ore().get().defaultBlockState()
                : ROCKS.get(mineral).get().defaultBlockState();
    }

    public static boolean place(WorldGenRegion region,ChunkAccess chunk,BlockPos pos,Mineral mineral,int stage) {
        if (!region.setBlock(pos,state(mineral,stage),FLAGS)) return false;
        if (stage < mineral.stage()) remember(chunk,pos);
        return true;
    }

    static void remember(ChunkAccess chunk,BlockPos pos) {
        var sites = chunk.getData(SITES.get());
        var next = Arrays.copyOf(sites,sites.length+1);
        next[sites.length] = (pos.getY()<<8) | ((pos.getZ()&15)<<4) | (pos.getX()&15);
        chunk.setData(SITES.get(),next);
    }

    private static BlockPos local(ChunkPos chunk,int key) {
        return chunk.getBlockAt(key&15,key>>8,(key>>4)&15);
    }

    private static Mineral dormant(BlockState state) {
        for (var entry : ROCKS.entrySet()) if (state.is(entry.getValue().get())) return entry.getKey();
        return null;
    }

    @SubscribeEvent
    public static void loaded(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk
                && chunk.hasData(SITES.get())) QUEUES.computeIfAbsent(level,k -> new Pending()).enqueue(chunk);
    }

    @SubscribeEvent
    public static void unloaded(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var pending = QUEUES.get(level);
        if (pending != null) pending.remove(event.getChunk().getPos());
    }

    @SubscribeEvent
    public static void closed(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) QUEUES.remove(level);
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getServer().getPlayerCount() == 0) return;
        var pending = QUEUES.get(level);
        if (pending != null) pending.drain(level,WorldPressure.generationStage(level));
    }

    static final class Pending {
        private final TreeMap<Integer,LongLinkedOpenHashSet> buckets = new TreeMap<>();

        // Load may precede FULL. Only inspect the supplied chunk, never request another one.
        void enqueue(LevelChunk chunk) {
            var sites = chunk.getExistingDataOrNull(SITES.get());
            if (sites == null) return;
            int earliest = Integer.MAX_VALUE;
            for (int key : sites) {
                var mineral = dormant(chunk.getBlockState(local(chunk.getPos(),key)));
                if (mineral != null) earliest = Math.min(earliest,mineral.stage());
            }
            if (earliest == Integer.MAX_VALUE) chunk.removeData(SITES.get());
            else buckets.computeIfAbsent(earliest,k -> new LongLinkedOpenHashSet()).add(chunk.getPos().toLong());
        }

        void remove(ChunkPos pos) {
            for (var queue : buckets.values()) queue.remove(pos.toLong());
        }

        void drain(ServerLevel level,int stage) {
            if (buckets.isEmpty() || buckets.firstKey() > stage) return;
            var queue = buckets.firstEntry().getValue();
            int count = Math.min(16,queue.size());
            for (int i=0;i<count;i++) {
                long key = queue.removeFirstLong();
                var chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key),ChunkPos.getZ(key));
                if (chunk == null || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)) {
                    queue.add(key);
                    continue;
                }
                reveal(level,chunk,stage);
                enqueue(chunk);
            }
            if (queue.isEmpty()) buckets.pollFirstEntry();
        }
    }

    private static void reveal(ServerLevel level,LevelChunk chunk,int stage) {
        var sites = chunk.getExistingDataOrNull(SITES.get());
        if (sites == null) return;
        var kept = new int[sites.length];
        int size = 0;
        for (int key : sites) {
            var pos = local(chunk.getPos(),key);
            var mineral = dormant(chunk.getBlockState(pos));
            // A mined or exploded slot stays spent, even if someone rebuilt the wall from native stone.
            if (mineral == null || mineral.dimension() != level.dimension()) continue;
            if (stage < mineral.stage() || !level.setBlock(pos,state(mineral,stage),FLAGS)) kept[size++] = key;
        }
        if (size == 0) chunk.removeData(SITES.get());
        else if (size < sites.length) chunk.setData(SITES.get(),Arrays.copyOf(kept,size));
    }
}
