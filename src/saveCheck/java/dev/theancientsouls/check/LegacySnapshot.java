package dev.theancientsouls.check;

import java.util.List;
import java.util.zip.CRC32;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

import static dev.theancientsouls.check.SaveCheck.*;

/** Loaded by the pure NeoForge seed run. Keep all gameplay-mod types out of this class. */
final class LegacySnapshot {
    private static final String KEY = "tas_save_check:legacy";
    static final List<ChunkPos> CHUNKS = ChunkPos.rangeClosed(
            new ChunkPos(BASE.offset(-5, 0, -5)), new ChunkPos(BASE.offset(5, 0, 5))).toList();

    static void record(ServerPlayer p, ChestBlockEntity chest, Skeleton skeleton, Villager trader) {
        var world = p.serverLevel();
        var inv = p.getInventory();
        inv.selected = 0;
        inv.setItem(0, sword(p));
        var tag = new CompoundTag();
        tag.putUUID("Skeleton", skeleton.getUUID());
        tag.putUUID("Trader", trader.getUUID());
        tag.put("Trade", offer(world, trader));
        tag.put("Terrain", terrain(world));
        chest.getPersistentData().put(KEY, tag);
        chest.setChanged();
        System.out.println("TAS_CHECK_OLD_WORLD seed=" + world.getSeed() + " house=" + BASE
                + " chest=" + chest.getBlockPos() + " slots=0:River_Iron/83/sharpness3,6:elytra,19:copper_ingot*43"
                + " selected=0 held=River_Iron/83/sharpness3 bow=" + skeleton.getUUID()
                + " trader=" + trader.getUUID() + " terrain=" + tag.get("Terrain"));
    }

    static void verify(ServerLevel world, ChestBlockEntity chest, Skeleton skeleton, Villager trader, String stage) {
        var tag = chest.getPersistentData().getCompound(KEY);
        expect(tag.hasUUID("Skeleton") && tag.getUUID("Skeleton").equals(skeleton.getUUID())
                && tag.hasUUID("Trader") && tag.getUUID("Trader").equals(trader.getUUID()), "missing seed snapshot or replaced legacy mob");
        expect(offer(world, trader).equals(tag.get("Trade")), "legacy transaction data changed");
        var current = terrain(world);
        expect(current.equals(tag.get("Terrain")), "legacy terrain changed expected=" + tag.get("Terrain") + " actual=" + current);
        System.out.println("TAS_CHECK_OLD_TERRAIN_OK stage=" + stage + " seed=" + world.getSeed()
                + " scanned=" + CHUNKS.size() + " unexpectedModBlocks=0 modStarts=0 terrain=" + current);
    }

    private static Tag offer(ServerLevel world, Villager trader) {
        var ops = world.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        return MerchantOffer.CODEC.encodeStart(ops, trader.getOffers().getFirst()).getOrThrow();
    }

    private static CompoundTag terrain(ServerLevel world) {
        var terrain = new CompoundTag();
        var structures = world.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (var pos : CHUNKS) {
            LevelChunk chunk = world.getChunkSource().getChunkNow(pos.x, pos.z);
            expect(chunk != null, "fixture chunk not loaded " + pos);
            for (var entry : chunk.getAllStarts().entrySet()) {
                var key = structures.getKey(entry.getKey());
                expect(!entry.getValue().isValid() || key == null || !key.getNamespace().equals("the_ancient_souls"),
                        "new structure start in old chunk " + pos + " " + key);
            }
            // Only fingerprint stable rock and ore positions. Fluids, crops and leaves can tick between saves.
            // Resolve identifiers by registry name because numeric IDs can change on installation.
            var crc = new CRC32();
            int ores = 0;
            for (int i = 0; i < chunk.getSections().length; i++) {
                var section = chunk.getSection(i);
                if (section.hasOnlyAir()) continue;
                int bottom = chunk.getSectionYFromSectionIndex(i) * 16;
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    var state = section.getBlockState(x, y, z);
                    var id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
                    if (id.getNamespace().equals("the_ancient_souls")) {
                        var at = pos.getBlockAt(x, bottom + y, z);
                        expect(at.equals(BASE.north(2)), "unexpected block in old chunk " + id + " " + at);
                    }
                    boolean ore = id.getPath().endsWith("_ore");
                    if (ore) ores++;
                    if (ore || state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE)) {
                        crc.update(i);
                        crc.update(y);
                        crc.update((z << 4) | x);
                        if (ore) crc.update(id.getPath().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        else crc.update(state.is(Blocks.STONE) ? 1 : 2);
                    }
                }
            }
            terrain.putLong(pos.x + "," + pos.z + "/crc", crc.getValue());
            terrain.putInt(pos.x + "," + pos.z + "/ores", ores);
        }
        return terrain;
    }
}
