package dev.theancientsouls.survival;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.trauma.Trauma;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class SurvivalTests {
    private static ServerPlayer enter(GameTestHelper test) {
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "water-" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var server = test.getLevel().getServer();
        var p = new ServerPlayer(server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, p, cookie);
        p.setGameMode(GameType.SURVIVAL);
        test.setBlock(2, 0, 2, Blocks.STONE);
        p.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
        p.getInventory().clearContent();
        return p;
    }

    private static void leave(ServerPlayer p) {
        p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static ItemStack item(String name) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID, name)).orElseThrow());
    }

    private static void sip(ServerPlayer p) {
        var pos = p.blockPosition().below();
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        Survival.block(new PlayerInteractEvent.RightClickBlock(p, InteractionHand.MAIN_HAND, pos, hit));
    }

    @GameTest(template = "empty", batch = "water_and_camp")
    public static void riverWaterAndMilk(GameTestHelper test) {
        var p = enter(test);
        try {
            var v = PlayerState.vitals(p);
            v.putFloat("hp_left_arm", 0);
            v.putFloat("hp_right_arm", 0);
            v.putFloat("water", 8);
            p.setXRot(90);
            p.setShiftKeyDown(true);
            sip(p);
            test.assertTrue(Survival.water(p) == 8, "drank through stone");
            test.setBlock(2, 0, 2, Blocks.WATER);
            p.setShiftKeyDown(false);
            sip(p);
            test.assertTrue(Survival.water(p) == 8, "accidental drink without sneaking");
            p.setShiftKeyDown(true);
            // Select an actual roll causing both conditions, then replay it on the next sip.
            int seed = 0;
            for (; seed < 100000; seed++) {
                p.getRandom().setSeed(seed);
                if (p.getRandom().nextFloat() < .25f && p.getRandom().nextFloat() < .03f) break;
            }
            p.getRandom().setSeed(seed);
            sip(p);
            sip(p);
            test.assertTrue(Survival.water(p) == 12, "disabled arms prevented drinking or double sip bypassed cooldown");
            test.assertTrue(v.getInt("thirst") == 30 && v.getInt("parasites") == 60, "missing illness");
            p.tickCount = 20;
            Survival.tick(new PlayerTickEvent.Post(p));
            test.assertTrue(v.getInt("parasites") == 59 && Math.abs(Survival.water(p) - (12 - 4f / 90)) < .0001,
                    "thirst drain or infection duration");
            Survival.bottle(new LivingEntityUseItemEvent.Finish(p, new ItemStack(Items.MILK_BUCKET), 0, new ItemStack(Items.BUCKET)));
            test.assertTrue(!v.contains("thirst") && !v.contains("parasites"), "milk did not clear illness");
        } finally { leave(p); }
        test.succeed();
    }

    private static ItemStack cook(ServerPlayer p, ItemStack stack) {
        var recipe = new SingleRecipeInput(stack);
        return p.serverLevel().getRecipeManager().getRecipeFor(RecipeType.CAMPFIRE_COOKING, recipe, p.level())
                .orElseThrow().value().assemble(recipe, p.registryAccess());
    }

    @GameTest(template = "empty", batch = "water_and_camp")
    public static void campfireAndFiltration(GameTestHelper test) {
        var p = enter(test);
        try {
            float ambient = Survival.environment(p);
            test.setBlock(3, 1, 2, Blocks.CAMPFIRE);
            test.assertTrue(Math.abs(Survival.environment(p) - ambient - 18) < .001f, "adjacent heat");
            test.assertTrue(Survival.nextTemperature(34, 25) > 34 && Survival.nextTemperature(40, 25) < 40,
                    "did not recover at comfortable temperature");
            var flask = cook(p, item("clay_flask"));
            test.assertTrue(flask.is(item("flask").getItem()), "fired clay");
            test.setBlock(2, 0, 2, Blocks.WATER);
            p.setXRot(90);
            p.setItemInHand(InteractionHand.MAIN_HAND, flask);
            var raw = flask.use(p.level(), p, InteractionHand.MAIN_HAND).getObject();
            test.assertTrue(raw.is(item("raw_water").getItem()), "flask did not fill");
            var recipe = CraftingInput.of(2, 1, List.of(raw, new ItemStack(Items.CHARCOAL)));
            var filtered = p.serverLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, recipe, p.level())
                    .orElseThrow().value().assemble(recipe, p.registryAccess());
            Survival.drink(p, -6);
            for (var water : List.of(filtered, cook(p, raw))) {
                test.assertTrue(water.is(item("clean_water").getItem()), "clean water missing");
                var empty = water.finishUsingItem(p.level(), p);
                test.assertTrue(empty.is(item("flask").getItem()), "lost reusable flask");
            }
            test.assertTrue(Survival.water(p) == 20 && !PlayerState.vitals(p).contains("parasites")
                    && !PlayerState.vitals(p).contains("thirst"), "clean drinking");
        } finally { leave(p); }
        test.succeed();
    }

    private static float bodyHealth(ServerPlayer p) {
        float sum = 0;
        for (int i = 0; i < Trauma.count(); i++) sum += Trauma.hp(p, i);
        return sum;
    }

    @GameTest(template = "empty", batch = "environmental_injury", timeoutTicks = 140)
    public static void meleeStillKnocksBack(GameTestHelper test) {
        var p = enter(test);
        test.runAfterDelay(65, () -> {
            try {
                var attacker = EntityType.ZOMBIE.create(p.serverLevel());
                attacker.setPos(p.position().add(0, 0, 1));
                var source = p.damageSources().mobAttack(attacker);
                p.invulnerableTime = 0;
                p.setDeltaMovement(Vec3.ZERO);
                float before = bodyHealth(p);
                test.assertTrue(!source.is(DamageTypeTags.NO_KNOCKBACK) && p.hurt(source, 1)
                        && bodyHealth(p) < before && p.getDeltaMovement().z < 0,
                        "normal melee must still injure and push the player away");
            } finally { leave(p); }
            test.succeed();
        });
    }

    @GameTest(template = "empty", batch = "environmental_injury", timeoutTicks = 140)
    public static void lethalIllnessAndTemperature(GameTestHelper test) {
        var p = enter(test);
        // Wait until vanilla spawn protection expires.
        test.runAfterDelay(65, () -> {
            try {
                var v = PlayerState.vitals(p);
                for (var h : Hazard.values()) {
                    v.putFloat("temperature", h == Hazard.HYPOTHERMIA ? 33 : h == Hazard.HEATSTROKE ? 41 : 37);
                    v.putFloat("water", h == Hazard.DEHYDRATION ? 0 : 12);
                    p.invulnerableTime = 0;
                    p.tickCount = h == Hazard.PARASITES ? 120 : 100;
                    if (h == Hazard.PARASITES) {
                        // Replay an actual successful parasite roll on a non-temperature tick.
                        v.putInt("parasites", 1);
                        int seed = 0;
                        for (; seed < 100000; seed++) {
                            p.getRandom().setSeed(seed);
                            if (p.getRandom().nextFloat() < .01f) break;
                        }
                        p.getRandom().setSeed(seed);
                    }
                    float before = Trauma.displayedHealth(p);
                    float bodyBefore = bodyHealth(p);
                    var velocity = new Vec3(.061, .137, -.041);
                    p.setDeltaMovement(velocity);
                    Survival.tick(new PlayerTickEvent.Post(p));
                    var src = p.getLastDamageSource();
                    test.assertTrue(src != null && src.is(h.type) && src.is(DamageTypeTags.BYPASSES_ARMOR)
                            && src.is(DamageTypeTags.BYPASSES_SHIELD) && Trauma.displayedHealth(p) < before, h + " injury");
                    test.assertTrue(Math.abs(bodyBefore - bodyHealth(p) - 1) < .0001, h + " body damage");
                    test.assertTrue(src.is(DamageTypeTags.NO_KNOCKBACK) && p.getDeltaMovement().equals(velocity),
                            h + " changed motion: " + p.getDeltaMovement());
                }
                PlayerState.setSouls(p, 7);
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COAL));
                v.putFloat("hp_head", 1);
                v.putFloat("hp_chest", 1);
                v.putFloat("water", 12);
                p.tickCount = 120;
                p.getRandom().setSeed(307L);
                // Model repeated exposure without depending on the random part chosen by Trauma.
                for (int i = 0; i < 128 && p.isAlive(); i++) {
                    v.putInt("parasites", 1);
                    p.invulnerableTime = 0;
                    Survival.tick(new PlayerTickEvent.Post(p));
                }
                test.assertTrue(!p.isAlive() && p.getLastDamageSource().is(Hazard.PARASITES.type), "parasite death");
                var message = p.getLastDamageSource().getLocalizedDeathMessage(p);
                test.assertTrue(message.getContents() instanceof TranslatableContents tr &&
                        tr.getKey().equals("death.attack." + MOD_ID + ".parasites"), "wrong cause " + message);
                Survival.tick(new PlayerTickEvent.Post(p));
                var remains = p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getList(MOD_ID + ":remains", Tag.TAG_COMPOUND);
                test.assertTrue(remains.size() == 1 && remains.getCompound(0).getInt("Souls") == 7
                        && PlayerState.souls(p) == 0 && p.getInventory().isEmpty(), "death created incorrect remains");
            } finally { leave(p); }
            test.succeed();
        });
    }
}
