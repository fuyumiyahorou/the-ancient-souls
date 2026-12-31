package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.Trauma;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SwordGuardTests {
    private static final class Defender extends ServerPlayer {
        Defender(GameTestHelper test, GameProfile profile, CommonListenerCookie cookie) {
            super(test.getLevel().getServer(), test.getLevel(), profile, cookie.clientInformation());
        }

        void useSword() {
            getMainHandItem().use(level(), this, InteractionHand.MAIN_HAND);
            for (int i = 0; i < 5 && isUsingItem(); i++) updateUsingItem(getUseItem());
        }

        void shoot() {
            invulnerableTime = 0;
            setYRot(0);
            setYHeadRot(0);
            var arrow = EntityType.ARROW.create(level());
            arrow.setPos(position().add(0, 1, 1));
            arrow.setDeltaMovement(0, 0, -2);
            hurt(damageSources().arrow(arrow, null), 6);
        }
    }

    private static ItemStack sword(int remaining) {
        var guard = Equipment.guard("iron");
        guard.setDamageValue(guard.getMaxDamage() - remaining);
        return EquipmentTemplate.SWORD.assemble(List.of(Equipment.head("sword", "iron"),
                new ItemStack(Items.STICK), guard, new ItemStack(Items.STRING)));
    }

    @GameTest(template = "empty")
    public static void guardUsePriority(GameTestHelper test) {
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var hand = InteractionHand.MAIN_HAND;
        var blade = sword(30);
        player.setItemInHand(hand, blade);
        for (var off : List.of(new ItemStack(Items.APPLE), Equipment.guard("stone"), Equipment.FIELD_PATCH.toStack())) {
            player.setItemInHand(InteractionHand.OFF_HAND, off);
            test.assertTrue(blade.use(test.getLevel(), player, hand).getResult() == InteractionResult.PASS
                && !player.isUsingItem(), "sword intercepted offhand use");
        }
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        for (var item : List.of(sword(0), Equipment.create("sword", "iron"))) {
            player.setItemInHand(hand, item);
            test.assertTrue(item.use(test.getLevel(), player, hand).getResult() == InteractionResult.PASS
                && !item.canPerformAction(ItemAbilities.SHIELD_BLOCK)
                && item.canPerformAction(ItemAbilities.SWORD_SWEEP), "missing guard blocked or stopped attacks");
        }
        test.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void guardBlockAndRepair(GameTestHelper test) {
        var profile = new GameProfile(UUID.randomUUID(), "tas-guard");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new Defender(test, profile, cookie);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        var players = test.getLevel().getServer().getPlayerList();
        players.placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        test.setBlock(2, 0, 2, Blocks.STONE);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        player.getInventory().clearContent();
        test.runAfterDelay(65, () -> {
            try {
                var vitals = PlayerState.vitals(player);
                vitals.putFloat("stamina", 1);
                var blade = sword(7);
                player.setItemInHand(InteractionHand.MAIN_HAND, blade);
                player.useSword();
                test.assertTrue(player.isBlocking(), "intact guard did not raise");
                player.shoot();
                test.assertTrue(Trauma.hp(player, 1) == 12 && Combat.stamina(player) == 5
                    && blade.getDamageValue() == 7 && Equipment.inactive(Equipment.parts(blade).get(3))
                    && !player.isBlocking() && blade.canPerformAction(ItemAbilities.SWORD_SWEEP),
                    "last block, stamina, wear or subsequent attack ability");
                vitals.putFloat("stamina", 100);
                player.shoot();
                test.assertTrue(Trauma.hp(player, 1) == 6 && Combat.stamina(player) == 100, "broken guard blocked twice");
                player.stopUsingItem();
                var repaired = FieldRepair.preview(blade, Equipment.FIELD_PATCH.toStack());
                test.assertTrue(repaired != null && repaired.index() == 3, "guard repair unavailable");
                player.setItemInHand(InteractionHand.MAIN_HAND, repaired.result());
                vitals.putFloat("stamina", 0);
                player.useSword();
                test.assertTrue(!player.isUsingItem(), "exhausted defender blocked");
                vitals.putFloat("stamina", 100);
                vitals.putFloat("hp_left_arm", 0);
                vitals.putFloat("hp_right_arm", 0);
                player.useSword();
                test.assertTrue(!player.isUsingItem(), "disabled arms blocked");
                vitals.putFloat("hp_left_arm", 6);
                player.useSword();
                player.shoot();
                test.assertTrue(player.isBlocking() && Trauma.hp(player, 1) == 6 && Combat.stamina(player) < 100,
                    "repaired guard did not protect the chest");
            } finally {
                player.disconnect();
                players.remove(player);
            }
            test.succeed();
        });
    }
}
