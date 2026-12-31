package dev.theancientsouls.souls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PricedSkillTests {
    private static final String BATCH = "priced_skills";
    private static final BlockPos START = new BlockPos(2, 1, 2);

    static ServerPlayer join(GameTestHelper test) {
        var level = test.getLevel();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "tas-pr-" + id.toString().substring(0, 8));
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        test.setBlock(START.below(), Blocks.STONE);
        player.setPos(test.absolutePos(START).getBottomCenter());
        player.getInventory().clearContent();
        return player;
    }

    static void leave(ServerPlayer player) {
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    static BlockPos bed(GameTestHelper test) {
        var level = test.getLevel();
        var foot = test.absolutePos(START.east());
        var state = Blocks.RED_BED.defaultBlockState();
        var head = foot.relative(state.getValue(BedBlock.FACING));
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlockAndUpdate(foot.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(head.below(), Blocks.STONE.defaultBlockState());
        level.setBlock(foot, state.setValue(BedBlock.PART, BedPart.FOOT), flags);
        level.setBlock(head, state.setValue(BedBlock.PART, BedPart.HEAD), flags);
        return head;
    }

    private static int value(SoulOrb orb) {
        return orb.saveWithoutId(new CompoundTag()).getInt("SoulValue");
    }

    private static void reward(GameTestHelper test, EntityType<? extends Mob> type, String flag, int expected) {
        var level = test.getLevel();
        var mob = type.create(level);
        test.assertTrue(mob != null, "could not create soul reward subject");
        mob.setPos(test.absolutePos(START).getCenter());
        test.assertTrue(level.addFreshEntity(mob), "could not add soul reward subject");
        if (flag != null) mob.getPersistentData().putBoolean(TheAncientSouls.MOD_ID + ":" + flag, true);
        var cause = mob.damageSources().fellOutOfWorld();
        test.assertTrue(mob.hurt(cause, 1000f) && !mob.isAlive(),
            "real mob death did not occur for " + flag);
        var orb = test.findOneEntity(Souls.ORB.get());
        test.assertTrue(value(orb) == expected, "wrong " + flag + " soul reward");
        Souls.onDeath(new LivingDeathEvent(mob, cause));
        test.assertTrue(value(orb) == expected, "replayed death duplicated a soul reward");
        orb.discard();
        mob.discard();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void defaultRewardAndSkillPrices(GameTestHelper test) {
        var rules = Rules.server();
        test.assertTrue(rules.animalSouls() == 1 && rules.enemySouls() == 4
            && rules.eliteSouls() == 16 && rules.bossSouls() == 80,
            "default soul reward curve changed");
        for (int target = 1; target <= Souls.limit(false, 0); target++)
            test.assertTrue(rules.price(false, target) == 10 * target
                && Souls.price(false, target) == rules.price(false, target),
                "default skill price changed at level " + target);
        for (int target = 1; target <= Souls.limit(true, 0); target++)
            test.assertTrue(rules.price(true, target) == 60 * target
                && Souls.price(true, target) == rules.price(true, target),
                "default specialty price changed at level " + target);
        reward(test, EntityType.COW, null, rules.animalSouls());
        reward(test, EntityType.ZOMBIE, null, rules.enemySouls());
        reward(test, EntityType.COW, "elite", rules.eliteSouls());
        reward(test, EntityType.COW, "boss", rules.bossSouls());
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void staleQuoteIdleReplayAndActualCharge(GameTestHelper test) {
        var player = join(test);
        try {
            var head = bed(test);
            int skill = Souls.encode(false, 0, 2);
            int perk = Souls.encode(true, 0, 1);
            int skillFee = Rules.server().price(false, 2);
            int perkFee = Rules.server().price(true, 1);
            PlayerState.setSouls(player, 200);
            Souls.handleIntent(player, skill, skillFee);
            test.assertTrue(PlayerState.souls(player) == 200 && PlayerState.skill(player, "attack") == 1,
                "idle player bought a skill without sleeping");
            player.startSleeping(head);
            Souls.handleIntent(player, 0, 0);
            test.assertTrue(Souls.choosing(player), "sleep did not open soul choices");
            Souls.handleIntent(player, skill, skillFee - 1);
            Souls.handleIntent(player, skill, skillFee + 1);
            Souls.handleIntent(player, skill, -1);
            test.assertTrue(PlayerState.souls(player) == 200 && PlayerState.skill(player, "attack") == 1,
                "stale or invalid quote spent souls");
            Souls.handleIntent(player, skill, skillFee);
            test.assertTrue(PlayerState.souls(player) == 200 - skillFee
                && PlayerState.skill(player, "attack") == 2, "skill quote charged a wrong amount");
            Souls.handleIntent(player, skill, skillFee);
            test.assertTrue(PlayerState.souls(player) == 200 - skillFee
                && PlayerState.skill(player, "attack") == 2, "replayed skill request charged twice");
            Souls.handleIntent(player, perk, perkFee);
            test.assertTrue(PlayerState.souls(player) == 200 - skillFee - perkFee
                && PlayerState.perk(player, "attack") == 1
                && PlayerState.skill(player, "attack") == 2,
                "specialty purchase did not use its own quote or changed skill level");
            Souls.handleIntent(player, perk, perkFee);
            test.assertTrue(PlayerState.souls(player) == 200 - skillFee - perkFee,
                "replayed specialty request charged twice");
            player.stopSleeping();
            Souls.handleIntent(player, Souls.encode(false, 0, 3), Rules.server().price(false, 3));
            test.assertTrue(PlayerState.skill(player, "attack") == 2
                && PlayerState.souls(player) == 200 - skillFee - perkFee,
                "awake player bought a second skill");
        } finally {
            leave(player);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void expiredPanelAndInsufficientBalanceCannotCharge(GameTestHelper test) {
        var player = join(test);
        try {
            var head = bed(test);
            int code = Souls.encode(false, 0, 2);
            int fee = Rules.server().price(false, 2);
            PlayerState.setSouls(player, fee - 1);
            player.startSleeping(head);
            Souls.handleIntent(player, 0, 0);
            Souls.handleIntent(player, code, fee);
            test.assertTrue(PlayerState.souls(player) == fee - 1 && PlayerState.skill(player, "attack") == 1,
                "unaffordable quote changed skill or balance");
            PlayerState.setSouls(player, fee);
            player.getPersistentData().putLong(Souls.PANEL, player.level().getGameTime() - 1);
            Souls.handleIntent(player, code, fee);
            test.assertTrue(PlayerState.souls(player) == fee && PlayerState.skill(player, "attack") == 1,
                "expired panel spent souls");
            Souls.handleIntent(player, 0, 0);
            Souls.handleIntent(player, -1, 0);
            Souls.handleIntent(player, code, fee);
            test.assertTrue(PlayerState.souls(player) == fee && PlayerState.skill(player, "attack") == 1,
                "closed panel spent souls");
            Souls.handleIntent(player, 0, 0);
            player.setPos(head.east(8).getBottomCenter());
            Souls.handleIntent(player, code, fee);
            test.assertTrue(!Souls.choosing(player) && PlayerState.souls(player) == fee
                    && PlayerState.skill(player, "attack") == 1, "moved away from bed but still spent souls");
        } finally {
            leave(player);
        }
        test.succeed();
    }
}
