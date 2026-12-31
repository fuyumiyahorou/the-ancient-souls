package dev.theancientsouls.exploration;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.exploration.ResourceMaps.Ore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SurveyOfferTests {
    @GameTest(template = "empty")
    public static void staleSurveyOfferAndVanillaMap(GameTestHelper test) {
        var level = test.getLevel();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        var peaks = biomes.getHolderOrThrow(Biomes.FROZEN_PEAKS);
        var plains = biomes.getHolderOrThrow(Biomes.PLAINS);
        var good = new ResourceMaps.Survey(level, level.getBiomeManager().withDifferentSource((x,y,z) -> peaks));
        var stale = new ResourceMaps.Survey(level, level.getBiomeManager().withDifferentSource((x,y,z) -> plains));
        var origin = new BlockPos(-480008, 80, 480008);
        var chart = good.chart(origin, Ore.FROST);
        var registry = level.registryAccess();
        var copy = ItemStack.parse(registry, chart.save(registry)).orElseThrow();
        test.assertTrue(!good.obsolete(copy) && stale.obsolete(copy)
                && ResourceMaps.survey(level.getServer().getLevel(Level.NETHER)).obsolete(copy),
                "survey did not respect the active generation settings or dimension");
        var ordinary = MapItem.create(level, 0, 0, (byte)2, true, true);
        var missing = copy.copy();
        missing.remove(DataComponents.MAP_DECORATIONS);
        var distant = copy.copy();
        distant.set(DataComponents.MAP_ID, ordinary.get(DataComponents.MAP_ID));
        test.assertTrue(good.obsolete(missing) && good.obsolete(distant) && !good.obsolete(ordinary),
                "missing or out-of-bounds flag passed revalidation");
        var seller = new Villager(EntityType.VILLAGER, level);
        var offers = new MerchantOffers();
        for (var map : new ItemStack[]{ordinary, missing, distant})
            offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, 9), map, 8, 15, .2f));
        seller.setOffers(offers);
        var viewer = test.makeMockPlayer(GameType.SURVIVAL);
        var menu = new MerchantMenu(1, viewer.getInventory(), seller);
        SiteMaps.open(new PlayerContainerEvent.Open(viewer, menu));
        test.assertTrue(menu.getOffers().size() == 1 && ItemStack.matches(ordinary, menu.getOffers().getFirst().getResult())
            && ItemStack.matches(copy, chart), "wrong map removed or saved copy mutated");
        var flag = chart.get(DataComponents.MAP_DECORATIONS).decorations().get(Ore.FROST.feature.toString());
        test.assertTrue(level.getChunkSource().getChunkNow((int)flag.x() >> 4, (int)flag.z() >> 4) == null,
            "revalidation forced a remote chunk");
        test.succeed();
    }
}
