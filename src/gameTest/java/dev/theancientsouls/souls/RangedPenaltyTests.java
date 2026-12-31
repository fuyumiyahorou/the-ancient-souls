package dev.theancientsouls.souls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.Honing;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RangedPenaltyTests {
    private static ItemStack weapon(GameTestHelper test, String id, boolean slayer) {
        return weapon(test, id, slayer, 0);
    }

    private static ItemStack weapon(GameTestHelper test, String id, boolean slayer, int reinforcement) {
        var core = Fittings.core(id);
        var runes = test.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        if (slayer) core.enchant(runes.getHolder(ResourceLocation.fromNamespaceAndPath(
                TheAncientSouls.MOD_ID, "pinnacle_nature_slayer")).orElseThrow(), 1);
        if (id.equals("steel_bow")) core.enchant(runes.getHolderOrThrow(Enchantments.POWER), 1);
        for (int i=0; i<reinforcement; i++) core = Honing.preview(core, Honing.Improvement.REINFORCE).result();
        return Equipment.assemble(core, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    @GameTest(template = "site", batch = "skill_shots")
    public static void fullArrowImpact(GameTestHelper test) {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "ArrowGap"));
        var start = test.absolutePos(new BlockPos(8, 5, 8));
        player.setPos(start.getBottomCenter());
        PlayerState.setPerk(player, "slayer_nature", 2);
        for (String id : new String[]{"steel_bow", "steel_crossbow"}) for (int reinforcement : new int[]{0,5}) {
            var weapon = weapon(test, id, true, reinforcement);
            int required = Equipment.level(weapon);
            test.assertTrue(required > 1, "missing requirement " + id);
            for (int rank : new int[]{1, required}) {
                PlayerState.setSkill(player, "agility", rank);
                int gap = Equipment.deficit(player, weapon);
                test.assertTrue(gap == required - rank, "wrong launch deficit for " + id + " rank " + rank);
                player.setItemInHand(InteractionHand.MAIN_HAND, weapon);
                var arrow = new Arrow(level, player, new ItemStack(Items.ARROW), weapon.copy());
                arrow.setPos(start.getCenter());
                arrow.setDeltaMovement(0, 0, 3);
                var cow = EntityType.COW.create(level);
                cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
                cow.setHealth(40);
                cow.setPos(start.south(2).getBottomCenter());
                test.assertTrue(level.addFreshEntity(cow) && level.addFreshEntity(arrow), "launch " + id);
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                PlayerState.setSkill(player, "agility", rank == 1 ? required : 1);
                level.tickNonPassenger(arrow);
                // 1.21.1 data/minecraft/enchantment/power.json adds 0.5 at level I.
                // AbstractArrow rounds up only after multiplying the enchanted base by speed.
                double power = id.equals("steel_bow") ? .5 : 0;
                double base = gap == 0 ? (reinforcement == 5 ? 2.8 : 2.3) : 2;
                float raw = (float)Math.ceil(3 * (base + power));
                float expected = (raw + (gap == 0 ? 3.75f : 0)) * SkillEffects.damage(gap) / 100f * 1.06f;
                float actual = 40 - cow.getHealth();
                arrow.discard();
                cow.discard();
                test.assertTrue(Math.abs(expected - actual) < .001f,
                        id + " +" + reinforcement + " gap " + gap + " expected " + expected + " got " + actual);
            }
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "skill_shots")
    public static void floorDamageSnapshot(GameTestHelper test) {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "ZeroGap"));
        var start = test.absolutePos(new BlockPos(8, 5, 8));
        player.setPos(start.getBottomCenter());
        var bow = weapon(test, "dark_gold_bow", true);
        PlayerState.setSkill(player, "agility", 1);
        test.assertTrue(Equipment.deficit(player, bow) == 10, "expected capped archer gap");
        player.setItemInHand(InteractionHand.MAIN_HAND, bow);
        var arrow = new Arrow(level, player, new ItemStack(Items.ARROW), bow.copy());
        arrow.setPos(start.getCenter());
        arrow.setDeltaMovement(0, 0, 3);
        var target = EntityType.COW.create(level);
        target.setPos(start.south(2).getBottomCenter());
        test.assertTrue(level.addFreshEntity(target) && level.addFreshEntity(arrow), "launch capped-gap arrow");
        test.assertTrue(arrow.getBaseDamage() == .5 && Specialties.impactBase(arrow, .5) == 2,
                "wrong damage floor or dark gold bonus active");
        PlayerState.setSkill(player, "agility", Equipment.level(bow));
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        float health = target.getHealth();
        level.tickNonPassenger(arrow);
        test.assertTrue(health - target.getHealth() == 1.5f, "target missed or launch penalty lost");
        arrow.discard();
        target.discard();
        test.succeed();
    }

    @GameTest(template = "empty", batch = "skill_shots")
    public static void crossbowRocketSnapshot(GameTestHelper test) {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "RocketGap"));
        player.setPos(test.absolutePos(new BlockPos(2, 1, 3)).getBottomCenter());
        for (boolean slayer : new boolean[]{false, true}) {
            var weapon = weapon(test, "steel_crossbow", slayer, 5);
            PlayerState.setSkill(player, "agility", 1);
            int gap = Equipment.deficit(player, weapon);
            test.assertTrue(gap > 0, "missing crossbow penalty");
            player.setItemInHand(InteractionHand.MAIN_HAND, weapon);
            weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.FIREWORK_ROCKET)));
            ((CrossbowItem)weapon.getItem()).performShooting(level, player, InteractionHand.MAIN_HAND, weapon, 1.6f, 0, null);
            var rockets = level.getEntitiesOfClass(FireworkRocketEntity.class, player.getBoundingBox().inflate(2),
                    rocket -> rocket.getOwner() == player);
            test.assertTrue(rockets.size() == 1, "crossbow rocket missing");
            var rocket = rockets.getFirst();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            PlayerState.setSkill(player, "agility", Equipment.level(weapon));
            var source = level.damageSources().fireworks(rocket, player);
            for (int i = 0; i < 2; i++) {
                var cow = EntityType.COW.create(level);
                float before = cow.getHealth();
                float expected = 3f * SkillEffects.damage(gap) / 100f;
                test.assertTrue(cow.hurt(source, 3) && Math.abs(before - cow.getHealth() - expected) < .001f,
                        "rocket gap lost or doubled, slayer=" + slayer + " target=" + i);
            }
            rocket.discard();
        }
        test.succeed();
    }
}
