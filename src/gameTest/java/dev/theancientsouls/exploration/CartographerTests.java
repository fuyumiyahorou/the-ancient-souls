package dev.theancientsouls.exploration;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CartographerTests {
    private static ServerPlayer join(ServerLevel level) {
        var server = level.getServer();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "map-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        return player;
    }

    private static void leave(ServerPlayer player) {
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    // Reproduce a seller who already rolled ordinary trades before any nearby
    // site was known. The original offer is exhausted, with nonzero demand.
    private static Villager seller(ServerLevel level, BlockPos origin, long id, int rank, VillagerProfession job) {
        var villager = new Villager(EntityType.VILLAGER, level);
        villager.setUUID(new UUID(0, id));
        villager.setVillagerData(villager.getVillagerData().setProfession(job).setLevel(rank));
        villager.setVillagerXp(rank == 1 ? 0 : 10);
        villager.moveTo(origin, 0, 0);
        var list = new MerchantOffers();
        list.add(new MerchantOffer(new ItemCost(Items.EMERALD, 8), Optional.empty(),
                new ItemStack(Items.MAP), 4, 4, 3, .2f, 2));
        villager.setOffers(list);
        return villager;
    }

    private static MerchantMenu open(GameTestHelper test, ServerPlayer player, Villager seller) {
        test.assertTrue(player.interactOn(seller, InteractionHand.MAIN_HAND).consumesAction()
                && player.containerMenu instanceof MerchantMenu && seller.getTradingPlayer() == player,
                "merchant menu did not open");
        return (MerchantMenu)player.containerMenu;
    }

    private static Villager reload(Villager seller) {
        var restored = new Villager(EntityType.VILLAGER, seller.level());
        restored.load(seller.saveWithoutId(new CompoundTag()));
        return restored;
    }

    @GameTest(template = "empty", batch = "legacy_merchants")
    public static void oldSmithOffersKeepVanillaSaveAndSellParts(GameTestHelper test) {
        var level = test.getLevel();
        var player = join(level);
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        try {
            for (boolean armor : new boolean[]{false, true}) {
                var job = armor ? VillagerProfession.ARMORER : VillagerProfession.TOOLSMITH;
                var original = new ItemStack(armor ? Items.DIAMOND_CHESTPLATE : Items.DIAMOND_PICKAXE);
                original.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                        .getHolderOrThrow(Enchantments.UNBREAKING), 2);
                original.set(DataComponents.CUSTOM_NAME, Component.literal("pre-install"));
                var smith = seller(level, player.blockPosition(), armor ? 18 : 16, 5, job);
                smith.setVillagerXp(250);
                var ordinary = new MerchantOffer(new ItemCost(Items.COAL, 15), Optional.empty(),
                        new ItemStack(Items.EMERALD), 4, 4, 2, .05f, 3);
                var untouched = MerchantOffer.CODEC.encodeStart(ops, ordinary).getOrThrow();
                smith.getOffers().set(0, ordinary);
                smith.getOffers().add(new MerchantOffer(new ItemCost(Items.EMERALD, 11), Optional.empty(),
                        original, 1, 4, 30, .2f, 2));

                var merchant = reload(smith);
                var menu = open(test, player, merchant);
                var sale = menu.getOffers().get(1);
                var part = sale.getResult();
                var expected = armor ? "core_diamond_chestplate" : "diamond_pickaxe_head";
                test.assertTrue(menu.getOffers().size() == 2 && sale.getDemand() == 2 && sale.getUses() == 1
                        && Equipment.isHead(part) && !Equipment.isEquipment(part) && !GearPolicy.disabled(part)
                        && BuiltInRegistries.ITEM.getKey(part.getItem()).toString().equals(TheAncientSouls.MOD_ID + ":" + expected),
                        "wrong preview or stock for " + job);
                var inv = player.getInventory();
                inv.clearContent();
                inv.setItem(9, sale.getCostA().copy());
                menu.setSelectionHint(1);
                menu.tryMoveItems(1);
                test.assertTrue(ItemStack.matches(part, menu.getSlot(2).getItem()), "wrong merchant result slot");
                var purchase = menu.quickMoveStack(player, 2);
                test.assertTrue(ItemStack.matches(part, purchase) && inv.countItem(part.getItem()) == 1
                        && inv.countItem(original.getItem()) == 0 && inv.countItem(Items.EMERALD) == 0
                        && sale.getUses() == 2, "legacy smith settlement " + job);
                player.closeContainer();

                var after = reload(merchant).getOffers();
                var stored = MerchantOffer.CODEC.encodeStart(ops, after.get(1)).getOrThrow();
                test.assertTrue(after.size() == 2 && after.get(1).getUses() == 2 && after.get(1).getDemand() == 2
                        && after.get(1).getBaseCostA().getCount() == 11 && ItemStack.matches(part, after.get(1).assemble())
                        && stored instanceof CompoundTag tag && ItemStack.matches(original,
                                ItemStack.parseOptional(level.registryAccess(), tag.getCompound("sell")))
                        && untouched.equals(MerchantOffer.CODEC.encodeStart(ops, after.getFirst()).getOrThrow()),
                        "rewrote original gear or unrelated trade " + job);
            }
        } finally {
            leave(player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "legacy_merchants")
    public static void oldExpertSellsOriginalMapWithoutActivatingTravel(GameTestHelper test) {
        var level = test.getLevel();
        var player = join(level);
        try {
            var origin = player.blockPosition();
            var map = MapItem.create(level, origin.getX(), origin.getZ(), (byte) 2, true, true);
            MapItemSavedData.addTargetDecoration(map, origin, "+", MapDecorationTypes.WOODLAND_MANSION);
            var expert = seller(level, origin, 21, 4, VillagerProfession.CARTOGRAPHER);
            expert.setVillagerXp(150);
            expert.getOffers().add(new MerchantOffer(new ItemCost(Items.EMERALD, 14),
                    Optional.of(new ItemCost(Items.COMPASS)), map, 2, 8, 15, .2f, 0));
            var restored = reload(expert);
            var before = PlayerState.permanent(player).getCompound("waystones").copy();
            var menu = open(test, player, restored);
            var sale = menu.getOffers().get(1);
            test.assertTrue(menu.getOffers().size() == 2 && menu.getOffers().getFirst().isOutOfStock()
                    && sale.getUses() == 2 && ItemStack.matches(map, sale.getResult()), "old expert rerolled");
            var inv = player.getInventory();
            inv.setItem(9, new ItemStack(Items.EMERALD, 14));
            inv.setItem(10, new ItemStack(Items.COMPASS));
            menu.setSelectionHint(1);
            menu.tryMoveItems(1);
            var bought = menu.quickMoveStack(player, 2);
            player.closeContainer();
            var saved = reload(restored).getOffers();
            test.assertTrue(ItemStack.matches(bought, map) && SiteMaps.target(bought) == null
                    && saved.size() == 2 && saved.get(1).getUses() == 3 && ItemStack.matches(map, saved.get(1).getResult())
                    && inv.countItem(Items.COMPASS) == 0 && inv.countItem(Items.EMERALD) == 0
                    && before.equals(PlayerState.permanent(player).getCompound("waystones")),
                    "vanilla map or waystone record changed");
        } finally {
            leave(player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "legacy_merchants")
    public static void oreSurveyMeasuresFromSourceWithoutInspectingVeins(GameTestHelper test) {
        var level = test.getLevel();
        var target = new BlockPos(-400008, 80, -399992);
        var source = target.west(1024).below(60);
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        var peaks = biomes.getHolderOrThrow(Biomes.FROZEN_PEAKS);
        var plains = biomes.getHolderOrThrow(Biomes.PLAINS);
        var survey = new ResourceMaps.Survey(level, level.getBiomeManager().withDifferentSource((x, y, z) ->
                Math.abs(QuartPos.toBlock(x) - target.getX()) < 48 && Math.abs(QuartPos.toBlock(z) - target.getZ()) < 48
                        ? peaks : plains));
        // All three origins share one chunk. Only the first is inside the true horizontal radius.
        test.assertTrue(survey.chart(source.west(), ResourceMaps.Ore.FROST).isEmpty()
                && survey.chart(source.north(), ResourceMaps.Ore.FROST).isEmpty(), "survey exceeded 1024 blocks");
        var chart = survey.chart(source, ResourceMaps.Ore.FROST);
        test.assertTrue(chart.is(Items.FILLED_MAP) && !chart.has(DataComponents.CUSTOM_DATA)
                && SiteMaps.target(chart) == null && !SiteMaps.obsolete(level, chart), "region hint contains a site");
        var marks = chart.get(DataComponents.MAP_DECORATIONS).decorations();
        var flag = marks.get(ResourceMaps.Ore.FROST.feature.toString());
        var viewer = test.makeMockPlayer(GameType.SURVIVAL);
        var state = PlayerState.permanent(viewer).copy();
        viewer.getInventory().setItem(0, chart);
        MapItem.getSavedData(chart, level).tickCarriedBy(viewer, chart);
        test.assertTrue(marks.size() == 1 && flag != null && flag.type().equals(MapDecorationTypes.LIGHT_BLUE_BANNER)
                && flag.x() == target.getX() && flag.z() == target.getZ()
                && state.equals(PlayerState.permanent(viewer))
                && level.getChunkSource().getChunkNow(target.getX() >> 4, target.getZ() >> 4) == null,
                "expected a single biome flag without activating travel or loading terrain");
        test.succeed();
    }

    private static void cache(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
        level.getBlockEntity(pos).getPersistentData().putString(TheAncientSouls.MOD_ID + ":shrine", SiteDirectory.TOMB);
        SiteDirectory.get(level).refresh(level.getChunkAt(pos));
    }

    @GameTest(template = "site", batch = "cartographer_visit")
    public static void lateChartUsesVanillaMerchant(GameTestHelper test) {
        var level = test.getLevel();
        var player = join(level);
        var target = test.absolutePos(new BlockPos(2, 2, 2));
        try {
            var seller = seller(level, target.west(48), 2, 2, VillagerProfession.CARTOGRAPHER);
            var old = seller.getOffers().getFirst();
            // Other test batches may have explored nearby tombs. Exercise a
            // second, isolated index from outside local discovery distance.
            var survey = new SiteDirectory();
            var distant = seller(level, target.east(960), 4, 3, VillagerProfession.CARTOGRAPHER);
            test.assertTrue(survey.findOnVisit(level, distant) == null, "uncharted area had a chart");
            cache(level, target);
            survey.refresh(level.getChunkAt(target));
            var found = survey.findOnVisit(level, distant);
            test.assertTrue(found != null && found.pos().equals(target), "newly discovered cache hidden by miss cooldown");
            player.addEffect(new MobEffectInstance(MobEffects.HERO_OF_THE_VILLAGE, 100, 0));
            var menu = open(test, player, seller);
            var offers = menu.getOffers();
            test.assertTrue(offers.size() == 2 && offers.getFirst() == old && old.isOutOfStock()
                    && old.getDemand() == 2 && old.getSpecialPriceDiff() == -2,
                    "existing exhausted listing, demand or discount was overwritten");
            var chart = offers.get(1);
            test.assertTrue(target.equals(SiteMaps.target(chart.getResult())) && chart.getCostA().getCount() == 7
                    && chart.getSpecialPriceDiff() == -3 && chart.getUses() == 0, "first visit did not discount the chart");
            var inv = player.getInventory();
            inv.setItem(9, new ItemStack(Items.EMERALD, 7));
            inv.setItem(10, new ItemStack(Items.COMPASS));
            menu.setSelectionHint(1);
            menu.tryMoveItems(1);
            var purchased = menu.quickMoveStack(player, 2);
            var id = purchased.get(DataComponents.MAP_ID);
            test.assertTrue(id != null && target.equals(SiteMaps.target(purchased)) && inv.countItem(Items.FILLED_MAP) == 1
                    && inv.countItem(Items.COMPASS) == 0 && inv.countItem(Items.EMERALD) == 0 && chart.getUses() == 1,
                    "discounted purchase did not settle exactly once");
            player.closeContainer();
            player.removeEffect(MobEffects.HERO_OF_THE_VILLAGE);
            chart.setToOutOfStock();
            // A saved, sold-out chart keeps its original id and stock on later visits.
            var loaded = new Villager(EntityType.VILLAGER, level);
            loaded.load(seller.saveWithoutId(new CompoundTag()));
            var restored = open(test, player, loaded).getOffers();
            test.assertTrue(restored.size() == 2 && restored.get(1).isOutOfStock()
                    && id.equals(restored.get(1).getResult().get(DataComponents.MAP_ID)), "reopen rerolled the chart");
            player.closeContainer();
            level.removeBlock(target, false);
            test.assertTrue(survey.findOnVisit(level, distant) == null
                    && survey.save(new CompoundTag(), level.registryAccess()).getLongArray(SiteDirectory.TOMB).length == 0,
                    "last tomb in a distant region survived refresh");
            for (int i = 0; i < 2; i++) {
                test.assertTrue(open(test, player, loaded).getOffers().size() == 1,
                        "dead chart was sold or a second one was inserted");
                player.closeContainer();
            }
            test.assertTrue(id.equals(purchased.get(DataComponents.MAP_ID)) && target.equals(SiteMaps.target(purchased)),
                    "pruning changed an earlier purchase");
            System.out.println("TAS_CARTOGRAPHER late=1 discounted=7 exhausted=kept reload=ok stale=removed");
        } finally {
            leave(player);
            level.removeBlock(target, false);
            SiteDirectory.get(level).refresh(level.getChunkAt(target));
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "cartographer_filter")
    public static void firstChartIdentityAndOrder(GameTestHelper test) {
        var level = test.getLevel();
        var player = join(level);
        var target = test.absolutePos(new BlockPos(3, 2, 3));
        var origin = target.west(48);
        try {
            cache(level, target);
            var unlucky = seller(level, origin, 1, 3, VillagerProfession.CARTOGRAPHER);
            for (var seller : new Villager[]{unlucky, unlucky,
                    seller(level, origin, 2, 1, VillagerProfession.CARTOGRAPHER),
                    seller(level, origin, 2, 2, VillagerProfession.LIBRARIAN)}) {
                test.assertTrue(open(test, player, seller).getOffers().size() == 1, "ineligible seller received a chart");
                player.closeContainer();
            }
            var merchant = seller(level, origin, 2, 3, VillagerProfession.CARTOGRAPHER);
            var chart = SiteMaps.offer(level, origin, 48);
            test.assertTrue(chart != null, "no test chart");
            chart.increaseUses();
            merchant.getOffers().add(0, chart);
            var offers = open(test, player, merchant).getOffers();
            test.assertTrue(offers.size() == 2 && offers.getFirst() == chart && chart.getUses() == 1,
                    "original apprentice offer duplicated, moved or refilled");
        } finally {
            leave(player);
            level.removeBlock(target, false);
            SiteDirectory.get(level).refresh(level.getChunkAt(target));
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "cartographer_filter")
    public static void sparseRegionsStayUnloaded(GameTestHelper test) {
        var world = test.getLevel();
        var start = new BlockPos(-500225, 80, 600063);
        var tomb = start.west(1024);
        var other = start.east(1024);
        var data = new CompoundTag();
        data.putLongArray(SiteDirectory.TOMB, new long[]{
                start.west(1025).asLong(), other.asLong(), tomb.asLong(), start.east(1024).south().asLong()});
        data.putLongArray(SiteDirectory.RUIN, new long[]{start.north(48).asLong()});
        var directory = SiteDirectory.load(data, world.registryAccess());
        var nearest = directory.find(world, start, SiteDirectory.RANGE);
        test.assertTrue(nearest != null && nearest.pos().equals(tomb)
                && directory.find(world, start, 1023).pos().equals(start.north(48)),
                "signed region crossing, distance bound or stable tie-break failed");
        for (var pos : new BlockPos[]{start, tomb, other})
            test.assertTrue(world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null,
                    "directory loaded terrain");
        var nether = world.getServer().getLevel(Level.NETHER);
        test.assertTrue(SiteMaps.offer(nether, start) == null, "overworld chart in the Nether");
        test.succeed();
    }
}
