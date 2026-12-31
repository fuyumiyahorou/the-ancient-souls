package dev.theancientsouls.bosses;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.souls.SoulOrb;
import dev.theancientsouls.trauma.Trauma;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * Controlled survival duels, one batch per fight to respect the 64-block exclusion zone.
 * All use a roofed overworld arena to isolate daylight and weather. Spawn type, starting
 * loadout and player inputs are scripted. AI, collisions, damage, projectile flight and
 * death drops use the running server. These are feasibility checks, not win-rate estimates.
 */
@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public class GuardianDuelTests {
    @GameTest(template = "site", batch = "duel_snow", timeoutTicks = 480)
    public static void snowSword(GameTestHelper test) {
        new Duel(test, EntityType.STRAY, Bosses.FROST.get(), "netherite").start();
    }

    @GameTest(template = "site", batch = "duel_snow_iron", timeoutTicks = 480)
    public static void snowIronSword(GameTestHelper test) {
        new Duel(test, EntityType.STRAY, Bosses.FROST.get(), "iron").start();
    }

    @GameTest(template = "site", batch = "duel_fire", timeoutTicks = 480)
    public static void fireBow(GameTestHelper test) {
        new Duel(test, EntityType.BLAZE, Bosses.EMBER.get(), "netherite").start();
    }

    @GameTest(template = "site", batch = "duel_sky", timeoutTicks = 480)
    public static void skyBow(GameTestHelper test) {
        new Duel(test, EntityType.PHANTOM, Bosses.WIND.get(), "netherite").start();
    }

    private static final class Duel {
        private final GameTestHelper test;
        private final ServerLevel level;
        private final EntityType<?> type;
        private final Item trophy;
        private final String metal;
        private final BlockPos ground;
        private final boolean melee;
        private final float[] previous = new float[Trauma.count()];
        private ServerPlayer player;
        private Mob boss;
        private int warmup, ticks, attempts, hits, arrows;
        private float startingHealth, lastHealth, wounds;

        Duel(GameTestHelper test, EntityType<?> type, Item trophy, String metal) {
            this.test = test;
            level = test.getLevel();
            this.type = type;
            this.trophy = trophy;
            this.metal = metal;
            melee = type == EntityType.STRAY;
            ground = test.absolutePos(new BlockPos(11, 2, 11));
        }

        void start() {
            for (var pos : BlockPos.betweenClosed(ground.offset(-9, 0, -9), ground.offset(9, 14, 9))) {
                int y = pos.getY() - ground.getY();
                if (y == 0 || y == 14 || Math.abs(pos.getX() - ground.getX()) == 9
                        || Math.abs(pos.getZ() - ground.getZ()) == 9)
                    level.setBlock(pos, (y == 3 ? Blocks.GLOWSTONE : Blocks.STONE).defaultBlockState(), 2);
            }
            var profile = new GameProfile(UUID.randomUUID(), "SoloDuel");
            var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
            var connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
            level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
            try {
                player.setGameMode(GameType.SURVIVAL);
                player.setPos(ground.above().south(melee ? 4 : 6).getBottomCenter());
                equip();
                test.onEachTick(this::step);
            } catch (RuntimeException failure) {
                leave();
                throw failure;
            }
        }

        private void wear(EquipmentSlot slot, ItemStack gear) {
            test.assertTrue(Equipment.isEquipment(gear), "Invalid modular equipment at " + slot);
            test.assertTrue(Equipment.skillGap(player, gear) == 0, "Unmet requirement at " + slot);
            player.setItemSlot(slot, gear);
        }

        // Supply the book and part as fixtures, but require a legal anvil result and grid layout.
        private ItemStack enchant(ItemStack part, ResourceKey<Enchantment> key, int rank) {
            var rune = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(key);
            var book = EnchantedBookItem.createForEnchantment(new EnchantmentInstance(rune, rank));
            var event = new AnvilUpdateEvent(part, book, "", 0, player);
            NeoForge.EVENT_BUS.post(event);
            test.assertTrue(!event.isCanceled() && event.getOutput().getEnchantments().getLevel(rune) == rank,
                    "Invalid loadout enchantment " + key + " on " + part);
            return event.getOutput();
        }

        private void equip() {
            // Identical skills and enchantments for the iron and netherite sword trials.
            PlayerState.setSkill(player, "defense", 18);
            PlayerState.setSkill(player, melee ? "attack" : "agility", melee ? 19 : 9);
            for (String piece : List.of("helmet", "chestplate", "leggings", "boots")) {
                var plate = enchant(Fittings.core(metal + "_" + piece), Enchantments.PROTECTION, 4);
                var armor = EquipmentTemplate.forHead(plate).assemble(List.of(plate,
                        new ItemStack(Items.STICK), new ItemStack(Items.LEATHER)));
                wear(player.getEquipmentSlotForItem(armor), armor);
            }
            if (melee) {
                var blade = enchant(Equipment.parts(Equipment.create("sword", metal)).getFirst(), Enchantments.SMITE, 5);
                wear(EquipmentSlot.MAINHAND, EquipmentTemplate.SWORD.assemble(List.of(blade,
                        new ItemStack(Items.STICK), Equipment.guard(metal), new ItemStack(Items.STRING))));
            } else {
                var limb = enchant(Fittings.core("steel_bow"), Enchantments.POWER, 5);
                wear(EquipmentSlot.MAINHAND, EquipmentTemplate.BOW.assemble(List.of(limb,
                        new ItemStack(Items.STICK), new ItemStack(Items.STRING))));
                player.getInventory().setItem(9, new ItemStack(Items.ARROW, 24));
            }
        }

        private void step() {
            try {
                // EmbeddedChannel isn't in the server connection list. Reproduce the listener's
                // doTick once per server tick. ServerLevel itself still runs ServerPlayer.tick().
                player.doTick();
                if (boss == null) {
                    if (++warmup >= 65) spawn();
                } else {
                    ticks++;
                    sample();
                    test.assertTrue(player.isAlive(), "Challenger died at " + ticks + " ticks, guardian HP " + lastHealth);
                    if (!boss.isAlive()) {
                        checkRewards();
                        leave();
                        test.succeed();
                        return;
                    }
                    test.assertTrue(ticks < 390, "Duel stalled, guardian HP " + lastHealth
                            + ", attacks " + attempts + ", hits " + hits + ", AI ticks " + boss.tickCount);
                    attack();
                    sample();
                }
            } catch (RuntimeException failure) {
                leave();
                throw failure;
            }
        }

        private void spawn() {
            test.assertTrue(player.tickCount >= 60 && !player.isCreative() && !player.isSpectator()
                    && !player.isInvulnerable() && !player.getAbilities().invulnerable, "Survival player not ready");
            boss = Bosses.createGuardian(level, ground, player, type);
            test.assertTrue(boss != null && !boss.isNoAi() && boss.getTarget() == player
                    && boss.canAttack(player), "Guardian cannot fight challenger");
            startingHealth = lastHealth = boss.getHealth();
            for (int i = 0; i < previous.length; i++) previous[i] = Trauma.hp(player, i);
        }

        private void sample() {
            if (boss.getHealth() < lastHealth) hits++;
            lastHealth = boss.getHealth();
            for (int i = 0; i < previous.length; i++) {
                float current = Trauma.hp(player, i);
                wounds += Math.max(0, previous[i] - current);
                previous[i] = current;
            }
        }

        private void attack() {
            var aim = boss.getBoundingBox().getCenter().subtract(player.getEyePosition());
            if (!melee) {
                // Approximate arrow flight at three blocks per tick, including gravity.
                double flight = aim.length() / 3;
                aim = aim.add(boss.getDeltaMovement().scale(flight)).add(0, .025 * flight * flight, 0);
            }
            player.setYRot((float) Math.toDegrees(Math.atan2(-aim.x, aim.z)));
            player.setXRot((float) -Math.toDegrees(Math.atan2(aim.y, aim.horizontalDistance())));
            if (!player.hasLineOfSight(boss)) return;
            if (melee) {
                // Hold ground and counter at full attack strength inside normal reach.
                if (player.canInteractWithEntity(boss, 0) && player.getAttackStrengthScale(.5f) >= .99f) {
                    attempts++;
                    player.attack(boss);
                }
            } else if (!player.isUsingItem()) {
                player.getMainHandItem().use(level, player, InteractionHand.MAIN_HAND);
            } else if (player.getTicksUsingItem() >= 20) {
                attempts++;
                int before = player.getInventory().countItem(Items.ARROW);
                player.releaseUsingItem();
                arrows += before - player.getInventory().countItem(Items.ARROW);
            }
        }

        private void checkRewards() {
            var area = new AABB(ground).inflate(10, 15, 10);
            int souls = PlayerState.souls(player);
            for (var orb : level.getEntitiesOfClass(SoulOrb.class, area))
                souls += orb.saveWithoutId(new CompoundTag()).getInt("SoulValue");
            int loot = player.getInventory().countItem(trophy);
            for (var drop : level.getEntitiesOfClass(ItemEntity.class, area))
                if (drop.getItem().is(trophy)) loot += drop.getItem().getCount();
            int armorWear = 0;
            for (var piece : player.getArmorSlots()) armorWear += piece.getDamageValue();
            var weapon = player.getMainHandItem();
            LogUtils.getLogger().info("TAS_DUEL type={} metal={} weapon={} rank={} ticks={} attempts={} hits={} dealt={} " +
                            "wounds={} arrows={} weaponWear={} armorWear={} trophy={} count={} souls={}",
                    type, metal, weapon.getItem(), Equipment.level(weapon), ticks, attempts, hits, startingHealth - lastHealth,
                    wounds, arrows, weapon.getDamageValue(), armorWear, trophy, loot, souls);
            test.assertTrue(boss.tickCount > 0 && lastHealth <= 0 && boss.getKillCredit() == player
                    && hits > 0 && attempts >= hits, "Expected actual player kill with ticking AI");
            test.assertTrue(melee || arrows == attempts, "Expected one arrow per shot");
            test.assertTrue(loot == 1 && souls == 80, "Expected one trophy and 80 souls, got " + loot + " and " + souls);
        }

        private void leave() {
            player.disconnect();
            level.getServer().getPlayerList().remove(player);
        }
    }
}
