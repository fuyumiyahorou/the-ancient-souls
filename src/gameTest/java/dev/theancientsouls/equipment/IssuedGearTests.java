package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.bosses.Bosses;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class IssuedGearTests {
    @GameTest(template = "empty", batch = "issued_gear")
    public static void onlyLivePartOrItsMetal(GameTestHelper test) {
        var level = test.getLevel();
        for (var kind : new String[]{"common", "elite", "boss"}) {
            var mob = EntityType.ZOMBIE.create(level);
            mob.getPersistentData().putBoolean(Equipment.MOD + ":" + kind, true);
            mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            GearPolicy.outfit(new EntityJoinLevelEvent(mob, level, false));
            var sword = mob.getMainHandItem();
            var parts = Equipment.parts(sword);
            for (var part : parts) part.setDamageValue(part.getMaxDamage());
            var broken = Equipment.withParts(sword, parts);
            var rng = RandomSource.create(5441);
            test.assertTrue(GearPolicy.salvage(broken, rng, mob).isEmpty(), "salvaged broken parts");
            var blade = parts.getFirst();
            blade.setDamageValue(21);
            blade.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                    .getHolderOrThrow(Enchantments.SHARPNESS), 1);
            var gear = Equipment.withParts(sword, parts);
            var stock = Honing.materialSupply(PartGrades.key(blade)).getDefaultInstance();
            var oracle = RandomSource.create(5441);
            float chance = kind.equals("boss") ? .5f : kind.equals("elite") ? .25f : .1f;
            int intact = 0;
            for (int i = 0; i < 64; i++) {
                oracle.nextInt(1);
                boolean keep = oracle.nextFloat() < chance;
                var actual = GearPolicy.salvage(gear, rng, null);
                test.assertTrue(ItemStack.matches(actual, keep ? blade : stock), "wrong salvage " + kind + " " + actual);
                if (keep) intact++;
            }
            test.assertTrue(intact > 0 && intact < 64, "missing branch");
            mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SHOVEL));
            GearPolicy.outfit(new EntityJoinLevelEvent(mob, level, false));
            var tool = PartGrades.key(Equipment.parts(mob.getMainHandItem()).getFirst());
            test.assertTrue(switch (kind) {
                case "boss" -> tool.equals("diamond");
                case "elite" -> tool.equals("diamond") || tool.equals("iron");
                default -> tool.equals("stone") || tool.equals("iron");
            }, "tool ignored tier " + kind);
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "issued_gear")
    public static void snowGuardianTrophyAndSalvage(GameTestHelper test) {
        var level = test.getLevel();
        var mob = EntityType.STRAY.create(level);
        test.setBlock(8, 2, 8, Blocks.STONE);
        mob.setPos(test.absolutePos(new BlockPos(8, 3, 8)).getBottomCenter());
        mob.addTag(Equipment.MOD + ":boss");
        mob.getPersistentData().putBoolean(Equipment.MOD + ":boss", true);
        mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        level.addFreshEntity(mob);
        var sword = mob.getMainHandItem();
        var parts = Equipment.parts(sword);
        for (int i = 1; i < parts.size(); i++) parts.get(i).setDamageValue(parts.get(i).getMaxDamage());
        var blade = parts.getFirst();
        blade.setDamageValue(8);
        var metal = Honing.supply(blade);
        mob.setItemSlot(EquipmentSlot.MAINHAND, Equipment.withParts(sword, parts));
        var area = mob.getBoundingBox().inflate(5);
        mob.kill();
        var drops = level.getEntitiesOfClass(ItemEntity.class, area).stream().map(ItemEntity::getItem).toList();
        test.assertTrue(drops.stream().filter(stack -> stack.is(Bosses.FROST.get())).count() == 1
                && drops.stream().filter(stack -> ItemStack.matches(stack, blade) || stack.is(metal)).count() == 1
                && drops.stream().noneMatch(Equipment::isEquipment), "missing or duplicated guardian drops: " + drops);
        test.succeed();
    }

    @GameTest(template = "site", batch = "issued_gear")
    public static void twoPlayerWeaponsReturnOnce(GameTestHelper test) {
        var level = test.getLevel();
        var mob = EntityType.ZOMBIE.create(level);
        mob.setPos(test.absolutePos(new BlockPos(8, 3, 8)).getCenter());
        level.addFreshEntity(mob);
        var first = Equipment.create("sword", "stone");
        var blade = Honing.preview(Equipment.head("sword", "diamond"), Honing.Improvement.REINFORCE).result();
        blade.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.SHARPNESS), 2);
        var second = Equipment.assemble(blade, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        second.set(DataComponents.CUSTOM_NAME, Component.literal("North"));
        test.assertTrue(!mob.equipItemIfPossible(first.copy()).isEmpty()
                && !mob.equipItemIfPossible(second.copy()).isEmpty(), "player weapons rejected");
        mob.getMainHandItem().hurtAndBreak(13, mob, EquipmentSlot.MAINHAND);
        var expected = mob.getMainHandItem().copy();
        var area = mob.getBoundingBox().inflate(2);
        var saved = mob.saveWithoutId(new CompoundTag());
        mob.discard();
        var loaded = EntityType.ZOMBIE.create(level);
        loaded.load(saved);
        level.addFreshEntity(loaded);
        loaded.kill();
        var returns = level.getEntitiesOfClass(ItemEntity.class, area).stream().map(ItemEntity::getItem).toList();
        test.assertTrue(returns.stream().filter(stack -> ItemStack.matches(stack, first)).count() == 1
                && returns.stream().filter(stack -> ItemStack.matches(stack, expected)).count() == 1
                && returns.stream().noneMatch(Equipment::isHead), "lost or duplicated a picked weapon: " + returns);
        test.succeed();
    }
}
