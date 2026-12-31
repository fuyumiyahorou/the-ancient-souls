package dev.theancientsouls.expedition;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.expedition.PressureView.Hint;
import dev.theancientsouls.expedition.PressureView.Progress;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static net.minecraft.network.codec.ByteBufCodecs.VAR_INT;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PressureViewTests {
    private static Progress roundTrip(GameTestHelper test,Progress expected) {
        var bytes=Unpooled.buffer();
        try {
            PressureView.PROGRESS_CODEC.encode(bytes,expected);
            var actual=PressureView.PROGRESS_CODEC.decode(bytes);
            test.assertTrue(actual.equals(expected) && !bytes.isReadable(),"expedition reply mismatch "+actual);
            return actual;
        } finally {
            bytes.release();
        }
    }

    @GameTest(template="empty",batch="pressure_view")
    public static void expeditionShowsServerStageAndSeparateScores(GameTestHelper test) {
        int[] points={0,15,32,50,60,65}, bosses={0,0,1,3,6,10};
        for (int i=0;i<points.length;i++) {
            test.assertTrue(WorldPressure.threshold(i)==points[i] && WorldPressure.requiredBosses(i)==bosses[i],
                    "unexpected expedition gates "+i);
            var p=roundTrip(test,new Progress(points[i]*100,points[i]*100,bosses[i],i,i==5?Hint.COMPLETE:Hint.HUNT));
            for (int j=-1;j<=points.length;j++)
                test.assertTrue(p.unlocked(j)==(j>=0 && j<=i),"stage projection mismatch "+i+"/"+j);
        }
        var time=roundTrip(test,new Progress(1500,1499,0,0,Hint.NETHER));
        test.assertTrue(time.pointsText().equals("15.00") && time.adventureText().equals("14.99")
                && !time.retainedUnlocks(),"elapsed time unlocked stage II");
        roundTrip(test,new Progress(3500,3200,0,1,Hint.HUNT));
        roundTrip(test,new Progress(4999,4999,3,2,Hint.END));
        var legacy=roundTrip(test,new Progress(5005,4201,1,3,Hint.HUNT));
        test.assertTrue(legacy.pointsText().equals("50.05") && legacy.adventureText().equals("42.01")
                && legacy.retainedUnlocks() && legacy.unlocked(3) && !legacy.unlocked(4),"legacy entitlement was lost");
        test.assertTrue(roundTrip(test,new Progress(5500,5000,2,3,Hint.HUNT)).retainedUnlocks(),
                "legacy boss exception was lost");
        test.assertTrue(!roundTrip(test,new Progress(6500,6500,9,4,Hint.HUNT)).retainedUnlocks(),
                "next stage's boss gate applied to current stage");
        var full=roundTrip(test,new Progress(10000,9000,257,5,Hint.COMPLETE));
        test.assertTrue(!full.retainedUnlocks() && full.pointsText().equals("100.00")
                && full.bossCount()==257,"lost final stage or truncated boss count");
        test.succeed();
    }

    private static void reject(GameTestHelper test,int total,int adventure,int bosses,int stage,int hint) {
        var bytes=Unpooled.buffer();
        try {
            VAR_INT.encode(bytes,total);
            VAR_INT.encode(bytes,adventure);
            VAR_INT.encode(bytes,bosses);
            bytes.writeByte(stage);
            if (hint>=0) bytes.writeByte(hint);
            try {
                PressureView.PROGRESS_CODEC.decode(bytes);
            } catch (IllegalArgumentException | IndexOutOfBoundsException expected) {
                return;
            }
            test.fail("accepted invalid expedition reply "+total+"/"+adventure+"/"+bosses+"/"+stage+"/"+hint);
        } finally {
            bytes.release();
        }
    }

    @GameTest(template="empty",batch="pressure_view")
    public static void expeditionRejectsInvalidReplyFields(GameTestHelper test) {
        reject(test,-1,0,0,0,0);
        reject(test,10001,0,0,0,0);
        reject(test,100,-1,0,0,0);
        reject(test,100,101,0,0,0);
        reject(test,100,100,-1,0,0);
        reject(test,0,0,0,6,0);
        reject(test,0,0,0,255,0);
        reject(test,0,0,0,0,255);
        reject(test,0,0,0,0,-1);
        reject(test,0,0,0,0,Hint.COMPLETE.ordinal());
        reject(test,6500,6500,10,5,Hint.HUNT.ordinal());
        test.succeed();
    }
}
