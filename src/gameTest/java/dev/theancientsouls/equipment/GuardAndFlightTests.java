package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.traits.MaterialTraits;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class GuardAndFlightTests {
    @GameTest(template = "empty", batch = "guard_and_flight")
    public static void weaponsmithSellsGuard(GameTestHelper test) {
        var smith = new Villager(EntityType.VILLAGER, test.getLevel());
        var pool = VillagerTrades.TRADES.get(VillagerProfession.WEAPONSMITH).get(2);
        test.assertTrue(Arrays.stream(pool).filter(listing -> listing == GuardTrades.GUARD).count() == 1,
                "missing or duplicate guard trade");
        var offer = GuardTrades.GUARD.getOffer(smith, smith.getRandom());
        var emeralds = new ItemStack(Items.EMERALD, 3);
        test.assertTrue(offer.take(emeralds, ItemStack.EMPTY) && emeralds.isEmpty()
                && ItemStack.matches(offer.assemble(), Equipment.guard("iron")), "wrong price or guard");
        test.succeed();
    }

    @GameTest(template = "den_site", batch = "guard_and_flight")
    public static void noviceElytraAndRocketRecovery(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var at = new BlockPos(6, 2, 6);
        test.setBlock(at.below(), Blocks.STONE);
        var start = test.absolutePos(at).getBottomCenter();
        var profile = new GameProfile(UUID.randomUUID(), "WingTester");
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        try {
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(start.add(0, 7, 0));
            player.setOnGround(false);
            player.setYRot(0);
            player.setXRot(0);
            var chest = EquipmentSlot.CHEST;
            var armor = Equipment.assemble(Fittings.core("ember_steel_chestplate"),
                    Items.STICK.getDefaultInstance(), Bosses.EMBER.toStack());
            player.setItemSlot(chest, armor);
            test.assertTrue(PlayerState.skill(player, "defense") == 1 && LocalArmor.reduction(player, chest) > 0
                    && MaterialTraits.outfit(player).heat() > 0 && !player.tryToStartFallFlying(), "invalid novice armor");
            var wings = new ItemStack(Items.ELYTRA);
            wings.setDamageValue(38);
            wings.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                    .getHolderOrThrow(Enchantments.UNBREAKING), 2);
            var saved = wings.copy();
            player.setItemInHand(InteractionHand.MAIN_HAND, wings);
            player.inventoryMenu.clicked(6, player.getInventory().selected, net.minecraft.world.inventory.ClickType.SWAP, player);
            test.assertTrue(ItemStack.matches(player.getItemBySlot(chest), saved)
                    && ItemStack.matches(player.getMainHandItem(), armor) && LocalArmor.reduction(player, chest) == 0
                    && MaterialTraits.outfit(player).heat() == 0, "swap retained defense or lining");
            player.setDeltaMovement(0, -.35, .15);
            test.assertTrue(player.tryToStartFallFlying(), "novice could not deploy wings");
            double z = player.getZ();
            player.travel(Vec3.ZERO);
            test.assertTrue(player.isFallFlying() && player.getZ() > z && player.getDeltaMovement().y > -.35,
                    "gliding did not convert descent to forward motion");
            var hand = InteractionHand.OFF_HAND;
            player.setItemInHand(hand, new ItemStack(Items.FIREWORK_ROCKET));
            test.assertTrue(player.getItemInHand(hand).use(level, player, hand).getResult().consumesAction()
                    && player.getItemInHand(hand).isEmpty(), "rocket was not consumed");
            var rockets = level.getEntitiesOfClass(FireworkRocketEntity.class, player.getBoundingBox().inflate(2));
            test.assertTrue(rockets.size() == 1, "missing rocket");
            double speed = player.getDeltaMovement().z;
            var rocket = rockets.getFirst();
            rocket.tick();
            rocket.discard();
            test.assertTrue(player.getDeltaMovement().z > speed, "no forward boost");
            player.stopFallFlying();
            player.setPos(start);
            player.setDeltaMovement(Vec3.ZERO);
            player.setOnGround(true);
            player.kill();
            player.connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            var revived = player.connection.player;
            test.assertTrue(revived != player && revived.getInventory().isEmpty(), "bad respawn");
            revived.setPos(start);
            server.getCommands().performPrefixedCommand(revived.createCommandSourceStack(), "remains swap 1 0");
            test.assertTrue(ItemStack.matches(revived.getItemBySlot(chest), saved)
                    && revived.getInventory().countItem(Items.ELYTRA) == 1
                    && ItemStack.matches(revived.getMainHandItem(), armor), "recovery changed enchanted wings or armor");
        } finally {
            var active = player.connection.player;
            active.disconnect();
            server.getPlayerList().remove(active);
            channel.finishAndReleaseAll();
        }
        test.succeed();
    }
}
