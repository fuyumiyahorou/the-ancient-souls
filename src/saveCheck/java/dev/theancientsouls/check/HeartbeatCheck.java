package dev.theancientsouls.check;

import dev.theancientsouls.clienthud.Heartbeat;

import java.util.function.IntPredicate;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/** Deterministic checks for the client HUD fixture; independent of render timing and the live session. */
public final class HeartbeatCheck {
    private static final IntPredicate FAR=id->false;
    private HeartbeatCheck() {}

    private static void require(boolean passed,String reason) {
        if (!passed) throw new AssertionError("Heart alert: "+reason);
    }

    private static TranslatableContents cue(String key,Object... args) {
        return (TranslatableContents)Component.translatable(key,args).getContents();
    }

    public static void verify() {
        int[] beats={0,6,10,15};
        for (int level=0;level<=3;level++) {
            int low=0,high=0,previous=0,pulses=0;
            for (int frame=0;frame<120*8;frame++) {
                int offset=Heartbeat.sample(level,frame/8f);
                if (previous>=0 && offset<0) pulses++;
                low=Math.min(low,offset);
                high=Math.max(high,offset);
                previous=offset;
            }
            require(low==-level && high==level && beats[level]==pulses,
                    "level "+level+" peaks "+low+"/"+high+" six-second count "+pulses);
        }
        require(Heartbeat.sample(99,1.5f)==-3 && Heartbeat.sample(-1,1)==0,"clamp");
        var h=new Heartbeat();
        var name=Component.translatable("entity.the_ancient_souls.sunmane");
        var east=Component.translatable("listen.the_ancient_souls.e");
        var heard=cue("hunt.the_ancient_souls.footsteps",name,east,41);
        var seen=cue("hunt.the_ancient_souls.spotted",name,east,41);
        var cleared=cue("hunt.the_ancient_souls.clear",name,east,41);
        require(h.offset(0,.5f,FAR)==0,"idle");
        require(!h.accept(cue("event.the_ancient_souls.warning"),0)
                && !h.accept(cue("event.the_ancient_souls.active"),0)
                && !h.accept(cue("hunt.other_mod.spotted"),0)
                && !h.accept(cue("hunt.the_ancient_souls.unrelated"),0),"unrelated messages consumed");
        require(h.accept(heard,1) && h.level(1,FAR)==2 && h.level(1,id->id==41)==3,"distance");
        require(h.accept(seen,2) && h.accept(heard,3) && h.level(3,FAR)==3,"lock downgraded");
        h.accept(cue("hunt.the_ancient_souls.clear",name,east,42),4);
        require(h.level(4,FAR)==3,"wrong entity cleared lock");
        h.accept(cleared,5);
        require(h.level(5,FAR)==0 && h.offset(5,.25f,FAR)==0,"lock persisted");
        h.accept(cue("night.the_ancient_souls.warning"),6);
        require(h.level(6,FAR)==1,"exposure");
        h.accept(cue("night.the_ancient_souls.search",name,east,"41"),7);
        require(h.level(7,FAR)==2 && h.level(7,id->id==41)==3,"encoded entity");
        h.accept(cleared,8);
        require(h.level(8,FAR)==2,"hunt clear removed night investigation");
        h.accept(cue("night.the_ancient_souls.clear",name,east,"41"),9);
        require(h.level(9,FAR)==1 && h.level(46,FAR)==0,"independent exposure lifetime");
        h.accept(cue("mining.the_ancient_souls.warning",east),50);
        require(h.level(50,FAR)==1,"ore");
        h.accept(cue("mining.the_ancient_souls.urgent",east),51);
        h.accept(cue("mining.the_ancient_souls.urgent",east),89);
        require(h.level(90,FAR)==3 && h.level(91,FAR)==0,"duplicate extended expiry");
        h.accept(seen,100);
        require(h.level(99,FAR)==0,"time reversal");
        h.accept(seen,110);
        h.reset();
        require(h.level(110,FAR)==0,"session reset");
    }
}
