package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.Trauma;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ImpactArmorTests {
    private static ItemStack armor(String material) {
        return Equipment.assemble(Fittings.core(material + "_chestplate"), new ItemStack(Items.STICK),
                new ItemStack(Items.STRING));
    }

    @GameTest(template = "empty")
    public static void scuteAndToughness(GameTestHelper test) {
        var chest = armor("rock_shell");
        var scute = LocalArmor.describe(null, chest, EquipmentSlot.CHEST);
        var bronze = LocalArmor.describe(null, armor("bronze"), EquipmentSlot.CHEST);
        test.assertTrue(scute.shell() && scute.reduction() == bronze.reduction()
                && scute.reduction(10, false) < scute.reduction()
                && scute.reduction(10, false) > bronze.reduction(10, false)
                && scute.reduction(10, true) > scute.reduction(10, false), "impact or toughness missing");
        chest.setDamageValue(chest.getMaxDamage() - 1);
        var broken = LocalArmor.describe(null, chest, EquipmentSlot.CHEST);
        test.assertTrue(broken.knockback() == 0 && broken.reduction(10, true) == 0 && broken.toughness() == 0
                && chest.getAttributeModifiers().modifiers().isEmpty(), "broken shell retained protection");
        var repaired = AnvilRepairs.options(chest, new ItemStack(KitArmor.shell(), 2)).getFirst().result();
        test.assertTrue(LocalArmor.describe(null, repaired, EquipmentSlot.CHEST).equals(scute), "shell repair failed");
        test.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void heavyHitUsesOneSlot(GameTestHelper test) {
        hit(test, "arrow");
    }

    @GameTest(template = "empty", batch = "blast_plates", timeoutTicks = 140)
    public static void breachAppliesOnceToHeavyHit(GameTestHelper test) {
        hit(test, "breach");
    }

    @GameTest(template = "empty", batch = "blast_plates", timeoutTicks = 140)
    public static void bypassSkipsHeavyArmor(GameTestHelper test) {
        hit(test, "bypass");
    }

    private static void hit(GameTestHelper test, String mode) {
        var profile = new GameProfile(UUID.randomUUID(), "tas-" + mode);
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var level = test.getLevel();
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var players = level.getServer().getPlayerList();
        players.placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        test.setBlock(2, 0, 2, Blocks.STONE);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        player.getInventory().clearContent();
        PlayerState.setSkill(player, "defense", 30);
        var chest = armor("rock_shell");
        player.setItemSlot(EquipmentSlot.CHEST, chest);
        var helmet = Equipment.assemble(Fittings.core("diamond_helmet"), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        player.setItemSlot(EquipmentSlot.HEAD, helmet);
        test.runAfterDelay(65, () -> {
            try {
                player.doTick();
                test.assertTrue(Math.abs(player.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) - .1) < .0001,
                        "knockback resistance missing or duplicated");
                player.setYRot(0);
                float reduction = (7.5f - 5 / 2.375f) / 25;
                boolean bypass = mode.equals("bypass");
                if (mode.equals("arrow")) {
                    var arrow = EntityType.ARROW.create(level);
                    arrow.setPos(player.position().add(0, 1, 1));
                    arrow.setDeltaMovement(0, 0, -2);
                    player.hurt(player.damageSources().arrow(arrow, null), 10);
                } else {
                    var hitter = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "tas-striker"));
                    hitter.setPos(player.position().add(0, -.55, 2));
                    hitter.setYRot(180);
                    hitter.setXRot(0);
                    PlayerState.setSkill(hitter, "attack", 30);
                    var mace = Equipment.assemble(Fittings.core("mace"), new ItemStack(Items.STICK), new ItemStack(Items.STRING));
                    mace.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                            .getHolderOrThrow(Enchantments.BREACH), 1);
                    hitter.setItemSlot(EquipmentSlot.MAINHAND, mace);
                    var type = bypass ? DamageTypes.MAGIC : DamageTypes.PLAYER_ATTACK;
                    // Keep the weapon-bearing direct entity and omit kill credit. The test
                    // server disables PvP, which would reject the hit before armor runs.
                    var source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                            .getHolderOrThrow(type), hitter, null);
                    test.assertTrue(source.is(DamageTypeTags.BYPASSES_ARMOR) == bypass
                            && source.getWeaponItem() == mace && !mace.isEmpty(), "invalid breach fixture");
                    player.hurt(source, 10);
                    reduction = bypass ? 0 : reduction - .15f;
                }
                float expected = 12 - 10 * (1 - reduction);
                test.assertTrue(Math.abs(Trauma.hp(player, 1) - expected) < .001 && Trauma.hp(player, 0) == 8
                        && !helmet.isDamaged() && chest.isDamaged() != bypass,
                        mode + " expected " + expected + " chest hp, got " + Trauma.hp(player, 1)
                                + ", chest wear " + chest.getDamageValue());
            } finally {
                player.disconnect();
                players.remove(player);
                channel.finishAndReleaseAll();
            }
            test.succeed();
        });
    }
}
