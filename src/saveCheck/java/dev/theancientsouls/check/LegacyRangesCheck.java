package dev.theancientsouls.check;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.world.GreatRangesGenerator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.LevelStem;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Launch the archived 0.29.1 jar first. Do not reference any mod class introduced after it. */
final class LegacyRangesCheck {
    private static final String KEY = "tas_save_check:legacy_ranges";
    private record Region(ResourceKey<Level> dimension, ResourceKey<LevelStem> stem, String variant) {}
    private static final List<Region> REGIONS = List.of(
            new Region(Level.OVERWORLD, LevelStem.OVERWORLD, "frostwood"),
            new Region(Level.NETHER, LevelStem.NETHER, "ember_crags"),
            new Region(Level.END, LevelStem.END, "luminous_heights"));
    private static CompletableFuture<Void> task;
    private static int index;

    @EventBusSubscriber(modid = "tas_save_check", value = Dist.CLIENT)
    public static final class Probe {
        private static volatile LevelChunk generated;
        private static volatile ChunkPos request;

        @SubscribeEvent
        public static void load(ChunkEvent.Load event) {
            if (request != null && event.isNewChunk() && event.getChunk() instanceof LevelChunk chunk
                    && chunk.getLevel() instanceof ServerLevel && chunk.getPos().equals(request)) generated = chunk;
        }
    }

    static boolean tick(Minecraft mc, boolean reopen) {
        if (task != null) {
            if (!task.isDone()) return false;
            task.join();
            if (++index == REGIONS.size()) return true;
            task = null;
        }
        if (mc.screen != null || mc.player.tickCount < 10) return false;
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        task = server.submit(() -> inspect(server.getPlayerList().getPlayer(id), reopen));
        return false;
    }

    private static void inspect(ServerPlayer player, boolean reopen) {
        var region = REGIONS.get(index);
        var server = player.serverLevel().getServer();
        expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()), "foreign save");
        var level = server.getLevel(region.dimension);
        expect(level != null && level.getSeed() == Long.getLong("tas.seedNumber", 77113L), "wrong seed");
        var generator = level.getChunkSource().getGenerator();
        var source = generator.getBiomeSource();
        expect((index == 0) == (generator instanceof GreatRangesGenerator), "wrong mountain generator");
        expect(index == 2 ? source instanceof TheEndBiomeSource : source instanceof MultiNoiseBiomeSource,
                "saved biome source replaced " + region.dimension);
        if (index == 0) inventory(player, reopen);

        var pos = new ChunkPos(42, -38);
        var chunk = level.getChunk(pos.x, pos.z);
        var at = pos.getBlockAt(5, 105, 7);
        long marker = 49000L + index;
        var data = player.getPersistentData();
        String biome = chunk.getNoiseBiome(at.getX() >> 2, 16, at.getZ() >> 2)
                .unwrapKey().orElseThrow().location().toString();
        if (!reopen) {
            level.setBlockAndUpdate(at, Blocks.LODESTONE.defaultBlockState());
            level.setBlockAndUpdate(at.east(), Blocks.BLACK_GLAZED_TERRACOTTA.defaultBlockState());
            chunk.setInhabitedTime(marker);
            chunk.setUnsaved(true);
            data.putString(KEY + index, biome);
        }
        expect(chunk.getInhabitedTime() >= marker && chunk.getBlockState(at).is(Blocks.LODESTONE)
                && chunk.getBlockState(at.east()).is(Blocks.BLACK_GLAZED_TERRACOTTA)
                && data.getString(KEY + index).equals(biome), "old sentinel changed " + region.dimension);
        System.out.println("TAS_LEGACY_OLD reopen=" + reopen + " dim=" + region.dimension.location()
                + " source=" + source.getClass().getSimpleName() + " sentinel=" + at.toShortString()
                + " inhabited=" + chunk.getInhabitedTime() + " biome=" + biome);
        if (reopen) freshChunk(level, region);
    }

    private static void inventory(ServerPlayer player, boolean reopen) {
        var data = player.getPersistentData();
        var sharp = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SHARPNESS);
        if (!reopen) {
            expect(player.getInventory().isEmpty() && !data.contains(KEY), "expected fresh profile");
            var sword = Equipment.create("sword", "iron");
            var parts = Equipment.parts(sword);
            expect(parts.size() == 3, "legacy sword construction");
            parts.getFirst().setDamageValue(7);
            sword = Equipment.withParts(sword, parts);
            sword.set(DataComponents.CUSTOM_NAME, Component.literal("Seven nicks"));
            var banned = new ItemStack(Items.IRON_SWORD);
            banned.setDamageValue(47);
            banned.set(DataComponents.CUSTOM_NAME, Component.literal("Old iron"));
            banned.enchant(sharp, 4);
            player.getInventory().setItem(4, sword);
            player.getInventory().setItem(7, banned);
            data.put(KEY, sword.save(player.registryAccess()));
            data.put(KEY + "_iron", banned.save(player.registryAccess()));
            Accessories.replace(player, Accessories.encode(player, List.of(ItemStack.EMPTY, ItemStack.EMPTY,
                    ItemStack.EMPTY, Accessories.MINER_RING.toStack(), Accessories.GUARD_RING.toStack())));
            PlayerState.setSkill(player, "attack", 7);
            PlayerState.setSouls(player, 137);
        }
        var sword = player.getInventory().getItem(4);
        var banned = player.getInventory().getItem(7);
        var parts = Equipment.parts(sword);
        expect(parts.size() == 3 && parts.getFirst().getDamageValue() == 7 && !Equipment.broken(sword)
                && sword.save(player.registryAccess()).equals(data.get(KEY)), "legacy sword components changed");
        expect(banned.is(Items.IRON_SWORD) && banned.save(player.registryAccess()).equals(data.get(KEY + "_iron"))
                && banned.getEnchantmentLevel(sharp) == 0 && banned.getAttributeModifiers().modifiers().isEmpty(),
                "disabled legacy weapon changed or active");
        expect(Accessories.equipped(player, 3).is(Accessories.MINER_RING.get())
                && Accessories.equipped(player, 4).is(Accessories.GUARD_RING.get())
                && PlayerState.skill(player, "attack") == 7 && PlayerState.souls(player) == 137, "growth or rings changed");
        System.out.println("TAS_LEGACY_ITEMS reopen=" + reopen
                + " parts=3 wear=7 oldIronLocked=true rings=2 attack=7 souls=137");
    }

    private static void freshChunk(ServerLevel level, Region region) {
        var preset = level.registryAccess().registryOrThrow(Registries.WORLD_PRESET).get(GreatRangesGenerator.ID);
        var modern = preset.createWorldDimensions().get(region.stem).orElseThrow().generator().getBiomeSource();
        var saved = level.getChunkSource().getGenerator().getBiomeSource();
        var sampler = level.getChunkSource().randomState().sampler();
        ResourceKey<Biome> variant = ResourceKey.create(Registries.BIOME,
                ResourceLocation.fromNamespaceAndPath("the_ancient_souls", region.variant));
        // Probe the noise sampler only. Generate a single witness where old/new presets disagree.
        for (int radius = 80; radius <= 1024; radius += 8) {
            for (int d = -radius; d < radius; d += 8) {
                for (int side = 0; side < 4; side++) {
                    int x = switch (side) { case 0 -> d; case 1 -> radius; case 2 -> -d; default -> -radius; };
                    int z = switch (side) { case 0 -> -radius; case 1 -> d; case 2 -> radius; default -> -d; };
                    int qx = 4 * x + 2, qz = 4 * z + 2;
                    if (!modern.getNoiseBiome(qx, 16, qz, sampler).is(variant)) continue;
                    var expected = saved.getNoiseBiome(qx, 16, qz, sampler).unwrapKey().orElseThrow();
                    expect(!expected.equals(variant), "old source unexpectedly includes variant");
                    Probe.request = new ChunkPos(x, z);
                    try {
                        var chunk = level.getChunk(x, z);
                        expect(Probe.generated == chunk && chunk.getNoiseBiome(qx, 16, qz).is(expected),
                                "new chunk did not follow saved source " + region.variant);
                        System.out.println("TAS_LEGACY_NEW chunk=" + chunk.getPos() + " generated=true saved="
                                + expected.location() + " freshPreset=" + region.variant);
                    } finally {
                        Probe.request = null;
                        Probe.generated = null;
                    }
                    return;
                }
            }
        }
        throw new IllegalStateException("No preset difference for " + region.variant);
    }
}
