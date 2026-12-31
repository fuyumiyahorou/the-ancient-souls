package dev.theancientsouls.souls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.events.WorldEvents;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SlayerSkillTests {
    private static final String BATCH = "slayer_skills";

    private static float skill(LivingEntity victim, DamageSource source) {
        var hit = new LivingIncomingDamageEvent(victim, new DamageContainer(source, 10));
        Specialties.slayer(hit);
        return hit.getAmount();
    }

    private static void check(GameTestHelper t, float actual, float expected, String context) {
        t.assertTrue(Math.abs(actual - expected) < 0.001f, context + ": " + actual + " expected " + expected);
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void allPerksAndRealAttackers(GameTestHelper t) {
        var level = t.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "tas-slayer"));
        var sources = player.damageSources();
        for (var affinity : Affinity.values()) {
            LivingEntity foe = switch (affinity) {
                case ILLAGER -> EntityType.PILLAGER.create(level);
                case CURSE -> EntityType.ZOMBIE.create(level);
                case MYTH -> RedcragDrake.TYPE.get().create(level);
                case NATURE -> EntityType.CREEPER.create(level);
                case ENDER -> EntityType.ENDERMAN.create(level);
                case GOLD -> EntityType.PIGLIN.create(level);
                case AQUATIC -> EntityType.COD.create(level);
            };
            PlayerState.setPerk(player, SlayerSkills.id(affinity), 2);
            check(t, skill(foe, sources.playerAttack(player)), 10.6f, "melee " + affinity);
            check(t, skill(player, sources.mobAttack(foe)), 9.6f, "defence " + affinity);
            PlayerState.setPerk(player, SlayerSkills.id(affinity), 0);
            check(t, skill(foe, sources.playerAttack(player)), 10, "no perk " + affinity);
        }
        var pillager = EntityType.PILLAGER.create(level);
        var bolt = new Arrow(level, pillager, Items.ARROW.getDefaultInstance(), Items.CROSSBOW.getDefaultInstance());
        var fangs = EntityType.EVOKER_FANGS.create(level);
        fangs.setOwner(EntityType.EVOKER.create(level));
        PlayerState.setPerk(player, "slayer_illager", 5);
        check(t, skill(player, sources.arrow(bolt, pillager)), 9, "crossbow owner counted twice");
        check(t, skill(player, sources.indirectMagic(fangs, null)), 9, "missing fang owner");
        PlayerState.setPerk(player, "slayer_illager", Integer.MAX_VALUE);
        check(t, skill(player, sources.arrow(bolt, null)), 9, "invalid saved rank or missing shooter fallback");
        check(t, skill(player, sources.magic()), 10, "environment inherited prior attacker");
        check(t, skill(player, sources.mobAttack(EntityType.ZOMBIE.create(level))), 10, "unmatched owner");
        t.succeed();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void dualAffinityAndEnchantment(GameTestHelper t) {
        var level = t.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "tas-dual"));
        var sources = player.damageSources();
        var frog = EntityType.FROG.create(level);
        var shot = new Arrow(level, player, new ItemStack(Items.ARROW), Items.BOW.getDefaultInstance());
        PlayerState.setPerk(player, "slayer_aquatic", 4);
        PlayerState.setPerk(player, "slayer_nature", 3);
        check(t, skill(frog, sources.arrow(shot, player)), 12.1f, "two offensive ranks");
        check(t, skill(player, sources.mobAttack(frog)), 8.6f, "two defensive ranks");
        float health = frog.getHealth();
        t.assertTrue(frog.hurt(sources.arrow(shot, player), 2), "arrow damage rejected");
        check(t, health - frog.getHealth(), 2.42f, "ranged damage pipeline");

        var drowned = EntityType.DROWNED.create(level);
        var sword = Equipment.create("sword", "iron");
        PlayerState.setSkill(player, "attack", 50);
        player.setItemSlot(EquipmentSlot.MAINHAND, sword);
        PlayerState.setPerk(player, "slayer_aquatic", 0);
        var source = sources.playerAttack(player);
        float baseline = incoming(drowned, source);
        sword.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SMITE), 1);
        float enchanted = incoming(drowned, source);
        t.assertTrue(enchanted > baseline, "slayer enchantment did not increase damage");
        PlayerState.setPerk(player, "slayer_curse", 2);
        PlayerState.setPerk(player, "slayer_aquatic", 3);
        check(t, incoming(drowned, source), enchanted * 1.15f, "enchantment plus both perks");
        t.succeed();
    }

    private static float incoming(LivingEntity victim, DamageSource source) {
        var hit = new LivingIncomingDamageEvent(victim, new DamageContainer(source, 10));
        NeoForge.EVENT_BUS.post(hit);
        return hit.isCanceled() ? 0 : hit.getAmount();
    }

    @GameTest(template = "empty", batch = BATCH)
    public static void pricedOffersAcrossBankAndRespawn(GameTestHelper t) {
        var level = t.getLevel();
        var oldTime = level.getDayTime();
        var player = PricedSkillTests.join(t);
        try {
            level.setDayTime(14000);
            player.startSleeping(PricedSkillTests.bed(t));
            Souls.handleIntent(player, 0);
            int price = Souls.price(true, 1);
            int balance = price * 30;
            PlayerState.setSouls(player, balance);
            t.assertTrue(Souls.encode(true, 0, 1) == 48 && Souls.encode(true, 9, 1) == 57,
                    "legacy attack or health row moved");
            for (var affinity : Affinity.values()) {
                String id = SlayerSkills.id(affinity);
                int row = Souls.IDS.indexOf(id);
                int offer = Souls.encode(true, row, 1);
                Souls.handleIntent(player, offer, price + 1);
                t.assertTrue(PlayerState.souls(player) == balance, "stale quote " + id);
                Souls.handleIntent(player, offer, price);
                Souls.handleIntent(player, offer, price);
                balance -= price;
                t.assertTrue(PlayerState.souls(player) == balance && PlayerState.perk(player, id) == 1,
                        "wrong purchase or replay " + id);
            }
            t.assertTrue(PlayerState.perk(player, "attack") == 0, "index 16 overwrote attack");
            int last = Souls.IDS.indexOf("slayer_aquatic");
            for (int rank = 2; rank <= 5; rank++) {
                int fee = Souls.price(true, rank);
                Souls.handleIntent(player, Souls.encode(true, last, rank), fee);
                balance -= fee;
            }
            Souls.handleIntent(player, Souls.encode(true, last, 6), Souls.price(true, 6));
            t.assertTrue(PlayerState.souls(player) == balance && PlayerState.perk(player, "slayer_aquatic") == 5,
                    "last row cap or exact price");
            level.setDayTime(27 * 24000L + 14000);
            t.assertTrue(WorldEvents.bloodMoon(level), "missing blood moon fixture");
            Souls.handleIntent(player, Souls.encode(true, 0, 1), price);
            t.assertTrue(!Souls.choosing(player) && PlayerState.souls(player) == balance
                    && PlayerState.perk(player, "attack") == 0, "blood moon charged outstanding offer");
            level.setDayTime(oldTime);
            player.stopSleeping();
            player.kill();
            player.connection.handleClientCommand(new ServerboundClientCommandPacket(
                    ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            var previous = player;
            player = previous.connection.player;
            t.assertTrue(player != previous && player.isAlive(), "missing respawn");
            for (var affinity : Affinity.values())
                t.assertTrue(PlayerState.perk(player, SlayerSkills.id(affinity)) == (affinity == Affinity.AQUATIC ? 5 : 1),
                        "lost " + affinity);
        } finally {
            level.setDayTime(oldTime);
            PricedSkillTests.leave(player);
        }
        t.succeed();
    }
}
