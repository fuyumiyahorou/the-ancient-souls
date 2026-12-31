package dev.theancientsouls.guide;

import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.events.WorldEvents;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.myth.mount.FlightMount;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.guide.Milestone.*;

/** Facts witnessed on the server. No structure searches, scans of nearby mobs or inferred past kills. */
@EventBusSubscriber(modid = MOD_ID)
public final class PhaseTwoDiscovery {
    private PhaseTwoDiscovery() {}

    static void visit(ServerPlayer player) {
        var level = player.serverLevel();
        if (!STAGES.done(player) && WorldPressure.stage(level) >= 1) STAGES.mark(player);
        if (!CREDIT.done(player) && WorldPressure.bossCount(level) > 0) CREDIT.mark(player);
        if (!BLOOD_MOON.done(player) && WorldEvents.bloodMoon(level)) BLOOD_MOON.mark(player);
        if (level.dimension() == AbyssGates.ABYSS) {
            DARK_MAP.mark(player);
            if (AbyssGates.homeCenter(player).isPresent()) GATE.mark(player);
        }
        if (player.getVehicle() instanceof FlightMount mount && player.getUUID().equals(mount.ownerId())) {
            TAMING.mark(player);
            if (mount.airborne()) FLIGHT.mark(player);
        }
    }

    static void item(ServerPlayer player, ItemStack stack) {
        if (dev.theancientsouls.food.harvest.HarvestTable.isDish(stack)) DISHES.mark(player);
        if (stack.is(Items.ECHO_SHARD)) ARCHIVE.mark(player);
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!id.getNamespace().equals(MOD_ID)) return;
        switch (id.getPath()) {
            case "rime_gem", "pyre_gem", "chime_gem", "skyheart_gem", "void_crystal",
                 "ancient_fragment", "inferno_gem" -> SEVEN_ORES.mark(player);
            case "spire_seal", "ring_basalt", "censer_heart", "folded_star",
                 "tide_pearl", "brand_core", "veil_fin" -> WINGSITES.mark(player);
            case "illager_captain_mark", "illager_knight_mark", "illager_tamer_mark",
                 "illager_archmage_mark", "illager_general_mark" -> SIEGE.mark(player);
            case "regal_ingot" -> WAR_KING.mark(player);
            case "redgold_crest", "bloodfang_crest", "ash_crest", "blackrock_crest", "furnace_crest" ->
                TRIBES.mark(player);
            case "royal_ingot" -> GOLD_COURT.mark(player);
            case "marshal_sigil" -> MARSHAL.mark(player);
            case "immortal_compass", "sepulchral_ingot" -> TOMBS.mark(player);
            case "void_fang", "void_scale", "parallax_shard" -> OUTER.mark(player);
            case "astral_bait", "astral_chitin" -> DRAGON.mark(player);
            case "phoenix_plume", "xuanwu_scute", "tiger_whisker", "jiao_scale", "zhu_scale" -> EAST.mark(player);
            case "cataclysm_heart", "permafrost_heart", "tempest_heart" -> ELDER_DRAKES.mark(player);
            case "triune_scale" -> KING_HEADS.mark(player);
            case "core_royal_helmet", "core_royal_chestplate", "core_royal_leggings", "core_royal_boots",
                 "core_regal_helmet", "core_regal_chestplate", "core_regal_leggings", "core_regal_boots" ->
                REGALIA.mark(player);
            case "warden_fork", "marrow_casket", "infernal_fan", "void_mirror" -> RELICS.mark(player);
            case "radish_seeds", "pea_seeds", "tomato_seeds", "maize_seeds", "onion_seeds",
                 "oat_seeds", "cabbage_seeds", "leek_seeds" -> CROPS.mark(player);
            case "life_essence", "ancient_life_core" -> VITALITY.mark(player);
            case "earth_soul_seal", "infernal_soul_seal", "void_soul_seal" -> SEALS.mark(player);
            case "soul_prism" -> FRAGMENT.mark(player);
            case "fragment_pendant" -> FINALE.mark(player);
        }
    }

    @SubscribeEvent
    public static void strike(LivingDamageEvent.Post event) {
        if (!(event.getNewDamage() > 0) || !(event.getSource().getEntity() instanceof ServerPlayer player)
                || player.isSpectator() || !player.isAlive()) return;
        var target = event.getEntity();
        if (!AFFINITIES.done(player) && !Affinity.of(target).isEmpty()) AFFINITIES.mark(player);
        if (target.getType() == EntityType.ENDER_DRAGON) DRAGON.mark(player);
        var id = BuiltInRegistries.ENTITY_TYPE.getKey(target.getType());
        if (!id.getNamespace().equals(MOD_ID)) return;
        switch (id.getPath()) {
            case "bristleboar", "barkbeetle", "sunfrill", "sunmane", "reedstinger", "snarebloom", "river_piranha", "reef_shark" -> HUNTERS.mark(player);
            case "wild_bone_dragon", "lava_dragon", "magma_behemoth" -> INFERNAL.mark(player);
            case "chimera", "hydra", "leviathan", "cyclops", "medusa", "minotaur", "kraken", "cerberus",
                 "cockatrice", "wyvern", "unicorn" -> WEST.mark(player);
            case "ironwall_general", "pale_priest", "siegebreaker", "last_monarch" -> VANGUARD.mark(player);
            case "oathbound_knight", "star_chaser", "faceless_hero", "grave_keeper" -> REARGUARD.mark(player);
        }
    }
}
