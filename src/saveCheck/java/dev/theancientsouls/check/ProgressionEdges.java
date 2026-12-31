package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.enchant.LedgerScreen;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.ProgressionCheck.*;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Optional display fixtures. No test items, HP or input overrides are sent to the server. */
public final class ProgressionEdges {
    private static final String TIER = "runes.the_ancient_souls.tier.";
    private static int phase, ticks, first, end, total, seen;
    private static ItemStack tall;
    private static Boolean control;
    private static boolean large;
    private static CompoundTag saved;
    private static float hp;
    private static int rank, selected;

    public static Boolean wheelControl() { return control; }
    private static boolean compactCaptured, expanded;
    public static Boolean detailsKey() { return tall == null ? null : expanded; }

    public static void footer(Component label) {
        if (tall != null && label != null && label.getContents() instanceof TranslatableContents tr
                && tr.getKey().equals(TIER + "scroll")) {
            first = (int)tr.getArgs()[0];
            end = (int)tr.getArgs()[1];
            total = (int)tr.getArgs()[2];
        }
    }

    public static void number(Font font, String label, int x, int y) {
        if (!large || label == null) return;
        int bit = switch (label) {
            case "65536/65546" -> 1;
            case "+65536" -> 2;
            case "65546" -> 4;
            default -> 0;
        };
        if (bit == 0) return;
        var screen = Minecraft.getInstance().screen;
        expect(x > 0 && y > 0 && x + font.width(label) <= screen.width && y + 9 <= screen.height,
                "clipped or scaled max HP " + label);
        seen |= bit;
    }

    private static void before(ScreenEvent.Render.Pre event) {
        if (!large) return;
        var player = Minecraft.getInstance().player;
        var root = PlayerState.permanent(player);
        saved = root.getCompound("potential");
        hp = PlayerState.vitals(player).getFloat("hp_head");
        rank = PlayerState.perk(player, "potential");
        var fixture = saved.copy();
        fixture.putIntArray("parts", new int[]{65536,0,0,0,0,0});
        root.put("potential", fixture);
        PlayerState.setPerk(player, "potential", 3);
        PlayerState.vitals(player).putFloat("hp_head", 65536);
    }

    private static void after(ScreenEvent.Render.Post event) {
        var mc = Minecraft.getInstance();
        if (large) {
            PlayerState.permanent(mc.player).put("potential", saved);
            PlayerState.setPerk(mc.player, "potential", rank);
            PlayerState.vitals(mc.player).putFloat("hp_head", hp);
        }
        if (tall != null) event.getGuiGraphics().renderTooltip(mc.font, tall, 20, 32);
    }

    private static void wheel(Minecraft mc, boolean ctrl, int delta) {
        control = ctrl;
        try {
            var event = new ScreenEvent.MouseScrolled.Pre(mc.screen, 20, 32, 0, delta);
            NeoForge.EVENT_BUS.post(event);
            expect(event.isCanceled() == ctrl, "wrong wheel consumption ctrl=" + ctrl);
        } finally {
            control = null;
        }
    }

    private static void tiles(Minecraft mc, int count, boolean previous, boolean next) {
        int found = 0, arrows = 0;
        for (var child : mc.screen.children()) if (child instanceof Button b && b.visible) {
            if (b.getWidth() == 94 && b.getHeight() == 31 && b.active) found++;
            if (b.getWidth() == 23 && b.getHeight() == 18) {
                boolean left = b.getMessage().getString().equals("<");
                expect(b.active == (left ? previous : next), "page navigation mismatch");
                arrows++;
            }
        }
        expect(found == count && arrows == 2, "wrong ledger page, tiles=" + found + " expected=" + count);
    }

    static boolean tick(Minecraft mc) {
        if (++ticks < 4) return false;
        var p = mc.player;
        switch (phase) {
            case 0 -> {
                NeoForge.EVENT_BUS.addListener(ProgressionEdges::before);
                NeoForge.EVENT_BUS.addListener(ProgressionEdges::after);
                selected = p.getInventory().selected;
                for (int i = 0; i < 9; i++)
                    if (p.getInventory().getItem(i).is(Enchanting.LEDGER.get())) p.getInventory().selected = i;
                expect(p.getMainHandItem().is(Enchanting.LEDGER.get()), "ledger not returned to hotbar");
                mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            }
            case 1 -> {
                if (!(mc.screen instanceof LedgerScreen screen)) return false;
                var original = p.getMainHandItem();
                var fixture = original.copy();
                CustomData.update(DataComponents.CUSTOM_DATA, fixture, root -> {
                    var rows = root.getCompound("the_ancient_souls:runes");
                    for (var id : List.of("sharpness","efficiency","power","protection","unbreaking"))
                        for (int level = 2; level <= 3; level++) rows.putInt("minecraft:" + id + "#" + level, 1);
                    expect(rows.size() == 21, "invalid paginated ledger fixture");
                });
                p.setItemInHand(InteractionHand.MAIN_HAND, fixture);
                try { screen.init(mc, screen.width, screen.height); }
                finally { p.setItemInHand(InteractionHand.MAIN_HAND, original); }
                tiles(mc, 15, false, true);
                click(mc, screen.width/2-154+92, screen.height/2-111+202);
            }
            case 2 -> {
                tiles(mc, 6, true, false);
                shot(mc, "ledger_page2");
            }
            case 3 -> {
                var search = mc.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                        .findFirst().orElseThrow();
                search.setValue("ShArPnEsS");
                tiles(mc, 5, false, false);
                press(mc, TIER + "all");
                tiles(mc, 3, false, false);
                shot(mc, "ledger_search_standard");
            }
            case 4 -> {
                press(mc, TIER + "standard");
                tiles(mc, 1, false, false);
                shot(mc, "ledger_search_advanced");
            }
            case 5 -> {
                press(mc, TIER + "advanced");
                tiles(mc, 1, false, false);
                press(mc, TIER + "pinnacle");
                tiles(mc, 5, false, false);
                p.closeContainer();
            }
            case 6 -> {
                p.getInventory().selected = selected;
                var entries = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
                p.registryAccess().registryOrThrow(Registries.ENCHANTMENT).holders().limit(24).forEach(key -> entries.set(key, 1));
                tall = new ItemStack(Items.ENCHANTED_BOOK);
                tall.set(DataComponents.STORED_ENCHANTMENTS, entries.toImmutable());
                mc.setScreen(new InventoryScreen(p));
            }
            case 7 -> {
                if (!expanded) {
                    expect(first == 1 && total >= 25 && total < 49, "book summary hid names or kept full details " + total);
                    if (!compactCaptured) {
                        shot(mc, "scroll_compact");
                        compactCaptured = true;
                    } else expanded = true;
                    ticks = 0;
                    return false;
                }
                expect(first == 1 && end < total && total >= 49, "missing first scroll page " + first + "/" + total);
                wheel(mc, false, -1);
                shot(mc, "scroll_first");
            }
            case 8 -> {
                expect(first == 1, "plain wheel scrolled tooltip");
                for (int i = 0; i < total / 3 + 2; i++) wheel(mc, true, -1);
            }
            case 9 -> {
                expect(first > 1 && end == total, "missing last scroll page " + end + "/" + total);
                shot(mc, "scroll_last");
            }
            case 10 -> {
                for (int i = 0; i < total / 3 + 2; i++) wheel(mc, true, 1);
            }
            case 11 -> {
                expect(first == 1 && end < total, "reverse wheel did not return to top");
                tall = null;
                mc.screen.onClose();
            }
            case 12 -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
            case 13 -> {
                if (mc.screen == null || !mc.screen.getClass().getSimpleName().equals("StatusScreen")) return false;
                large = true;
            }
            case 14 -> {
                expect(seen == 1, "max body reading missing " + seen);
                shot(mc, "max_body");
            }
            case 15 -> press(mc, "hud.the_ancient_souls.growth.open");
            case 16 -> {
                expect(seen == 7, "max potential clipped " + seen);
                shot(mc, "max_growth");
            }
            case 17 -> {
                large = false;
                mc.screen.onClose();
                System.out.println("TAS_PROGRESSION_EDGES ledger=15+6 search=5/3/1/1 scroll=1.." + total + "..1 head=65536/65546");
                return true;
            }
        }
        phase++;
        ticks = 0;
        return false;
    }
}
