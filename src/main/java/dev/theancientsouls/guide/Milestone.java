package dev.theancientsouls.guide;

import dev.theancientsouls.core.PlayerState;
import java.util.Locale;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Stable save IDs, independent of chapter, order and diagram layout. Never recycle an ID.
 * The guide is strictly observational. There is no unlock, grant or completion request packet.
 */
public enum Milestone {
    STONE(0), FIBER(1), TABLE(2), AXE(3), PICK(4), WOOD(5), IRON(6),
    CLAY(7), FLASK(8), FIRE(9), WATER(10), CLEAN(11), BED(12), MEAL(13),
    BRONZE(14), STEEL(15), SWORD(16), MAIL(17), LEDGER(18), RUNE(19), RECYCLE(20),
    BANDAGE(21), TREAT(22), SOUL(23), SKILL(24), PERK(25), CHARM(26), MEMORIAL(27),
    PACK(28), MAP(29), WAYSTONE(30), TRAVEL(31), HORN(32), FROST(33), SCALE(34),
    NETHER(35), EMBER(36), EMBERSTEEL(37), END(38), CRYSTAL(39), WING(40), GUARDIAN(41),

    // A second, independent word. Even unknown high bits of the first word belong to old saves.
    PRESSURE(64), ORES(65), SPIRE(66), MAZE(67), SANCTUM(68), CITADEL(69), COURT(70),
    POTENTIAL(71), FRAMES(72), SETS(73), STANDARD(74), ADVANCED(75), PINNACLE(76),
    HUNT(77), TIDE(78), DRIFT(79),

    STAGES(128), CREDIT(129), AFFINITIES(130), SLAYERS(131), SEVEN_ORES(132), WINGSITES(133), BLOOD_MOON(134), LOCAL_EVENTS(135),
    SIEGE(136), WAR_KING(137), TRIBES(138), GOLD_COURT(139), MARSHAL(140), TOMBS(141), OUTER(142), DRAGON(143),
    HUNTERS(144), INFERNAL(145), EAST(146), WEST(147), ELDER_DRAKES(148), KING_HEADS(149), TAMING(150), FLIGHT(151),
    BLUEPRINTS(152), FITTINGS(153), REGALIA(154), GREATER_RUNES(155), RELICS(156), CROPS(157), DISHES(158), VITALITY(159),
    SEALS(160), ARCHIVE(161), GATE(162), DARK_MAP(163), VANGUARD(164), REARGUARD(165), FRAGMENT(166), FINALE(167);

    private final String field;

    private final long bit;
    private final String key;
    Milestone(int id) {
        if (id < 0 || id >= 3 * Long.SIZE) throw new IllegalArgumentException("guide bit " + id);
        field = id < Long.SIZE ? "guide" : id < 2 * Long.SIZE ? "guide_extra" : "guide_phase2";
        bit = 1L << (id % Long.SIZE);
        key = name().toLowerCase(Locale.ROOT);
    }
    public long bit() { return bit; }
    public String key() { return key; }
    public static long bits(Player player) { return PlayerState.permanent(player).getLong("guide"); }
    public static long extraBits(Player player) { return PlayerState.permanent(player).getLong("guide_extra"); }
    public static long phase2Bits(Player player) { return PlayerState.permanent(player).getLong("guide_phase2"); }
    public boolean phase2() { return field.equals("guide_phase2"); }
    public boolean done(long legacy, long extra) { return done(legacy, extra, 0); }
    public boolean done(long legacy, long extra, long phase2) {
        long word = phase2() ? phase2 : field.equals("guide") ? legacy : extra;
        return (word & bit) != 0;
    }
    public boolean done(Player player) { return (PlayerState.permanent(player).getLong(field) & bit) != 0; }

    public boolean mark(Player player) {
        if (!(player instanceof ServerPlayer) || player.isSpectator()) return false;
        var data = PlayerState.permanent(player);
        long old = data.getLong(field);
        if ((old & bit) != 0) return false;
        data.putLong(field, old | bit);
        return true;
    }
}
