package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.traits.MaterialTraits;
import dev.theancientsouls.traits.RangedTraits;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class RangedTraitsTests {
    private static ItemStack assemble(ItemStack core) {
        return Equipment.assemble(core, new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    private static BlockPos start(GameTestHelper test) {
        return test.absolutePos(new BlockPos(8, 5, 8));
    }

    private static AbstractArrow shot(GameTestHelper test, LivingEntity shooter) {
        var arrows = test.getLevel().getEntitiesOfClass(AbstractArrow.class, shooter.getBoundingBox().inflate(3),
            arrow -> arrow.getOwner() == shooter);
        test.assertTrue(arrows.size() == 1, "expected one launched arrow");
        var arrow = arrows.getFirst();
        // Remove the shooter's random spread so the subsequent vanilla collision is reproducible.
        arrow.setPos(start(test).getCenter());
        arrow.setDeltaMovement(0, 0, 3);
        return arrow;
    }

    @GameTest(template = "site", batch = "ranged_traits")
    public static void upgradedArrowVariants(GameTestHelper test) {
        var level = test.getLevel();
        var shooter = EntityType.PILLAGER.create(level);
        shooter.setPos(start(test).getBottomCenter());
        for (var id : List.of("bow", "crossbow", "ember_steel_bow", "dark_gold_crossbow")) {
            var core = Honing.preview(Fittings.core(id), Honing.Improvement.REINFORCE).result();
            var gear = assemble(core);
            double expected = id.startsWith("dark_gold") ? 3.0 : 2.1;
            for (var ammo : List.of(new ItemStack(Items.ARROW), new ItemStack(Items.SPECTRAL_ARROW),
                    PotionContents.createItemStack(Items.TIPPED_ARROW, Potions.POISON))) {
                shooter.setItemSlot(EquipmentSlot.MAINHAND, gear);
                AbstractArrow arrow;
                if (gear.getItem() instanceof CrossbowItem crossbow) {
                    gear.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(ammo.copy()));
                    crossbow.performShooting(level, shooter, InteractionHand.MAIN_HAND, gear, 3, 0, null);
                    arrow = shot(test, shooter);
                } else {
                    arrow = ((ArrowItem)ammo.getItem()).createArrow(level, ammo, shooter, gear);
                    test.assertTrue(level.addFreshEntity(arrow), "missing arrow " + ammo);
                }
                shooter.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                RangedTraits.launched(new EntityJoinLevelEvent(arrow, level, false));
                test.assertTrue(Math.abs(arrow.getBaseDamage() - expected) < 1e-6
                        && ItemStack.matches(arrow.getPickupItemStackOrigin(), ammo)
                        && arrow.isOnFire() == id.startsWith("ember_steel"), "arrow type or double damage " + id + ammo);
                var copy = arrow.getType().create(level);
                copy.load(arrow.saveWithoutId(new CompoundTag()));
                arrow.discard();
                var loaded = (AbstractArrow)copy;
                loaded.setOwner(shooter);
                RangedTraits.launched(new EntityJoinLevelEvent(loaded, level, true));
                RangedTraits.launched(new EntityJoinLevelEvent(loaded, level, false));
                test.assertTrue(Math.abs(loaded.getBaseDamage() - expected) < 1e-6, "reload reapplied " + id);
            }
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "ranged_traits")
    public static void steelAndAgility(GameTestHelper test) {
        var level = test.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "Archer"),
            ClientInformation.createDefault());
        player.setPos(start(test).getBottomCenter());
        player.setYRot(0);
        player.setXRot(0);
        PlayerState.setPerk(player, "agility", 5);
        var steel = assemble(Fittings.core("steel_bow"));
        int deficit = Equipment.deficit(player, steel);
        test.assertTrue(deficit > 0, "fixture must incur an agility penalty");
        player.setItemSlot(EquipmentSlot.MAINHAND, assemble(Fittings.core("ember_steel_bow")));
        player.setItemSlot(EquipmentSlot.OFFHAND, steel);
        var arrow = new Arrow(level, player, new ItemStack(Items.ARROW), steel);
        arrow.shoot(.08, 0, 1, 2, 0);
        var original = arrow.getDeltaMovement();
        double expected = arrow.getBaseDamage() * dev.theancientsouls.souls.SkillEffects.damage(deficit) / 100;
        test.assertTrue(level.addFreshEntity(arrow) && Math.abs(arrow.getBaseDamage() - expected) < 1e-6
            && !arrow.isOnFire(), "steel, offhand or penalty incorrect");
        test.assertTrue(arrow.getDeltaMovement().x < original.x
            && Math.abs(arrow.getDeltaMovement().length() - original.length()) < 1e-6, "agility lost speed or aim assist");
        var copy = EntityType.ARROW.create(level);
        copy.load(arrow.saveWithoutId(new CompoundTag()));
        copy.setOwner(player);
        PlayerState.setSkill(player,"agility",Equipment.level(steel));
        RangedTraits.launched(new EntityJoinLevelEvent(copy, level, true));
        RangedTraits.launched(new EntityJoinLevelEvent(copy, level, false));
        test.assertTrue(Math.abs(copy.getBaseDamage() - expected) < 1e-6, "steel applied twice on transfer");
        arrow.discard();
        test.succeed();
    }

    @GameTest(template = "site", batch = "ranged_traits")
    public static void frostPiercingAfterReload(GameTestHelper test) {
        var level = test.getLevel();
        var shooter = EntityType.PILLAGER.create(level);
        shooter.setPos(start(test).getBottomCenter());
        var core = Fittings.core("frost_iron_crossbow");
        core.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.PIERCING), 1);
        var bow = assemble(core);
        shooter.setItemSlot(EquipmentSlot.MAINHAND, bow);
        bow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
        ((CrossbowItem)bow.getItem()).performShooting(level, shooter, InteractionHand.MAIN_HAND, bow, 3, 0, null);
        var fired = shot(test, shooter);
        var saved = fired.saveWithoutId(new CompoundTag());
        fired.discard();
        shooter.setItemSlot(EquipmentSlot.MAINHAND, assemble(Fittings.core("ember_steel_crossbow")));
        var arrow = EntityType.ARROW.create(level);
        arrow.load(saved);
        arrow.setOwner(shooter);
        test.assertTrue(arrow.getPierceLevel() == 1 && level.addFreshEntity(arrow) && !arrow.isOnFire(),
            "lost piercing or adopted the new weapon");
        var blocked = EntityType.COW.create(level);
        blocked.setInvulnerable(true);
        test.assertTrue(!blocked.hurt(level.damageSources().arrow(arrow, shooter), 3)
            && !blocked.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "rejected damage applied frost");
        var cows = List.of(EntityType.COW.create(level), EntityType.COW.create(level));
        for (int i = 0; i < cows.size(); i++) {
            var cow = cows.get(i);
            cow.setPos(start(test).south(1 + i * 2).getBottomCenter());
            test.assertTrue(level.addFreshEntity(cow), "missing piercing target");
        }
        arrow.tick();
        for (var cow : cows) {
            var slow = cow.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            test.assertTrue(cow.getHealth() < cow.getMaxHealth() && slow != null && slow.getDuration() == 40
                && slow.getAmplifier() == 0 && !cow.isOnFire(), "piercing arrow lost or stacked frost");
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "ranged_traits")
    public static void emberFlameAndExtinguishing(GameTestHelper test) {
        var level = test.getLevel();
        for (int i = 0; i < 3; i++) {
            var shooter = EntityType.SKELETON.create(level);
            shooter.setPos(start(test).getBottomCenter());
            var core = Fittings.core("ember_steel_bow");
            if (i == 1) core.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolderOrThrow(Enchantments.FLAME), 1);
            var bow = assemble(core);
            shooter.setItemSlot(EquipmentSlot.MAINHAND, bow);
            var cow = EntityType.COW.create(level);
            cow.setPos(start(test).south(2).getBottomCenter());
            test.assertTrue(level.addFreshEntity(cow), "missing ember target");
            shooter.performRangedAttack(cow, 1);
            var arrow = shot(test, shooter);
            test.assertTrue(arrow.getRemainingFireTicks() == (i == 1 ? 2000 : 100)
                && bow.isEnchanted() == (i == 1), "arrow fire overwritten, added or written as a rune");
            shooter.setItemSlot(EquipmentSlot.MAINHAND, assemble(Fittings.core("frost_iron_bow")));
            if (i == 2) arrow.clearFire();
            arrow.tick();
            test.assertTrue(cow.getHealth() < cow.getMaxHealth() && !cow.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                && Math.max(0, cow.getRemainingFireTicks()) == (i == 2 ? 0 : 100), "wrong burn or hand-swap effect");
            cow.discard();
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = "ranged_traits")
    public static void coresAndDisabledShots(GameTestHelper test) {
        var level = test.getLevel();
        var shooter = EntityType.SKELETON.create(level);
        shooter.setPos(start(test).getBottomCenter());
        shooter.setItemSlot(EquipmentSlot.MAINHAND, assemble(Fittings.core("frost_iron_bow")));
        for (String kind : List.of("bow", "crossbow")) {
            for (String material : List.of("steel", "frost_iron", "ember_steel")) {
                var core = Fittings.core(material + "_" + kind);
                var expected = switch (material) {
                    case "steel" -> List.of(trait("ranged_steel", 15));
                    case "frost_iron" -> List.of(trait("frost_resilient", 20, 40), trait("ranged_frost", 2));
                    case "ember_steel" -> List.of(trait("ranged_ember", 5));
                    default -> throw new AssertionError(material);
                };
                for (var item : List.of(core, assemble(core))) {
                    var lines = new ArrayList<Component>();
                    MaterialTraits.tooltip(item, lines);
                    test.assertTrue(expected.equals(lines), "unexpected ranged traits for " + item + ": " + lines);
                }
                core.setDamageValue(core.getMaxDamage());
                var broken = assemble(core);
                var lines = new ArrayList<Component>();
                MaterialTraits.tooltip(broken, lines);
                test.assertTrue(Equipment.broken(broken) && lines.isEmpty(), "inactive shot shown");
                var arrow = new Arrow(level, shooter, new ItemStack(Items.ARROW), broken);
                var cow = EntityType.COW.create(level);
                test.assertTrue(level.addFreshEntity(arrow) && !arrow.isOnFire() && arrow.getBaseDamage() == 2
                    && cow.hurt(level.damageSources().arrow(arrow, shooter), 2)
                    && !cow.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "broken weapon or equipped bow supplied a trait");
                arrow.discard();
            }
        }
        test.succeed();
    }

    private static Component trait(String key, Object... args) {
        return Component.translatable("trait.the_ancient_souls." + key, args).withStyle(ChatFormatting.AQUA);
    }
}
