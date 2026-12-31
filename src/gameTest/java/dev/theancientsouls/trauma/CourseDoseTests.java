package dev.theancientsouls.trauma;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CourseDoseTests {
    private static final class Session implements AutoCloseable {
        final ServerPlayer player;
        final EmbeddedChannel channel;

        Session(GameTestHelper test, GameProfile profile) {
            var level = test.getLevel();
            var server = level.getServer();
            var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
            var link = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(link);
            NetworkRegistry.configureMockConnection(link);
            player = new ServerPlayer(server, level, profile, cookie.clientInformation());
            server.getPlayerList().placeNewPlayer(link, player, cookie);
            player.setGameMode(GameType.SURVIVAL);
            PlayerState.vitals(player).putFloat("water", 1);
        }

        @Override public void close() {
            player.disconnect();
            player.serverLevel().getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }

    private static void dose(ServerPlayer player, int step) {
        player.tickCount = step * 20;
        Trauma.recover(new PlayerTickEvent.Post(player));
    }

    private static void equip(ServerPlayer p, EquipmentSlot slot, String piece) {
        p.setItemSlot(slot, Equipment.assemble(Fittings.core("netherite_" + piece),
                Items.STICK.getDefaultInstance(), Items.STRING.getDefaultInstance()));
    }

    @GameTest(template = "empty", batch = "course_doses")
    public static void herbalCourseSurvivesRelogBeforeFirstDose(GameTestHelper test) {
        var profile = new GameProfile(UUID.randomUUID(), "HerbalRelog");
        try (var first = new Session(test, profile)) {
            var p = first.player;
            p.getInventory().clearContent();
            PlayerState.vitals(p).putFloat("hp_left_arm", 0);
            p.setItemInHand(InteractionHand.MAIN_HAND, FieldMedicine.DRESSING.toStack());
            p.getMainHandItem().use(p.level(), p, InteractionHand.MAIN_HAND);
            test.assertTrue(p.isUsingItem() && Care.remaining(p, 2) == 0, "instant herbal treatment");
            for (int n = 1; n <= 32; n++) { p.tickCount = n; p.doTick(); }
            test.assertTrue(MedicalSupplies.usesLeft(p.getMainHandItem()) == 2 && Trauma.max(p, 2) == 6
                    && Care.remaining(p, 2) == 6 && PlayerState.vitals(p).getInt("care_2") == 8,
                    "herbal dressing did not pay for eight doses");
        }
        try (var next = new Session(test, profile)) {
            var p = next.player;
            var state = PlayerState.vitals(p);
            test.assertTrue(Trauma.hp(p, 2) == 0 && Care.remaining(p, 2) == 6 && state.getInt("care_2") == 8
                    && p.getInventory().countItem(FieldMedicine.DRESSING.get()) == 1 && MedicalSupplies.usesLeft(p.getMainHandItem()) == 2, "relogin lost paid doses or refunded supply");
            equip(p, EquipmentSlot.HEAD, "helmet");
            equip(p, EquipmentSlot.CHEST, "chestplate");
            equip(p, EquipmentSlot.LEGS, "leggings");
            equip(p, EquipmentSlot.FEET, "boots");
            Trauma.reconcile(p);
            test.assertTrue(Trauma.hp(p, 2) == 0 && Trauma.max(p, 2) == 8 && Care.remaining(p, 2) == 8,
                    "equipment healed the wound or failed to expose the two extra doses");
            for (int i = 1; i <= 8; i++) {
                dose(p, i);
                test.assertTrue(Trauma.hp(p, 2) == i && Care.remaining(p, 2) == 8 - i, "wrong dose " + i);
            }
            test.assertTrue(!state.contains("care_2"), "spent course retained");
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "course_doses")
    public static void excessiveDosesCannotScaleWithPermanentHealth(GameTestHelper test) {
        var profile = new GameProfile(UUID.randomUUID(), "DoseBounds");
        try (var first = new Session(test, profile)) {
            var p = first.player;
            var ledger = new CompoundTag();
            ledger.putIntArray("parts", new int[]{0, 1000, 0, 0, 0, 0});
            PlayerState.permanent(p).put("potential", ledger);
            var state = PlayerState.vitals(p);
            state.putFloat("hp_chest", 1);
            state.putInt("care_1", Integer.MAX_VALUE);
            state.putFloat("hp_left_arm", 0);
            state.putInt("care_2", -9);
            state.putFloat("hp_right_arm", 0);
            state.putDouble("care_3", Double.POSITIVE_INFINITY);
            state.putInt("care_4", 8);
        }
        try (var next = new Session(test, profile)) {
            var p = next.player;
            var state = PlayerState.vitals(p);
            test.assertTrue(Trauma.max(p, 1) == 1012 && state.getInt("care_1") == 8
                    && !state.contains("care_2") && !state.contains("care_3") && !state.contains("care_4"),
                    "invalid doses survived login or scaled with maximum HP");
            // Even a value rewritten after login must be bounded by one real course.
            state.putInt("care_1", Integer.MAX_VALUE);
            for (int step = 1; step <= 9; step++) dose(p, step);
            test.assertTrue(Trauma.hp(p, 1) == 9 && !state.contains("care_1") && Trauma.armsDisabled(p),
                    "malformed course granted extra healing");
        }
        test.succeed();
    }
}
