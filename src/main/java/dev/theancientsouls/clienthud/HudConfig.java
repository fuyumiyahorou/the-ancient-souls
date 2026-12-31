package dev.theancientsouls.clienthud;

import net.neoforged.neoforge.common.ModConfigSpec;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

/** Safe to register from the common entry point. Values are read exclusively during client rendering. */
public final class HudConfig {
    public enum Parts implements net.neoforged.neoforge.common.TranslatableEnum {
        ALWAYS, INJURED, OFF;

        @Override public net.minecraft.network.chat.Component getTranslatedName() {
            return net.minecraft.network.chat.Component.translatable("the_ancient_souls.configuration.parts."
                    + name().toLowerCase(java.util.Locale.ROOT));
        }
    }
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.EnumValue<Parts> PARTS;
    public static final ModConfigSpec.BooleanValue THERMAL_EDGES;
    public static final ModConfigSpec.BooleanValue MINIMAP;
    public static final ModConfigSpec.IntValue COMPASS_RANGE;
    private static final Map<String,ModConfigSpec.IntValue> OFFSETS = new LinkedHashMap<>();
    public static final int MIN_SCALE=75, DEFAULT_SCALE=100, MAX_SCALE=150;
    public static final ModConfigSpec.IntValue ISLAND_SCALE;
    public static final int LIMIT = 32767;

    public static ModConfigSpec.IntValue dx(String slot) { return OFFSETS.get(slot+"X"); }
    public static ModConfigSpec.IntValue dy(String slot) { return OFFSETS.get(slot+"Y"); }

    static {
        var builder = new ModConfigSpec.Builder();
        dev.theancientsouls.inventoryops.InventoryOptions.configure(builder);
        PARTS = builder.comment("Legacy option retained for older profiles. The island always displays the six body parts.")
                .translation("the_ancient_souls.configuration.parts").defineEnum("parts", Parts.INJURED);
        THERMAL_EDGES = builder.comment("Tint the outer screen edges when approaching hypothermia or heatstroke.")
                .translation("the_ancient_souls.configuration.thermalEdges").define("thermalEdges", true);
        MINIMAP = builder.comment("Show the compact map of explored terrain.")
                .translation("the_ancient_souls.configuration.minimap").define("minimap",false);
        COMPASS_RANGE = builder.comment("Maximum horizontal distance in blocks for map symbols on the compass. Zero hides symbols.")
                .translation("the_ancient_souls.configuration.compassRange").defineInRange("compassRange",512,0,4096);
        builder.comment("Offsets in scaled GUI pixels relative to each HUD anchor.")
                .translation("the_ancient_souls.configuration.layout").push("layout");
        ISLAND_SCALE = builder.comment("Survival HUD island scale in percent. Small windows may limit the displayed size.")
                .translation("the_ancient_souls.configuration.islandScale")
                .defineInRange("islandScale",DEFAULT_SCALE,MIN_SCALE,MAX_SCALE);
        // Keep old status, body, temperature and soul offsets on disk only.
        for (String slot : List.of("season","temp","status","body","event","challenge","combat","minimap","soul","target","island")) {
            for (String axis : List.of("X","Y")) {
                String key=slot+axis;
                OFFSETS.put(key,builder.translation("the_ancient_souls.configuration."+key)
                        .defineInRange(key,0,-LIMIT,LIMIT));
            }
        }
        builder.pop();
        SPEC = builder.build();
    }

    private HudConfig() {}
}
