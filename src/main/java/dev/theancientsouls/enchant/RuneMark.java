package dev.theancientsouls.enchant;

/** Five rows of five pixels. The identity stays fixed when a piece is turned,
 * moved, upgraded or changed by a workshop data pack. No item data is written. */
final class RuneMark {
    private RuneMark() {}

    private static int rows(int a, int b, int c, int d, int e) {
        return a | b << 5 | c << 10 | d << 15 | e << 20;
    }

    static int forId(String id) {
        return switch (id) {
            case "minecraft:unbreaking" -> rows(31,17,21,17,31);
            case "minecraft:piercing" -> rows(5,9,31,9,5);
            case "minecraft:impaling" -> rows(21,21,31,4,4);
            case "minecraft:lure" -> rows(4,4,4,5,2);
            case "minecraft:knockback" -> rows(9,18,4,18,9);
            case "minecraft:punch" -> rows(6,12,24,12,6);
            case "minecraft:quick_charge" -> rows(12,6,31,12,6);
            case "minecraft:fire_aspect" -> rows(4,6,23,21,14);
            case "minecraft:protection" -> rows(31,17,17,10,4);
            case "minecraft:blast_protection" -> rows(21,14,31,14,21);
            case "minecraft:density" -> rows(4,14,31,0,31);
            case "minecraft:flame" -> rows(8,12,14,31,10);
            case "minecraft:silk_touch" -> rows(14,17,10,17,14);
            case "minecraft:sharpness" -> rows(16,24,13,6,13);
            case "minecraft:power" -> rows(6,9,31,9,6);
            case "minecraft:efficiency" -> rows(14,20,4,4,14);
            case "minecraft:sweeping_edge" -> rows(0,24,6,17,14);
            case "minecraft:fire_protection" -> rows(4,14,21,10,4);
            case "minecraft:breach" -> rows(23,21,25,9,6);
            case "minecraft:smite" -> rows(4,31,4,4,4);
            case "minecraft:fortune" -> rows(10,31,14,31,10);
            case "minecraft:multishot" -> rows(4,14,21,4,4);
            case "minecraft:projectile_protection" -> rows(4,14,4,17,14);
            case "minecraft:thorns" -> rows(21,21,14,4,4);
            case "minecraft:channeling" -> rows(12,6,14,4,2);
            case "minecraft:bane_of_arthropods" -> rows(10,4,31,14,21);
            case "the_ancient_souls:advanced_nature_slayer" -> rows(11,4,31,14,21);
            case "the_ancient_souls:pinnacle_nature_slayer" -> rows(27,4,31,14,21);
            case "the_ancient_souls:advanced_curse_slayer" -> rows(5,31,4,4,4);
            case "the_ancient_souls:pinnacle_curse_slayer" -> rows(21,31,4,4,4);
            case "the_ancient_souls:illager_slayer" -> rows(14,31,10,4,14);
            case "the_ancient_souls:advanced_illager_slayer" -> rows(15,31,10,4,14);
            case "the_ancient_souls:pinnacle_illager_slayer" -> rows(31,31,10,4,14);
            case "the_ancient_souls:myth_slayer" -> rows(4,21,31,14,17);
            case "the_ancient_souls:advanced_myth_slayer" -> rows(5,21,31,14,17);
            case "the_ancient_souls:pinnacle_myth_slayer" -> rows(21,21,31,14,17);
            case "the_ancient_souls:ender_slayer" -> rows(0,14,21,14,0);
            case "the_ancient_souls:advanced_ender_slayer" -> rows(1,14,21,14,0);
            case "the_ancient_souls:pinnacle_ender_slayer" -> rows(17,14,21,14,0);
            case "the_ancient_souls:gold_slayer" -> rows(4,14,17,21,14);
            case "the_ancient_souls:advanced_gold_slayer" -> rows(5,14,17,21,14);
            case "the_ancient_souls:pinnacle_gold_slayer" -> rows(21,14,17,21,14);
            case "the_ancient_souls:aquatic_slayer" -> rows(4,10,10,17,14);
            case "the_ancient_souls:advanced_aquatic_slayer" -> rows(5,10,10,17,14);
            case "the_ancient_souls:pinnacle_aquatic_slayer" -> rows(21,10,10,17,14);
            case "minecraft:looting" -> rows(14,4,14,17,31);
            case "minecraft:riptide" -> rows(4,18,29,2,4);
            case "minecraft:wind_burst" -> rows(10,21,0,14,4);
            case "minecraft:swift_sneak" -> rows(0,9,18,9,0);
            case "minecraft:soul_speed" -> rows(6,9,6,28,31);
            case "minecraft:frost_walker" -> rows(4,21,14,21,4);
            case "minecraft:mending" -> rows(4,4,31,4,4);
            case "minecraft:infinity" -> rows(0,10,21,10,0);
            case "minecraft:feather_falling" -> rows(24,28,14,6,1);
            case "minecraft:respiration" -> rows(6,9,6,16,6);
            case "minecraft:aqua_affinity" -> rows(4,4,10,17,14);
            case "minecraft:depth_strider" -> rows(4,4,21,14,4);
            case "minecraft:binding_curse" -> rows(14,10,31,21,31);
            case "minecraft:vanishing_curse" -> rows(17,10,4,10,17);
            case "minecraft:luck_of_the_sea" -> rows(0,14,19,14,0);
            case "minecraft:loyalty" -> rows(10,31,31,14,4);
            case "the_ancient_souls:regulation" -> rows(4,14,21,14,4);
            case "the_ancient_souls:brine_echo" -> rows(2,6,13,18,13);
            case "the_ancient_souls:quench_edge" -> rows(4,31,14,4,14);
            case "the_ancient_souls:rift_sight" -> rows(4,10,21,10,4);
            case "the_ancient_souls:advanced_sharpness" -> rows(17,24,13,6,13);
            case "the_ancient_souls:pinnacle_sharpness" -> rows(21,24,13,6,13);
            case "the_ancient_souls:advanced_power" -> rows(21,9,31,9,6);
            case "the_ancient_souls:pinnacle_power" -> rows(31,9,31,9,6);
            case "the_ancient_souls:advanced_efficiency" -> rows(17,20,4,4,14);
            case "the_ancient_souls:pinnacle_efficiency" -> rows(21,20,4,4,14);
            case "the_ancient_souls:advanced_protection" -> rows(21,17,17,10,4);
            case "the_ancient_souls:pinnacle_protection" -> rows(21,31,17,10,4);
            case "the_ancient_souls:advanced_unbreaking" -> rows(21,17,21,17,31);
            case "the_ancient_souls:pinnacle_unbreaking" -> rows(21,31,21,17,31);
            // Use the complete namespaced id, not the translated text or registry order.
            default -> 0x421084 | (net.minecraft.util.Mth.murmurHash3Mixer(id.hashCode()) & 0x1ffffff);
        };
    }
}
