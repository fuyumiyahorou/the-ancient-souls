package dev.theancientsouls;

import dev.theancientsouls.exploration.ResourceMaps;
import dev.theancientsouls.exploration.ResourceMaps.Ore;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class ExplorerMapTests {
    // The GameTest world is flat. Feed a fixed biome patch to the normal survey and
    // keep the actual server registries, biome modifiers, map storage and codecs.
    private static ResourceMaps.Survey patch(GameTestHelper test, BlockPos target, ResourceKey<Biome> terrain) {
        var level = test.getLevel();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        var plain = biomes.getHolderOrThrow(Biomes.PLAINS);
        var patch = biomes.getHolderOrThrow(terrain);
        return new ResourceMaps.Survey(level, level.getBiomeManager().withDifferentSource((x, y, z) ->
                Math.abs(QuartPos.toBlock(x) - target.getX()) < 64 && Math.abs(QuartPos.toBlock(z) - target.getZ()) < 64
                        ? patch : plain));
    }

    @GameTest(template = "empty")
    public static void frostSurveyReload(GameTestHelper test) {
        var level = test.getLevel();
        var target = new BlockPos(-568, 80, -568);
        var chart = patch(test, target, Biomes.FROZEN_PEAKS).chart(target.east(128), Ore.FROST);
        test.assertTrue(chart.is(Items.FILLED_MAP), "missing frost map");
        var access = level.registryAccess();
        var copy = ItemStack.parse(access, chart.save(access)).orElseThrow();
        test.assertTrue(ItemStack.isSameItemSameComponents(chart, copy)
                && Component.translatable("filled_map.the_ancient_souls.frost_iron_ore").equals(copy.get(DataComponents.ITEM_NAME))
                && copy.get(DataComponents.LORE).lines().size() == 2, "survey legend lost on save");
        var marker = copy.get(DataComponents.MAP_DECORATIONS).decorations().get("the_ancient_souls:frost_iron_ore");
        test.assertTrue(marker != null && marker.x() == target.getX() && marker.z() == target.getZ()
                && marker.type().equals(MapDecorationTypes.LIGHT_BLUE_BANNER), "wrong terrain marker");
        var data = MapItem.getSavedData(copy, level);
        var restored = MapItemSavedData.load(data.save(new CompoundTag(), access), access);
        test.assertTrue(restored.dimension == Level.OVERWORLD && restored.scale == 2
                && Arrays.equals(restored.colors, data.colors) && !Arrays.equals(restored.colors, new byte[16384]),
                "blank survey after reload");
        var viewer = test.makeMockPlayer(GameType.SURVIVAL);
        viewer.getInventory().setItem(0, copy);
        restored.tickCarriedBy(viewer, copy);
        boolean visible = false;
        for (var icon : restored.getDecorations())
            if (icon.type().equals(MapDecorationTypes.LIGHT_BLUE_BANNER)) visible = true;
        test.assertTrue(visible, "off-map flag at a negative map seam");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void regionalOreFilters(GameTestHelper test) {
        var center = new BlockPos(440, 80, 440);
        var start = center.west(128);
        var badlands = patch(test, center, Biomes.BADLANDS);
        var peaks = patch(test, center, Biomes.STONY_PEAKS);
        test.assertTrue(badlands.chart(start, Ore.IRON, Ore.FROST).isEmpty()
                && peaks.chart(start, Ore.FROST, Ore.COPPER).isEmpty(), "false ore hint");
        var copper = badlands.chart(start, Ore.values());
        var iron = peaks.chart(start, Ore.values());
        test.assertTrue(copper.is(Items.FILLED_MAP) && iron.is(Items.FILLED_MAP)
                && !copper.get(DataComponents.MAP_ID).equals(iron.get(DataComponents.MAP_ID))
                && copper.get(DataComponents.MAP_DECORATIONS).decorations().get("the_ancient_souls:canyon_copper")
                    .type().equals(MapDecorationTypes.ORANGE_BANNER)
                && iron.get(DataComponents.MAP_DECORATIONS).decorations().get("the_ancient_souls:highland_iron")
                    .type().equals(MapDecorationTypes.GRAY_BANNER), "mismatched ore surveys");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void boundedSurvey(GameTestHelper test) {
        var level = test.getLevel();
        var plain = level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        var samples = new AtomicInteger();
        var survey = new ResourceMaps.Survey(level, level.getBiomeManager().withDifferentSource((x, y, z) -> {
            samples.incrementAndGet();
            return plain;
        }));
        var result = survey.chart(BlockPos.ZERO, Ore.values());
        test.assertTrue(result.isEmpty() && samples.get() > 0 && samples.get() <= 196,
                "empty terrain produced map or excessive queries");
        var nether = level.getServer().getLevel(Level.NETHER);
        test.assertTrue(ResourceMaps.chart(nether, BlockPos.ZERO, Ore.values()).isEmpty(), "cross-dimensional survey");
        var remote = new BlockPos(400008, 80, -399992);
        var chunks = level.getChunkSource();
        ResourceMaps.chart(level, remote, Ore.values());
        test.assertTrue(chunks.getChunkNow(25000, -25000) == null && chunks.getChunkNow(24992, -25000) == null,
                "survey forced distant chunks");
        test.succeed();
    }
}
