package dev.theancientsouls.souls;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class AnglingTests {
    private static final Field WAIT = field("timeUntilLured");
    private static final Field LURE = field("lureSpeed");
    private static final Method START = method();

    private static Field field(String name) {
        try {
            Field field = FishingHook.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Method method() {
        try {
            Method method = FishingHook.class.getDeclaredMethod("catchingFish", BlockPos.class);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int value(Field field, FishingHook hook) {
        try {
            return field.getInt(hook);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int firstWait(FishingHook hook, BlockPos at, long seed) {
        try {
            hook.getRandom().setSeed(seed);
            START.invoke(hook, at);
            return value(WAIT, hook);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static FishingHook cast(GameTestHelper test, ItemStack rod, int skill, int perk) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(test.absolutePos(new BlockPos(8, 4, 8)).getBottomCenter());
        player.setItemInHand(InteractionHand.MAIN_HAND, rod);
        PlayerState.setSkill(player, "gathering", skill);
        PlayerState.setPerk(player, "gathering", perk);
        ((FishingRodItem) rod.getItem()).use(test.getLevel(), player, InteractionHand.MAIN_HAND);
        FishingHook hook = player.fishing;
        test.assertTrue(hook != null && test.getLevel().getEntity(hook.getId()) == hook,
            "rod did not cast a live server hook");
        return hook;
    }

    @GameTest(template = "site", batch = "angling_wait")
    public static void realCastSkillAndSave(GameTestHelper test) {
        var level = test.getLevel();
        var rod = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(
            TheAncientSouls.MOD_ID, "fitted_fishing_rod"));
        test.assertTrue(rod instanceof FishingRodItem, "missing modular fishing rod");
        var normal = cast(test, new ItemStack(Items.FISHING_ROD), 19, 10);
        var assembled = Equipment.assemble(Fittings.core("fishing_rod"), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        test.assertTrue(assembled.is(rod), "could not assemble plain rod");
        var first = cast(test, assembled.copy(), 1, 10);
        var expert = cast(test, assembled, 19, 0);
        var pos = test.absolutePos(new BlockPos(8, 4, 8));
        int vanilla = firstWait(normal, pos, 83117);
        int novice = firstWait(first, pos, 83117);
        int fast = firstWait(expert, pos, 83117);
        test.assertTrue(vanilla >= 100 && vanilla <= 600 && novice == vanilla,
            "ordinary rod changed or a perk shortened a level-one cast");
        test.assertTrue(fast == Math.max(1, (vanilla * 64 + 99) / 100),
            "level nineteen did not shorten the server wait by thirty-six percent");
        var tag = expert.saveWithoutId(new CompoundTag());
        var restored = new FishingHook(EntityType.FISHING_BOBBER, level);
        restored.load(tag);
        test.assertTrue(Angling.adjustRoll(restored, 500, 0) == 320,
            "cast skill was lost on hook save/load");
        normal.discard();
        first.discard();
        expert.discard();
        test.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(5)).isEmpty(),
            "waiting produced unrequested loot");
        test.succeed();
    }

    @GameTest(template = "site", batch = "angling_wait")
    public static void lureAndMinimumWait(GameTestHelper test) {
        var level = test.getLevel();
        var rod = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(
            TheAncientSouls.MOD_ID, "fitted_fishing_rod"));
        var lure = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.LURE);
        var vanillaRod = new ItemStack(Items.FISHING_ROD);
        var core = Fittings.core("fishing_rod");
        vanillaRod.enchant(lure, 3);
        core.enchant(lure, 3);
        var modularRod = Equipment.assemble(core, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        test.assertTrue(modularRod.is(rod) && modularRod.getEnchantments().getLevel(lure) == 3,
            "assembly did not carry Lure from the fishing rod core");
        // GearPolicy strips enchantments on disabled vanilla gear. Compare identical assembled rods.
        var disabled = cast(test, vanillaRod, 19, 10);
        test.assertTrue(value(LURE, disabled) == 0, "disabled vanilla rod retained enchantments");
        disabled.discard();
        var normal = cast(test, modularRod.copy(), 1, 0);
        var expert = cast(test, modularRod, 21, 0);
        var pos = test.absolutePos(new BlockPos(8, 4, 8));
        int lureSpeed = value(LURE, expert);
        int vanilla = firstWait(normal, pos, 61619);
        int fast = firstWait(expert, pos, 61619);
        test.assertTrue(lureSpeed == 300 && value(LURE, normal) == lureSpeed,
            "Lure mismatch, novice=" + value(LURE, normal) + " assembled=" + lureSpeed);
        test.assertTrue(fast == Math.max(1, (vanilla * 60 + 99) / 100),
            "Lure and gathering did not combine on the actual hook");
        test.assertTrue(Angling.preLureWait(100, 120, 19) - 120 == 1
                && Angling.preLureWait(100, 80, 19) - 80 == 13,
            "near-zero Lure wait reset or wrapped");
        normal.discard();
        expert.discard();
        test.succeed();
    }
}
