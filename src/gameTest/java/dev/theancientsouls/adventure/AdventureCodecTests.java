package dev.theancientsouls.adventure;

import dev.theancientsouls.events.EventBounty;
import dev.theancientsouls.events.EventKind;
import dev.theancientsouls.events.EventRules;
import io.netty.buffer.Unpooled;
import java.util.Collections;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AdventureCodecTests {
    private AdventureCodecTests() {}

    @GameTest(template="empty")
    public static void roundTripQueueLimitAndLegacy(GameTestHelper t) {
        var old=new EventBounty.Due(null,new EventRules.Reward("minecraft:leather",2));
        var offer=new EventBounty.Due(EventKind.HUNT,EventRules.DEFAULTS.rewards().get(EventKind.HUNT));
        var reward=new EventBounty.Rewards(EventBounty.Status.HIT,true,offer,Collections.nCopies(64,old));
        var buf=new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (int i=0;i<=5;i++) {
                var state=i==0?Challenge.NONE:new Challenge(i,1,i==1?-1:3,7,1,false);
                var packet=new AdventureSync.Snapshot(Level.OVERWORLD.location(),state,i==0?EventBounty.Rewards.EMPTY:reward);
                AdventureSync.CODEC.encode(buf,packet);
                t.assertTrue(buf.readableBytes()<4608 && AdventureSync.CODEC.decode(buf).equals(packet)
                        && !buf.isReadable(),"owner snapshot round trip "+i);
            }
            var empty=new AdventureSync.Snapshot(Level.OVERWORLD.location(),Challenge.NONE,EventBounty.Rewards.EMPTY);
            AdventureSync.CODEC.encode(buf,empty);
            buf.setByte(buf.writerIndex()-1,65);
            boolean rejected=false;
            try { AdventureSync.CODEC.decode(buf); }
            catch (IllegalArgumentException expected) { rejected=true; }
            t.assertTrue(rejected,"oversized pending list");
        } finally { buf.release(); }
        t.succeed();
    }
}
