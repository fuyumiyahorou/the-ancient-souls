package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.Care;
import dev.theancientsouls.trauma.Trauma;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Three independent launches. Only the seed writes wounds, just before the owner's normal save. */
@EventBusSubscriber(modid = "tas_save_check", value = Dist.CLIENT)
public final class TraumaReopen {
    private static final boolean ENABLED = "trauma".equals(System.getProperty("tas.saveCheck"));
    private static final boolean LAST = Boolean.getBoolean("tas.traumaFinal");
    private static final int PASS = LAST ? 2 : Boolean.getBoolean("tas.fieldAudit") ? 1 : 0;
    private static final String VITALS = "the_ancient_souls_vitals";
    private static final String PASS_KEY = "tas_check_trauma_pass";
    private static final String DOSES_KEY = "tas_check_trauma_doses";
    private static CompoundTag loaded, joined;
    private static UUID owner;
    private static Path levelFile, playerFile;
    private static CompletableFuture<Void> pending;
    private static int settled;

    // The integrated owner's level.dat is deserialized before PlayerLoggedInEvent.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeLogin(PlayerEvent.LoadFromFile event) {
        if (ENABLED && event.getEntity() instanceof ServerPlayer p)
            loaded = p.getPersistentData().copy();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (ENABLED && event.getEntity() instanceof ServerPlayer p)
            joined = p.getPersistentData().copy();
    }

    private static void legacy(CompoundTag v) {
        expect(v.getFloat("hp_left_leg") == 4 && v.getFloat("hp_left_foot") == 2
                && v.getFloat("hp_right_leg") == 4 && v.getFloat("hp_right_foot") == 1
                && v.getInt("care_5") == 3 && v.getInt("care_7") == 3
                && v.getInt("treat_target") == 6, "legacy wounds missing " + v);
    }

    private static void migrated(CompoundTag v, int doses) {
        expect(!v.contains("hp_left_foot") && !v.contains("hp_right_foot")
                && !v.contains("care_6") && !v.contains("care_7"), "legacy keys survived " + v);
        expect(v.getFloat("hp_left_leg") == 2 && !v.contains("care_4") && v.getInt("treat_target") == 4,
                "left wound or treatment target migrated twice " + v);
        expect(doses >= 0 && doses <= 6 && v.getFloat("hp_right_leg") == 7 - doses
                && v.getInt("care_5") == doses && v.contains("care_5") == (doses > 0)
                && v.getInt("dressing_5") == (doses == 0 ? 1 : 0), "paid care lost or replayed " + v);
    }

    private static void checkpoint(CompoundTag data, int pass) {
        expect(data.contains(PASS_KEY) && data.getInt(PASS_KEY) == pass, "wrong persisted trauma pass " + pass);
        var v = data.getCompound(VITALS);
        if (pass == 0) legacy(v);
        else {
            int doses = data.getInt(DOSES_KEY);
            expect(data.contains(DOSES_KEY) && (pass == 1 ? doses > 0 && doses < 6 : doses == 0),
                    "expected partial care on first exit and finished care on second exit " + v);
            migrated(v, doses);
        }
    }

    // The player can leave before server shutdown, or still be present at the final saveAll().
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void leaving(PlayerEvent.PlayerLoggedOutEvent event) {
        if (ENABLED && event.getEntity() instanceof ServerPlayer p) prepareSave(p);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void stopping(ServerStoppingEvent event) {
        if (ENABLED && owner != null) {
            var p = event.getServer().getPlayerList().getPlayer(owner);
            if (p != null) prepareSave(p);
        }
    }

    private static void prepareSave(ServerPlayer p) {
        if (!p.getUUID().equals(owner)) return;
        var data = p.getPersistentData();
        if (data.contains(PASS_KEY) && data.getInt(PASS_KEY) == PASS) return;
        var v = PlayerState.vitals(p);
        if (PASS == 0) {
            // Inject after the final player tick. A live seed would be migrated by StateSync.
            v.putFloat("hp_left_leg", 4);
            v.putFloat("hp_left_foot", 2);
            v.putInt("treat_target", 6);
            v.putFloat("hp_right_leg", 4);
            v.putFloat("hp_right_foot", 1);
            v.putInt("care_5", 3);
            v.putInt("care_7", 3);
        } else data.putInt(DOSES_KEY, Care.remaining(p, 5));
        data.putInt(PASS_KEY, PASS);
    }

    private static void inspect(ServerPlayer p) {
        var server = p.serverLevel().getServer();
        var folder = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        expect("TAS disposable upgrade fixture".equals(server.getWorldData().getLevelName())
                && folder.getFileName().toString().matches("tas-trauma-[a-z0-9-]+")
                && folder.getParent().endsWith("build/save-check/saves")
                && server.isSingleplayerOwner(p.getGameProfile()) && p.isAlive() && !p.isCreative(),
                "not the disposable singleplayer owner");
        expect(joined != null && Trauma.count() == 6, "missing six-part login");
        if (PASS == 0) {
            expect(!joined.contains(PASS_KEY) && p.getInventory().isEmpty(), "not a new fixture");
            PlayerState.vitals(p).putFloat("water", 8); // Avoid passive rest healing during the observation.
            p.getInventory().setItem(8, Trauma.BANDAGE.toStack(2));
        } else {
            expect(loaded != null, "owner load event missing");
            checkpoint(loaded, PASS - 1);
            int doses = PASS == 1 ? 6 : loaded.getInt(DOSES_KEY);
            migrated(joined.getCompound(VITALS), doses);
            expect(p.getInventory().getItem(8).is(Trauma.BANDAGE.get())
                    && p.getInventory().countItem(Trauma.BANDAGE.get()) == 2, "spare bandages changed");
            System.out.println("TAS_TRAUMA_LOGIN pass=" + PASS + " legacy=" + (PASS == 1)
                    + " left=2 target=4 right=" + (7 - doses) + " doses=" + doses + " spare=2");
        }
        owner = p.getUUID();
        levelFile = server.getWorldPath(LevelResource.LEVEL_DATA_FILE);
        playerFile = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(owner + ".dat");
    }

    static boolean tick(Minecraft mc, boolean reopen) {
        expect(ENABLED && reopen == (PASS > 0), "traumaFinal also requires fieldAudit");
        if (mc.screen != null) return false;
        if (pending == null) {
            var id = mc.player.getUUID();
            var server = mc.getSingleplayerServer();
            pending = server.submit(() -> inspect(server.getPlayerList().getPlayer(id)));
            return false;
        }
        if (!pending.isDone()) return false;
        pending.join();
        if (PASS == 0) return true;
        var v = PlayerState.vitals(mc.player);
        if (!v.contains("hp_left_leg")) return false;
        int doses = Care.remaining(mc.player, 5);
        migrated(v, doses);
        if (LAST) {
            if (doses != 0 || ++settled < 25) return false;
        } else {
            if (doses == 6) return false;
            expect(doses > 0, "first client missed the in-progress treatment window");
        }
        expect(mc.player.getInventory().countItem(Trauma.BANDAGE.get()) == 2, "client spare bandages");
        System.out.println("TAS_TRAUMA_CLIENT pass=" + PASS + " left=2 target=4 right="
                + Trauma.hp(mc.player, 5) + " doses=" + doses + " spare=2");
        return true;
    }

    static void checkSaved() throws IOException {
        // Called after Minecraft.disconnect() joins the server thread. Do not edit either file.
        var world = NbtIo.readCompressed(levelFile, NbtAccounter.create(64L << 20));
        var embedded = world.getCompound("Data").getCompound("Player").getCompound("NeoForgeData");
        var separate = NbtIo.readCompressed(playerFile, NbtAccounter.create(64L << 20)).getCompound("NeoForgeData");
        checkpoint(embedded, PASS);
        checkpoint(separate, PASS);
        expect(embedded.getCompound(VITALS).equals(separate.getCompound(VITALS)), "owner and playerdata disagree");
        var v = embedded.getCompound(VITALS);
        System.out.println("TAS_TRAUMA_DISK pass=" + PASS + " both=true left=" + v.getFloat("hp_left_leg")
                + " right=" + v.getFloat("hp_right_leg") + " target=" + v.getInt("treat_target")
                + " care5=" + v.getInt("care_5") + " care7=" + v.getInt("care_7")
                + " oldFeet=" + v.contains("hp_left_foot") + " finished=" + v.getInt("dressing_5"));
    }
}
