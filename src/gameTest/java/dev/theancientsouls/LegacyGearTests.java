package dev.theancientsouls;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RangedBowAttackGoal;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class LegacyGearTests {
    @GameTest(template = "empty")
    public static void legacySkeleton(GameTestHelper test) {
        var level = test.getLevel();
        var bow = new ItemStack(Items.BOW);
        bow.set(DataComponents.CUSTOM_NAME, Component.literal("Old bow"));
        bow.setDamageValue(38);
        bow.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.POWER), 3);
        var skeleton = EntityType.SKELETON.create(level);
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, bow.copy());
        skeleton.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getCenter());
        for (int pass = 0; pass < 2; pass++) {
            var saved = skeleton.saveWithoutId(new CompoundTag());
            skeleton = EntityType.SKELETON.create(level);
            skeleton.load(saved);
            GearPolicy.outfit(new EntityJoinLevelEvent(skeleton, level, true));
            test.assertTrue(ItemStack.matches(bow, skeleton.getMainHandItem()), "saved bow was rewritten");
            var goals = skeleton.goalSelector.getAvailableGoals();
            test.assertTrue(goals.stream().anyMatch(g -> g.getGoal() instanceof MeleeAttackGoal)
                    && goals.stream().noneMatch(g -> g.getGoal() instanceof RangedBowAttackGoal<?>), "no melee fallback");
        }
        var target = EntityType.COW.create(level);
        target.setPos(skeleton.position().add(0, 0, 2));
        skeleton.performRangedAttack(target, 1);
        var shooter = skeleton;
        test.assertTrue(level.getEntitiesOfClass(AbstractArrow.class, skeleton.getBoundingBox().inflate(3),
                arrow -> arrow.getOwner() == shooter).isEmpty(), "saved bow fired");
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, Equipment.assemble(Fittings.core("bow"),
                new ItemStack(Items.STICK), new ItemStack(Items.STRING)));
        test.assertTrue(skeleton.goalSelector.getAvailableGoals().stream()
                .anyMatch(g -> g.getGoal() instanceof RangedBowAttackGoal<?>), "modular bow did not restore ranged AI");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void legacyComponents(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var registry = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var sharpness = registry.getHolderOrThrow(Enchantments.SHARPNESS);
        var sword = new ItemStack(Items.IRON_SWORD);
        sword.enchant(sharpness, 4);
        sword.setDamageValue(47);
        sword.set(DataComponents.CUSTOM_NAME, Component.literal("Old sword"));
        player.getInventory().setItem(7, sword.copy());
        var inventory = player.getInventory().save(new net.minecraft.nbt.ListTag());
        player.getInventory().load(inventory);
        var restored = player.getInventory().getItem(7);
        test.assertTrue(restored.getEnchantmentLevel(sharpness) == 0 && restored.getAttributeModifiers().modifiers().isEmpty(),
                "legacy attack effects active");
        test.assertTrue(ItemStack.matches(sword, restored), "stored sword changed");
        var pick = new ItemStack(Items.DIAMOND_PICKAXE);
        var ore = Blocks.DIAMOND_ORE.defaultBlockState();
        test.assertTrue(!pick.isCorrectToolForDrops(ore) && pick.getDestroySpeed(ore) == 0, "legacy harvest active");
        var armor = new ItemStack(Items.DIAMOND_CHESTPLATE);
        var protection = registry.getHolderOrThrow(Enchantments.PROTECTION);
        armor.enchant(protection, 4);
        armor.enchant(registry.getHolderOrThrow(Enchantments.MENDING), 1);
        armor.setDamageValue(22);
        player.setItemSlot(EquipmentSlot.CHEST, armor.copy());
        test.assertTrue(EnchantmentHelper.getRandomItemWith(EnchantmentEffectComponents.REPAIR_WITH_XP,
                player, ItemStack::isDamaged).isEmpty(), "legacy armor consumed mending XP");
        net.neoforged.neoforge.common.CommonHooks.onArmorHurt(player.damageSources().generic(),
                new EquipmentSlot[]{EquipmentSlot.CHEST}, 3, player);
        test.assertTrue(ItemStack.matches(player.getItemBySlot(EquipmentSlot.CHEST), armor)
                && armor.getEnchantmentLevel(protection) == 0 && armor.getAttributeModifiers().modifiers().isEmpty(),
                "legacy armor protected or wore down");
        var elytra = new ItemStack(Items.ELYTRA);
        var unbreaking = registry.getHolderOrThrow(Enchantments.UNBREAKING);
        elytra.enchant(unbreaking, 2);
        test.assertTrue(player.inventoryMenu.getSlot(6).mayPlace(elytra) && !player.inventoryMenu.getSlot(6).mayPlace(armor)
                && elytra.getEnchantmentLevel(unbreaking) == 2 && elytra.canElytraFly(player), "elytra exception");
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void legacyTrade(GameTestHelper test) {
        var ops = test.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var offer = new MerchantOffer(new ItemCost(Items.EMERALD, 4), new ItemStack(Items.IRON_SWORD), 8, 2, 0.2f);
        offer.increaseUses();
        offer.setSpecialPriceDiff(-1);
        var saved = MerchantOffer.CODEC.encodeStart(ops, offer).getOrThrow();
        var restored = MerchantOffer.CODEC.parse(ops, saved).getOrThrow();
        test.assertTrue(Equipment.isHead(restored.getResult()) && ItemStack.matches(restored.getResult(), restored.assemble()),
                "legacy trade provided a complete weapon");
        test.assertTrue(saved.equals(MerchantOffer.CODEC.encodeStart(ops, restored).getOrThrow())
                && restored.getUses() == 1 && restored.getCostA().getCount() == 3, "trade data changed");
        test.succeed();
    }
}
