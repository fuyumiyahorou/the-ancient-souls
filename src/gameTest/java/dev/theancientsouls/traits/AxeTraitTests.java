package dev.theancientsouls.traits;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.ecology.Ecology;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.trauma.CareSession;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AxeTraitTests {
    private static final BlockPos ROOT = new BlockPos(9, 3, 9);

    private static void woodsman(GameTestHelper t, Consumer<ServerPlayer> run) {
        var p = CareSession.join(t);
        try {
            for (String skill : List.of("gathering", "attack", "agility", "mining")) PlayerState.setSkill(p, skill, 25);
            p.setPos(t.absolutePos(ROOT.north(2)).getBottomCenter());
            run.accept(p);
        } finally { CareSession.leave(p); }
        t.succeed();
    }

    private static ItemStack dual(String first, String second) {
        return EquipmentTemplate.DOUBLE_AXE.assemble(List.of(
                Equipment.parts(Equipment.create("axe", first)).getFirst(),
                Equipment.parts(Equipment.create("axe", second)).getFirst(),
                new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
    }

    private static void cut(GameTestHelper t, ServerPlayer p, ItemStack axe) {
        p.setItemInHand(InteractionHand.MAIN_HAND, axe);
        var origin = t.absolutePos(ROOT);
        t.assertTrue(p.gameMode.destroyBlock(origin) && t.getLevel().isEmptyBlock(origin), "cut failed");
    }

    private static int collect(GameTestHelper t, Item item) {
        int count = 0;
        var region = new AABB(t.absolutePos(ROOT)).expandTowards(0, 15, 0).inflate(1);
        for (var e : t.getLevel().getEntitiesOfClass(ItemEntity.class, region)) {
            if (e.getItem().is(item)) {
                count += e.getItem().getCount();
                e.discard();
            }
        }
        return count;
    }

    private static void trunk(GameTestHelper t, int height, boolean leaves) {
        for (int i = 0; i < height; i++) t.setBlock(ROOT.above(i), Blocks.OAK_LOG);
        if (leaves) {
            t.setBlock(ROOT.above(height), Blocks.OAK_LEAVES);
            t.setBlock(ROOT.above(height - 1).east(), Blocks.OAK_LEAVES);
        }
    }

    @GameTest(template = "site", batch = "axes")
    public static void charcoalSilkAndBonusDrops(GameTestHelper t) {
        woodsman(t, p -> {
            var level = t.getLevel();
            var pos = t.absolutePos(ROOT);
            for (String id : List.of("ember_steel", "red_gold")) {
                var axe = Equipment.create("axe", id);
                t.setBlock(ROOT, Blocks.OAK_LOG);
                cut(t, p, axe);
                t.assertTrue(collect(t, Items.CHARCOAL) == 1 && collect(t, Items.OAK_LOG) == 0, "charcoal " + id);
                var named = new ItemStack(Items.OAK_LOG);
                named.set(DataComponents.CUSTOM_NAME, Component.literal("beam"));
                var drops = new ArrayList<ItemEntity>();
                for (var stack : List.of(named, new ItemStack(Items.BIRCH_LOG), new ItemStack(Items.OAK_LOG, 3)))
                    drops.add(new ItemEntity(level, pos.getX(), pos.getY(), pos.getZ(), stack));
                PickaxeEvents.harvest(new BlockDropsEvent(level, pos, Blocks.OAK_LOG.defaultBlockState(), null, drops, p, axe));
                t.assertTrue(drops.size() == 3 && ItemStack.matches(named, drops.getFirst().getItem())
                        && drops.get(1).getItem().is(Items.BIRCH_LOG)
                        && ItemStack.matches(new ItemStack(Items.CHARCOAL, 3), drops.get(2).getItem()), "changed extra loot");
                var parts = Equipment.parts(axe);
                parts.getFirst().enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                        .getHolderOrThrow(Enchantments.SILK_TOUCH), 1);
                t.setBlock(ROOT, Blocks.BIRCH_LOG);
                cut(t, p, Equipment.withParts(axe, parts));
                t.assertTrue(collect(t, Items.BIRCH_LOG) == 1 && collect(t, Items.CHARCOAL) == 0, "silk " + id);
            }
        });
    }

    @GameTest(template = "site", batch = "axes")
    public static void whiteSpeedMatchesPicksAndRearBlade(GameTestHelper t) {
        var p = t.makeMockPlayer(GameType.SURVIVAL);
        var planks = Blocks.OAK_PLANKS.defaultBlockState();
        var stone = Blocks.STONE.defaultBlockState();
        for (String id : List.of("frost_iron", "white_gold")) {
            var axe = Equipment.create("axe", id);
            var pick = Equipment.create("pickaxe", id);
            float expected = id.equals("frost_iron") ? 1.50f : 1.40f;
            t.assertTrue(MaterialTraits.harvestMultiplier(axe, p, planks) == expected
                    && MaterialTraits.harvestMultiplier(axe, p, stone) == 1
                    && MaterialTraits.harvestMultiplier(pick, p, stone) == expected, "wrong speed " + id);
        }
        var axe = dual("white_gold", "frost_iron");
        t.assertTrue(MaterialTraits.harvestMultiplier(axe, p, planks) == 1.5f, "stacked speed");
        var parts = Equipment.parts(axe);
        var rear = parts.get(3);
        rear.setDamageValue(rear.getMaxDamage());
        t.assertTrue(MaterialTraits.harvestMultiplier(Equipment.withParts(axe, parts), p, planks) == 1.4f,
                "broken rear still active");
        t.succeed();
    }

    @GameTest(template = "site", batch = "axes")
    public static void limitsWearExhaustionAndMixedBlades(GameTestHelper t) {
        woodsman(t, p -> {
            for (String id : List.of("violet_steel", "violet_gold", "mixed")) {
                int limit = id.equals("violet_steel") ? 6 : 12;
                var axe = id.equals("mixed") ? dual("red_gold", "violet_gold") : Equipment.create("axe", id);
                trunk(t, 14, true);
                t.setBlock(ROOT.west(), Blocks.OAK_LOG);
                t.setBlock(ROOT.below(), Blocks.BIRCH_LOG);
                float before = p.getFoodData().getExhaustionLevel();
                cut(t, p, axe);
                for (int i = 0; i < limit; i++) t.assertTrue(t.getBlockState(ROOT.above(i)).isAir(), "missing log " + i);
                t.assertBlockPresent(Blocks.OAK_LOG, ROOT.above(limit));
                t.assertBlockPresent(Blocks.OAK_LOG, ROOT.west());
                t.assertBlockPresent(Blocks.BIRCH_LOG, ROOT.below());
                t.assertTrue(axe.getDamageValue() == limit && Honing.practiceFraction(Equipment.parts(axe).getFirst()) > 0
                        && Math.abs(p.getFoodData().getExhaustionLevel() - before - .005f * limit) < .0001,
                        "practice, wear or exhaustion " + id);
                t.assertTrue(collect(t, Items.OAK_LOG) == (id.equals("mixed") ? 0 : limit)
                        && collect(t, Items.CHARCOAL) == (id.equals("mixed") ? limit : 0), "tree drops " + id);
            }
        });
    }

    @GameTest(template = "site", batch = "axes")
    public static void beamsPlacedOriginsAndDecorativeLeavesStaySafe(GameTestHelper t) {
        woodsman(t, p -> {
            var axe = Equipment.create("axe", "violet_steel");
            trunk(t, 4, false);
            cut(t, p, axe);
            t.assertBlockPresent(Blocks.OAK_LOG, ROOT.above());
            var leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT, true);
            t.setBlock(ROOT.above(4), leaves);
            t.setBlock(ROOT.above(3).east(), leaves);
            t.setBlock(ROOT, Blocks.OAK_LOG);
            cut(t, p, axe);
            t.assertBlockPresent(Blocks.OAK_LOG, ROOT.above());
            trunk(t, 4, true);
            t.setBlock(ROOT, Blocks.AIR);
            t.setBlock(ROOT.below(), Blocks.STONE);
            var builder = t.makeMockPlayer(GameType.SURVIVAL);
            builder.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.OAK_LOG));
            var floor = t.absolutePos(ROOT.below());
            t.useBlock(ROOT.below(), builder, new BlockHitResult(floor.getCenter(), Direction.UP, floor, false));
            t.assertTrue(Ecology.isPlaced(t.getLevel(), floor.above()), "builder mark absent");
            cut(t, p, axe);
            t.assertBlockPresent(Blocks.OAK_LOG, ROOT.above());
        });
    }

    @GameTest(template = "site", batch = "axes")
    public static void sneakProtectionAndBreakageStopChain(GameTestHelper t) {
        woodsman(t, p -> {
            var axe = dual("violet_steel", "violet_gold");
            t.assertTrue(MaterialTraits.axeEffects(axe).treeLimit() == 12, "rear axe limit");
            trunk(t, 6, true);
            p.setShiftKeyDown(true);
            cut(t, p, axe);
            t.assertBlockPresent(Blocks.OAK_LOG, ROOT.above());
            p.setShiftKeyDown(false);
            Consumer<BlockEvent.BreakEvent> guard = e -> {
                if (e.getPlayer() == p && e.getPos().equals(t.absolutePos(ROOT.above(2)))) e.setCanceled(true);
            };
            NeoForge.EVENT_BUS.addListener(guard);
            try {
                t.setBlock(ROOT, Blocks.OAK_LOG);
                cut(t, p, axe);
                t.assertTrue(t.getBlockState(ROOT.above()).isAir(), "did not reach protection boundary");
                t.assertBlockPresent(Blocks.OAK_LOG, ROOT.above(2));
                t.assertBlockPresent(Blocks.OAK_LOG, ROOT.above(3));
            } finally { NeoForge.EVENT_BUS.unregister(guard); }
            trunk(t, 6, true);
            axe.setDamageValue(axe.getMaxDamage() - 3);
            cut(t, p, axe);
            t.assertTrue(Equipment.broken(axe) && t.getBlockState(ROOT.above()).isAir(), "breakage");
            t.assertBlockPresent(Blocks.OAK_LOG, ROOT.above(2));
        });
    }
}
