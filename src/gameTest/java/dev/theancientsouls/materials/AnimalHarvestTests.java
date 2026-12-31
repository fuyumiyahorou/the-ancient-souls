package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.souls.Souls;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.InstrumentItem;
import net.minecraft.world.item.Instruments;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AnimalHarvestTests {
    private static final BlockPos PEN = new BlockPos(8, 5, 8);

    private static <T extends Animal> T spawn(GameTestHelper test, EntityType<T> type) {
        T animal = type.create(test.getLevel());
        animal.setPos(test.absolutePos(PEN).getBottomCenter());
        test.assertTrue(test.getLevel().addFreshEntity(animal), "animal did not spawn");
        return animal;
    }

    private static int count(GameTestHelper test, Item item) {
        var box = new AABB(test.absolutePos(PEN)).inflate(2);
        return test.getLevel().getEntitiesOfClass(ItemEntity.class, box, e -> e.getItem().is(item))
                .stream().mapToInt(e -> e.getItem().getCount()).sum();
    }

    @GameTest(template = "site", batch = "animal_harvest")
    public static void pastureDeathsKeepMeatAndSouls(GameTestHelper test) {
        var cause = test.getLevel().damageSources().fall();
        int sinew = 0;
        for (int i = 0; i < 24 && sinew == 0; i++) {
            var cow = spawn(test, EntityType.COW);
            cow.getRandom().setSeed(4001L * i + 12);
            int meat = count(test, Items.BEEF);
            test.assertTrue(cow.hurt(cause, 1000) && cow.isDeadOrDying(), "fall damage");
            sinew = count(test, Materials.SINEW.get());
            int after = count(test, Items.BEEF);
            cow.die(cause);
            test.assertTrue(after > meat && after == count(test, Items.BEEF)
                    && sinew <= 1 && count(test, Materials.SINEW.get()) == sinew, "lost meat or duplicate kill");
            cow.discard();
        }
        test.assertTrue(sinew == 1 && count(test, Materials.HARD_HORN.get()) == 0, "cow material drops");
        test.assertEntityPresent(Souls.ORB.get());
        test.succeed();
    }

    @GameTest(template = "site", batch = "animal_harvest")
    public static void hornsLostBeforeDeath(GameTestHelper test) {
        var world = test.getLevel();
        var goat = spawn(test, EntityType.GOAT);
        test.assertTrue(goat.dropHorn() && goat.hasLeftHorn() != goat.hasRightHorn(), "first horn");
        test.assertTrue(goat.dropHorn() && !goat.dropHorn() && count(test, Items.GOAT_HORN) == 2,
                "vanilla horn drop changed");
        goat.hurt(world.damageSources().genericKill(), 1000);
        test.assertTrue(count(test, Materials.HARD_HORN.get()) == 0, "lost horns harvested at death");

        int yields = 0;
        var hunter = test.makeMockPlayer(GameType.SURVIVAL);
        for (int i = 0; i < 24 && yields == 0; i++) {
            var adult = spawn(test, EntityType.GOAT);
            adult.getRandom().setSeed(77113L + i);
            adult.hurt(world.damageSources().playerAttack(hunter), 1000);
            yields = count(test, Materials.HARD_HORN.get());
            adult.discard();
        }
        test.assertTrue(yields == 1 && count(test, Items.GOAT_HORN) == 2, "adult goat dropped no material or cloned an instrument");
        test.succeed();
    }

    // Pick a reproducible sample inside the desired chance interval without consuming world RNG.
    private static long sample(int first, int second) {
        for (long seed = 0; seed < 10000; seed++) {
            var random = RandomSource.create(seed);
            int a = random.nextInt(100), b = random.nextInt(100);
            if (a >= first && a < first + 10 && b >= second && b < second + 10) return seed;
        }
        throw new IllegalStateException("no seed for test");
    }

    private static LivingDropsEvent drops(Animal animal, DamageSource cause, long seed) {
        animal.getRandom().setSeed(seed);
        return new LivingDropsEvent(animal, cause, new ArrayList<>(), false);
    }

    @GameTest(template = "site", batch = "animal_harvest")
    public static void lootingOnAssembledSword(GameTestHelper test) {
        var world = test.getLevel();
        var goat = EntityType.GOAT.create(world);
        var hunter = test.makeMockPlayer(GameType.SURVIVAL);
        var cause = world.damageSources().playerAttack(hunter);
        long extra = sample(60, 70);
        var bare = drops(goat, cause, extra);
        AnimalHarvest.harvest(bare);
        test.assertTrue(bare.getDrops().isEmpty(), "base chances too high");
        var parts = Equipment.parts(Equipment.create("sword", "iron"));
        var looting = world.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.LOOTING);
        parts.getFirst().enchant(looting, 3);
        hunter.setItemInHand(InteractionHand.MAIN_HAND, Equipment.assemble(parts.getFirst(), parts.get(1), parts.get(2)));
        var hunted = drops(goat, cause, extra);
        AnimalHarvest.harvest(hunted);
        goat.getRandom().setSeed(sample(0, 0));
        AnimalHarvest.harvest(hunted);
        test.assertTrue(hunted.getDrops().size() == 2 && hunted.getDrops().stream().allMatch(d -> d.getItem().getCount() == 1)
                && hunted.getDrops().stream().anyMatch(d -> d.getItem().is(Materials.SINEW.get()))
                && hunted.getDrops().stream().anyMatch(d -> d.getItem().is(Materials.HARD_HORN.get())),
                "looting III failed or issued duplicate material");
        goat.removeHorns();
        var empty = drops(goat, cause, sample(0, 0));
        AnimalHarvest.harvest(empty);
        test.assertTrue(empty.getDrops().size() == 1 && empty.getDrops().iterator().next().getItem().is(Materials.SINEW.get()),
                "looting regrew horns");
        test.succeed();
    }

    @GameTest(template = "site", batch = "animal_harvest")
    public static void cancelledBabiesAndGameRule(GameTestHelper test) {
        var world = test.getLevel();
        var goat = spawn(test, EntityType.GOAT);
        var cause = world.damageSources().genericKill();
        var seed = sample(0, 0);
        var cancelled = drops(goat, cause, seed);
        cancelled.setCanceled(true);
        AnimalHarvest.harvest(cancelled);
        test.assertTrue(cancelled.getDrops().isEmpty(), "cancelled harvest");
        var young = spawn(test, EntityType.COW);
        young.setBaby(true);
        young.hurt(cause, 1000);
        var kid = EntityType.GOAT.create(world);
        kid.setBaby(true);
        var child = drops(kid, cause, seed);
        AnimalHarvest.harvest(child);
        test.assertTrue(child.getDrops().isEmpty(), "baby harvested");
        var rule = world.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean was = rule.get();
        try {
            rule.set(false, world.getServer());
            var suppressed = drops(goat, cause, seed);
            AnimalHarvest.harvest(suppressed);
            goat.hurt(cause, 1000);
            test.assertTrue(suppressed.getDrops().isEmpty() && count(test, Materials.HARD_HORN.get()) == 0
                    && count(test, Materials.SINEW.get()) == 0, "doMobLoot=false or baby still dropped materials");
        } finally {
            rule.set(was, world.getServer());
        }
        test.succeed();
    }

    private static CraftingInput input(ItemStack horn) {
        return CraftingInput.of(1, 1, List.of(horn));
    }

    private static void checkRecipe(GameTestHelper test, ServerLevel world, ItemStack horn) {
        var input = input(horn);
        var holder = world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, world).orElseThrow();
        var recipe = holder.value();
        var result = recipe.assemble(input, world.registryAccess());
        test.assertTrue(holder.id().equals(ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID, "hard_horn_from_goat_horn"))
                && ItemStack.matches(result, Materials.HARD_HORN.toStack())
                && recipe.getRemainingItems(input).stream().allMatch(ItemStack::isEmpty), "goat horn yield");
        var named = horn.copy();
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Keep me"));
        var enchanted = horn.copy();
        enchanted.enchant(world.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.UNBREAKING), 1);
        test.assertTrue(!recipe.matches(input(named), world) && !recipe.matches(input(enchanted), world),
                "custom instrument consumed");
    }

    @GameTest(template = "empty", batch = "animal_harvest")
    public static void vanillaInstrumentsOnly(GameTestHelper test) {
        var world = test.getLevel();
        checkRecipe(test, world, Items.GOAT_HORN.getDefaultInstance());
        for (var key : List.of(Instruments.PONDER_GOAT_HORN, Instruments.SING_GOAT_HORN,
                Instruments.SEEK_GOAT_HORN, Instruments.FEEL_GOAT_HORN, Instruments.ADMIRE_GOAT_HORN,
                Instruments.CALL_GOAT_HORN, Instruments.YEARN_GOAT_HORN, Instruments.DREAM_GOAT_HORN)) {
            checkRecipe(test, world, InstrumentItem.create(Items.GOAT_HORN, BuiltInRegistries.INSTRUMENT.getHolderOrThrow(key)));
        }
        test.succeed();
    }
}
