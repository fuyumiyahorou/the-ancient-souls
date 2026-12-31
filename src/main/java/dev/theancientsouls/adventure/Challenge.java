package dev.theancientsouls.adventure;

/** Only the player's current chamber. No site key, seed, coordinates or other room occupants. */
public record Challenge(int kind,int floor,int wing,int mask,int guards,boolean locked) {
    public static final Challenge NONE=new Challenge(0,0,-1,0,0,false);

    public Challenge {
        // The existing signed wing byte distinguishes the two tower plans. The mask is unsigned.
        boolean expanded=kind==1 && wing==-2;
        if (kind<0 || kind>5 || floor<0 || floor>(expanded?8:4) || wing< -2 || wing>3
                || kind==0 && (floor!=0 || wing!=-1 || mask!=0 || guards!=0 || locked)
                || kind!=0 && (floor==0 || (wing<0)!=(kind==1))
                || kind==2 && floor>3 || kind>=3 && floor!=1
                || mask<0 || mask>(expanded?255:15) || guards<0 || guards>255)
            throw new IllegalArgumentException("Invalid challenge");
    }
    public boolean tower() { return kind==1; }
    public int objectives() { return wing==-2 ? 8 : 4; }
    public boolean cleared() { return kind>0 && (mask&(1<<(tower()?floor-1:wing)))!=0; }
    public boolean open() { return !locked; }
    /** The first two maze wings are playable while the boss and red wing sleep. */
    public boolean blocked() { return locked && (kind!=2 || wing>=2); }
}
