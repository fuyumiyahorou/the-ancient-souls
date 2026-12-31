package dev.theancientsouls.equipment;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.materials.Materials;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LocalArmorTests {
    private static final String BATCH = "local_armor";

    private static ItemStack armor(String id, ItemStack lining) {
        return Equipment.assemble(Fittings.core(id), new ItemStack(Items.STICK), lining);
    }

    private static FakePlayer mock(GameTestHelper test) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "tas-local-armor"));
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void near(GameTestHelper test, float actual, float expected, String message) {
        test.assertTrue(Math.abs(actual - expected) < 0.001f, message + ": " + actual + " != " + expected);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void wornPiecesOnlyProtectTheirOwnSlots(GameTestHelper test) {
        var player = mock(test);
        PlayerState.setSkill(player, "defense", 30);
        var head = armor("iron_helmet", new ItemStack(Items.STRING));
        var chest = armor("iron_chestplate", new ItemStack(Items.LEATHER));
        var legs = armor("iron_leggings", Materials.SINEW.toStack());
        var feet = armor("iron_boots", Materials.AETHER_CRYSTAL.toStack());
        player.setItemSlot(EquipmentSlot.HEAD, head);
        player.setItemSlot(EquipmentSlot.CHEST, chest);
        player.setItemSlot(EquipmentSlot.LEGS, legs);
        player.setItemSlot(EquipmentSlot.FEET, feet);
        var headContribution = LocalArmor.describe(player, head, EquipmentSlot.HEAD);
        var chestContribution = LocalArmor.describe(player, chest, EquipmentSlot.CHEST);
        var legContribution = LocalArmor.describe(player, legs, EquipmentSlot.LEGS);
        var footContribution = LocalArmor.describe(player, feet, EquipmentSlot.FEET);
        test.assertTrue(headContribution.plate() == 2 && headContribution.lining() == 0
            && chestContribution.plate() == 6 && chestContribution.lining() == 1
            && legContribution.plate() == 5 && legContribution.lining() == 1
            && footContribution.plate() == 2 && footContribution.lining() == 2,
            "plate or lining points were assigned to the wrong body slot");
        near(test, LocalArmor.reduction(player, EquipmentSlot.HEAD), 0.12f, "head reduction");
        near(test, LocalArmor.reduction(player, EquipmentSlot.CHEST), 0.42f, "chest reduction");
        near(test, LocalArmor.reduction(player, EquipmentSlot.LEGS), 0.36f, "upper leg reduction");
        near(test, LocalArmor.reduction(player, EquipmentSlot.FEET), 0.24f, "ankle reduction");
        player.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        near(test, LocalArmor.reduction(player, EquipmentSlot.CHEST), 0, "removed chestplate still protects");
        near(test, LocalArmor.reduction(player, EquipmentSlot.HEAD), 0.12f, "removing chest changed helmet");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void previewsIncludeLegacyAndRejectWrongSlotAndElytra(GameTestHelper test) {
        var chest = armor("iron_chestplate", Materials.PLANT_FIBER.toStack());
        var fiber = LocalArmor.describe(null, chest, EquipmentSlot.CHEST);
        test.assertTrue(fiber.plate() == 6 && fiber.lining() == 0 && fiber.efficiency() == 100,
            "plant fiber added armor or preview applied an absent wearer's skill");
        var old = armor("iron_chestplate", new ItemStack(Items.STRING));
        old.set(Equipment.PARTS.get(), ItemContainerContents.fromItems(List.of(
            Fittings.core("iron_chestplate"), new ItemStack(Items.STICK), new ItemStack(Items.LEATHER))));
        var legacy = LocalArmor.describe(null, old, EquipmentSlot.CHEST);
        test.assertTrue(legacy.plate() == 6 && legacy.lining() == 1 && !legacy.liningBroken(),
            "legacy plain leather lining was ignored");
        var trophy = LocalArmor.describe(null, armor("iron_chestplate", Bosses.WIND.toStack()), EquipmentSlot.CHEST);
        test.assertTrue(trophy.lining() == 2, "guardian lining did not grant two points");
        test.assertTrue(LocalArmor.describe(null, old, EquipmentSlot.HEAD).reduction() == 0
            && LocalArmor.describe(null, old, EquipmentSlot.BODY).reduction() == 0
            && LocalArmor.describe(null, new ItemStack(Items.ELYTRA), EquipmentSlot.CHEST).reduction() == 0,
            "wrong slot, body slot or vanilla elytra gave local defense");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void brokenCoreStopsLiningAndRepairRestoresBoth(GameTestHelper test) {
        var player = mock(test);
        PlayerState.setSkill(player, "defense", 30);
        var chest = armor("iron_chestplate", new ItemStack(Items.LEATHER));
        var parts = Equipment.parts(chest);
        parts.get(2).setDamageValue(parts.get(2).getMaxDamage());
        var torn = Equipment.withParts(chest, parts);
        var lining = LocalArmor.describe(player, torn, EquipmentSlot.CHEST);
        test.assertTrue(!torn.isEmpty() && lining.plate() == 6 && lining.lining() == 0
            && !lining.coreBroken() && lining.liningBroken(), "torn lining erased the plate or still protected");
        parts = Equipment.parts(chest);
        parts.getFirst().setDamageValue(parts.getFirst().getMaxDamage());
        var broken = Equipment.withParts(chest, parts);
        player.setItemSlot(EquipmentSlot.CHEST, broken);
        var stopped = LocalArmor.describe(player, broken, EquipmentSlot.CHEST);
        test.assertTrue(!broken.isEmpty() && stopped.coreBroken() && stopped.plate() == 0
            && stopped.lining() == 0 && LocalArmor.reduction(player, EquipmentSlot.CHEST) == 0,
            "broken plate still protected or left its lining active");
        var quotes = AnvilRepairs.options(broken, new ItemStack(Items.IRON_INGOT, 2));
        test.assertTrue(!quotes.isEmpty() && quotes.getFirst().index() == 0 && quotes.getFirst().units() == 2,
            "anvil did not quote a full plate repair");
        var repaired = quotes.getFirst().result();
        player.setItemSlot(EquipmentSlot.CHEST, repaired);
        var restored = LocalArmor.describe(player, repaired, EquipmentSlot.CHEST);
        test.assertTrue(!restored.coreBroken() && restored.plate() == 6 && restored.lining() == 1,
            "repair did not reactivate plate and lining");
        near(test, LocalArmor.reduction(player, EquipmentSlot.CHEST), 0.42f, "repaired chest reduction");
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void skillPenaltyBelongsOnlyToHighLevelPiece(GameTestHelper test) {
        var player = mock(test);
        var chest = armor("ember_steel_chestplate", new ItemStack(Items.LEATHER));
        var helmet = armor("iron_helmet", new ItemStack(Items.STRING));
        player.setItemSlot(EquipmentSlot.CHEST, chest);
        player.setItemSlot(EquipmentSlot.HEAD, helmet);
        PlayerState.setSkill(player, "defense", 1);
        int deficit = Equipment.deficit(player, chest);
        var low = LocalArmor.describe(player, chest, EquipmentSlot.CHEST);
        test.assertTrue(deficit > 0 && low.efficiency() == 100 - 8 * deficit
            && low.plate() == 8 && low.lining() == 1,
            "overlevel penalty changed plate points or used the wrong efficiency");
        near(test, low.reduction(), 9 * 0.06f * low.efficiency() / 100f, "overlevel chest reduction");
        var headLow = LocalArmor.describe(player, helmet, EquipmentSlot.HEAD);
        PlayerState.setSkill(player, "defense", 30);
        var high = LocalArmor.describe(player, chest, EquipmentSlot.CHEST);
        test.assertTrue(high.efficiency() == 100 && high.reduction() > low.reduction()
            && headLow.efficiency() >= low.efficiency(), "training failed to clear the penalty");
        near(test, LocalArmor.reduction(player, EquipmentSlot.CHEST), 0.54f, "trained chest reduction");
        test.succeed();
    }

    private static ServerPlayer survivor(GameTestHelper test) {
        var server = test.getLevel().getServer();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "tas-ar-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        test.setBlock(2, 0, 2, Blocks.STONE);
        player.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        player.getInventory().clearContent();
        return player;
    }

    private static void ironMaxima(GameTestHelper test,ServerPlayer player) {
        int[] expected = {10,14,7,7,9,9};
        for (int i=0;i<expected.length;i++) near(test,Trauma.max(player,i),expected[i],"iron four-piece maximum "+i);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 140)
    public static void explosionSharesOneBudgetAcrossAllRegions(GameTestHelper test) {
        var player = survivor(test);
        test.runAfterDelay(65, () -> {
            try {
                PlayerState.setSkill(player, "defense", 30);
                // A stick frame itself protects 4% of hits. Use a zero-protection connector
                // for the two plates whose wear must be deterministic in this single hit.
                var frame = Materials.HARDWOOD.toStack();
                test.assertTrue(dev.theancientsouls.traits.MaterialTraits.connectorProtection(frame) == 0,
                        "blast fixture needs an unprotected connector");
                player.setItemSlot(EquipmentSlot.HEAD, Equipment.assemble(Fittings.core("iron_helmet"), frame, new ItemStack(Items.STRING)));
                player.setItemSlot(EquipmentSlot.CHEST, armor("iron_chestplate", new ItemStack(Items.LEATHER)));
                player.setItemSlot(EquipmentSlot.LEGS, armor("iron_leggings", Materials.SINEW.toStack()));
                player.setItemSlot(EquipmentSlot.FEET, Equipment.assemble(Fittings.core("iron_boots"), frame, Materials.AETHER_CRYSTAL.toStack()));
                ironMaxima(test,player);
                test.assertTrue(player.hurt(player.damageSources().explosion(null, null), 10), "blast rejected");
                // 15/25/10/10/20/20 percent, legs use 75% leggings and 25% boots.
                float[] expected = {1.5f*.88f, 2.5f*.58f, .58f, .58f, 2*.67f, 2*.67f};
                for (int i=0; i<expected.length; i++)
                    near(test, Trauma.max(player,i)-Trauma.hp(player,i), expected[i], "blast region "+i);
                for (var stack : player.getArmorSlots()) {
                    var parts = Equipment.parts(stack);
                    // Leather and sinew can save their plate, but not the frame or the lining.
                    test.assertTrue(parts.get(1).isDamaged() && parts.get(2).isDamaged(), "missed blast wear "+stack);
                    if (parts.get(2).is(Items.STRING) || parts.get(2).is(Materials.AETHER_CRYSTAL.get()))
                        test.assertTrue(stack.isDamaged(), "undamaged unprotected plate "+stack);
                }
            } finally {
                player.disconnect();
                player.serverLevel().getServer().getPlayerList().remove(player);
            }
            test.succeed();
        });
    }

    private static void arrow(ServerPlayer player, double x, double y, float damage) {
        player.invulnerableTime = 0;
        player.setYRot(0);
        player.setYHeadRot(0);
        var arrow = EntityType.ARROW.create(player.level());
        arrow.setPos(player.position().add(x, y, 1));
        arrow.setDeltaMovement(0, 0, -2);
        player.hurt(player.damageSources().arrow(arrow, null), damage);
    }

    @GameTest(template = "empty", batch = BATCH, timeoutTicks = 140)
    public static void actualHitsUseChestHeadLegsAndElytraSeparately(GameTestHelper test) {
        var player = survivor(test);
        test.runAfterDelay(65, () -> {
            try {
                PlayerState.setSkill(player, "defense", 30);
                player.setItemSlot(EquipmentSlot.CHEST, armor("iron_chestplate", new ItemStack(Items.LEATHER)));
                player.setItemSlot(EquipmentSlot.HEAD, armor("iron_helmet", new ItemStack(Items.STRING)));
                player.setItemSlot(EquipmentSlot.LEGS, armor("iron_leggings", Materials.SINEW.toStack()));
                player.setItemSlot(EquipmentSlot.FEET, armor("iron_boots", Materials.AETHER_CRYSTAL.toStack()));
                ironMaxima(test,player);
                arrow(player, 0, 1, 5);
                near(test, Trauma.max(player,1)-Trauma.hp(player,1), 2.9f, "leather-lined chest hit");
                near(test, Trauma.hp(player, 0), 10, "chest hit damaged head");
                test.assertTrue(Equipment.parts(player.getItemBySlot(EquipmentSlot.CHEST)).get(1).isDamaged()
                    && !player.getItemBySlot(EquipmentSlot.HEAD).isDamaged(),
                    "chest impact did not wear its fitting or damaged the untouched helmet");
                arrow(player, 0, 1.65, 5);
                near(test, Trauma.max(player,0)-Trauma.hp(player,0), 4.4f, "helmet hit");
                near(test, Trauma.hp(player, 1), 11.1f, "head hit damaged chest");
                test.assertTrue(Equipment.parts(player.getItemBySlot(EquipmentSlot.HEAD)).get(1).isDamaged(),
                    "helmet impact did not wear its fitting");
                arrow(player, -0.15, 0.55, 5);
                near(test, Trauma.max(player,5)-Trauma.hp(player,5), 3.2f, "upper right leg hit");
                arrow(player, 0.15, 0.13, 5);
                near(test, Trauma.max(player,4)-Trauma.hp(player,4), 3.8f, "ankle left leg hit");
                player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.ELYTRA));
                near(test, LocalArmor.reduction(player, EquipmentSlot.CHEST), 0, "elytra defense");
                near(test, Trauma.max(player,1),13,"elytra must downgrade iron to the pair");
                arrow(player, 0, 1, 5);
                near(test, Trauma.max(player,1)-Trauma.hp(player,1), 7.9f, "elytra blocked chest damage");
            } finally {
                player.disconnect();
                player.serverLevel().getServer().getPlayerList().remove(player);
            }
            test.succeed();
        });
    }
}
