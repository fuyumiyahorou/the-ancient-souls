package dev.theancientsouls.trauma;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class PainPatchTests {
    private static void trial(GameTestHelper test, Consumer<ServerPlayer> run) {
        var level = test.getLevel();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id,"patch-"+id.toString().substring(0,8));
        var cookie = new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var p = new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection,p,cookie);
        p.setGameMode(GameType.SURVIVAL);
        test.setBlock(2,0,2,Blocks.STONE);
        p.setPos(test.absolutePos(new BlockPos(2,1,2)).getBottomCenter());
        // Wait out vanilla's spawn protection before checking a real fatal blow.
        test.runAfterDelay(65, () -> {
            try {
                p.getInventory().clearContent();
                p.setItemInHand(InteractionHand.OFF_HAND, FieldMedicine.PAIN_PATCH.toStack());
                run.accept(p);
            } finally {
                p.disconnect();
                level.getServer().getPlayerList().remove(p);
            }
            test.succeed();
        });
    }

    private static boolean apply(ServerPlayer p) {
        return p.getOffhandItem().use(p.level(),p,InteractionHand.OFF_HAND).getResult().consumesAction();
    }

    @GameTest(template="empty", batch="targeted_pain_patch")
    public static void mobilityExpiresAndCannotStack(GameTestHelper test) {
        trial(test,p -> {
            var state = PlayerState.vitals(p);
            test.assertTrue(!apply(p) && MedicalSupplies.usesLeft(p.getOffhandItem())==3,"spent on healthy player");
            state.putFloat("hp_left_leg",0);
            state.putFloat("hp_head",1);
            state.putInt("care_4",2);
            test.assertTrue(Trauma.sprintDisabled(p) && apply(p),"leg did not qualify");
            test.assertTrue(Trauma.reliefTicks(p)==400 && !Trauma.sprintDisabled(p) && Trauma.legDisabled(p),
                    "relief should restore sprint only");
            test.assertTrue(!apply(p) && MedicalSupplies.usesLeft(p.getOffhandItem())==2 && Trauma.hp(p,4)==0
                    && Trauma.hp(p,0)==1 && Care.remaining(p,4)==2,"duplicate or healing");
            long now=p.level().getGameTime();
            state.putLong("pain_relief",now);
            test.assertTrue(Trauma.sprintDisabled(p) && !apply(p),"expiry or cooldown bypass");
            state.putLong("pain_cooldown",now);
            test.assertTrue(apply(p) && MedicalSupplies.usesLeft(p.getOffhandItem())==1,"reuse after cooldown");
            state.putLong("pain_cooldown",now);
            test.assertTrue(apply(p) && p.getOffhandItem().isEmpty(),"last use should remove the patch");
        });
    }

    @GameTest(template="empty", batch="targeted_pain_patch")
    public static void miningIsPartialAndVitalsRemainFatal(GameTestHelper test) {
        trial(test,p -> {
            var state = PlayerState.vitals(p);
            var block = Blocks.DIRT.defaultBlockState();
            float base=p.getDigSpeed(block,p.blockPosition());
            state.putFloat("hp_left_arm",0);
            state.putFloat("hp_right_arm",0);
            float disabled=p.getDigSpeed(block,p.blockPosition());
            test.assertTrue(base>0 && Math.abs(disabled-base*.1f)<.001f && apply(p),"disabled dig speed");
            test.assertTrue(Math.abs(p.getDigSpeed(block,p.blockPosition())-base*.5f)<.001f
                    && Trauma.armsDisabled(p),"partial relief without arm repair");
            state.putFloat("hp_chest",1);
            p.invulnerableTime=0;
            p.hurt(p.damageSources().hotFloor(),8);
            test.assertTrue(!p.isAlive() && Trauma.hp(p,1)==0,"pain relief prevented a lethal chest wound");
        });
    }
}
