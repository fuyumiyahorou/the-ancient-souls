package dev.theancientsouls.accessories;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.expedition.ExpeditionItems;
import dev.theancientsouls.expedition.ExpeditionOres;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.expedition.ExpeditionCharms.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CharmTests {
    private static void equip(ServerPlayer p, ItemStack charm) {
        var gear = NonNullList.withSize(Accessories.SIZE, ItemStack.EMPTY);
        gear.set(2, charm);
        Accessories.replace(p, Accessories.encode(p, gear));
    }

    @GameTest(template = "empty", batch = "charm")
    public static void recipesAndSingleNeck(GameTestHelper test) {
        var world = test.getLevel();
        var p = new FakePlayer(world, new GameProfile(UUID.randomUUID(), "charm"));
        p.setGameMode(GameType.SURVIVAL);
        var gems = List.of(ExpeditionOres.RIME_GEM, ExpeditionOres.PYRE_GEM, ExpeditionOres.CHIME_GEM);
        var charms = List.of(RIME, PYRE, CHIME, SPIRE);
        for (int i = 0; i < charms.size(); i++) {
            var charm = charms.get(i);
            var s = new ItemStack(Items.STRING);
            var gold = new ItemStack(Items.GOLD_INGOT);
            var shard = ExpeditionItems.ECHO_SHARD.toStack();
            var gap = ItemStack.EMPTY;
            var slots = i < 3 ? List.of(s, gap, s, gap, shard, gap, gold, gems.get(i).toStack(), gold)
                    : List.of(s, shard, s, gems.get(0).toStack(), ExpeditionItems.SPIRE_SEAL.toStack(),
                            gems.get(1).toStack(), gap, gems.get(2).toStack(), gap);
            var input = CraftingInput.of(3, 3, slots);
            var recipe = world.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, world).orElseThrow();
            var crafted = recipe.value().assemble(input, world.registryAccess());
            test.assertTrue(crafted.is(charm.get()) && crafted.getMaxStackSize() == 1
                    && !Accessories.accepts(crafted), "invalid charm or nesting");
            for (int slot = 0; slot < Accessories.SIZE; slot++)
                test.assertTrue(Accessories.valid(crafted, slot) == (slot == 2), "wrong slot");
            s.set(DataComponents.CUSTOM_NAME, Component.literal("saved tie"));
            test.assertTrue(!recipe.value().matches(input, world), "consumed a saved binding");
            p.getInventory().setItem(9 + i, crafted);
        }
        var menu = new AccessoriesMenu(1, p.getInventory());
        p.containerMenu = menu;
        for (int i = 0; i < charms.size(); i++) {
            int slot = AccessoriesMenu.ITEMS + 9 + i;
            int request = menu.request(slot, 0);
            test.assertTrue(menu.clickMenuButton(p, request) && !menu.clickMenuButton(p, request)
                    && Accessories.wearsNeck(p, charms.get(i).getId()), "failed swap or replay");
            if (i > 0) test.assertTrue(p.getInventory().getItem(9 + i).is(charms.get(i - 1).get()), "lost old charm");
        }
        var record = Accessories.saved(p);
        test.assertTrue(menu.clickMenuButton(p, menu.request(2, 0)) && Accessories.saved(p).isEmpty()
                && p.getInventory().countItem(SPIRE.get()) == 1
                && Accessories.decode(p, record).get(2).is(SPIRE.get()), "unwear or persisted rack failed");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "charm")
    public static void flameAndLanding(GameTestHelper test) {
        var level = test.getLevel();
        var p = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "charm-landing"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(test.absolutePos(new BlockPos(2, 1, 1)).getBottomCenter());
        var state = PlayerState.vitals(p);
        state.putFloat("temperature", 34);
        p.igniteForSeconds(5);
        p.setTicksFrozen(100);
        equip(p, PYRE.toStack());
        var victim = EntityType.ZOMBIE.create(level);
        victim.setPos(p.position());
        victim.hurt(p.damageSources().playerAttack(p), 100);
        test.assertTrue(!p.isOnFire() && p.getTicksFrozen() == 0 && state.getFloat("temperature") == 35.5f,
                "kill did not douse and warm");
        equip(p, CHIME.toStack());
        var enemy = test.spawn(EntityType.ZOMBIE, 2, 1, 3);
        var animal = test.spawn(EntityType.COW, 2, 1, 2);
        p.causeFallDamage(4, 1, p.damageSources().fall());
        test.assertTrue(enemy.getDeltaMovement().lengthSqr() == 0, "short drop triggered");
        test.assertTrue(!p.causeFallDamage(5, 1, p.damageSources().fall()) && enemy.getDeltaMovement().z > 0
                && animal.getDeltaMovement().lengthSqr() == 0, "landing distance or knockback wrong");
        enemy.setDeltaMovement(0, 0, 0);
        equip(p, CHIME.toStack());
        p.causeFallDamage(5, 1, p.damageSources().fall());
        test.assertTrue(enemy.getDeltaMovement().lengthSqr() == 0, "duplicate bypassed cooldown");
        test.succeed();
    }

    @GameTest(template = "empty", batch = "charm", timeoutTicks = 120)
    public static void counterAfterDamage(GameTestHelper test) {
        var level = test.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "charm-combat");
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var p = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var players = level.getServer().getPlayerList();
        players.placeNewPlayer(connection, p, cookie);
        p.setGameMode(GameType.SURVIVAL);
        test.setBlock(2, 0, 2, Blocks.STONE);
        p.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        test.runAfterDelay(65, () -> {
            try {
                var attacker = EntityType.ZOMBIE.create(level);
                attacker.setPos(p.position().add(0, 0, 1));
                equip(p, RIME.toStack());
                p.hurt(p.damageSources().mobAttack(attacker), 1);
                test.assertTrue(attacker.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
                        && attacker.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getAmplifier() == 1, "missing frost counter");
                attacker.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                p.invulnerableTime = 0;
                p.hurt(p.damageSources().mobAttack(attacker), 1);
                test.assertTrue(!attacker.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "repeated frost counter");
                equip(p, SPIRE.toStack());
                var arrow = EntityType.ARROW.create(level);
                arrow.setPos(attacker.getEyePosition());
                p.invulnerableTime = 0;
                p.hurt(p.damageSources().arrow(arrow, attacker), 1);
                test.assertTrue(attacker.hasEffect(MobEffects.GLOWING) && p.hasEffect(MobEffects.MOVEMENT_SPEED)
                        && p.getEffect(MobEffects.MOVEMENT_SPEED).getAmplifier() == 1, "missing archer counter");
            } finally {
                p.disconnect();
                players.remove(p);
                channel.finishAndReleaseAll();
            }
            test.succeed();
        });
    }
}
