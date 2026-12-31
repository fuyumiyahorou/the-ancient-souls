package dev.theancientsouls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.trauma.Trauma;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class TraumaTests {
    private static final class Survivor extends ServerPlayer {
        Survivor(GameTestHelper test, GameProfile profile, CommonListenerCookie cookie) {
            super(test.getLevel().getServer(), test.getLevel(), profile, cookie.clientInformation());
        }

        // Embedded connections have no client to receive HUD sync. Only tick item use.
        void raiseShield() {
            startUsingItem(InteractionHand.MAIN_HAND);
            for (int i = 0; i < 6 && isUsingItem(); i++) updateUsingItem(getUseItem());
        }
    }

    private static Survivor survivor(GameTestHelper test) {
        var server = test.getLevel().getServer();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "tas-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new Survivor(test, profile, cookie);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        test.setBlock(2, 0, 2, Blocks.STONE);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        player.getInventory().clearContent();
        return player;
    }

    private static void finish(GameTestHelper test, ServerPlayer p) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
        test.succeed();
    }

    private static ItemStack fitted(String id) {
        return Equipment.assemble(Fittings.core(id), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
    }

    // Aim straight down -Z at a known height and lateral offset.
    private static boolean arrow(ServerPlayer p, double x, double y, float damage) {
        p.setYRot(0);
        p.setYHeadRot(0);
        var arrow = EntityType.ARROW.create(p.level());
        arrow.setPos(p.position().add(x, y, 1));
        arrow.setDeltaMovement(0, 0, -2);
        return p.hurt(p.damageSources().arrow(arrow, null), damage);
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void traumaTotemAndFatalFall(GameTestHelper test) {
        var p = survivor(test);
        test.runAfterDelay(65, () -> {
            PlayerState.setSouls(p, 11);
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            arrow(p, 0, 1.65, 9);
            test.assertTrue(p.isAlive() && p.getOffhandItem().isEmpty() && Trauma.hp(p, 0) == 1
                    && Trauma.hp(p, 1) == 12 && PlayerState.souls(p) == 11, "totem did not immediately stabilize head");
            // Same tick, bypass the cooldown and absorption solely to exercise the next hit.
            p.invulnerableTime = 0;
            p.setAbsorptionAmount(0);
            arrow(p, 0.25, 1, 30);
            test.assertTrue(p.isAlive() && Trauma.hp(p, 2) == 0 && Trauma.hp(p, 0) == 1, "isolated limb hit killed a survivor");
            p.invulnerableTime = 0;
            p.hurt(p.damageSources().fall(), 40);
            test.assertTrue(!p.isAlive() && Trauma.hp(p, 1) == 0 && PlayerState.souls(p) == 0, "fall did not penetrate to chest");
            test.assertTrue(!p.hurt(p.damageSources().magic(), 1), "dead player accepted a second hit");
            test.findOneEntity(EntityType.ARMOR_STAND).discard();
            finish(test, p);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void brokenShieldDoesNotBlockTwice(GameTestHelper test) {
        var p = survivor(test);
        test.runAfterDelay(65, () -> {
            var shield = fitted("shield");
            var parts = Equipment.parts(shield);
            var face = parts.getFirst();
            face.setDamageValue(face.getMaxDamage() - 2);
            p.setItemInHand(InteractionHand.MAIN_HAND, Equipment.withParts(shield, parts));
            p.raiseShield();
            arrow(p, 0, 1, 6);
            var after = Combat.stamina(p);
            test.assertTrue(Equipment.broken(p.getMainHandItem()) && Trauma.hp(p, 1) == 12 && after < 100,
                    "last block failed to protect or did not break the shield");
            p.invulnerableTime = 0;
            arrow(p, 0, 1, 6);
            test.assertTrue(Trauma.hp(p, 1) == 6 && Combat.stamina(p) == after, "broken shield blocked twice");
            finish(test, p);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void burnsAreDistributedOnce(GameTestHelper test) {
        var p = survivor(test);
        test.runAfterDelay(65, () -> {
            p.hurt(p.damageSources().campfire(), 4);
            test.assertTrue(Trauma.hp(p, 1) == 11 && Trauma.hp(p, 4) == 6.5 && Trauma.hp(p, 5) == 6.5,
                    "campfire distribution");
            p.invulnerableTime = 0;
            p.hurt(p.damageSources().lava(), 4);
            test.assertTrue(Trauma.hp(p, 0) == 8 && Trauma.hp(p, 1) == 10
                    && Trauma.hp(p, 2) == 5.5 && Trauma.hp(p, 3) == 5.5
                    && Trauma.hp(p, 4) == 5.5 && Trauma.hp(p, 5) == 5.5, "lava distribution");
            finish(test, p);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void traumaShieldAndArmor(GameTestHelper test) {
        var p = survivor(test);
        test.runAfterDelay(65, () -> {
            p.setItemInHand(InteractionHand.MAIN_HAND, fitted("shield"));
            p.raiseShield();
            float before = Combat.stamina(p);
            test.assertTrue(p.isBlocking(), "shield did not raise");
            arrow(p, 0, 1, 6);
            test.assertTrue(Combat.stamina(p) < before && Trauma.hp(p, 1) == 12, "blocked damage reached chest");
            p.stopUsingItem();
            p.invulnerableTime = 0;
            var chest = fitted("iron_chestplate");
            var helmet = fitted("iron_helmet");
            p.setItemSlot(EquipmentSlot.CHEST, chest);
            p.setItemSlot(EquipmentSlot.HEAD, helmet);
            PlayerState.setSkill(p, "defense", 30);
            test.assertTrue(Trauma.max(p,0)==9 && Trauma.max(p,1)==13 && Trauma.max(p,2)==7
                    && Trauma.max(p,3)==6 && Trauma.max(p,4)==8 && Trauma.max(p,5)==8,
                    "iron pair should add one to head, chest and left arm");
            arrow(p, 0, 1, 5);
            test.assertTrue(Math.abs(Trauma.max(p,1)-Trauma.hp(p,1)-3.2f)<0.01f && chest.isDamaged() && !helmet.isDamaged(),
                    "chest hit used wrong armor or durability");
            finish(test, p);
        });
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void traumaContinuousDamage(GameTestHelper test) {
        var p = survivor(test);
        test.runAfterDelay(65, () -> {
            p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 200));
            p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 200));
            arrow(p, 0, 1, 5);
            test.assertTrue(p.getAbsorptionAmount() == 0 && Trauma.hp(p, 1) == 12, "absorbed damage leaked");
            test.assertTrue(!arrow(p, 0, 1, 4), "weaker repeat hit bypassed immunity");
            arrow(p, 0, 1, 10);
            test.assertTrue(Math.abs(Trauma.hp(p, 1) - 8) < 0.01f, "repeat hit failed to subtract first hit before resistance");
            finish(test, p);
        });
    }

    @GameTest(template = "empty")
    public static void traumaPotionAndRest(GameTestHelper test) {
        var p = survivor(test);
        var v = PlayerState.vitals(p);
        v.putFloat("hp_head", 1);
        v.putFloat("hp_left_leg", 0);
        v.putFloat("hp_right_arm", 3);
        p.setOnGround(true);
        var tick = new PlayerTickEvent.Post(p);
        int start = p.tickCount;
        for (int i = 0; i <= 100; i++) {
            p.tickCount = start + i;
            Trauma.recover(tick);
        }
        test.assertTrue(Trauma.hp(p, 0) == 1 && Trauma.hp(p, 4) == 0 && Trauma.hp(p, 3) == 3.5f,
                "rest should only heal minor wounds");
        MobEffects.HEAL.value().applyInstantenousEffect(null, null, p, 0, 1);
        test.assertTrue(Trauma.hp(p, 0) == 5 && Trauma.hp(p, 4) == 0, "instant healing was lost or duplicated");
        p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 50));
        Trauma.regeneration(new PlayerTickEvent.Pre(p));
        test.assertTrue(Trauma.hp(p, 4) == 1 && p.getHealth() == p.getMaxHealth(), "regeneration failed at full vanilla health");
        finish(test, p);
    }

    @GameTest(template = "empty")
    public static void sixPartMigration(GameTestHelper test) {
        var p = survivor(test);
        var v = PlayerState.vitals(p);
        v.putFloat("hp_left_leg", 6);
        v.putFloat("hp_left_foot", 1);
        v.putFloat("hp_right_foot", 3);
        v.putInt("treat_target", 7);
        v.putInt("care_4", 1);
        v.putInt("care_6", 2);
        Trauma.migrate(v);
        Trauma.migrate(v);
        test.assertTrue(Trauma.count() == 6 && Trauma.hp(p, 4) == 3 && Trauma.hp(p, 5) == 7
                && Math.abs(Trauma.displayedHealth(p) - p.getMaxHealth()*42/48f) < 0.01f,
                "foot damage was lost or applied twice");
        test.assertTrue(!v.contains("hp_left_foot") && !v.contains("hp_right_foot") && !v.contains("care_6")
                && v.getInt("care_4") == 3 && v.getInt("treat_target") == 5, "treatment was not migrated");
        finish(test, p);
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void sixPartLowerArmor(GameTestHelper test) {
        var p = survivor(test);
        test.runAfterDelay(65, () -> {
            var boots = fitted("iron_boots");
            var pants = fitted("iron_leggings");
            p.setItemSlot(EquipmentSlot.LEGS, pants);
            p.setItemSlot(EquipmentSlot.FEET, boots);
            PlayerState.setSkill(p, "defense", 30);
            arrow(p, 0.15, 0.13, 5);
            test.assertTrue(Math.abs(Trauma.hp(p, 4) - 3.6f) < 0.01f && boots.isDamaged() && !pants.isDamaged(),
                    "ankle hit did not use just the boots to protect the left leg");
            int bootWear = boots.getDamageValue();
            p.invulnerableTime = 0;
            arrow(p, -0.15, 0.55, 5);
            test.assertTrue(Math.abs(Trauma.hp(p, 5) - 4.5f) < 0.01f && boots.getDamageValue() == bootWear
                    && pants.isDamaged(), "upper leg hit did not use just the leggings to protect the right leg");
            finish(test, p);
        });
    }

    @GameTest(template = "empty")
    public static void traumaSelfRescue(GameTestHelper test) {
        var p = survivor(test);
        var v = PlayerState.vitals(p);
        var stone = Blocks.STONE.defaultBlockState();
        float speed = p.getDigSpeed(stone, p.blockPosition());
        v.putFloat("hp_left_arm", 0);
        v.putFloat("hp_right_arm", 0);
        test.assertTrue(speed > 0 && Math.abs(p.getDigSpeed(stone, p.blockPosition()) - speed * 0.1f) < 0.0001f, "wrong mining penalty");
        var cow = EntityType.COW.create(test.getLevel());
        float hp = cow.getHealth();
        cow.hurt(p.damageSources().playerAttack(p), 5);
        test.assertTrue(hp - cow.getHealth() == 0.5f, "wrong melee penalty");
        for (String id : new String[]{"shield", "bow"}) {
            p.setItemInHand(InteractionHand.MAIN_HAND, fitted(id));
            p.startUsingItem(InteractionHand.MAIN_HAND);
            test.assertTrue(!p.isUsingItem(), "disabled arms allowed " + id);
        }
        var crossbow = fitted("crossbow");
        crossbow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(new ItemStack(Items.ARROW)));
        p.setItemInHand(InteractionHand.MAIN_HAND, crossbow);
        test.assertTrue(NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickItem(p, InteractionHand.MAIN_HAND)).isCanceled(),
                "preloaded crossbow bypassed disabled arms");
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.APPLE));
        p.startUsingItem(InteractionHand.MAIN_HAND);
        test.assertTrue(p.isUsingItem(), "disabled arms prevented eating");
        p.stopUsingItem();
        var bandage = Trauma.BANDAGE.toStack();
        p.setItemInHand(InteractionHand.MAIN_HAND, bandage);
        test.assertTrue(!Milestone.TREAT.done(p), "selection started treatment before use");
        p.setShiftKeyDown(true);
        bandage.use(p.level(), p, InteractionHand.MAIN_HAND);
        bandage.use(p.level(), p, InteractionHand.MAIN_HAND);
        test.assertTrue(!bandage.isEmpty(), "selection spent a bandage");
        test.assertTrue(!Milestone.TREAT.done(p), "selecting a wound completed treatment");
        p.setShiftKeyDown(false);
        bandage.use(p.level(), p, InteractionHand.MAIN_HAND);
        p.tickCount = 20;
        Trauma.recover(new PlayerTickEvent.Post(p));
        test.assertTrue(bandage.isEmpty() && Trauma.hp(p, 2) == 0 && Trauma.hp(p, 3) == 1
                && !Trauma.armsDisabled(p), "targeted self-rescue failed");
        test.assertTrue(Milestone.TREAT.done(p), "successful bandage did not complete treatment guidance");
        finish(test, p);
    }
}
