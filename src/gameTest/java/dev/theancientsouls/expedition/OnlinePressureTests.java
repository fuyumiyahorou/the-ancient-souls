package dev.theancientsouls.expedition;

import dev.theancientsouls.world.Climate;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class OnlinePressureTests {
    private static long elapsed(ServerLevel level, PressureData data) {
        return data.save(new CompoundTag(),level.registryAccess()).getLong("Elapsed");
    }

    @GameTest(template="empty",batch="pressure_clock_saved")
    public static void emptyWorldDoesNotCatchUp(GameTestHelper test) {
        var home=test.getLevel().getServer().overworld();
        var access=home.registryAccess();
        long year=Climate.DAYS_PER_YEAR*24000L;
        var tag=new CompoundTag();
        tag.putInt("ProgressVersion",1);
        tag.putLong("Elapsed",year);
        tag.putBoolean("Nether",true);
        var progress=PressureData.load(tag,access);
        progress.sample(4*year,false);
        for (long i=1;i<=1000;i++) progress.sample(4*year+i,false);
        test.assertTrue(!progress.isDirty() && progress.points()==20 && progress.stage()==1,
                "empty server changed legacy difficulty, stage or dirty state");
        progress.sample(4*year+1001,true);
        progress.sample(4*year+1001,true);
        progress.sample(7*year,true);
        progress.sample(3,true);
        progress.sample(4,true);
        test.assertTrue(progress.isDirty() && elapsed(home,progress)==year+2,
                "duplicate, frozen, jumped or rolled back tick miscounted");
        var restored=PressureData.load(progress.save(new CompoundTag(),access),access);
        restored.sample(25*year,true);
        test.assertTrue(elapsed(home,restored)==year+2,"reload imported raw world age");
        restored.sample(25*year+1,true);
        test.assertTrue(elapsed(home,restored)==year+3 && restored.adventurePoints()==15
                && restored.points()>20 && restored.stage()==1,"resume changed adventure progress");
        tag.putLong("Elapsed",Long.MAX_VALUE);
        var saturated=PressureData.load(tag,access);
        saturated.sample(15,true);
        saturated.sample(16,true);
        test.assertTrue(elapsed(home,saturated)==Long.MAX_VALUE,"elapsed ticks overflowed");
        test.succeed();
    }

    // A separate batch keeps the server player list exclusive to this fixture.
    @GameTest(template="empty",batch="pressure_clock_sessions",timeoutTicks=140)
    public static void onlineClockCountsTheWholeServerOnce(GameTestHelper test) {
        var home=test.getLevel().getServer().overworld();
        var server=home.getServer();
        test.assertTrue(server.getPlayerCount()==0,"expected an empty server");
        var data=WorldPressure.data(home);
        long start=elapsed(home,data);
        class Session {
            Visitor first,second;
            void check(long delta) {
                long actual=elapsed(home,data)-start;
                test.assertTrue(actual==delta,"expected "+delta+" online ticks, got "+actual);
            }
            void after(int ticks,Runnable action) {
                test.runAfterDelay(ticks,()->{
                    try { action.run(); }
                    catch (RuntimeException|Error failure) {
                        if (first!=null) first.close();
                        if (second!=null) second.close();
                        throw failure;
                    }
                });
            }
            void joinFirst() {
                check(0);
                first=new Visitor(home,"ClockOne");
                after(6,this::joinSecond);
            }
            void joinSecond() {
                check(6);
                second=new Visitor(home,"ClockTwo");
                second.p.setGameMode(GameType.SPECTATOR);
                second.move(server.getLevel(Level.NETHER),new BlockPos(8,88,8));
                WorldPressure.refresh(home);
                WorldPressure.refresh(home);
                check(6);
                after(8,this::leaveFirst);
            }
            void leaveFirst() {
                check(14);
                first.close();
                first=null;
                test.assertTrue(second.p.level().dimension()==Level.NETHER,"second player did not travel");
                after(7,this::leaveSecond);
            }
            void leaveSecond() {
                check(21);
                second.close();
                second=null;
                after(26,this::reconnect);
            }
            void reconnect() {
                check(21);
                first=new Visitor(home,"ClockBack");
                WorldPressure.refresh(home);
                check(21);
                after(5,this::finish);
            }
            void finish() {
                check(26);
                first.close();
                first=null;
                test.succeed();
            }
        }
        var session=new Session();
        session.after(24,session::joinFirst);
    }
}
