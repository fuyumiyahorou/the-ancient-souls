package dev.theancientsouls.traits;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PickaxeTraitTests {
    private static final BlockPos START = new BlockPos(3, 3, 3);

    private static void withMiner(GameTestHelper t, Consumer<ServerPlayer> scenario) {
        var level = t.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "Miner" + t.absolutePos(START).getX());
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var p = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        var players = level.getServer().getPlayerList();
        players.placeNewPlayer(connection, p, cookie);
        try {
            p.setGameMode(GameType.SURVIVAL);
            p.setPos(t.absolutePos(START).north().getBottomCenter());
            PlayerState.setSkill(p, "mining", 25);
            scenario.accept(p);
        } finally {
            if (!p.hasDisconnected()) p.disconnect();
            players.remove(p);
        }
        t.succeed();
    }

    private static ItemStack equip(ServerPlayer p, String id) {
        var tool = Equipment.create("pickaxe", id);
        p.setItemInHand(InteractionHand.MAIN_HAND, tool);
        return tool;
    }

    // The modular gear rebuilds effective enchantments from installed parts on every wear.
    private static void rune(GameTestHelper t, ServerPlayer p, ItemStack pick,
                             ResourceKey<Enchantment> id, int rank) {
        var parts = Equipment.parts(pick);
        var key = t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(id);
        parts.getFirst().enchant(key, rank);
        var result = Equipment.withParts(pick, parts);
        t.assertTrue(!result.isEmpty() && result.getEnchantmentLevel(key) == rank, "missing rune " + id);
        p.setItemInHand(InteractionHand.MAIN_HAND, result);
    }

    private static void mine(GameTestHelper t, ServerPlayer p) {
        var pos = t.absolutePos(START);
        t.assertTrue(p.gameMode.destroyBlock(pos) && t.getLevel().isEmptyBlock(pos), "origin not mined");
    }

    private static int collect(GameTestHelper t, Item item) {
        int count = 0;
        for (var entity : t.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(t.absolutePos(START)).inflate(1))) {
            if (entity.getItem().is(item)) {
                count += entity.getItem().getCount();
                entity.discard();
            }
        }
        return count;
    }

    private static void drop(GameTestHelper t, ServerPlayer p, Block block, Item expected) {
        t.setBlock(START, block);
        mine(t, p);
        t.assertTrue(collect(t, expected) == 1, "wrong drop " + block + " -> " + expected);
    }

    @GameTest(template = "empty", batch = "picks")
    public static void smelting(GameTestHelper t) {
        withMiner(t, p -> {
            for (String material : List.of("ember_steel", "red_gold")) {
                equip(p, material);
                drop(t, p, Blocks.IRON_ORE, Items.IRON_INGOT);
                drop(t, p, Blocks.DEEPSLATE_GOLD_ORE, Items.GOLD_INGOT);
                drop(t, p, Materials.TIN_ORE.get(), Materials.TIN_INGOT.get());
                // The 0.55.2 ore recipes supply flux. Only the alloy blend yields a finished ingot.
                drop(t, p, Materials.FROST_IRON_ORE.get(), Materials.FROST_FLUX.get());
                drop(t, p, Materials.DEEPSLATE_FROST_IRON_ORE.get(), Materials.FROST_FLUX.get());
                drop(t, p, Blocks.ANCIENT_DEBRIS, Items.NETHERITE_SCRAP);
                drop(t, p, Blocks.STONE, Items.STONE);
                drop(t, p, Blocks.DIAMOND_ORE, Items.DIAMOND);
                var pick = equip(p, material);
                rune(t, p, pick, Enchantments.SILK_TOUCH, 1);
                drop(t, p, Blocks.IRON_ORE, Items.IRON_ORE);
                t.assertTrue(collect(t, Items.RAW_IRON) == 0, "duplicated raw ore");
            }
            equip(p, "iron");
            drop(t, p, Blocks.IRON_ORE, Items.RAW_IRON);
        });
    }

    @GameTest(template = "empty", batch = "picks")
    public static void smeltingKeepsQuantitiesAndMetadata(GameTestHelper t) {
        withMiner(t, p -> {
            var pick = equip(p, "red_gold");
            var list = new ArrayList<ItemEntity>();
            var level = t.getLevel();
            var pos = t.absolutePos(START);
            var named = new ItemStack(Items.RAW_COPPER);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("keepsake"));
            for (var stack : List.of(new ItemStack(Items.RAW_COPPER, 65), named, new ItemStack(Items.BEEF)))
                list.add(new ItemEntity(level, pos.getX(), pos.getY(), pos.getZ(), stack));
            var e = new BlockDropsEvent(level, pos, Blocks.COPPER_ORE.defaultBlockState(), null, list, p, pick);
            PickaxeEvents.harvest(e);
            t.assertTrue(list.size() == 4 && list.get(0).getItem().is(Items.COPPER_INGOT)
                    && list.get(0).getItem().getCount() == 64 && list.get(1).getItem().is(Items.COPPER_INGOT)
                    && list.get(1).getItem().getCount() == 1 && ItemStack.matches(list.get(2).getItem(), named)
                    && list.get(3).getItem().is(Items.BEEF), "smelting changed bonus drops or counts");
        });
    }

    @GameTest(template = "empty", batch = "picks")
    public static void actualFortuneLoot(GameTestHelper t) {
        withMiner(t, p -> {
            var pick = equip(p, "red_gold");
            rune(t, p, pick, Enchantments.FORTUNE, 3);
            int[] before = {0};
            Consumer<BlockDropsEvent> watch = e -> {
                if (e.getBreaker() != p) return;
                for (var drop : e.getDrops()) if (drop.getItem().is(Items.RAW_COPPER))
                    before[0] += drop.getItem().getCount();
            };
            NeoForge.EVENT_BUS.addListener(watch);
            try {
                t.setBlock(START, Blocks.COPPER_ORE);
                mine(t, p);
                t.assertTrue(before[0] >= 2 && collect(t, Items.COPPER_INGOT) == before[0]
                        && collect(t, Items.RAW_COPPER) == 0, "lost or duplicated Fortune drops " + before[0]);
            } finally {
                NeoForge.EVENT_BUS.unregister(watch);
            }
        });
    }

    @GameTest(template = "empty", batch = "picks")
    public static void veinSilkAndSeparation(GameTestHelper t) {
        withMiner(t, p -> {
            var pick = equip(p, "violet_steel");
            rune(t, p, pick, Enchantments.SILK_TOUCH, 1);
            t.setBlock(START, Materials.TIN_ORE.get());
            t.setBlock(START.east(), Materials.DEEPSLATE_TIN_ORE.get());
            t.setBlock(START.west().north(), Materials.TIN_ORE.get());
            mine(t, p);
            t.assertTrue(t.getBlockState(START.east()).isAir(), "deepslate tin did not chain");
            t.assertTrue(!t.getBlockState(START.west().north()).isAir(), "diagonal tin chained");
            t.assertTrue(collect(t, Materials.TIN_ORE.get().asItem()) == 1, "normal tin missing Silk Touch");
            t.assertTrue(collect(t, Materials.DEEPSLATE_TIN_ORE.get().asItem()) == 1, "chained tin missing Silk Touch");
        });
    }

    @GameTest(template = "empty", batch = "picks")
    public static void miningSpeed(GameTestHelper t) {
        withMiner(t, p -> {
            var stone = Blocks.STONE.defaultBlockState();
            for (String id : List.of("frost_iron","white_gold","ember_steel","red_gold","violet_steel","violet_gold")) {
                var pick = equip(p,id);
                float expected = switch (id) {
                    case "frost_iron" -> 12f;
                    case "white_gold" -> 16.1f;
                    case "ember_steel", "violet_steel" -> 9f;
                    default -> 11.5f;
                };
                var speedEvent = new net.neoforged.neoforge.event.entity.player.PlayerEvent.BreakSpeed(
                        p, stone, pick.getDestroySpeed(stone), t.absolutePos(START));
                NeoForge.EVENT_BUS.post(speedEvent);
                float speed = speedEvent.getNewSpeed();
                t.assertTrue(Math.abs(speed - expected) < .001f && MaterialTraits.harvestMultiplier(pick, p,
                        Blocks.OAK_LOG.defaultBlockState()) == 1, "speed of " + id + " = " + speed);
                var lines = new ArrayList<Component>();
                MaterialTraits.tooltip(pick, lines);
                t.assertTrue(lines.stream().anyMatch(c -> c.toString().contains("trait.the_ancient_souls.pick_")), "no trait " + id);
            }
        });
    }

    @GameTest(template = "empty", batch = "picks")
    public static void boundedVeins(GameTestHelper t) {
        withMiner(t, p -> {
            for (String id : List.of("violet_steel", "violet_gold")) {
                var pick = equip(p, id);
                var positions = new ArrayList<BlockPos>();
                for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) {
                    var pos = START.offset(x, 0, z);
                    positions.add(pos);
                    t.setBlock(pos, (x + z) % 2 == 0 ? Blocks.IRON_ORE : Blocks.DEEPSLATE_IRON_ORE);
                }
                t.setBlock(START.above(), Blocks.GOLD_ORE);
                t.setBlock(START.below(), Blocks.STONE);
                int limit = id.equals("violet_steel") ? 6 : 12;
                mine(t, p);
                long removed = positions.stream().filter(pos -> t.getBlockState(pos).isAir()).count();
                t.assertTrue(removed == limit && pick.getDamageValue() == limit,
                        id + " removed " + removed + " wear " + pick.getDamageValue());
                t.assertTrue(t.getBlockState(START.above()).is(Blocks.GOLD_ORE)
                        && t.getBlockState(START.below()).is(Blocks.STONE), "vein crossed ore families");
                int count = 0;
                for (var entity : t.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(t.absolutePos(START)).inflate(4))) {
                    if (entity.getItem().is(Items.RAW_IRON)) count += entity.getItem().getCount();
                    entity.discard();
                }
                t.assertTrue(count == limit, "incorrect raw drops " + count);
            }
        });
    }

    @GameTest(template = "empty", batch = "picks")
    public static void veinStops(GameTestHelper t) {
        withMiner(t, p -> {
            var pick = equip(p, "violet_gold");
            for (var block : List.of(Blocks.STONE, Blocks.COAL_ORE)) {
                p.setShiftKeyDown(block == Blocks.COAL_ORE);
                t.setBlock(START, block);
                t.setBlock(START.east(), block);
                mine(t, p);
                t.assertTrue(t.getBlockState(START.east()).is(block), "chained stone or sneaking");
            }
            p.setShiftKeyDown(false);
            t.setBlock(START, Blocks.COAL_ORE);
            t.setBlock(START.east(2), Blocks.COAL_ORE);
            Consumer<BlockEvent.BreakEvent> cancel = e -> {
                if (e.getPlayer() == p && e.getPos().equals(t.absolutePos(START.east()))) e.setCanceled(true);
            };
            NeoForge.EVENT_BUS.addListener(cancel);
            try {
                mine(t, p);
                t.assertTrue(t.getBlockState(START.east()).is(Blocks.COAL_ORE)
                        && t.getBlockState(START.east(2)).is(Blocks.COAL_ORE), "bypassed break cancellation");
            } finally {
                NeoForge.EVENT_BUS.unregister(cancel);
            }
            pick.setDamageValue(pick.getMaxDamage() - 3);
            t.setBlock(START, Blocks.COAL_ORE);
            mine(t, p);
            t.assertTrue(Equipment.broken(pick) && t.getBlockState(START.east()).isAir()
                    && t.getBlockState(START.east(2)).is(Blocks.COAL_ORE), "did not stop on breakage");
        });
    }
}

