package dev.theancientsouls.clienthud;

import java.util.Arrays;
import java.util.function.IntPredicate;
import net.minecraft.network.chat.contents.TranslatableContents;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Short-lived, server-authorized signals. No nearest-enemy scan and no client-side targeting. */
public final class Heartbeat {
    private static final String HUNT="hunt."+MOD_ID+".", NIGHT="night."+MOD_ID+".", MINE="mining."+MOD_ID+".";
    private static final int LIFETIME=40;
    private static final int TRACK=0, SEARCH=1, DARK=2, ORE=3;
    private final Signal[] signals=new Signal[4];
    private record Signal(TranslatableContents message,int start,int base,int entity) {}

    public void reset() { Arrays.fill(signals,null); strongest=null; }

    private static int entity(TranslatableContents message) {
        var args=message.getArgs();
        if (args.length<3) return -1;
        // Translatable arguments may become strings after the vanilla component codec.
        try { return Integer.parseInt(String.valueOf(args[2])); }
        catch (NumberFormatException ignored) { return -1; }
    }

    private void clear(int slot,TranslatableContents message) {
        var previous=signals[slot];
        if (previous!=null && message.getArgs().length>=2
                && Arrays.equals(previous.message.getArgs(),message.getArgs())) signals[slot]=null;
    }

    // Only consume our own danger overlays. Event announcements, boss cues and all chat pass through.
    public boolean accept(TranslatableContents message,int now) {
        int slot,level;
        switch (message.getKey()) {
            case HUNT+"clear" -> { clear(TRACK,message); return true; }
            case NIGHT+"clear" -> { clear(SEARCH,message); return true; }
            case NIGHT+"warning" -> { slot=DARK; level=1; }
            case MINE+"warning" -> { slot=ORE; level=1; }
            case MINE+"urgent" -> { slot=ORE; level=3; }
            case NIGHT+"search" -> { slot=SEARCH; level=2; }
            case HUNT+"footsteps" -> { slot=TRACK; level=2; }
            case HUNT+"spotted" -> { slot=TRACK; level=3; }
            default -> { return false; }
        }
        expire(now);
        var old=signals[slot];
        if (old!=null && (old.base>level || old.message.equals(message))) return true;
        signals[slot]=new Signal(message,now,level,slot==TRACK || slot==SEARCH ? entity(message) : -1);
        return true;
    }

    boolean expire(int now) {
        boolean any=false;
        for (int i=0;i<signals.length;i++) {
            var signal=signals[i];
            if (signal==null) continue;
            if (now<signal.start || now-signal.start>=LIFETIME) signals[i]=null;
            else any=true;
        }
        return any;
    }

    // Choose the strongest live cause; simultaneous signals must never stack amplitudes.
    private Signal strongest;
    public int level(int now,IntPredicate nearby) {
        strongest=null;
        if (!expire(now)) return 0;
        int strength=0;
        for (var signal:signals) {
            if (signal==null) continue;
            int value=signal.base;
            if (value==2 && signal.entity>=0 && nearby.test(signal.entity)) value=3;
            if (value>strength || value==strength && signal.start<strongest.start) {
                strength=value;
                strongest=signal;
            }
        }
        return strength;
    }

    public int offset(int now,float partial,IntPredicate nearby) {
        int strength=level(now,nearby);
        return strength==0 ? 0 : sample(strength,now-strongest.start+Math.clamp(partial,0f,1f));
    }

    // A contraction, a recoil, and a brief rest. At 20 ticks/s these are 1, 1.67 and 2.5 Hz.
    public static int sample(int level,float age) {
        if (level<=0 || age<0 || !Float.isFinite(age)) return 0;
        int amplitude=Math.min(3,level);
        int period=amplitude==1 ? 20 : amplitude==2 ? 12 : 8;
        double phase=age%period/(.75*period);
        return phase>=1 ? 0 : (int)Math.round(-amplitude*Math.sin(2*Math.PI*phase));
    }
}
