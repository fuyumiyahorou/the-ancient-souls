package dev.theancientsouls.clientmap;

/** Format 1 uses explicit palette slots. Changing an RGB value recolors old sheets. */
final class SurveyInk {
    static final int VOID=1, GRASS=2, MEADOW=3, SAVANNA=4, FROST=5, FOREST=6, PINE=7,
            CANOPY=8, SAND=9, CLAY=10, ROCK=11, EARTH=12, SNOW=13, ICE=14, WATER=15,
            COLD=19, WARM=23, LAVA=27, NETHERRACK=28, BASALT=29, SOUL=30, CRIMSON=31,
            WARPED=32, ENDSTONE=33, OBSIDIAN=34;
    static final int[] RGB={
            0,1,0x91a267,0xa8b67b,0xbdb36a,0x98a998,0x637d4c,0x506f5b,0x537846,
            0xd7bd80,0xbb7954,0x999280,0x977a57,0xe0e3d4,0xa3c5ca,
            0x83afb1,0x6898a6,0x547f97,0x44657e,
            0x8eafb9,0x7898ad,0x647e99,0x4a607f,
            0x8abeb4,0x6caba5,0x558e93,0x446f81,
            0xf4ac42,0x934c3b,0x585250,0x917055,0x783d44,0x4a8276,0xd9cf9e,0x514660
    };
    private SurveyInk() {}
}
