package dev.theancientsouls.delve;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.AnvilRepairs;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.expedition.ExpeditionItems;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.traits.Linings;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DelveGearTests {
    private static FakePlayer player(GameTestHelper t) {
        var p = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "delve-gear"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(new BlockPos(1,1,1)).getBottomCenter());
        p.setShiftKeyDown(true);
        return p;
    }

    private static ItemStack craft(GameTestHelper t, int rank) {
        var level = t.getLevel();
        var reward = DelveGear.material(rank, 2);
        var gap = ItemStack.EMPTY;
        var leather = new ItemStack(Items.LEATHER);
        var thread = new ItemStack(Items.STRING);
        var echo = ExpeditionItems.ECHO_SHARD.toStack();
        var grid = switch (rank) {
            case 1 -> CraftingInput.of(3,2,List.of(leather, new ItemStack(Items.COPPER_INGOT), leather, gap, reward, gap));
            case 2 -> CraftingInput.of(2,2,List.of(reward, Materials.PLANT_FIBER.toStack(), Materials.STEEL_INGOT.toStack(), gap));
            default -> CraftingInput.of(3,3,List.of(thread, gap, thread, echo, reward, echo, gap, new ItemStack(Items.GOLD_INGOT), gap));
        };
        var holder = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow();
        var item = holder.value().assemble(grid, level.registryAccess());
        var id = BuiltInRegistries.ITEM.getKey(item.getItem());
        t.assertTrue(reward.getCount() == 2 && item.getCount() == 1
                && holder.id().equals(id.withPrefix(rank == 3 ? "accessories/" : "equipment/")), "incorrect recipe " + rank);
        reward.set(DataComponents.CUSTOM_NAME, Component.literal("kept"));
        t.assertTrue(!holder.value().matches(grid, level), "spent named relic");
        return item;
    }

    private static float hit(FakePlayer p, float amount) {
        var foe = EntityType.ZOMBIE.create(p.level());
        var result = new LivingDamageEvent.Pre(p, new DamageContainer(p.damageSources().mobAttack(foe), amount));
        NeoForge.EVENT_BUS.post(result);
        return result.getNewDamage();
    }

    @GameTest(template = "empty", batch = "delve_gear")
    public static void bastionBrace(GameTestHelper t) {
        var p = player(t);
        var lining = craft(t, 1);
        t.assertTrue(lining.is(Linings.BASTION.get()) && PartGrades.key(lining).equals("rock_shell")
                && !EquipmentTemplate.AXE.accepts(2, lining), "lining role");
        lining.setDamageValue(lining.getMaxDamage());
        var chest = Equipment.assemble(Fittings.core("iron_chestplate"), new ItemStack(Items.STICK), lining);
        p.setItemSlot(EquipmentSlot.CHEST, chest);
        t.assertTrue(hit(p, 6) == 6 && Combat.stamina(p) == 100, "broken lining triggered");
        var restored = AnvilRepairs.options(chest, new ItemStack(Items.LEATHER, 2)).getFirst().result();
        p.setItemSlot(EquipmentSlot.CHEST, restored);
        p.setItemSlot(EquipmentSlot.FEET, Equipment.assemble(Fittings.core("iron_boots"),
                new ItemStack(Items.STICK), Linings.BASTION.toStack()));
        t.assertTrue(hit(p, 3) == 3 && hit(p, 6) == 4 && hit(p, 6) == 6 && Combat.stamina(p) == 85,
                "brace stacked, ignored threshold or failed cooldown");
        t.succeed();
    }

    @GameTest(template = "empty", batch = "delve_gear")
    public static void censerDagger(GameTestHelper t) {
        var p = player(t);
        var grip = craft(t, 2);
        var dagger = Equipment.create("dagger", "iron");
        var parts = Equipment.parts(dagger);
        parts.set(1, grip);
        dagger = Equipment.withParts(dagger, parts);
        t.assertTrue(PartGrades.key(grip).equals("steel") && Equipment.gripWeight(dagger) == 2
                && !EquipmentTemplate.SPEAR.accepts(1, grip), "invalid grip or material");
        p.setItemSlot(EquipmentSlot.MAINHAND, dagger);
        var enemy = EntityType.ZOMBIE.create(t.getLevel());
        enemy.setPos(p.position().add(0, 0, 1));
        enemy.hurt(p.damageSources().playerAttack(p), 1);
        t.assertTrue(!enemy.isOnFire() && Combat.stamina(p) == 100, "unprimed burn");
        enemy.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN,60));
        enemy.invulnerableTime = 0;
        enemy.hurt(p.damageSources().playerAttack(p), 1);
        t.assertTrue(!enemy.isOnFire() && Combat.stamina(p) == 100, "untrained burn");
        PlayerState.setSkill(p, "attack", Equipment.level(dagger));
        enemy.invulnerableTime = 0;
        enemy.hurt(p.damageSources().playerAttack(p), 1);
        t.assertTrue(enemy.getRemainingFireTicks() == 160 && Combat.stamina(p) == 92, "failed to ignite slowed target");
        enemy.clearFire();
        enemy.invulnerableTime = 0;
        enemy.hurt(p.damageSources().playerAttack(p), 1);
        t.assertTrue(!enemy.isOnFire() && Combat.stamina(p) == 92, "repeated ignition");
        grip.setDamageValue(grip.getMaxDamage());
        var broken = Equipment.withParts(dagger, parts);
        var fixed = AnvilRepairs.options(broken, Materials.STEEL_INGOT.toStack(2)).getFirst();
        t.assertTrue(Equipment.broken(broken) && !Equipment.broken(fixed.result()), "grip break or repair");
        t.succeed();
    }

    @GameTest(template = "empty", batch = "delve_gear")
    public static void starLaunch(GameTestHelper t) {
        var p = player(t);
        var charm = craft(t, 3);
        var rack = NonNullList.withSize(Accessories.SIZE, ItemStack.EMPTY);
        rack.set(3, charm);
        t.assertTrue(Accessories.decode(p, Accessories.encode(p, rack)) == null, "charm accepted as ring");
        rack.set(3, ItemStack.EMPTY);
        rack.set(2, charm);
        Accessories.replace(p, Accessories.encode(p, rack));
        p.setOnGround(true);
        PlayerState.vitals(p).putFloat("stamina",0);
        PlayerState.permanent(p).putLong("realm_anchor", p.level().getGameTime()+2400);
        p.jumpFromGround();
        t.assertTrue(p.hasEffect(MobEffects.SLOW_FALLING) && p.getDeltaMovement().y >= .85 && Combat.stamina(p) == 0
                && PlayerState.permanent(p).getLong("delve_vault") == p.level().getGameTime()+400,
                "jump failed while exhausted or shared a cooldown");
        PlayerState.vitals(p).putFloat("stamina",100);
        p.removeEffect(MobEffects.SLOW_FALLING);
        p.setDeltaMovement(0,0,0);
        p.setOnGround(true);
        p.jumpFromGround();
        t.assertTrue(!p.hasEffect(MobEffects.SLOW_FALLING) && Combat.stamina(p) == 100, "launch cooldown bypass");
        t.succeed();
    }
}
