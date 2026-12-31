package dev.theancientsouls.delve;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.ecology.Elites;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.HashSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DelveBossTests {
    private static final String BATCH = "delve_boss";

    @GameTest(template = "site", batch = BATCH)
    public static void lordIdentityAndSave(GameTestHelper test) {
        var names = new String[]{"stone_gaoler","furnace_priest","star_weaver"};
        var level = test.getLevel();
        var center = test.absolutePos(new BlockPos(8,4,8));
        var colors = new HashSet<BossEvent.BossBarColor>();
        for (int rank=1; rank<=3; rank++) {
            var boss = DelveBoss.create(level,rank);
            var key = BuiltInRegistries.ENTITY_TYPE.getKey(boss.getType());
            test.assertTrue(key.getNamespace().equals(TheAncientSouls.MOD_ID) && key.getPath().equals(names[rank-1])
                    && boss.rank()==rank && !boss.secondPhase() && boss.fireImmune()==(rank==2), "wrong lord " + key);
            boss.setHome(center);
            boss.setPos(center.east().getBottomCenter());
            boss.setWindup(23);
            boss.setHealth(boss.getMaxHealth()*.5F);
            var copy = DelveBoss.type(rank).create(level);
            copy.load(boss.saveWithoutId(new CompoundTag()));
            test.assertTrue(copy.windup()==23 && copy.home().equals(center) && copy.rank()==rank && copy.secondPhase()
                    && copy.getUUID().equals(boss.getUUID()) && copy.isPersistenceRequired()
                    && !copy.getPersistentData().getBoolean(Elites.ELITE)
                    && copy.bar().getProgress()==.5F && colors.add(copy.bar().getColor()), "bad phase reload " + key);
            copy.setWindup(-7);
            test.assertTrue(copy.windup()==0 && !copy.canUsePortal(false), "negative timer or portal");
        }
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void arenaEdgesAndRecovery(GameTestHelper test) {
        var level = test.getLevel();
        var center = test.absolutePos(new BlockPos(8,4,8));
        var boss = DelveBoss.create(level,3);
        boss.setHome(center);
        boss.setPos(center.getBottomCenter());
        var target = test.makeMockPlayer(GameType.SURVIVAL);
        target.setPos(center.east(6).getBottomCenter());
        boss.setTarget(target);
        test.assertTrue(boss.getTarget()==target && !boss.inside(center.above(5).getBottomCenter()), "inner boundary");
        target.setPos(center.east(7).getBottomCenter());
        boss.setTarget(target);
        test.assertTrue(boss.getTarget()==null && !boss.doHurtTarget(target), "attacked outside arena");
        target.setPos(center.east(2).getBottomCenter());
        boss.setWindup(15);
        test.assertTrue(!boss.doHurtTarget(target), "melee during art");
        boss.move(MoverType.SELF,new Vec3(10,0,-10));
        test.assertTrue(boss.getBoundingBox().maxX<=center.getX()+7.0001
                && boss.getBoundingBox().minZ>=center.getZ()-6.0001, "body crossed wall");
        boss.move(MoverType.SELF,new Vec3(0,-2,0));
        test.assertTrue(boss.onGround() && boss.getY()==center.getY(), "fell through arena floor");
        test.assertTrue(!boss.canTrample(Blocks.FARMLAND.defaultBlockState(),center,12), "can damage crops");
        test.succeed();
    }

    @GameTest(template = "site", batch = BATCH)
    public static void lordBarScope(GameTestHelper test) {
        var level = test.getLevel();
        var center = test.absolutePos(new BlockPos(8,4,8));
        var boss = DelveBoss.create(level,1);
        boss.setHome(center);
        boss.setPos(center.getBottomCenter());
        var profile = new GameProfile(UUID.randomUUID(),"ArenaGuest");
        var info = ClientInformation.createDefault();
        var guest = new ServerPlayer(level.getServer(),level,profile,info);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        try {
            NetworkRegistry.configureMockConnection(connection);
            new ServerGamePacketListenerImpl(level.getServer(),connection,guest,
                    new CommonListenerCookie(profile,0,info,false,ConnectionType.NEOFORGE));
            guest.setGameMode(GameType.SURVIVAL);
            guest.setPos(center.west(7).getBottomCenter());
            boss.startSeenByPlayer(guest);
            test.assertTrue(boss.bar().getPlayers().isEmpty(), "visible from outside");
            guest.setPos(center.west(6).getBottomCenter());
            boss.setHealth(boss.getMaxHealth()*.25F);
            boss.updateBar();
            test.assertTrue(boss.bar().getPlayers().contains(guest) && boss.bar().getProgress()==.25F,
                    "tracked participant lost bar or health");
            boss.setNoAi(true);
            boss.updateBar();
            test.assertTrue(boss.bar().getPlayers().isEmpty(), "sleeping lord kept bar");
            boss.setNoAi(false);
            boss.updateBar();
            test.assertTrue(boss.bar().getPlayers().size()==1, "duplicate or absent bar");
            boss.stopSeenByPlayer(guest);
            test.assertTrue(boss.bar().getPlayers().isEmpty(), "lost tracking leaked bar");
        } finally {
            channel.finishAndReleaseAll();
        }
        test.succeed();
    }
}
