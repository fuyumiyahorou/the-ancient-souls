package dev.theancientsouls.workshop;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One immutable rule set for both logical sides, including the current built-in defaults. */
public record WorkshopRules(Map<String,Material> materials, Map<String,Map<String,Integer>> weights,
                            Map<String,Rune> runes) {
    public record Material(int level, int width, int height) {}
    public static final int MAX_RUNES = 191; // Preserve the full 0.44 saved capacity plus every new built-in rune.
    public record Rune(String shape, int cap, String tier, String family) {
        /** Legacy definitions acquire the complete ID when inserted into a rules table. */
        public Rune(String shape,int cap) { this(shape,cap,"standard",""); }
    }

    public WorkshopRules {
        // Legacy core_shield retains its own rune board, including custom pack dimensions.
        // Its skill grade follows the iron material in every server/client rule snapshot.
        var iron=materials.get("iron");
        var face=materials.get("shield");
        if (iron!=null && face!=null && face.level()!=iron.level()) {
            materials=new LinkedHashMap<>(materials);
            materials.put("shield",new Material(iron.level(),face.width(),face.height()));
        }
        materials = Map.copyOf(materials);
        var copies = new LinkedHashMap<String,Map<String,Integer>>();
        weights.forEach((template,roles) -> copies.put(template,Map.copyOf(roles)));
        weights = Map.copyOf(copies);
        var entries = new LinkedHashMap<String,Rune>();
        runes.forEach((id,rune) -> entries.put(id,rune.family().isEmpty()
                ? new Rune(rune.shape(),rune.cap(),rune.tier(),id) : rune));
        runes = Map.copyOf(entries);
    }

    // Keep a known good baseline even when a pack filters out all built-in defaults.
    public static final WorkshopRules DEFAULTS = baseline();

    private static WorkshopRules baseline() {
        var materials = new LinkedHashMap<String,Material>();
        materials.put("wooden",new Material(1,3,3));
        materials.put("hardwood",new Material(3,3,4));
        materials.put("ebony",new Material(6,4,4));
        materials.put("stone",new Material(1,3,3));
        materials.put("flint",new Material(2,3,3));
        materials.put("copper",new Material(4,4,4));
        materials.put("iron",new Material(8,4,4));
        materials.put("bronze",new Material(6,4,4));
        materials.put("steel",new Material(12,4,4));
        materials.put("diamond",new Material(16,4,4));
        materials.put("gold",new Material(5,5,5));
        materials.put("netherite",new Material(24,5,5));
        materials.put("frost_iron",new Material(13,4,5));
        materials.put("ember_steel",new Material(13,4,5));
        materials.put("violet_steel",new Material(13,4,5));
        materials.put("dark_steel",new Material(13,4,5));
        materials.put("white_gold",new Material(22,5,5));
        materials.put("red_gold",new Material(22,5,5));
        materials.put("violet_gold",new Material(22,5,5));
        materials.put("dark_gold",new Material(22,5,5));
        materials.put("royal",new Material(25,5,5));
        materials.put("regal",new Material(25,5,5));
        materials.put("sepulchral",new Material(25,5,5));
        materials.put("leather",new Material(1,3,3));
        materials.put("chainmail",new Material(6,4,4));
        materials.put("turtle",new Material(8,4,4));
        materials.put("bow",new Material(3,4,4));
        materials.put("crossbow",new Material(6,4,4));
        materials.put("shield",new Material(8,4,4));
        materials.put("fishing_rod",new Material(1,4,4));
        materials.put("flint_and_steel",new Material(2,4,4));
        materials.put("shears",new Material(2,4,4));
        materials.put("brush",new Material(1,4,4));
        materials.put("trident",new Material(12,4,4));
        materials.put("mace",new Material(16,4,4));
        materials.put("stick",new Material(1,3,3));
        materials.put("bone",new Material(4,3,3));
        materials.put("bamboo",new Material(2,3,3));
        materials.put("hard_horn",new Material(6,3,4));
        materials.put("plant_fiber",new Material(1,3,3));
        materials.put("string",new Material(1,3,3));
        materials.put("leather_binding",new Material(4,3,3));
        materials.put("redcrag_scale",new Material(12,4,4));
        materials.put("frost_plate",new Material(14,4,4));
        materials.put("ember_scale",new Material(14,4,4));
        materials.put("wind_membrane",new Material(14,4,4));
        materials.put("aether_crystal",new Material(13,4,4));
        materials.put("sinew",new Material(5,3,3));
        materials.put("fur_lining",new Material(3,3,3));
        materials.put("mesh_lining",new Material(3,3,3));
        materials.put("adaptive_lining",new Material(13,4,4));
        materials.put("rock_shell",new Material(6,4,4));

        var weights = new LinkedHashMap<String,Map<String,Integer>>();
        weights.put("sword",Map.of("blade",60, "grip",15, "guard",15, "tie",10));
        weights.put("spear",Map.of("point",65, "shaft",25, "tie",10));
        weights.put("dagger",Map.of("edge",70, "short_grip",20, "tie",10));
        weights.put("axe",Map.of("axe",70, "grip",20, "tie",10));
        weights.put("double_axe",Map.of("primary",40, "secondary",35, "grip",15, "tie",10));
        weights.put("pickaxe",Map.of("pick",70, "grip",20, "tie",10));
        weights.put("shovel",Map.of("shovel",70, "grip",20, "tie",10));
        weights.put("hoe",Map.of("hoe",70, "grip",20, "tie",10));
        weights.put("helmet",Map.of("helmet",70, "frame",20, "lining",10));
        weights.put("chestplate",Map.of("chestplate",70, "frame",20, "lining",10));
        weights.put("leggings",Map.of("leggings",70, "frame",20, "lining",10));
        weights.put("boots",Map.of("boots",70, "frame",20, "lining",10));
        weights.put("bow",Map.of("bow",70, "grip",20, "string",10));
        weights.put("crossbow",Map.of("crossbow",70, "grip",20, "string",10));
        weights.put("shield",Map.of("shield",70, "grip",20, "tie",10));
        weights.put("fishing_rod",Map.of("fishing_rod",70, "grip",20, "string",10));
        weights.put("flint_and_steel",Map.of("flint_and_steel",70, "grip",20, "tie",10));
        weights.put("shears",Map.of("shears",70, "grip",20, "tie",10));
        weights.put("brush",Map.of("brush",70, "grip",20, "tie",10));
        weights.put("trident",Map.of("trident",70, "grip",20, "tie",10));
        weights.put("mace",Map.of("mace",70, "grip",20, "tie",10));
        weights.put("legacy_sword",Map.of("blade",70, "grip",20, "tie",10));

        var runes = new LinkedHashMap<String,Rune>();
        runes.put("minecraft:unbreaking",new Rune("line",6));
        runes.put("minecraft:piercing",new Rune("line",8));
        runes.put("minecraft:impaling",new Rune("line",10));
        runes.put("minecraft:lure",new Rune("line",6));
        runes.put("minecraft:knockback",new Rune("line",4));
        runes.put("minecraft:punch",new Rune("line",4));
        runes.put("minecraft:quick_charge",new Rune("line",6));
        runes.put("minecraft:fire_aspect",new Rune("square",4));
        runes.put("minecraft:protection",new Rune("square",8));
        runes.put("minecraft:blast_protection",new Rune("square",8));
        runes.put("minecraft:density",new Rune("square",10));
        runes.put("minecraft:flame",new Rune("square",2));
        runes.put("minecraft:silk_touch",new Rune("square",2));
        runes.put("minecraft:sharpness",new Rune("hook",10));
        runes.put("minecraft:power",new Rune("hook",10));
        runes.put("minecraft:efficiency",new Rune("hook",10));
        runes.put("minecraft:sweeping_edge",new Rune("hook",6));
        runes.put("minecraft:fire_protection",new Rune("hook",8));
        runes.put("minecraft:breach",new Rune("hook",8));
        runes.put("minecraft:smite",new Rune("fork",10));
        runes.put("minecraft:fortune",new Rune("fork",6));
        runes.put("minecraft:multishot",new Rune("fork",2));
        runes.put("minecraft:projectile_protection",new Rune("fork",8));
        runes.put("minecraft:thorns",new Rune("fork",6));
        runes.put("minecraft:channeling",new Rune("fork",2));
        runes.put("minecraft:bane_of_arthropods",new Rune("step",10));
        runes.put("minecraft:looting",new Rune("step",6));
        runes.put("minecraft:riptide",new Rune("step",6));
        runes.put("minecraft:wind_burst",new Rune("step",6));
        runes.put("minecraft:swift_sneak",new Rune("step",6));
        runes.put("minecraft:soul_speed",new Rune("step",6));
        runes.put("minecraft:frost_walker",new Rune("step",4));
        runes.put("minecraft:mending",new Rune("cross",2));
        runes.put("minecraft:infinity",new Rune("cross",2));
        runes.put("minecraft:feather_falling",new Rune("elbow",8));
        runes.put("minecraft:respiration",new Rune("elbow",6));
        runes.put("minecraft:aqua_affinity",new Rune("elbow",2));
        runes.put("minecraft:depth_strider",new Rune("elbow",6));
        runes.put("minecraft:binding_curse",new Rune("elbow",2));
        runes.put("minecraft:vanishing_curse",new Rune("elbow",2));
        runes.put("minecraft:luck_of_the_sea",new Rune("elbow",6));
        runes.put("minecraft:loyalty",new Rune("elbow",6));
        runes.put("the_ancient_souls:regulation",new Rune("elbow",3));
        runes.put("the_ancient_souls:brine_echo",new Rune("fork",1));
        runes.put("the_ancient_souls:quench_edge",new Rune("hook",1));
        runes.put("the_ancient_souls:rift_sight",new Rune("cross",1));
        runes.put("the_ancient_souls:royal_cleave",new Rune("hook",1,"pinnacle","the_ancient_souls:royal_cleave"));
        runes.put("the_ancient_souls:covenant_fangs",new Rune("fork",1,"pinnacle","the_ancient_souls:covenant_fangs"));
        runes.put("the_ancient_souls:death_siphon",new Rune("cross",1,"pinnacle","the_ancient_souls:death_siphon"));
        runes.put("the_ancient_souls:acoustic_ward",new Rune("hook",1,"advanced","the_ancient_souls:acoustic_ward"));
        runes.put("the_ancient_souls:last_chord",new Rune("fork",1,"pinnacle","the_ancient_souls:last_chord"));
        runes.put("the_ancient_souls:threefold_edge",new Rune("fork",1,"pinnacle","the_ancient_souls:threefold_edge"));
        runes.put("the_ancient_souls:cinder_wake",new Rune("fork",1,"advanced","the_ancient_souls:cinder_wake"));
        runes.put("the_ancient_souls:jade_rebuke",new Rune("hook",1,"advanced","the_ancient_souls:jade_rebuke"));
        runes.put("the_ancient_souls:stripe_rend",new Rune("step",1,"advanced","the_ancient_souls:stripe_rend"));
        runes.put("the_ancient_souls:torrent_edge",new Rune("step",1,"advanced","the_ancient_souls:torrent_edge"));
        runes.put("the_ancient_souls:cavern_glint",new Rune("fork",1,"advanced","the_ancient_souls:cavern_glint"));
        runes.put("the_ancient_souls:cataclysm_ward",new Rune("cross",1,"pinnacle","the_ancient_souls:cataclysm_ward"));
        runes.put("the_ancient_souls:permafrost_ward",new Rune("cross",1,"pinnacle","the_ancient_souls:permafrost_ward"));
        runes.put("the_ancient_souls:tempest_ward",new Rune("cross",1,"pinnacle","the_ancient_souls:tempest_ward"));
        runes.put("the_ancient_souls:threefold_sting",new Rune("step",1,"advanced","the_ancient_souls:threefold_sting"));
        runes.put("the_ancient_souls:marsh_venom",new Rune("fork",1,"advanced","the_ancient_souls:marsh_venom"));
        runes.put("the_ancient_souls:trench_cutter",new Rune("hook",1,"pinnacle","the_ancient_souls:trench_cutter"));
        runes.put("the_ancient_souls:fault_splitter",new Rune("step",1,"advanced","the_ancient_souls:fault_splitter"));
        runes.put("the_ancient_souls:gorgon_stare",new Rune("fork",1,"advanced","the_ancient_souls:gorgon_stare"));
        runes.put("the_ancient_souls:labyrinth_charge",new Rune("hook",1,"advanced","the_ancient_souls:labyrinth_charge"));
        runes.put("the_ancient_souls:black_current",new Rune("step",1,"advanced","the_ancient_souls:black_current"));
        runes.put("the_ancient_souls:hellhound_pursuit",new Rune("fork",1,"pinnacle","the_ancient_souls:hellhound_pursuit"));
        runes.put("the_ancient_souls:void_anchor",new Rune("hook",1,"pinnacle","the_ancient_souls:void_anchor"));
        runes.put("the_ancient_souls:star_rend",new Rune("hook",1,"pinnacle","the_ancient_souls:star_rend"));
        runes.put("the_ancient_souls:parallax_edge",new Rune("step",1,"pinnacle","the_ancient_souls:parallax_edge"));
        runes.put("the_ancient_souls:crimson_feast",new Rune("fork",1,"advanced","the_ancient_souls:crimson_feast"));
        runes.put("the_ancient_souls:hollow_blow",new Rune("hook",1,"advanced","the_ancient_souls:hollow_blow"));
        runes.put("the_ancient_souls:lunar_pursuit",new Rune("step",1,"advanced","the_ancient_souls:lunar_pursuit"));
        runes.put("the_ancient_souls:skybound",new Rune("cross",1,"pinnacle","the_ancient_souls:skybound"));
        for (String tribe : List.of("redgold","bloodfang","ash","blackrock","furnace"))
            runes.put("the_ancient_souls:"+tribe+"_oath", new Rune("cross",1));
        for (String name : List.of("brine_echo","quench_edge","rift_sight")) {
            String id = "the_ancient_souls:"+name;
            var rune = runes.get(id);
            runes.put(id,new Rune(rune.shape(),rune.cap(),"pinnacle",id));
        }
        for (String name : List.of("sharpness","power","efficiency","protection","unbreaking")) {
            String family = "minecraft:"+name;
            var root = runes.get(family);
            for (String tier : List.of("advanced","pinnacle"))
                runes.put("the_ancient_souls:"+tier+"_"+name,new Rune(root.shape(),root.cap(),tier,family));
        }
        for (String type : List.of("illager","curse","myth","nature","ender","gold","aquatic")) {
            String family = switch (type) {
                case "curse" -> "minecraft:smite";
                case "nature" -> "minecraft:bane_of_arthropods";
                default -> "the_ancient_souls:"+type+"_slayer";
            };
            var root = runes.computeIfAbsent(family, key -> new Rune("fork",10));
            for (String tier : List.of("advanced","pinnacle"))
                runes.put("the_ancient_souls:"+tier+"_"+type+"_slayer",new Rune(root.shape(),root.cap(),tier,family));
        }
        return new WorkshopRules(materials,weights,runes);
    }
}
