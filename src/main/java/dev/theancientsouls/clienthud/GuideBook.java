package dev.theancientsouls.clienthud;

import static dev.theancientsouls.guide.Milestone.*;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.enchant.Enchanting;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.food.Food;
import dev.theancientsouls.delve.DelveGear;
import dev.theancientsouls.expedition.ExpeditionItems;
import dev.theancientsouls.expedition.ExpeditionOres;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.realms.RealmGear;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.Trauma;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Client-only reading order. Links in this file are not part of the progress model. */
final class GuideBook {
    private GuideBook() {}
    record Entry(Milestone id, int col, int row, List<Milestone> leads) {}
    record Chapter(String name, String texture, Milestone emblem, List<Entry> entries) {
        Entry at(Milestone id) { return entries.stream().filter(e -> e.id == id).findFirst().orElseThrow(); }
        long count(long bits, long extra, long phase2) { return entries.stream().filter(e -> e.id.done(bits, extra, phase2)).count(); }
    }

    // Four columns. Half rows allow two paths to converge between their source icons.
    private static Entry entry(Milestone id, int col, int row, Milestone... leads) {
        return new Entry(id,col,row,List.of(leads));
    }
    static final List<Chapter> CHAPTERS = List.of(
        new Chapter("tools","stone",AXE,List.of(
            entry(STONE,0,0,TABLE), entry(FIBER,0,4,TABLE), entry(TABLE,1,2,AXE,PICK),
            entry(AXE,2,0,WOOD), entry(PICK,2,4,IRON), entry(WOOD,3,0), entry(IRON,3,4))),
        new Chapter("camp","husbandry",FIRE,List.of(
            entry(CLAY,0,0,FLASK), entry(FIRE,0,3,FLASK,MEAL), entry(FLASK,1,0,WATER),
            entry(MEAL,1,4,BED), entry(WATER,2,0,CLEAN), entry(BED,2,4), entry(CLEAN,3,0))),
        new Chapter("forge","stone",SWORD,List.of(
            entry(BRONZE,0,0,SWORD), entry(STEEL,0,4,SWORD,MAIL), entry(SWORD,1,0,RUNE),
            entry(MAIL,1,4,RUNE), entry(LEDGER,2,4,RECYCLE), entry(RUNE,2,0,RECYCLE), entry(RECYCLE,3,2))),
        new Chapter("life","adventure",SOUL,List.of(
            entry(SOUL,0,0,SKILL), entry(SKILL,1,0,PERK), entry(PERK,2,0,CHARM), entry(CHARM,3,0),
            entry(BANDAGE,0,4,TREAT), entry(TREAT,1,4,MEMORIAL), entry(MEMORIAL,3,4))),
        new Chapter("trails","adventure",MAP,List.of(
            entry(PACK,0,2,MAP,HORN), entry(MAP,1,0,WAYSTONE,FROST), entry(WAYSTONE,2,0,TRAVEL),
            entry(TRAVEL,3,0), entry(HORN,1,4,FROST), entry(FROST,2,4,SCALE), entry(SCALE,3,4))),
        new Chapter("worlds","end",CRYSTAL,List.of(
            entry(NETHER,0,0,EMBER), entry(EMBER,1,0,EMBERSTEEL), entry(EMBERSTEEL,2,0,GUARDIAN),
            entry(END,0,4,CRYSTAL,WING), entry(CRYSTAL,1,2,GUARDIAN), entry(WING,2,4), entry(GUARDIAN,3,2))),
        new Chapter("frontier","adventure",PRESSURE,List.of(
            entry(PRESSURE,0,2,ORES,SPIRE), entry(ORES,2,0), entry(SPIRE,2,4))),
        new Chapter("ruins","stone",MAZE,List.of(
            entry(MAZE,0,2,SANCTUM,CITADEL), entry(SANCTUM,1,0,COURT),
            entry(CITADEL,1,4,COURT), entry(COURT,3,2))),
        new Chapter("growth","husbandry",POTENTIAL,List.of(
            entry(POTENTIAL,0,2,FRAMES), entry(FRAMES,1,2,SETS), entry(SETS,3,2))),
        new Chapter("tiers","stone",PINNACLE,List.of(
            entry(STANDARD,0,2,ADVANCED), entry(ADVANCED,1,2,PINNACLE), entry(PINNACLE,3,2))),
        new Chapter("events","end",HUNT,List.of(
            entry(HUNT,0,2,TIDE), entry(TIDE,1,2,DRIFT), entry(DRIFT,3,2))),
        routes("journey","adventure",
                STAGES, CREDIT, AFFINITIES, SLAYERS, SEVEN_ORES, WINGSITES, BLOOD_MOON, LOCAL_EVENTS),
        routes("empires","end",
                SIEGE, WAR_KING, TRIBES, GOLD_COURT, MARSHAL, TOMBS, OUTER, DRAGON),
        routes("flightpaths","husbandry",
                HUNTERS, INFERNAL, EAST, WEST, ELDER_DRAKES, KING_HEADS, TAMING, FLIGHT),
        routes("pantry","stone",
                BLUEPRINTS, FITTINGS, REGALIA, GREATER_RUNES, RELICS, CROPS, DISHES, VITALITY),
        routes("gates","end",
                SEALS, ARCHIVE, GATE, DARK_MAP, VANGUARD, REARGUARD, FRAGMENT, FINALE));

    /** Two independent reading paths per chapter. No completion prerequisite. */
    private static Chapter routes(String name, String texture, Milestone... nodes) {
        var entries = new java.util.ArrayList<Entry>(nodes.length);
        for (int i = 0; i < nodes.length; i++) {
            int col = i % 4, row = i / 4 * 4;
            entries.add(col == 3 ? entry(nodes[i], col, row) : entry(nodes[i], col, row, nodes[i + 1]));
        }
        return new Chapter(name, texture, nodes[0], List.copyOf(entries));
    }

    static ItemStack icon(Milestone id) {
        return switch (id) {
            case STONE -> Materials.STONE_BLANK.toStack();
            case FIBER -> Materials.PLANT_FIBER.toStack();
            case TABLE -> Materials.ASSEMBLY_TABLE.toStack();
            case AXE -> Equipment.create("axe","stone");
            case PICK -> Equipment.create("pickaxe","stone");
            case WOOD -> Items.OAK_LOG.getDefaultInstance();
            case IRON -> Items.IRON_INGOT.getDefaultInstance();
            case CLAY -> Items.CLAY_BALL.getDefaultInstance();
            case FIRE -> Items.CAMPFIRE.getDefaultInstance();
            case FLASK, WATER, CLEAN -> BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,
                    id == FLASK ? "flask" : id == WATER ? "raw_water" : "clean_water")).getDefaultInstance();
            case BED -> Items.WHITE_BED.getDefaultInstance();
            case MEAL -> Food.STEW.toStack();
            case BRONZE -> Materials.BRONZE_INGOT.toStack();
            case STEEL -> Materials.STEEL_INGOT.toStack();
            case SWORD -> Equipment.create("sword","iron");
            case MAIL -> Fittings.core("iron_chestplate");
            case LEDGER -> Enchanting.LEDGER.toStack();
            case RUNE -> Items.ENCHANTING_TABLE.getDefaultInstance();
            case RECYCLE -> Items.GRINDSTONE.getDefaultInstance();
            case BANDAGE -> Trauma.BANDAGE.toStack();
            case TREAT -> Items.GLISTERING_MELON_SLICE.getDefaultInstance();
            case SOUL -> Items.SOUL_LANTERN.getDefaultInstance();
            case SKILL -> Items.WRITABLE_BOOK.getDefaultInstance();
            case PERK -> Items.AMETHYST_SHARD.getDefaultInstance();
            case CHARM -> Accessories.GUARD_RING.toStack();
            case MEMORIAL -> Items.RECOVERY_COMPASS.getDefaultInstance();
            case PACK -> Accessories.TRAVEL_PACK.toStack();
            case MAP -> Items.FILLED_MAP.getDefaultInstance();
            case WAYSTONE -> Items.LODESTONE.getDefaultInstance();
            case TRAVEL -> Items.ENDER_PEARL.getDefaultInstance();
            case HORN -> Materials.HARD_HORN.toStack();
            case FROST -> Materials.FROST_IRON_INGOT.toStack();
            case SCALE -> Materials.REDCRAG_SCALE.toStack();
            case NETHER -> Items.OBSIDIAN.getDefaultInstance();
            case EMBER -> Materials.EMBER_CORE.toStack();
            case EMBERSTEEL -> Materials.EMBER_STEEL_INGOT.toStack();
            case END -> Items.ENDER_EYE.getDefaultInstance();
            case CRYSTAL -> Materials.AETHER_CRYSTAL.toStack();
            case WING -> Items.ELYTRA.getDefaultInstance();
            case GUARDIAN -> Bosses.FROST.toStack();
            case PRESSURE -> ExpeditionItems.ECHO_SHARD.toStack();
            case ORES -> ExpeditionOres.RIME_GEM.toStack();
            case SPIRE -> ExpeditionItems.SPIRE_SEAL.toStack();
            case MAZE -> DelveGear.material(1,1);
            case SANCTUM -> RealmGear.material(1,1);
            case CITADEL -> RealmGear.material(2,1);
            case COURT -> RealmGear.material(3,1);
            case POTENTIAL -> Potential.CRYSTAL.toStack();
            case FRAMES -> Materials.HARD_HORN.toStack();
            case SETS -> Fittings.core("rock_shell_chestplate");
            case STANDARD -> new ItemStack(Items.BOOK);
            case ADVANCED -> new ItemStack(Items.BOOKSHELF);
            case PINNACLE -> new ItemStack(Items.ENCHANTED_BOOK);
            case HUNT -> new ItemStack(Items.CAMPFIRE);
            case TIDE -> new ItemStack(Items.MAGMA_CREAM);
            case DRIFT -> new ItemStack(Items.CHORUS_FRUIT);
            default -> GuidePhase.icon(id);
        };
    }
}
