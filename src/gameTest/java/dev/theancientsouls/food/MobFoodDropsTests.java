package dev.theancientsouls.food;

import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.expedition.Hunters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.food.MobFoodDrops.SEQUENCE;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class MobFoodDropsTests {
    private static final String BATCH = "mob_food_drops";

    private static Mob mob(ServerLevel level, String name) {
        return (Mob) BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID, name))
                .orElseThrow().create(level);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void oneRollForAllFood(GameTestHelper t) {
        var level = t.getLevel();
        var mob = mob(level, "sunfrill");
        var rng = level.getRandomSequence(SEQUENCE);
        var seeds = new long[]{6, 8, 1, 5, 0};
        // Cover each outcome exactly, including the boundary, without a probabilistic assertion.
        for (int outcome = 0; outcome < seeds.length; outcome++) {
            rng.setSeed(seeds[outcome]);
            t.assertTrue(rng.nextInt(5) == outcome, "unexpected sequence fixture");
            long remaining = rng.nextLong();
            rng.setSeed(seeds[outcome]);
            mob.getRandom().setSeed(311);
            long other = mob.getRandom().nextLong();
            mob.getRandom().setSeed(311);

            var drops = new ArrayList<ItemEntity>();
            var bone = new ItemEntity(level, 0, 0, 0, new ItemStack(Items.BONE, 3));
            var fruit = new ItemEntity(level, 0, 0, 0, new ItemStack(Items.POPPED_CHORUS_FRUIT));
            drops.add(bone);
            for (String food : List.of("drake_meat", "cooked_drake_meat", "cooked_wild_fowl", "bug_meat")) {
                var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID, food)).orElseThrow();
                drops.add(new ItemEntity(level, 0, 0, 0, new ItemStack(item, 5)));
            }
            drops.add(fruit);
            for (var food : List.of(Items.COD, Items.COOKED_COD, Items.SALMON, Items.COOKED_SALMON,
                    Items.MUTTON, Items.COOKED_MUTTON, Items.SPIDER_EYE, Items.ROTTEN_FLESH, Items.GLOW_BERRIES))
                drops.add(new ItemEntity(level, 0, 0, 0, new ItemStack(food, 2)));
            var expected = outcome < 2 ? List.copyOf(drops) : List.of(bone, fruit);
            var original = expected.stream().map(e -> e.getItem().copy()).toList();
            MobFoodDrops.drops(new LivingDropsEvent(mob, level.damageSources().fall(), drops, false));
            t.assertTrue(expected.equals(drops), "split food roll or changed material order " + outcome);
            for (int i = 0; i < drops.size(); i++)
                t.assertTrue(ItemStack.matches(original.get(i), drops.get(i).getItem()), "changed loot count or components");
            t.assertTrue(rng.nextLong() == remaining && mob.getRandom().nextLong() == other,
                    "extra draw or changed mob reward stream");
        }
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void vanillaPlayerAndCancelledLoot(GameTestHelper t) {
        var level = t.getLevel();
        var spider = EntityType.SPIDER.create(level);
        var wild = mob(level, "sunfrill");
        var player = t.makeMockPlayer(GameType.SURVIVAL);
        var rng = level.getRandomSequence(SEQUENCE);
        rng.setSeed(0);
        long untouched = rng.nextLong();
        rng.setSeed(0);
        for (var source : List.of(player, spider, EntityType.SHEEP.create(level), wild)) {
            var drops = new ArrayList<ItemEntity>();
            drops.add(new ItemEntity(level, 0, 0, 0, new ItemStack(Items.SPIDER_EYE)));
            var event = new LivingDropsEvent(source, level.damageSources().fall(), drops, false);
            if (source == wild) event.setCanceled(true);
            MobFoodDrops.drops(event);
            t.assertTrue(drops.size() == 1, "changed player, vanilla or cancelled drops");
        }
        var drops = new ArrayList<ItemEntity>();
        drops.add(new ItemEntity(level, 0, 0, 0, new ItemStack(Items.STRING)));
        MobFoodDrops.drops(new LivingDropsEvent(wild, level.damageSources().fall(), drops, false));
        t.assertTrue(rng.nextLong() == untouched && drops.size() == 1, "roll without eligible food");

        spider.setCustomName(Component.literal("Nightweaver"));
        spider.getPersistentData().putString(Hunters.HUNTER, "nightweaver");
        drops.add(new ItemEntity(level, 0, 0, 0, new ItemStack(Items.SPIDER_EYE)));
        rng.setSeed(0);
        MobFoodDrops.drops(new LivingDropsEvent(spider, level.damageSources().fall(), drops, true));
        t.assertTrue(drops.size() == 1 && drops.getFirst().getItem().is(Items.STRING), "nightweaver eye");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void realDeathRetainsIdenticalEquipment(GameTestHelper t) {
        var level = t.getLevel();
        var pos = t.absolutePos(new BlockPos(2, 2, 2));
        var area = new AABB(pos).inflate(2);
        for (boolean hot : List.of(false, true)) for (boolean keep : List.of(false, true)) {
            var prior = Set.copyOf(level.getEntitiesOfClass(ItemEntity.class, area));
            var fish = mob(level, "river_piranha");
            fish.setPos(pos.getBottomCenter());
            t.assertTrue(level.addFreshEntity(fish), "piranha spawn");
            var held = new ItemStack(hot ? Items.COOKED_SALMON : Items.SALMON);
            var pack = Accessories.TRAVEL_PACK.toStack();
            pack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.APPLE, 7))));
            var saved = pack.copy();
            fish.setItemSlot(EquipmentSlot.MAINHAND, held);
            fish.setItemSlot(EquipmentSlot.OFFHAND, pack);
            fish.setDropChance(EquipmentSlot.MAINHAND, 2);
            fish.setDropChance(EquipmentSlot.OFFHAND, 2);
            if (hot) fish.igniteForSeconds(6);
            level.getRandomSequence(SEQUENCE).setSeed(keep ? 6 : 0);
            fish.setHealth(0);
            fish.die(level.damageSources().fall());
            var loot = level.getEntitiesOfClass(ItemEntity.class, area, e -> !prior.contains(e));
            try {
                t.assertTrue(loot.stream().anyMatch(e -> e.getItem() == held)
                        && loot.stream().anyMatch(e -> ItemStack.matches(e.getItem(), saved)), "lost equipment or pack contents");
                t.assertTrue(loot.size() == (keep ? 3 : 2)
                        && loot.stream().filter(e -> ItemStack.matches(e.getItem(), held)).count() == (keep ? 2 : 1),
                        "wrong natural fish roll or cooking " + hot + " " + keep + " " + loot);
            } finally {
                fish.discard();
                loot.forEach(ItemEntity::discard);
            }
        }
        t.succeed();
    }
}
