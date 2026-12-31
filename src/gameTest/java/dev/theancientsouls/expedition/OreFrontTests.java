package dev.theancientsouls.expedition;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.expedition.ExpeditionOres.Seam.*;

import dev.theancientsouls.ecology.Ecology;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.expedition.ExpeditionOres.Seam;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class OreFrontTests {
    @GameTest(template = "empty", batch = "ore_front")
    public static void stagesAndHabitats(GameTestHelper t) {
        var access = t.getLevel().registryAccess();
        var feature = access.registryOrThrow(Registries.PLACED_FEATURE)
                .get(ResourceLocation.fromNamespaceAndPath(MOD_ID, "expedition_ore"));
        t.assertTrue(feature != null, "placed ore feature missing");
        for (int stage = 0; stage <= 3; stage++) {
            t.assertTrue(ExpeditionOres.active(Level.OVERWORLD, stage) == (stage >= 1 ? RIME : null)
                    && ExpeditionOres.active(Level.NETHER, stage) == (stage >= 2 ? PYRE : null)
                    && ExpeditionOres.active(Level.END, stage) == (stage >= 3 ? CHIME : null), "stage " + stage);
        }
        var biomes = access.registryOrThrow(Registries.BIOME);
        for (var key : List.of(Biomes.FROZEN_PEAKS, Biomes.GROVE, Biomes.BASALT_DELTAS, Biomes.NETHER_WASTES,
                Biomes.END_HIGHLANDS, Biomes.END_MIDLANDS, Biomes.PLAINS, Biomes.THE_END, Biomes.SOUL_SAND_VALLEY)) {
            var biome = biomes.getHolderOrThrow(key);
            var allowed = key == Biomes.FROZEN_PEAKS || key == Biomes.GROVE ? RIME
                    : key == Biomes.BASALT_DELTAS || key == Biomes.NETHER_WASTES ? PYRE
                    : key == Biomes.END_HIGHLANDS || key == Biomes.END_MIDLANDS ? CHIME : null;
            for (var seam : Seam.values()) t.assertTrue(seam.habitat(biome) == (allowed == seam), "wrong habitat " + key);
            int step = GenerationStep.Decoration.TOP_LAYER_MODIFICATION.ordinal();
            var lists = biome.value().getGenerationSettings().features();
            boolean installed = step < lists.size() && lists.get(step).stream().anyMatch(h -> h.value() == feature);
            t.assertTrue(installed == (allowed != null), "wrong ore modifier " + key);
        }
        t.succeed();
    }

    @GameTest(template = "empty", batch = "ore_front")
    public static void neverBackfillOrCrossBorders(GameTestHelper t) {
        var chunk = new ChunkPos(-1, -2);
        var origin = chunk.getBlockAt(0, 0, 0);
        t.assertTrue(ExpeditionOres.fresh(chunk, origin, ChunkStatus.CARVERS, false)
                && !ExpeditionOres.fresh(chunk, origin, ChunkStatus.FEATURES, false)
                && !ExpeditionOres.fresh(chunk, origin, ChunkStatus.FULL, false)
                && !ExpeditionOres.fresh(chunk, origin, ChunkStatus.CARVERS, true)
                && !ExpeditionOres.fresh(chunk, origin.west(), ChunkStatus.CARVERS, false), "invalid generation phase");
        var level = t.getLevel();
        var feature = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .get(ResourceLocation.fromNamespaceAndPath(MOD_ID, "expedition_ore"));
        t.assertTrue(feature != null && feature.feature() instanceof ExpeditionOres
                && !feature.place(level, level.getChunkSource().getGenerator(), RandomSource.create(77113),
                t.absolutePos(BlockPos.ZERO)), "live world accepted ore retrogen");
        for (var seam : Seam.values()) {
            var host = (seam == RIME ? Blocks.STONE : seam == PYRE ? Blocks.NETHERRACK : Blocks.END_STONE).defaultBlockState();
            var inside = chunk.getBlockAt(1, seam.minY(), 1);
            t.assertTrue(seam.accepts(chunk, inside, host) && seam.accepts(chunk, inside.atY(seam.maxY()), host)
                    && !seam.accepts(chunk, inside.below(), host)
                    && !seam.accepts(chunk, inside.atY(seam.maxY() + 1), host)
                    && !seam.accepts(chunk, inside.west(), host) && !seam.accepts(chunk, inside.north(2), host)
                    && !seam.accepts(chunk, inside.east(16), host), "height or border " + seam);
            for (var block : List.of(Blocks.DIAMOND_ORE, Blocks.AIR, Blocks.LAVA, Blocks.CHEST, Blocks.BEDROCK))
                t.assertTrue(!seam.accepts(chunk, inside, block.defaultBlockState()), "unsafe host " + block);
            int count = 0;
            for (int x = -256; x < 256; x++) {
                t.assertTrue(!CHIME.candidate(77113, x % 20, 12), "spawn island eligible");
                if (!seam.candidate(77113, x, 87)) continue;
                count++;
                var column = new ChunkPos(x, 87);
                for (int n = 0; n < 4; n++) {
                    var start = seam.center(77113, x, 87, n);
                    t.assertTrue(seam.accepts(column, start, host), "center out of range");
                    for (var dir : Direction.Plane.HORIZONTAL)
                        t.assertTrue(seam.accepts(column, start.relative(dir), host), "satellite crossed edge");
                }
            }
            t.assertTrue(count > 110 && count < 220, "seeded candidate count " + count);
        }
        t.succeed();
    }

    @GameTest(template = "empty", batch = "ore_front")
    public static void toolsAndGemDrops(GameTestHelper t) {
        var level = t.getLevel();
        var pos = t.absolutePos(new BlockPos(1, 1, 1));
        var enchants = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var pick = Equipment.create("pickaxe", "iron");
        var silk = pick.copy();
        silk.enchant(enchants.getHolderOrThrow(Enchantments.SILK_TOUCH), 1);
        var fortune = pick.copy();
        fortune.enchant(enchants.getHolderOrThrow(Enchantments.FORTUNE), 3);
        for (var seam : Seam.values()) {
            var state = seam.ore.get().defaultBlockState();
            var gem = switch (seam) {
                case RIME -> ExpeditionOres.RIME_GEM.get();
                case PYRE -> ExpeditionOres.PYRE_GEM.get();
                case CHIME -> ExpeditionOres.CHIME_GEM.get();
            };
            t.assertTrue(state.requiresCorrectToolForDrops() && Ecology.isOre(state) && pick.isCorrectToolForDrops(state)
                    && !Equipment.create("pickaxe", "stone").isCorrectToolForDrops(state)
                    && !new ItemStack(Items.IRON_PICKAXE).isCorrectToolForDrops(state), "tool tier or origin " + seam);
            var ordinary = Block.getDrops(state, level, pos, null, null, pick);
            var intact = Block.getDrops(state, level, pos, null, null, silk);
            t.assertTrue(ordinary.size() == 1 && ordinary.getFirst().is(gem) && ordinary.getFirst().getCount() == 1
                    && intact.size() == 1 && intact.getFirst().is(seam.ore.asItem())
                    && intact.getFirst().getCount() == 1, "gem or silk " + seam);
            boolean bonus = false;
            for (int i = 0; i < 48; i++) {
                var drops = Block.getDrops(state, level, pos, null, null, fortune);
                t.assertTrue(drops.size() == 1 && drops.getFirst().is(gem)
                        && drops.getFirst().getCount() >= 1 && drops.getFirst().getCount() <= 4, "fortune " + seam);
                bonus |= drops.getFirst().getCount() > 1;
            }
            t.assertTrue(bonus, "fortune never increased loot " + seam);
        }
        t.succeed();
    }
}
