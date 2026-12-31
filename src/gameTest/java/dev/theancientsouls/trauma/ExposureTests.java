package dev.theancientsouls.trauma;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ExposureTests {
    private static void survivor(GameTestHelper test, Consumer<ServerPlayer> check) {
        var server = test.getLevel().getServer();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "tas-exp-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        test.setBlock(2, 0, 1, Blocks.STONE);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 1)).getBottomCenter());
        player.setYRot(0);
        test.runAfterDelay(65, () -> {
            try {
                check.accept(player);
            } finally {
                player.disconnect();
                server.getPlayerList().remove(player);
            }
            test.succeed();
        });
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void grazingArrowUsesContactHeight(GameTestHelper test) {
        survivor(test, player -> {
            var arrow = EntityType.ARROW.create(player.level());
            // Start at head height. The whole flight misses the exact box by
            // 0.10 blocks, but hits the vanilla collision margin at leg height.
            arrow.setPos(player.position().add(.4, 1.75, 2));
            arrow.setDeltaMovement(0, -2, -2);
            arrow.tick();
            test.assertTrue(arrow.isRemoved() && Trauma.hp(player, 0) == 8 && Trauma.hp(player, 4) < 8
                && Trauma.hp(player, 5) == 8, "descending arrow used start height or wrong leg");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 140)
    public static void blastBehindLowWallSpendsOneBudget(GameTestHelper test) {
        survivor(test, player -> {
            test.setBlock(2, 1, 2, Blocks.STONE);
            var leggings = Equipment.assemble(Fittings.core("iron_leggings"),
                new ItemStack(Items.STICK), new ItemStack(Items.STRING));
            player.setItemSlot(EquipmentSlot.LEGS, leggings);
            var blast = new DamageSource(player.damageSources().explosion(null, null).typeHolder(),
                player.position().add(0, 1.2, 2));
            test.assertTrue(player.hurt(blast, 6), "covered blast rejected");
            // The wall hides both legs. The remaining .60 of the original
            // weights gets the full six points, with no wear on the leggings.
            float[] expected = {1.5f, 2.5f, 1, 1, 0, 0};
            for (int i = 0; i < expected.length; i++)
                test.assertTrue(Math.abs(Trauma.max(i) - Trauma.hp(player, i) - expected[i]) < .001f,
                    "incorrect covered blast share for part " + i);
            test.assertTrue(!leggings.isEmpty() && !leggings.isDamaged(), "covered leggings wore out");
            player.invulnerableTime = 0;
            test.setBlock(2, 1, 2, Blocks.AIR);
            test.assertTrue(player.hurt(blast, 2) && leggings.isDamaged()
                && Trauma.hp(player, 4) < 8 && Trauma.hp(player, 5) < 8, "uncovered legs still sheltered");
        });
    }
}
