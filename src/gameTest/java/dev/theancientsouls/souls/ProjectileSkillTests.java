package dev.theancientsouls.souls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ProjectileSkillTests {
    private static ItemStack assemble(String id) {
        return Equipment.assemble(Fittings.core(id), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    @GameTest(template = "site", batch = "skill_shots")
    public static void tridentFollowsLaunchPreview(GameTestHelper test) {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Thrower"));
        var start = test.absolutePos(new BlockPos(8, 5, 8));
        player.setPos(start.getBottomCenter());
        var weapon = assemble("trident");
        player.setItemSlot(EquipmentSlot.MAINHAND, weapon);
        int required = Equipment.level(weapon);
        test.assertTrue(required > 1, "missing trident requirement");
        for (int rank : new int[]{required - 1, required}) {
            PlayerState.setSkill(player, "attack", rank);
            var view = SkillPreview.of(player, 0);
            int percent = view.changes().stream().filter(c -> c.key().equals("damage")).findFirst().orElseThrow().before();
            test.assertTrue(percent == (rank == required ? 100 : 90), "wrong trident preview");
            var thrown = new ThrownTrident(level, player, weapon.copy());
            test.assertTrue(level.addFreshEntity(thrown), "trident launch failed");
            var saved = thrown.saveWithoutId(new CompoundTag());
            thrown.discard();
            PlayerState.setSkill(player, "attack", rank == required ? 1 : required);
            var copy = EntityType.TRIDENT.create(level);
            copy.load(saved);
            copy.setOwner(player);
            copy.setPos(start.getCenter());
            copy.setDeltaMovement(0, 0, 3);
            var cow = EntityType.COW.create(level);
            cow.setPos(start.south(2).getBottomCenter());
            test.assertTrue(level.addFreshEntity(cow) && level.addFreshEntity(copy), "missing impact fixture");
            float before = cow.getHealth();
            level.tickNonPassenger(copy);
            test.assertTrue(Math.abs(before - cow.getHealth() - 8f * percent / 100) < .001f,
                    "thrown damage changed after transfer or level change");
            copy.discard();
            cow.discard();
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "skill_shots")
    public static void oncePerArrowAcrossTransfer(GameTestHelper test) {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Archer"));
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        player.setYRot(0);
        player.setXRot(0);
        PlayerState.setPerk(player, "agility", 5);
        var shot = new Arrow(level, player, new ItemStack(Items.ARROW), assemble("steel_bow"));
        shot.shoot(.08, 0, 1, 2, 0);
        var launch = new EntityJoinLevelEvent(shot, level, false);
        double base = shot.getBaseDamage();
        var direction = shot.getDeltaMovement();
        Specialties.aim(launch);
        double damage = shot.getBaseDamage();
        var adjusted = shot.getDeltaMovement();
        test.assertTrue(damage < base && adjusted.x < direction.x, "aim and penalty must both apply");
        Specialties.aim(launch);
        test.assertTrue(shot.getBaseDamage() == damage && adjusted.equals(shot.getDeltaMovement()),
                "zero-tick transfer compounded aim or penalty");
        test.succeed();
    }
}
