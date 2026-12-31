package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.ExpeditionItems;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.materials.Materials;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RimeShaftTests {
    private static final class Fighter extends FakePlayer {
        Fighter(GameTestHelper test, ItemStack main) {
            super(test.getLevel(), new GameProfile(UUID.randomUUID(), "rime-shaft"));
            setGameMode(GameType.SURVIVAL);
            setPos(test.absolutePos(new BlockPos(2, 1, 0)).getBottomCenter());
            setYRot(0);
            setXRot(14);
            setOnGround(true);
            PlayerState.setSkill(this, "attack", 30);
            setItemInHand(InteractionHand.MAIN_HAND, main);
            main.forEachModifier(EquipmentSlot.MAINHAND,
                    (key, mod) -> getAttribute(key).addOrUpdateTransientModifier(mod));
            ready();
        }

        void ready() { tickCount += 30; attackStrengthTicker = 60; }
    }

    private static ItemStack spear() {
        return Equipment.assemble(Equipment.head("spear", "iron"), WeaponGrip.create("rime_long_shaft"), new ItemStack(Items.STRING));
    }

    @GameTest(template = "empty", batch = "rime_shaft")
    public static void steelStockAndRepairs(GameTestHelper test) {
        var level = test.getLevel();
        var empty = ItemStack.EMPTY;
        var steel = Materials.STEEL_INGOT.toStack();
        var grid = CraftingInput.of(3, 3, List.of(empty, ExpeditionOres.RIME_GEM.toStack(), ExpeditionItems.ECHO_SHARD.toStack(),
                empty, steel, empty, steel, empty, empty));
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow();
        var shaft = recipe.value().assemble(grid, level.registryAccess());
        test.assertTrue(shaft.is(WeaponGrip.create("rime_long_shaft").getItem()) && PartGrades.key(shaft).equals("steel")
                && EquipmentTemplate.SPEAR.options(1).stream().anyMatch(s -> ItemStack.matches(s, shaft)), "missing inlay");
        steel.set(DataComponents.CUSTOM_NAME, Component.literal("kept"));
        test.assertTrue(!recipe.value().matches(grid, level), "spent named steel");
        shaft.setDamageValue(449);
        var p = test.makeMockPlayer(GameType.SURVIVAL);
        var weapon = Equipment.assemble(Equipment.head("spear", "iron"), shaft, new ItemStack(Items.STRING));
        weapon.hurtAndBreak(1, p, EquipmentSlot.MAINHAND);
        test.assertTrue(Equipment.broken(weapon) && Equipment.parts(weapon).get(1).getDamageValue() == 450, "shaft survived wear");
        var repaired = AnvilRepairs.options(weapon, Materials.STEEL_INGOT.toStack(2)).getFirst().result();
        var parts = Equipment.parts(repaired);
        test.assertTrue(!Equipment.broken(repaired) && parts.get(1).getDamageValue() == 0
                && Equipment.gripWeight(repaired) == 4, "steel repair failed");
        parts.set(1, WeaponGrip.create("long_shaft"));
        test.assertTrue(Equipment.gripWeight(Equipment.withParts(repaired, parts)) == 0, "inlay survived swap");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "rime_shaft")
    public static void frostOnlyOnSlowedHeavy(GameTestHelper test) {
        var p = new Fighter(test, spear());
        var target = test.spawn(EntityType.COW, 2, 1, 3);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        target.setHealth(100);
        Combat.action(p, 0);
        test.assertTrue(p.entityInteractionRange() == 5 && Combat.stamina(p) == 76 && target.getTicksFrozen() == 0,
                "unexpected range, price or unprimed freeze");
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60));
        target.invulnerableTime = 0;
        p.ready();
        p.attack(target);
        test.assertTrue(target.getTicksFrozen() == 0, "ordinary jab froze target");
        target.invulnerableTime = 0;
        p.ready();
        Combat.action(p, 0);
        test.assertTrue(target.getTicksFrozen() == target.getTicksRequiredToFreeze() + 60, "heavy failed to freeze");
        target.setTicksFrozen(0);
        target.invulnerableTime = 0;
        p.ready();
        Combat.action(p, 0);
        test.assertTrue(target.getTicksFrozen() == 0 && Combat.stamina(p) == 28, "repeat bypassed cooldown");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "rime_shaft")
    public static void coldHeadNeedsAnotherHit(GameTestHelper test) {
        var weapon = Equipment.assemble(Equipment.head("spear", "frost_iron"),
                WeaponGrip.create("rime_long_shaft"), new ItemStack(Items.STRING));
        var p = new Fighter(test, weapon);
        var target = test.spawn(EntityType.COW, 2, 1, 3);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(80);
        target.setHealth(80);
        Combat.action(p, 0);
        test.assertTrue(target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && target.getTicksFrozen() == 0,
                "cold head primed its own drive");
        p.ready();
        target.invulnerableTime = 0;
        Combat.action(p, 0);
        test.assertTrue(target.isFullyFrozen(), "second drive ignored existing slowness");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "rime_shaft")
    public static void correctHandAndImmunity(GameTestHelper test) {
        var p = new Fighter(test, Equipment.create("dagger", "iron"));
        var off = spear();
        p.setItemInHand(InteractionHand.OFF_HAND, off);
        var near = test.spawn(EntityType.COW, 2, 1, 2);
        near.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60));
        Combat.action(p, 0);
        test.assertTrue(near.getTicksFrozen() == 0 && !off.isDamaged(), "main borrowed offhand inlay");
        near.discard();
        p.ready();
        near = test.spawn(EntityType.COW, 2, 1, 2);
        p.attack(near);
        near.discard();
        var far = test.spawn(EntityType.COW, 2, 1, 4);
        far.getAttribute(Attributes.MAX_HEALTH).setBaseValue(60);
        far.setHealth(60);
        far.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60));
        p.ready();
        Combat.action(p, 0);
        test.assertTrue(far.isFullyFrozen() && off.getDamageValue() == 1, "offhand failed to apply inlay");
        far.discard();
        var immune = test.spawn(EntityType.STRAY, 2, 1, 3);
        immune.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60));
        var other = new Fighter(test, spear());
        Combat.action(other, 0);
        test.assertTrue(!immune.canFreeze() && immune.getHealth() < immune.getMaxHealth()
                && immune.getTicksFrozen() == 0, "ignored immunity");
        test.succeed();
    }
}
