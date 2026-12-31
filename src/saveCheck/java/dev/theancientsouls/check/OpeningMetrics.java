package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import com.google.gson.Gson;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.trauma.Trauma;
import dev.theancientsouls.world.Climate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.Vec3;

/** One fresh integrated server per attempt. No measurements from the separate tor pickup fixture. */
final class OpeningMetrics {
    static final boolean SAMPLE = Boolean.getBoolean("tas.openingSample") && "opening".equals(System.getProperty("tas.saveCheck"));
    private static Vec3 previous;
    private static double walked;
    private static final Gson JSON = new Gson();
    private static final Map<String,Object> sample = new LinkedHashMap<>();
    private static long start;
    private static boolean pending;

    static void start(ServerPlayer p, long initial, String route) {
        var level = p.serverLevel();
        expect(sample.isEmpty() && "opening".equals(System.getProperty("tas.saveCheck"))
                && p.getInventory().isEmpty() && p.gameMode.getGameModeForPlayer().isSurvival()
                && level.getDifficulty() == Difficulty.HARD && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                && level.getSeed() == Long.getLong("tas.seedNumber",77113L), "unexpected opening world or player");
        start = initial;
        var at = p.blockPosition();
        var biome = level.getBiome(at);
        float ambient = biome.value().getBaseTemperature();
        String climate = ambient <= .25f ? "cold" : ambient >= .9f ? "hot" : "mild";
        String id = biome.unwrapKey().orElseThrow().location().toString();
        if (SAMPLE) {
            expect(route.equals("mining") && level.getGameRules().getInt(GameRules.RULE_SPAWN_RADIUS)==0,
                    "sample requires zero-radius mining opening");
            boolean arid = switch (id) {
                case "minecraft:desert","minecraft:badlands","minecraft:eroded_badlands","minecraft:wooded_badlands" -> true;
                default -> false;
            };
            if (climate.equals("hot") && !arid) climate = "other";
            sample.put("base_temperature",ambient);
            sample.put("season",Climate.season(level,at).toString());
            sample.put("direction",System.getProperty("tas.digDirection","north"));
            sample.put("repair",Boolean.getBoolean("tas.fieldRepair"));
            sample.put("cautious",OpeningCheck.CAUTIOUS);
            sample.put("surface_water",Boolean.getBoolean("tas.surfaceWater"));
            previous = p.position();
            // Bound the village check to currently loaded chunks. Do not generate unseen terrain.
            var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            double closest = Double.POSITIVE_INFINITY;
            int loaded = 0;
            var center = p.chunkPosition();
            for (int x=center.x-8;x<=center.x+8;x++) for (int z=center.z-8;z<=center.z+8;z++) {
                var chunk = level.getChunkSource().getChunkNow(x,z);
                if (chunk==null) continue;
                loaded++;
                for (var entry : chunk.getAllStarts().entrySet()) {
                    var name = registry.getKey(entry.getKey());
                    if (!entry.getValue().isValid() || name==null || !name.getPath().startsWith("village_")) continue;
                    var box = entry.getValue().getBoundingBox();
                    closest = Math.min(closest,Math.hypot(at.getX()-Math.clamp(at.getX(),box.minX(),box.maxX()),
                            at.getZ()-Math.clamp(at.getZ(),box.minZ(),box.maxZ())));
                }
            }
            sample.put("village_chunks_checked",loaded);
            sample.put("village_loaded_box_distance",Double.isFinite(closest) ? Math.round(closest) : -1L);
            sample.put("spawn_village_poi",level.isVillage(at));
        }
        System.out.println("TAS_OPEN_SPAWN "+level.getSeed()+" "+at+" "+id+" climate="+climate+" season="+Climate.season(level,at));
        sample.put("route",route);
        sample.put("seed",level.getSeed());
        sample.put("climate",climate);
        sample.put("biome",id);
        sample.put("spawn",at.toShortString());
        sample.put("start_water",Survival.water(p));
        sample.put("start_food",p.getFoodData().getFoodLevel());
        sample.put("manual_axes",0);
        sample.put("manual_picks",0);
        sample.put("manual_swords",0);
        if (OpeningCheck.MELT) {
            sample.put("melt_opening",true);
            sample.put("manual_shovels",0);
        }
        inventory(p).keySet().forEach(key -> sample.put(key,0));
        checkpoint(p,"spawn",-1);
        emit();
        if (SAMPLE) expect(!climate.equals("other"), "hot but not desert or badlands: "+id);
    }

    static void travel(ServerPlayer p) {
        if (!SAMPLE || previous==null) return;
        walked+=previous.distanceTo(p.position());
        previous=p.position();
    }

    static void failed(ServerPlayer p,String stage,String reason,long severe) {
        if (sample.isEmpty()) return;
        sample.put("failure_stage",stage);
        sample.put("failure",reason);
        if (p!=null && !"death".equals(sample.get("last_stage"))) checkpoint(p,"failed",severe);
        emit();
    }

    // Only count a confirmed delivery after verifying all real inputs and the cursor.
    static void assembled(ServerPlayer p, EquipmentTemplate template, ItemStack head, BlockPos table, int destination) {
        if (sample.isEmpty()) return; // AssemblyFixture is also used by the separate guide test.
        String key=switch (template) {
            case AXE -> "manual_axes";
            case PICKAXE -> "manual_picks";
            case SWORD -> "manual_swords";
            case SHOVEL -> "manual_shovels";
            default -> throw new IllegalArgumentException("unexpected opening template "+template);
        };
        sample.put(key,(int)sample.get(key)+1);
        pending=true;
        System.out.println("TAS_OPEN_ASSEMBLY elapsed="+(p.level().getGameTime()-start)+" template="+template
                +" head="+BuiltInRegistries.ITEM.getKey(head.getItem())+" inputs="+template.size()
                +" table="+table+" destination="+destination);
    }

    // Record the first server tick showing the new sip. The client releases
    // crouch and validates the result several ticks later.
    static void drank(ServerPlayer p,long firstSevere) {
        if (sample.isEmpty() || sample.containsKey("water_tick")) return;
        checkpoint(p,"SIP",firstSevere);
        emit();
    }

    // A hunt can still fail while quarrying furnace stone after the second shell.
    static void hunted(ServerPlayer p,long firstSevere) {
        if (sample.isEmpty() || sample.containsKey("source_tick")) return;
        checkpoint(p,"HUNTED_SHELL",firstSevere);
        emit();
    }

    // Only count stock withdrawn by completed, synchronous server actions. Natural
    // pickups between actions cannot hide spent ingredients. Sticks include fuel.
    private static Map<String,Integer> inventory(ServerPlayer p) {
        var inv = p.getInventory();
        var stock = new LinkedHashMap<String,Integer>();
        stock.put("stone_spent",inv.countItem(Materials.STONE_BLANK.get()));
        stock.put("sticks_spent",inv.countItem(Items.STICK));
        stock.put("fiber_spent",inv.countItem(Materials.PLANT_FIBER.get()));
        stock.put("logs_spent",inv.items.stream().filter(s -> s.is(ItemTags.LOGS_THAT_BURN)).mapToInt(s -> s.getCount()).sum());
        stock.put("furnace_stone_spent",HuntingOpening.stoneCount(p));
        stock.put("charcoal_spent",inv.countItem(Items.CHARCOAL));
        stock.put("bandages_spent",inv.countItem(Trauma.BANDAGE.get()));
        stock.put("patches_spent",inv.countItem(Equipment.FIELD_PATCH.get()));
        stock.put("shells_spent",inv.countItem(HuntingOpening.shell()));
        stock.put("ore_spent",inv.countItem(Items.RAW_COPPER)+inv.countItem(Items.RAW_IRON)+inv.countItem(ExploringOpening.frostOre()));
        return stock;
    }

    static void measure(ServerPlayer p, Consumer<ServerPlayer> action) {
        if (sample.isEmpty()) {
            action.accept(p);
            return;
        }
        var before = inventory(p);
        try {
            action.accept(p);
        } finally {
            inventory(p).forEach((key,count) -> {
                int delta = before.get(key)-count;
                if (delta > 0) {
                    sample.put(key,(int)sample.get(key)+delta);
                    pending = true;
                }
            });
            if (pending) emit();
        }
    }

    static void checkpoint(ServerPlayer p, String phase, long firstSevere) {
        if (sample.isEmpty()) return;
        long elapsed = p.level().getGameTime()-start;
        String key = switch (phase) {
            case "EARLY_BANDAGE","TABLE","AXE","PICK","BANDAGE","FIRE","WATER","BED","SET_BED","FURNACE_START" ->
                phase.toLowerCase(java.util.Locale.ROOT);
            case "HUNTED_SHELL","RUIN_CACHE" -> "source";
            case "SIP" -> "water";
            default -> phase.startsWith("RAW_") ? "source" : phase.startsWith("SMELTED_") ? "ingots" : phase.startsWith("BLADE_") ? "blade"
                    : phase.startsWith("SWORD_") ? "sword" : null;
        };
        if (key != null) sample.putIfAbsent(key+"_tick",elapsed);
        if (OpeningCheck.MELT) {
            if ("SHOVEL".equals(phase) || "SNOW".equals(phase) || "MELT_READY".equals(phase) || "SIP".equals(phase)) {
                var prefix=phase.toLowerCase(java.util.Locale.ROOT)+"_";
                sample.put(prefix+"tick",elapsed);
                sample.put(prefix+"distance",Math.round(walked));
                sample.put(prefix+"water",Survival.water(p));
                var v=dev.theancientsouls.core.PlayerState.vitals(p);
                sample.put(prefix+"temperature",v.getFloat("temperature"));
                sample.put(prefix+"thirst",v.getInt("thirst"));
                sample.put(prefix+"parasites",v.getInt("parasites"));
            }
            if ("WATER".equals(phase)) expect((int)sample.get("manual_shovels")==1 && sample.containsKey("sip_tick"),
                    "unverified melt route");
        }
        if (SAMPLE) {
            sample.put("distance",Math.round(walked));
            sample.put("last_pos",p.blockPosition().toShortString());
            sample.put("village_poi_seen",Boolean.TRUE.equals(sample.get("village_poi_seen")) || p.serverLevel().isVillage(p.blockPosition()));
            if ("ingots".equals(key)) {
                sample.put("metal",phase.substring("SMELTED_".length()));
                expect((int)sample.get("manual_axes")==1 && (int)sample.get("manual_picks")==3
                        && (int)sample.get("ore_spent")==2 && (int)sample.get("furnace_stone_spent")==8
                        && (int)sample.get("stone_spent")>=4 && (int)sample.get("fiber_spent")>=24
                        && (int)sample.get("sticks_spent")>=7 && (int)sample.get("logs_spent")>=2,
                        "missing opening costs "+sample);
                long prior=0;
                for (var mark : java.util.List.of("table","axe","pick","water","water_verified","bed","set_bed","source","furnace_start","ingots")) {
                    expect(sample.get(mark+"_tick") instanceof Long t && t>=prior,"missing or unordered "+mark);
                    prior=(long)sample.get(mark+"_tick");
                }
            }
        }
        if ("blade".equals(key)) {
            sample.put("blade_item",BuiltInRegistries.ITEM.getKey(p.getMainHandItem().getItem()).toString());
            sample.put("metal",phase.substring("BLADE_".length()));
        }
        if ("sword".equals(key)) expect(phase.substring("SWORD_".length()).equals(sample.get("metal")),
                "blade and finished sword use different metals");
        if ("WATER".equals(phase)) sample.putIfAbsent("water_verified_tick",elapsed);
        sample.put("last_stage",phase);
        sample.put("last_tick",elapsed);
        sample.put("first_severe_tick",firstSevere);
        sample.put("water",Survival.water(p));
        sample.put("food",p.getFoodData().getFoodLevel());
        pending = true;
        // The blade and its assembly can share one server action. Keep the first
        // metal part in the evidence even if confirmation or delivery then fails.
        if ("death".equals(phase) || "severe".equals(phase) || "blade".equals(key)) emit();
    }

    private static void emit() {
        System.out.println("TAS_OPEN_MEASURE "+JSON.toJson(sample));
        pending = false;
    }
}
