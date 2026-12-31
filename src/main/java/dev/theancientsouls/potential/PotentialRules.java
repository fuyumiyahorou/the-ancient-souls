package dev.theancientsouls.potential;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** One complete price curve per world. Keep the last good pair through rejected reloads and restarts. */
@EventBusSubscriber(modid=MOD_ID)
public record PotentialRules(int step, int maximum) {
    static final ResourceLocation PATH = ResourceLocation.fromNamespaceAndPath(MOD_ID,"potential/defaults.json");
    static final PotentialRules DEFAULT = new PotentialRules(12,64);
    private static volatile PotentialRules active = DEFAULT;

    public PotentialRules {
        if (step<1 || step>Potential.SAFE_PART || maximum<1 || maximum>64)
            throw new IllegalArgumentException("expected step 1..65536 and maximum 1..64");
    }

    public static PotentialRules current() { return active; }

    public int price(long spent) {
        long threshold = Potential.limit(2);
        return spent<threshold ? 1 : (int)Math.min(maximum,2+(spent-threshold)/step);
    }

    private PotentialRules patch(Resource resource) throws IOException {
        String text;
        try (var stream=resource.open()) {
            byte[] bytes=stream.readNBytes(32769);
            if (bytes.length>32768) throw new IllegalArgumentException("exceeds 32768 bytes");
            text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
        var in=new JsonReader(new StringReader(text));
        var keys=new HashSet<String>();
        int interval=step, cap=maximum;
        in.beginObject();
        while (in.hasNext()) {
            String key=in.nextName();
            if (!keys.add(key) || in.peek()!=JsonToken.NUMBER)
                throw new IllegalArgumentException("duplicate key or non-integer at "+in.getPath());
            int value=Integer.parseInt(in.nextString());
            switch (key) {
                case "step" -> interval=value;
                case "maximum" -> cap=value;
                default -> throw new IllegalArgumentException("unknown field "+in.getPath());
            }
        }
        in.endObject();
        if (keys.isEmpty() || in.peek()!=JsonToken.END_DOCUMENT) throw new IllegalArgumentException("empty or trailing data");
        return new PotentialRules(interval,cap);
    }

    static final class Prices extends SavedData {
        static final Factory<Prices> FACTORY=new Factory<>(Prices::new, Prices::load);
        private PotentialRules valid=DEFAULT;

        static Prices load(CompoundTag tag,HolderLookup.Provider lookup) {
            var prices=new Prices();
            if (tag.contains("step",Tag.TAG_INT) && tag.contains("maximum",Tag.TAG_INT)) {
                try {
                    prices.valid=new PotentialRules(tag.getInt("step"),tag.getInt("maximum"));
                } catch (IllegalArgumentException bad) {
                    LogUtils.getLogger().warn("Invalid saved potential prices, using defaults",bad);
                }
            }
            return prices;
        }

        @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider lookup) {
            tag.putInt("step",valid.step);
            tag.putInt("maximum",valid.maximum);
            return tag;
        }

        PotentialRules reload(List<Resource> layers) {
            var next=DEFAULT;
            for (var layer:layers) {
                try {
                    next=next.patch(layer);
                } catch (IOException | IllegalArgumentException | IllegalStateException bad) {
                    LogUtils.getLogger().warn("Rejected {} / {}, keeping {}. {}",layer.sourcePackId(),PATH,valid,bad.getMessage());
                    return valid;
                }
            }
            if (!next.equals(valid)) {
                valid=next;
                setDirty();
            }
            return valid;
        }
    }

    private static void refresh(MinecraftServer server) {
        var prices=server.overworld().getDataStorage().computeIfAbsent(Prices.FACTORY,MOD_ID+"_potential_prices");
        active=prices.reload(server.getResourceManager().getResourceStack(PATH));
    }

    @SubscribeEvent public static void start(ServerStartingEvent e) { refresh(e.getServer()); }
    @SubscribeEvent public static void reload(OnDatapackSyncEvent e) {
        if (e.getPlayer()==null) refresh(e.getPlayerList().getServer());
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent e) { active=DEFAULT; }
}
