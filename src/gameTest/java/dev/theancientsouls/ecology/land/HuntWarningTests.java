package dev.theancientsouls.ecology.land;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import com.mojang.authlib.GameProfile;
import dev.theancientsouls.ecology.ThreatAlerts;
import dev.theancientsouls.trauma.CareSession;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HuntWarningTests {
    private static final class Walker extends ServerPlayer {
        final ArrayList<TranslatableContents> alerts=new ArrayList<>();
        Walker(ServerLevel level,GameProfile id,CommonListenerCookie cookie) {
            super(level.getServer(),level,id,cookie.clientInformation());
        }
        @Override public void displayClientMessage(Component line,boolean overlay) {
            if (overlay && line.getContents() instanceof TranslatableContents tr
                    && tr.getKey().startsWith("hunt."+TheAncientSouls.MOD_ID+"."))
                alerts.add(tr);
            super.displayClientMessage(line,overlay);
        }
        void refreshAlerts() {
            tickCount+=4-Math.floorMod(tickCount+getId(),4);
            ThreatAlerts.tick(new PlayerTickEvent.Post(this));
        }
    }

    private static LandPredator release(GameTestHelper t,BlockPos pos,LandPredators.Kind kind) {
        var world=t.getLevel();
        var mob=kind.type().create(world);
        mob.setPos(pos.getBottomCenter());
        mob.setOnGround(true);
        EventHooks.finalizeMobSpawn(mob,world,world.getCurrentDifficultyAt(pos),MobSpawnType.NATURAL,null);
        t.assertTrue(world.addFreshEntity(mob),"could not spawn "+kind);
        return mob;
    }

    @GameTest(template="den_site",skyAccess=true,batch="hunt_alerts")
    public static void houndFootstepsAndPackSpotted(GameTestHelper t) {
        var profile=new GameProfile(UUID.randomUUID(),"HuntWalker");
        var cookie=CommonListenerCookie.createInitial(profile,false);
        var world=t.getLevel();
        var player=new Walker(world,profile,cookie);
        var connection=new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        world.getServer().getPlayerList().placeNewPlayer(connection,player,cookie);
        try {
            player.setGameMode(GameType.SURVIVAL);
            var pos=t.absolutePos(new BlockPos(5,6,10));
            for (var tile:BlockPos.betweenClosed(pos.offset(-1,-1,-3),pos.offset(11,2,3)))
                world.setBlock(tile,(tile.getY()<pos.getY()?Blocks.GRASS_BLOCK:Blocks.AIR).defaultBlockState(),2);
            player.setPos(pos.getBottomCenter());
            player.setKnownMovement(new Vec3(.16,0,0));
            player.setOnGround(true);
            var wall=pos.east(4);
            world.setBlock(wall,Blocks.STONE.defaultBlockState(),2);
            world.setBlock(wall.above(),Blocks.STONE.defaultBlockState(),2);
            var hound=release(t,pos.east(8),LandPredators.Kind.HOUND);
            hound.acquire(List.of(player),false,true);
            t.assertTrue(hound.investigating(player) && hound.getTarget()==null && player.alerts.isEmpty(),
                    "blind hearing leaked a message or locked target");
            world.setBlock(wall,Blocks.AIR.defaultBlockState(),2);
            world.setBlock(wall.above(),Blocks.AIR.defaultBlockState(),2);
            player.refreshAlerts();
            t.assertTrue(player.alerts.size()==1 && player.alerts.getFirst().getKey().endsWith(".footsteps"),
                    "approaching hound not identified");
            var args=player.alerts.getFirst().getArgs();
            t.assertTrue(args.length==3 && args[0].equals(hound.getType().getDescription())
                    && ((TranslatableContents)((Component)args[1]).getContents()).getKey().endsWith(".e")
                    && args[2].equals(hound.getId()),"wrong source or direction");
            hound.acquire(List.of(player),false,false);
            t.assertTrue(player.alerts.size()==3 && player.alerts.get(1).getKey().endsWith(".clear")
                    && player.alerts.getLast().getKey().endsWith(".spotted"),"failed to replace tracking with sight");
            for (var kind:LandPredators.Kind.values()) if (kind!=LandPredators.Kind.PLANT) {
                var other=release(t,pos.east(9).south(kind.ordinal()-2),kind);
                other.acquire(List.of(player),false,false);
                t.assertTrue(other.getTarget()==player,"warning blocked normal acquisition for "+kind);
            }
            t.assertTrue(player.alerts.size()==3,"pack repeated the spotted notice");
            world.setBlock(wall,Blocks.STONE.defaultBlockState(),2);
            world.setBlock(wall.above(),Blocks.STONE.defaultBlockState(),2);
            player.refreshAlerts();
            player.refreshAlerts();
            t.assertTrue(player.alerts.size()==4 && player.alerts.getLast().getKey().endsWith(".clear")
                    && java.util.Arrays.equals(args,player.alerts.getLast().getArgs()),"cover did not retire exactly once");
        } finally { CareSession.leave(player); }
        t.succeed();
    }
}
