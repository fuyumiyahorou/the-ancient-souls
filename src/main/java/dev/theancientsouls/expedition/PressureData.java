package dev.theancientsouls.expedition;

import dev.theancientsouls.world.Climate;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** One overworld ledger. The first successful claim fixes the identity's weight. */
final class PressureData extends SavedData {
    static final Factory<PressureData> FACTORY = new Factory<>(PressureData::new, PressureData::load);
    private static final double YEAR = Climate.DAYS_PER_YEAR * 24000.0;
    private static final int VERSION = 1;
    private static final int LAST_LEGACY_STAGE = 3;
    private final Map<String,Integer> bosses = new HashMap<>();
    private final Map<String,Integer> special = new HashMap<>();
    private final Map<String,Integer> elite = new HashMap<>();
    private boolean nether, end;
    private long bossWeight, elapsed;
    // A session-only edge detector. Never compare the world's age to the saved online total.
    private long previousTime = Long.MAX_VALUE;
    private int specialHalfPoints, eliteHalfPoints, legacyStage;

    boolean visit(ResourceKey<Level> dimension) {
        if (dimension == Level.NETHER && !nether) nether = true;
        else if (dimension == Level.END && !end) end = true;
        else return false;
        setDirty();
        return true;
    }

    boolean record(String category, String id, int tier) {
        if (category == null || id == null || id.isBlank() || id.length() > 512
                || tier < 1 || tier > ("boss".equals(category) ? 5 : 3)) return false;
        var records = switch (category) {
            case "boss" -> bosses;
            case "special" -> special;
            case "elite" -> elite;
            default -> null;
        };
        if (records == null || records.putIfAbsent(id,tier) != null) return false;
        if (records == bosses) bossWeight += tier;
        else if (records == special) specialHalfPoints = Math.min(10,specialHalfPoints+tier);
        else eliteHalfPoints = Math.min(10,eliteHalfPoints+tier);
        setDirty();
        return true;
    }

    void sample(long gameTime, boolean online) {
        long previous = previousTime;
        previousTime = gameTime;
        // Even an empty tick moves the baseline. A reset, skipped interval or frozen
        // clock is not evidence of an online tick and must never create catch-up time.
        if (online && previous != Long.MAX_VALUE && gameTime == previous + 1 && elapsed != Long.MAX_VALUE)
            advance(elapsed + 1);
    }

    void advance(long onlineTotal) {
        if (onlineTotal <= elapsed) return;
        elapsed = onlineTotal;
        setDirty();
    }

    double adventurePoints() {
        return (nether ? 15 : 0) + (end ? 15 : 0)
                + 50.0 * bossWeight / (bossWeight + 6.0)
                + (specialHalfPoints + eliteHalfPoints) * 0.5;
    }

    double points() {
        return adventurePoints() + 10.0 * elapsed / (elapsed + YEAR);
    }

    int bossCount() { return bosses.size(); }
    boolean hasSlain(String id) { return bosses.containsKey(id); }

    int stage() {
        return Math.max(legacyStage, WorldPressure.stageFor(adventurePoints(), bossCount()));
    }

    String hint() {
        return !nether ? "nether" : !end ? "end" : "hunt";
    }

    static PressureData load(CompoundTag tag, HolderLookup.Provider access) {
        var data = new PressureData();
        data.nether = tag.getBoolean("Nether");
        data.end = tag.getBoolean("End");
        data.elapsed = Math.max(0,tag.getLong("Elapsed"));
        boolean legacy = !tag.contains("ProgressVersion");
        for (String category : new String[]{"boss","special","elite"}) {
            var entries = tag.getCompound(category);
            for (String id : entries.getAllKeys()) {
                if (!entries.contains(id,Tag.TAG_INT)) continue;
                int weight = entries.getInt(id);
                // 0.44 never issued weights above three. The original "wither" key stays
                // the Overworld identity, including its original weight and claimed state.
                if (!legacy || weight <= 3) data.record(category,id,weight);
            }
        }
        // Keep legacy unlocks earned at the saved high-water mark. The saved Elapsed
        // also becomes the starting online total without inferring any missing time.
        if (legacy) {
            data.legacyStage = WorldPressure.stageFor(data.points());
        } else if (tag.getInt("ProgressVersion") == VERSION && tag.contains("LegacyStage",Tag.TAG_INT)) {
            int floor = tag.getInt("LegacyStage");
            if (floor >= 0 && floor <= LAST_LEGACY_STAGE) data.legacyStage = floor;
        }
        data.setDirty(legacy && !tag.isEmpty());
        return data;
    }

    private static CompoundTag entries(Map<String,Integer> records) {
        var tag = new CompoundTag();
        records.forEach(tag::putInt);
        return tag;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider access) {
        tag.putInt("ProgressVersion",VERSION);
        tag.putInt("LegacyStage",legacyStage);
        tag.putBoolean("Nether",nether);
        tag.putBoolean("End",end);
        tag.putLong("Elapsed",elapsed);
        tag.put("boss",entries(bosses));
        tag.put("special",entries(special));
        tag.put("elite",entries(elite));
        return tag;
    }
}
