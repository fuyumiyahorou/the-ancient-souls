package dev.theancientsouls.clienthud;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.Trauma;
import dev.theancientsouls.world.Climate;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class SurvivalHud {
    static final KeyMapping STATUS = ClientKeys.STATUS;

    private SurvivalHud() {}

    @EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent
        public static void layers(RegisterGuiLayersEvent event) {
            // Preserve other mods’ reservations and vehicle health, without adding a row above the hotbar.
            event.registerAbove(VanillaGuiLayers.AIR_LEVEL, ResourceLocation.fromNamespaceAndPath(MOD_ID, "reserve_vitals"),
                    (g, partial) -> {
                        Minecraft mc = Minecraft.getInstance();
                        if (islandVisible()) HudLayout.reserve(Math.max(mc.gui.leftHeight, mc.gui.rightHeight));
                    });
            event.registerAbove(VanillaGuiLayers.BOSS_OVERLAY, ResourceLocation.fromNamespaceAndPath(MOD_ID, "vitals"),
                    (g, partial) -> {
                        Minecraft mc = Minecraft.getInstance();
                        float delta=partial.getGameTimeDeltaPartialTick(false);
                        if (islandVisible()) drawVitals(mc, g, mc.player, delta);
                        if (headingVisible()) {
                            HeadingHud.draw(g,HudLayout.anchor(g,HudLayout.Slot.SEASON),mc.player,mc.player.getViewYRot(delta));
                            var mob=HeadingHud.target(mc,mc.player,delta);
                            if (mob!=null) HeadingHud.health(g,HudLayout.anchor(g,HudLayout.Slot.TARGET),
                                    mob.getDisplayName().getString(),mob.getHealth(),mob.getMaxHealth());
                        }
                    });
        }
    }

    /** Suppress only the four player layers that the island replaces, and only while it is drawn. */
    @SubscribeEvent
    public static void replaceVitals(RenderGuiLayerEvent.Pre event) {
        var layer = event.getName();
        if ((VanillaGuiLayers.PLAYER_HEALTH.equals(layer) || VanillaGuiLayers.ARMOR_LEVEL.equals(layer)
                || VanillaGuiLayers.FOOD_LEVEL.equals(layer) || VanillaGuiLayers.AIR_LEVEL.equals(layer))
                && islandVisible()) event.setCanceled(true);
    }

    private static final ResourceLocation EMPTY = ResourceLocation.withDefaultNamespace("hud/heart/vehicle_container");
    private static final ResourceLocation FULL = ResourceLocation.withDefaultNamespace("hud/heart/vehicle_full");
    private static final ResourceLocation HALF = ResourceLocation.withDefaultNamespace("hud/heart/vehicle_half");

    /** Vanilla caps containers at 30 hearts but still draws absolute HP, hiding damage above 60. */
    @SubscribeEvent
    public static void mount(RenderGuiLayerEvent.Pre event) {
        if (!VanillaGuiLayers.VEHICLE_HEALTH.equals(event.getName())) return;
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc) || !(mc.player.getVehicle() instanceof dev.theancientsouls.myth.mount.FlightMount mount)
                || !mount.showVehicleHealth() || mount.getMaxHealth() <= 60) return;
        event.setCanceled(true);
        GuiGraphics g = event.getGuiGraphics();
        int y = g.guiHeight() - mc.gui.rightHeight;
        mc.gui.rightHeight += 30;
        int hp = mount.getHealth() >= mount.getMaxHealth() ? 60 : mount.getHealth() <= 0 ? 0
                : Mth.clamp(Mth.ceil(60 * mount.getHealth() / mount.getMaxHealth()), 1, 59);
        for (int i = 0; i < 30; i++) {
            int left = g.guiWidth() / 2 + 82 - i % 10 * 8;
            int top = y - i / 10 * 10;
            g.blitSprite(EMPTY, left, top, 9, 9);
            if (hp > 2 * i) g.blitSprite(hp == 2 * i + 1 ? HALF : FULL, left, top, 9, 9);
        }
    }

    public static boolean headingVisible() {
        var mc=Minecraft.getInstance();
        return mc.player!=null && mc.screen==null && !mc.options.hideGui && !mc.player.isSpectator()
                && mc.getCameraEntity()==mc.player && mc.player.isAlive() && !mc.getDebugOverlay().showDebugScreen();
    }

    public static boolean islandVisible() {
        var mc = Minecraft.getInstance();
        return active(mc) && mc.player.isAlive() && (mc.screen == null || mc.screen instanceof ChatScreen)
                && !mc.getDebugOverlay().showDebugScreen();
    }

    private static boolean active(Minecraft mc) {
        return !mc.options.hideGui && mc.gameMode != null && mc.gameMode.canHurtPlayer()
                && mc.player != null && mc.getCameraEntity() == mc.player && !mc.player.isSpectator();
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (dev.theancientsouls.clienthud.ClientKeys.consume(STATUS)) {
            if (mc.screen == null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator())
                mc.setScreen(new StatusScreen());
        }
    }

    static Component label(String key, Object... args) {
        return Component.translatable("hud." + MOD_ID + "." + key, args);
    }

    static Component calendar(Player p) {
        Climate.Season season = Climate.season(p.level(), p.blockPosition());
        return calendar(season,Climate.day(p.level()));
    }

    static Component calendar(Climate.Season season,int day) {
        if (season == Climate.Season.NONE) return label("day", day);
        return label("date", label("season." + season.name().toLowerCase(Locale.ROOT)), day);
    }

    static float value(CompoundTag v, String key, float fallback) {
        return v.contains(key) ? v.getFloat(key) : fallback;
    }

    static String decimal(float n) {
        int tenths = Math.round(n * 10);
        return tenths / 10 + "." + Math.abs(tenths % 10);
    }

    static Gui.HeartType heartType(Player player) {
        // Gui.HeartType.forPlayer is package-private. Honor NeoForge's resource overrides too.
        var type = player.hasEffect(MobEffects.POISON) ? Gui.HeartType.POISIONED
                : player.hasEffect(MobEffects.WITHER) ? Gui.HeartType.WITHERED
                : player.isFullyFrozen() ? Gui.HeartType.FROZEN : Gui.HeartType.NORMAL;
        return net.neoforged.neoforge.event.EventHooks.firePlayerHeartTypeEvent(player, type);
    }

    static void heart(GuiGraphics g, int x, int y, Gui.HeartType type, boolean hardcore, int points) {
        g.blitSprite(Gui.HeartType.CONTAINER.getSprite(hardcore, false, false), x, y, 9, 9);
        if (points > 0) g.blitSprite(type.getSprite(hardcore, points == 1, false), x, y, 9, 9);
    }

    static String injury(Player player, int part) {
        float hp = Trauma.hp(player, part);
        return hp <= 0 ? "lost" : Trauma.severe(player, part, hp) ? "bad"
                : hp < Trauma.max(player, part) ? "light" : "well";
    }

    @SuppressWarnings("deprecation")
    private static void drawVitals(Minecraft mc, GuiGraphics g, Player p, float partial) {
        var island = HudLayout.anchor(g, HudLayout.Slot.ISLAND);
        if (mc.screen == null) HudLayout.conditions(g);
        g.drawManaged(() -> {
            if (HudConfig.THERMAL_EDGES.get())
                InjuryHud.temperature(g, value(PlayerState.vitals(p), "temperature", 37));
            VitalIsland.draw(g, island, p, partial);
        });
    }
}
