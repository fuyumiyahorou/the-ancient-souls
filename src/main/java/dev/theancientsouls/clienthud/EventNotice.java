package dev.theancientsouls.clienthud;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.clienthud.SurvivalHud.label;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.events.EventKind;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

/** Only the current player's server snapshot. A dimension change can precede the next packet. */
record EventNotice(EventKind kind, boolean warning, int seconds, boolean inside) {
    @Nullable static EventNotice current(Player player) {
        var tag = PlayerState.event(player);
        int seconds = tag.getInt("seconds");
        if (seconds <= 0) return null;
        EventKind kind = switch (tag.getString("kind")) {
            case "hunt" -> EventKind.HUNT;
            case "tide" -> EventKind.TIDE;
            case "drift" -> EventKind.DRIFT;
            default -> null;
        };
        if (kind == null || player.level().dimension() != kind.dimension()) return null;
        return new EventNotice(kind, tag.getBoolean("warning"), seconds, tag.getBoolean("inside"));
    }

    int color() { return !inside ? Panels.AQUA : warning ? Panels.GOLD : Panels.RED; }

    HudGlyph glyph() {
        return switch (kind) {
            case HUNT -> HudGlyph.HUNT;
            case TIDE -> HudGlyph.TIDE;
            case DRIFT -> HudGlyph.DRIFT;
        };
    }

    Component brief() { return label("event.short." + kind.id()); }
    Component safety() { return label("event.safety." + kind.id(), ClientKeys.sneak()); }

    Component timer() {
        String time = seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
        return label(warning ? "event.starts" : "event.ends", time);
    }

    Component summary() {
        return label(inside ? "event.inside" : "event.outside", brief(), timer());
    }

    Component detail() {
        return Component.translatable("event." + MOD_ID + "." + kind.id()).append(" · ").append(safety());
    }
}
