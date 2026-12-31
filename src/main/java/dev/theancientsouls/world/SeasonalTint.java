package dev.theancientsouls.world;

import net.minecraft.util.FastColor;

/** World-independent palette snapshot shared by chunk builders. Keep vanilla biome and resource pack detail. */
public record SeasonalTint(Climate.Season cold, Climate.Season mild, Climate.Season hot) {
    public static final SeasonalTint NONE = new SeasonalTint(Climate.Season.NONE, Climate.Season.NONE, Climate.Season.NONE);

    public static SeasonalTint at(long time) {
        return new SeasonalTint(Climate.seasonAt(time, .2f), Climate.seasonAt(time, .6f), Climate.seasonAt(time, 1f));
    }

    public int apply(int base, float temperature, boolean leaves) {
        var season = Climate.tropical(temperature) ? hot : temperature <= .25f ? cold : mild;
        return switch (season) {
            case SPRING -> blend(base, 0xabe56a, .20f);
            case AUTUMN -> leaves ? blend(base, 0xe7802e, .58f) : blend(base, 0xdabe62, .35f);
            case WINTER -> blend(base, 0xb7b693, .48f);
            case LONG_WINTER -> blend(base, 0xb0c5bc, .45f);
            case THAW -> blend(base, 0xadc98b, .24f);
            case WET -> blend(base, 0x429449, .22f);
            case DRY -> blend(base, 0xdcb45a, .30f);
            default -> base;
        };
    }

    private static int blend(int base, int tint, float amount) {
        return FastColor.ARGB32.lerp(amount, base, tint | (base & 0xff000000));
    }
}
