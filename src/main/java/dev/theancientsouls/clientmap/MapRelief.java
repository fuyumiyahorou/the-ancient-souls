package dev.theancientsouls.clientmap;

/** Light arrives from the upper left of the map. Unknown neighbours cast no shadow. */
public final class MapRelief {
    private MapRelief() {}

    public static int shade(int rgb, int height, int north, int west) {
        if (height == Integer.MIN_VALUE) return rgb;
        int rise = (north == Integer.MIN_VALUE ? 0 : height-north)
                + (west == Integer.MIN_VALUE ? 0 : height-west);
        if (rise == 0) return rgb;
        // A dry brush on ridges exposes the warm paper, deep shadows take on blue-black ink.
        int wash = rise > 0 ? 0xfff1bf : 0x211927;
        int strength = Math.abs(rise) >= 3 ? 7 : 3;
        // Warm paper is almost as bright as snow. Lift its sunlit faces towards cool white.
        if (rise > 0 && rgb == SurveyInk.RGB[SurveyInk.SNOW]) {
            wash = 0xf6fbff;
            strength = rise >= 3 ? 13 : 6;
        }
        int rb = ((rgb & 0xff00ff)*(16-strength) + (wash & 0xff00ff)*strength) >>> 4;
        int g = ((rgb & 0xff00)*(16-strength) + (wash & 0xff00)*strength) >>> 4;
        return (rb & 0xff00ff) | (g & 0xff00);
    }
}
