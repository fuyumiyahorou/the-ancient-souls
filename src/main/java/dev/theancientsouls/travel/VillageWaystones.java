package dev.theancientsouls.travel;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A single placement attempt belongs to the newly generated village start, not a world-wide index. */
@EventBusSubscriber(modid = MOD_ID)
public final class VillageWaystones {
    static final AttachmentType<CompoundTag> POST = AttachmentType.builder(() -> new CompoundTag())
            .serialize(CompoundTag.CODEC).build();
    private static final String PENDING = "Center", STONE = "Stone";
    private static final Map<ServerLevel, LinkedHashSet<ChunkPos>> QUEUES = new WeakHashMap<>();

    private VillageWaystones() {}

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,
                ResourceLocation.fromNamespaceAndPath(MOD_ID, "village_waystone"), () -> POST);
    }

    // ChunkEvent.Load can run before FULL. Only touch the supplied chunk's attachment here.
    static boolean discover(LevelChunk chunk, boolean newlyGenerated, BlockPos center) {
        if (!newlyGenerated || chunk.hasData(POST)) return false;
        var job = new CompoundTag();
        job.putLong(PENDING, center.asLong());
        chunk.setData(POST, job);
        return true;
    }

    static void enqueue(ServerLevel level, LevelChunk chunk) {
        var job = chunk.getExistingDataOrNull(POST);
        if (job != null && job.contains(PENDING, Tag.TAG_LONG))
            QUEUES.computeIfAbsent(level, key -> new LinkedHashSet<>()).add(chunk.getPos());
    }

    @SubscribeEvent
    public static void unload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        var queue = QUEUES.get(level);
        if (queue != null) queue.remove(event.getChunk().getPos());
        // The pending center stays in the chunk save. Only its next natural load can requeue it.
    }

    @SubscribeEvent
    public static void close(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) QUEUES.remove(level);
    }

    static void drain(ServerLevel level) {
        var queue = QUEUES.get(level);
        if (queue == null) return;
        int budget = Math.min(4, queue.size());
        for (int i = 0; i < budget; i++) {
            var pos = queue.removeFirst();
            var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) queue.add(pos);
            else if (!populate(level, chunk)) enqueue(level, chunk); // Only an unfinished job retains its center.
        }
        if (queue.isEmpty()) QUEUES.remove(level);
    }

    static boolean populate(ServerLevel level, LevelChunk chunk) {
        var job = chunk.getExistingDataOrNull(POST);
        if (job == null || !job.contains(PENDING, Tag.TAG_LONG) || chunk.getLevel() != level
                || !chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                || level.getChunkSource().getChunkNow(chunk.getPos().x, chunk.getPos().z) != chunk) return false;
        var site = VillagePlot.find(level, chunk, BlockPos.of(job.getLong(PENDING)));
        // Even an unsuitable plot is final. Clearing a building or mining the post must never respawn it.
        var result = new CompoundTag();
        if (site != null && VillagePost.place(level, chunk, site)) result.putLong(STONE, site.stone().asLong());
        chunk.setData(POST, result);
        return result.contains(STONE);
    }

    /** Read back an existing village post in this loaded server chunk without searching for blocks. */
    @Nullable
    public static BlockPos locate(@Nullable LevelChunk chunk) {
        if (chunk == null) return null;
        var record = chunk.getExistingDataOrNull(POST);
        if (record == null || !record.contains(STONE, Tag.TAG_LONG)) return null;
        var pos = BlockPos.of(record.getLong(STONE));
        return chunk.getPos().equals(new ChunkPos(pos)) && chunk.getBlockState(pos).is(Travel.WAYSTONE.get())
                ? pos : null;
    }
}
