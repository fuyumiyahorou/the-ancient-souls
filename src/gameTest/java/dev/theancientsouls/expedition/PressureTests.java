package dev.theancientsouls.expedition;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.world.Climate;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PressureTests {
    private static final String BATCH = "world_pressure";
    private static final long YEAR = 24000L * Climate.DAYS_PER_YEAR;

    private static void near(GameTestHelper test, double actual, double expected) {
        test.assertTrue(Math.abs(actual-expected) < 1e-9,"expected "+expected+", received "+actual);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void pressureCurvesAndIndependentFirstKills(GameTestHelper test) {
        var data = PressureData.load(new CompoundTag(),test.getLevel().registryAccess());
        near(test,data.points(),0);
        test.assertTrue(!data.record("unknown","wolf",1) && !data.record("boss","",1)
                && !data.record("boss","wolf",0) && !data.record("boss","wolf",6)
                && !data.record("special","wolf",4) && !data.record("elite","wolf",4)
                && !data.isDirty(),"invalid source wrote progress");
        for (int i=0; i<3; i++) {
            String id = "test_"+i;
            test.assertTrue(data.record("boss",id,i+1) && !data.record("boss",id,3),"duplicate boss");
            int weight=(i+1)*(i+2)/2;
            near(test,data.points(),50.0*weight/(weight+6));
        }
        for (String category : List.of("special","elite")) {
            double start = data.points();
            for (int i=0; i<8; i++) {
                String id="test_"+i;
                int tier = i%3 + 1;
                test.assertTrue(data.record(category,id,tier) && !data.record(category,id,1),"incorrect first kill");
                near(test,data.points(),start+Math.min(5,3*(i/3)+tier*(tier+1)*0.25));
            }
        }
        near(test,data.points(),35);
        var tag = data.save(new CompoundTag(),test.getLevel().registryAccess());
        var restored = PressureData.load(tag,test.getLevel().registryAccess());
        near(test,restored.points(),35);
        test.assertTrue(!restored.record("boss","test_1",3) && !restored.record("special","test_7",3)
                && !restored.record("elite","test_6",1) && !restored.isDirty(),"lost saved identity");
        test.succeed();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void runtimeSurvivesYearAndClockRollback(GameTestHelper test) {
        var data = new PressureData();
        data.advance(YEAR-1);
        double before = data.points();
        data.advance(YEAR);
        near(test,data.points(),5);
        test.assertTrue(before < data.points(),"year reset the clock");
        data.advance(YEAR*2);
        near(test,data.points(),20.0/3);
        var access = test.getLevel().registryAccess();
        var loaded = PressureData.load(data.save(new CompoundTag(),access),access);
        loaded.advance(0);
        near(test,loaded.points(),data.points());
        loaded.advance(Long.MAX_VALUE);
        test.assertTrue(loaded.points()>9.99 && loaded.points()<=10,"runtime overflowed");
        int stage=0;
        for (int limit : new int[]{15,32,50}) {
            test.assertTrue(WorldPressure.stageFor(Math.nextDown((double)limit))==stage
                    && WorldPressure.stageFor(limit)==stage+1,"incorrect threshold "+limit);
            for (int hundredths : new int[]{limit*100-1,limit*100}) {
                int reached = stage + (hundredths == limit*100 ? 1 : 0);
                var expected = new PressureView.Progress(hundredths,hundredths,3,reached,PressureView.Hint.HUNT);
                var bytes = io.netty.buffer.Unpooled.buffer();
                try {
                    PressureView.PROGRESS_CODEC.encode(bytes,expected);
                    var shown = PressureView.PROGRESS_CODEC.decode(bytes);
                    test.assertTrue(expected.equals(shown) && !bytes.isReadable()
                            && shown.stage()==stage+(hundredths==limit*100 ? 1 : 0)
                            && shown.pointsText().equals(hundredths==limit*100 ? limit+".00" : (limit-1)+".99"),
                            "wrong expedition display at "+hundredths);
                } finally { bytes.release(); }
            }
            stage++;
        }
        test.succeed();
    }

    private static final class Visitor extends ServerPlayer {
        int milestones, available, status;
        Object[] lastMilestone, lastStatus;

        Visitor(ServerLevel world, GameProfile profile, CommonListenerCookie cookie) {
            super(world.getServer(),world,profile,cookie.clientInformation());
        }

        @Override public void sendSystemMessage(Component component, boolean bypass) {
            if (component.getContents() instanceof TranslatableContents message) {
                switch (message.getKey()) {
                    case "pressure.the_ancient_souls.milestone" -> {
                        milestones++;
                        lastMilestone = message.getArgs();
                    }
                    case "pressure.the_ancient_souls.available" -> available++;
                    case "pressure.the_ancient_souls.status" -> {
                        status++;
                        lastStatus = message.getArgs();
                    }
                }
            }
            super.sendSystemMessage(component,bypass);
        }
    }

    private static Visitor join(ServerLevel world, String name) {
        var profile = new GameProfile(UUID.randomUUID(),name);
        var cookie = CommonListenerCookie.createInitial(profile,false);
        var server = world.getServer();
        var player = new Visitor(world,profile,cookie);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection,player,cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void leave(ServerPlayer player) {
        if (player == null) return;
        player.disconnect();
        player.serverLevel().getServer().getPlayerList().remove(player);
    }

    private static void travel(GameTestHelper test, ServerPlayer player, ServerLevel target) {
        player.teleportTo(target,player.getX(),75,player.getZ(),0,0);
        test.assertTrue(player.level()==target,"dimension transfer failed");
        player.hasChangedDimension();
    }

    private static int workerStage(ServerLevel world) {
        return CompletableFuture.supplyAsync(() -> WorldPressure.generationStage(world))
                .orTimeout(5,TimeUnit.SECONDS).join();
    }

    @GameTest(template="empty",batch=BATCH)
    public static void twoPlayersShareVisitsAndGenerationSnapshots(GameTestHelper test) {
        var world = test.getLevel();
        var server = world.getServer();
        var nether = server.getLevel(Level.NETHER);
        var end = server.getLevel(Level.END);
        var original = WorldPressure.data(world);
        var storage = server.overworld().getDataStorage();
        Visitor a = null, b = null;
        try {
            storage.set(WorldPressure.KEY,new PressureData());
            WorldPressure.refresh(world);
            double start = WorldPressure.points(world);
            test.assertTrue(workerStage(nether)==0,"initial snapshot leaked");
            a = join(world,"ExpeditionA");
            b = join(world,"ExpeditionB");
            b.setGameMode(GameType.SPECTATOR);
            travel(test,b,nether);
            travel(test,b,world);
            near(test,WorldPressure.points(end),start);
            b.setGameMode(GameType.SURVIVAL);
            travel(test,a,nether);
            test.assertTrue(workerStage(end)==1,"Nether snapshot stale");
            travel(test,a,world);
            travel(test,b,nether);
            near(test,WorldPressure.points(nether),start+15);
            travel(test,b,end);
            travel(test,b,world);
            travel(test,a,end);
            travel(test,a,world);
            near(test,WorldPressure.points(world),start+30);
            test.assertTrue(WorldPressure.record(end,"boss","sky",3)
                    && !WorldPressure.record(nether,"boss","sky",1)
                    && workerStage(world)==2 && WorldPressure.bossCount(end)==1,"stale boss snapshot");
            test.assertTrue(WorldPressure.record(nether,"boss","fortress",3)
                    && workerStage(end)==2 && WorldPressure.adventurePoints(world)==55,
                    "two bosses bypassed the third gate");
            test.assertTrue(WorldPressure.record(world,"boss","sentinel",1)
                    && workerStage(end)==3 && WorldPressure.stage(world)==3,"third milestone not published");
            var saved = WorldPressure.data(world).save(new CompoundTag(),world.registryAccess());
            storage.set(WorldPressure.KEY,PressureData.load(saved,world.registryAccess()));
            WorldPressure.refresh(world);
            travel(test,b,nether);
            travel(test,b,world);
            near(test,WorldPressure.points(end),start+30+350.0/13);
            test.assertTrue(!WorldPressure.record(world,"boss","sky",3),"reclaimed saved kill");
            for (int i=0;i<2;i++) server.getCommands().performPrefixedCommand(a.createCommandSourceStack(),"taspressure");
            test.assertTrue(a.milestones==3 && b.milestones==3 && a.available==6 && b.available==0
                    && a.status==2 && b.status==0,"milestones or private progress queries repeated");
            var view = WorldPressure.overview(world);
            var broadcast = b.lastMilestone;
            var status = a.lastStatus;
            test.assertTrue(broadcast.length==4 && broadcast[1].equals(view.pointsText())
                    && broadcast[2].equals("56.92") && broadcast[3].equals(3),
                    "milestone omitted shared difficulty, adventure or boss count");
            test.assertTrue(status.length==4 && status[0].equals(view.pointsText())
                    && status[1].equals("56.92") && status[2].equals(3)
                    && status[3] instanceof Component next
                    && next.getContents() instanceof TranslatableContents advice
                    && advice.getKey().equals("pressure.the_ancient_souls.next")
                    && advice.getArgs().length==3 && advice.getArgs()[0].equals(60) && advice.getArgs()[1].equals(6),
                    "command omitted scores or next gate");
            boolean denied = CompletableFuture.supplyAsync(() ->
                    !WorldPressure.record(world,"special","off_thread",1)
                    && WorldPressure.stage(nether)==3 && WorldPressure.points(end)==WorldPressure.points(world))
                    .orTimeout(5,TimeUnit.SECONDS).join();
            test.assertTrue(denied,"worker accessed mutable progress");
        } finally {
            storage.set(WorldPressure.KEY,original);
            WorldPressure.refresh(world);
            leave(a);
            leave(b);
        }
        test.succeed();
    }
}
