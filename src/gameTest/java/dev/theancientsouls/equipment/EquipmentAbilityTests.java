package dev.theancientsouls.equipment;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.piglin.PiglinAi;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.PowderSnowBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EquipmentAbilityTests {
    private static ItemStack fit(String name) {
        return Equipment.assemble(Fittings.core(name), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    private static ItemStack worn(String name) {
        var stack = fit(name);
        stack.setDamageValue(stack.getMaxDamage() - 1);
        return stack;
    }

    @GameTest(template = "empty")
    public static void armorAbilities(GameTestHelper test) {
        for (int state = 0; state < 3; state++) {
            var player = test.makeMockPlayer(GameType.SURVIVAL);
            boolean active = state == 1;
            player.setItemSlot(EquipmentSlot.FEET, state == 0 ? new ItemStack(Items.LEATHER_BOOTS)
                    : active ? fit("leather_boots") : worn("leather_boots"));
            player.setItemSlot(EquipmentSlot.CHEST, state == 0 ? new ItemStack(Items.GOLDEN_CHESTPLATE)
                    : active ? fit("golden_chestplate") : worn("golden_chestplate"));
            player.setItemSlot(EquipmentSlot.HEAD, state == 0 ? new ItemStack(Items.TURTLE_HELMET)
                    : active ? fit("turtle_helmet") : worn("turtle_helmet"));
            test.assertTrue(player.canFreeze() != active && PowderSnowBlock.canEntityWalkOnPowderSnow(player) == active,
                    "powder snow protection, state " + state);
            test.assertTrue(PiglinAi.isWearingGold(player) == active, "piglin neutrality, state " + state);
            player.tick();
            test.assertTrue(player.hasEffect(MobEffects.WATER_BREATHING) == active, "turtle breathing, state " + state);
        }
        test.succeed();
    }

    private static void dispense(GameTestHelper test, BlockSource source, ItemStack tool, int wear) {
        var before = tool.copy();
        var result = DispenserBlock.DISPENSER_REGISTRY.get(tool.getItem()).dispense(source, tool);
        test.assertTrue(wear == 0 ? ItemStack.matches(before, result) : result.getDamageValue() == wear
                && Equipment.parts(result).stream().allMatch(part -> part.getDamageValue() == wear),
                "wrong dispenser wear for " + before);
    }

    @GameTest(template = "empty")
    public static void dispenserTools(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(1, 1, 1));
        var target = pos.east();
        level.setBlockAndUpdate(pos, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST));
        var source = new BlockSource(level, pos, level.getBlockState(pos), (DispenserBlockEntity)level.getBlockEntity(pos));
        level.setBlockAndUpdate(target, Blocks.BEEHIVE.defaultBlockState().setValue(BeehiveBlock.HONEY_LEVEL, 5));
        dispense(test, source, new ItemStack(Items.SHEARS), 0);
        dispense(test, source, worn("shears"), 0);
        test.assertTrue(level.getBlockState(target).getValue(BeehiveBlock.HONEY_LEVEL) == 5, "disabled shears harvested");
        dispense(test, source, fit("shears"), 1);
        test.assertTrue(level.getBlockState(target).getValue(BeehiveBlock.HONEY_LEVEL) == 0, "fitted shears failed");
        level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
        var animal = EntityType.ARMADILLO.create(level);
        animal.setPos(target.getBottomCenter());
        level.addFreshEntity(animal);
        dispense(test, source, new ItemStack(Items.BRUSH), 0);
        dispense(test, source, worn("brush"), 0);
        dispense(test, source, fit("brush"), 16);
        test.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(target).inflate(1),
                item -> item.getItem().is(Items.ARMADILLO_SCUTE)).size() == 1, "incorrect scute count");
        test.succeed();
    }
}
