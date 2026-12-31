package dev.theancientsouls.clienthud;

import com.mojang.blaze3d.platform.InputConstants;
import com.electronwill.nightconfig.core.UnmodifiableConfig;
import dev.theancientsouls.clientmap.ParchmentScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Only the display group changes. Existing options.txt bindings retain their original names. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class ClientKeys {
    public static final String CATEGORY = "key.categories." + MOD_ID;
    public static final KeyMapping STATUS = mapping("status", GLFW.GLFW_KEY_H);
    public static final KeyMapping PACK = mapping("pack", GLFW.GLFW_KEY_B);
    public static final KeyMapping HEAVY = mapping("heavy", GLFW.GLFW_KEY_G);
    public static final KeyMapping DODGE = mapping("dodge", GLFW.GLFW_KEY_V);
    public static final KeyMapping MAP = mapping("map", GLFW.GLFW_KEY_M);

    public static final KeyMapping BESTIARY = mapping("bestiary", GLFW.GLFW_KEY_K);

    public static final KeyMapping JOURNAL = mapping("journal", GLFW.GLFW_KEY_J);

    private ClientKeys() {}

    private static KeyMapping mapping(String name, int key) {
        return new KeyMapping("key." + MOD_ID + "." + name, KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM, key, CATEGORY);
    }

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(STATUS);
        event.register(PACK);
        event.register(HEAVY);
        event.register(DODGE);
        event.register(MAP);
        event.register(BESTIARY);
        event.register(JOURNAL);
    }

    @SubscribeEvent
    public static void closeSession(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        dev.theancientsouls.bestiary.BestiarySync.clear();
    }

    public static Component journal() { return KeyCaps.key(JOURNAL); }

    // NeoForge can queue a click on several mappings bound to the same physical input.
    // Resolve identical bindings consistently, irrespective of listener registration order.
    public static boolean consume(KeyMapping target) {
        if (!target.consumeClick()) return false;
        if (!target.isUnbound()) {
            for (KeyMapping candidate : Priority.ORDER) {
                if (candidate == target) return true;
                if (candidate.getKey().equals(target.getKey())
                        && candidate.getKeyModifier() == target.getKeyModifier()) break;
            }
        }
        while (target.consumeClick()) {}
        return false;
    }

    private static final class Priority {
        static final KeyMapping[] ORDER = {STATUS, JOURNAL, PACK, MAP, BESTIARY,
                dev.theancientsouls.accessories.BeltWheel.KEY, DODGE, HEAVY};
    }

    @SubscribeEvent
    public static void openJournal(ClientTickEvent.Post event) {
        while (consume(JOURNAL)) {
            var mc = Minecraft.getInstance();
            if (mc.screen == null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator())
                mc.setScreen(new JournalScreen(null));
        }
    }

    public static Component bestiary() { return KeyCaps.key(BESTIARY); }

    @SubscribeEvent
    public static void openBestiary(ClientTickEvent.Post event) {
        while (consume(BESTIARY)) {
            var mc = Minecraft.getInstance();
            if (mc.screen == null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator())
                mc.setScreen(new BestiaryScreen(null));
        }
    }

    @SubscribeEvent
    public static void openMap(ClientTickEvent.Post event) {
        while (consume(MAP)) {
            var mc = Minecraft.getInstance();
            if (mc.screen == null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator())
                ParchmentScreen.open(null);
        }
    }

    @SubscribeEvent
    public static void configure(FMLClientSetupEvent event) {
        ModList.get().getModContainerById(MOD_ID).orElseThrow()
                .registerExtensionPoint(IConfigScreenFactory.class,
                        (container,parent) -> new ConfigurationScreen(container,parent,HudSection::new));
    }

    private static final class HudSection extends ConfigurationScreen.ConfigurationSectionScreen {
        HudSection(net.minecraft.client.gui.screens.Screen parent, net.neoforged.fml.config.ModConfig.Type type,
                   net.neoforged.fml.config.ModConfig config, Component title) {
            super(parent,type,config,title);
        }

        @Override protected Element createSection(String key, UnmodifiableConfig config, UnmodifiableConfig section) {
            if (!"layout".equals(key)) return super.createSection(key,config,section);
            var label = Component.translatable(MOD_ID+".configuration.layout");
            var button = Button.builder(Component.translatable(MOD_ID+".configuration.editLayout"),
                    b -> HudEditor.open(this)).width(Button.DEFAULT_WIDTH).build();
            return new Element(label, Component.translatable(MOD_ID+".configuration.layout.tooltip"), button, null, false);
        }

        @Override protected void repositionElements() {
            // Three native buttons, two eight-pixel gaps and a five-pixel margin on each side.
            int size = Math.min(net.minecraft.client.gui.components.Button.SMALL_WIDTH,(width-26)/3);
            if (undoButton != null) undoButton.setWidth(size);
            if (resetButton != null) resetButton.setWidth(size);
            doneButton.setWidth(size);
            super.repositionElements();
        }
    }

    public static Component status() { return KeyCaps.key(STATUS); }
    public static Component pack() { return KeyCaps.key(PACK); }
    public static Component heavy() { return KeyCaps.key(HEAVY); }
    public static Component dodge() { return KeyCaps.key(DODGE); }
    public static Component map() { return KeyCaps.key(MAP); }
    public static Component sneak() { return KeyCaps.key(Minecraft.getInstance().options.keyShift); }
    public static Component use() { return KeyCaps.key(Minecraft.getInstance().options.keyUse); }
    public static Component attack() { return KeyCaps.key(Minecraft.getInstance().options.keyAttack); }
}
