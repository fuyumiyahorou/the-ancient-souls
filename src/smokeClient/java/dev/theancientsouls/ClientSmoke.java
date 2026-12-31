package dev.theancientsouls;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.Trauma;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid = TheAncientSouls.MOD_ID, value = Dist.CLIENT)
public final class ClientSmoke {
    private static final boolean RANGES = Boolean.getBoolean("the_ancient_souls.ranges");
    private static int ticks, inWorld;
    private static boolean loading;
    private static java.util.concurrent.CompletableFuture<Void> arena, attack;
    private static net.minecraft.world.entity.monster.Husk target;
    private static int motionFrames;

    private static boolean combat(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        if (inWorld == 400) {
            arena = server.submit(() -> {
                var p = server.getPlayerList().getPlayer(id);
                var world = p.serverLevel();
                var at = p.blockPosition().atY(192);
                for (var pos : net.minecraft.core.BlockPos.betweenClosed(at.offset(-3,-1,-2),at.offset(3,-1,6)))
                    world.setBlock(pos,net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState(),2);
                p.teleportTo(world,at.getX()+.5,at.getY(),at.getZ()+.5,0,9);
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,Equipment.create("sword","steel"));
                dev.theancientsouls.core.PlayerState.setSkill(p,"attack",18);
                dev.theancientsouls.core.PlayerState.vitals(p).putFloat("stamina",100);
                target = net.minecraft.world.entity.EntityType.HUSK.create(world);
                target.setNoAi(true);
                target.setPos(at.south(2).getBottomCenter());
                target.setYRot(180);
                target.setYHeadRot(180);
                target.setYBodyRot(180);
                world.addFreshEntity(target);
            });
        }
        if (inWorld == 430) {
            arena.join();
            net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM
                .getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_G));
        }
        if (inWorld > 430 && inWorld < 451) {
            var p = mc.player;
            var sword = p.getMainHandItem();
            if (net.neoforged.neoforge.client.extensions.common.IClientItemExtensions.of(sword).applyForgeHandTransform(
                    new com.mojang.blaze3d.vertex.PoseStack(),p,p.getMainArm(),sword,0,0,0)) {
                if (++motionFrames == 3) net.minecraft.client.Screenshot.grab(mc.gameDirectory,
                        "strike.png",mc.getMainRenderTarget(), msg -> {});
            }
        }
        if (inWorld == 451) {
            if (motionFrames < 3) throw new IllegalStateException("Missing synchronized first-person motion");
            attack = server.submit(() -> {
                var p = server.getPlayerList().getPlayer(id);
                if (target.getHealth() >= target.getMaxHealth() || p.getMainHandItem().getDamageValue() <= 0
                        || dev.theancientsouls.combat.Combat.stamina(p) >= 100)
                    throw new IllegalStateException("Heavy strike failed health, wear, or stamina");
                System.out.println("TAS_SMOKE_STRIKE_OK hp=" + target.getHealth() + " wear=" + p.getMainHandItem().getDamageValue()
                        + " stamina=" + dev.theancientsouls.combat.Combat.stamina(p) + " motionTicks=" + motionFrames);
            });
        }
        if (attack == null || !attack.isDone()) return false;
        attack.join();
        return true;
    }
    private static void wounds(Minecraft mc, boolean apply) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        server.execute(() -> {
            var p = server.getPlayerList().getPlayer(id);
            var vitals = dev.theancientsouls.core.PlayerState.vitals(p);
            String[] keys = {"hp_head","hp_chest","hp_left_arm","hp_right_arm",
                    "hp_left_leg","hp_right_leg"};
            int[] hp = {7, 12, 0, 3, 2, 5};
            vitals.putFloat("water", apply ? 15 : 20);
            vitals.putFloat("stamina", apply ? 55 : 100);
            for (int i = 0; i < keys.length; i++) {
                if (apply) vitals.putFloat(keys[i], hp[i]);
                else vitals.remove(keys[i]);
            }
            dev.theancientsouls.core.StateSync.send(p);
        });
    }

    private static void press(Minecraft mc, String label) {
        String expected = net.minecraft.network.chat.Component.translatable("hud.the_ancient_souls." + label).getString();
        mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getMessage().getString().equals(expected)).findFirst().orElseThrow().onPress();
    }

    private static void checkModels(Minecraft mc) {
        var grips = java.util.List.of(Items.STICK,Items.BONE,Items.BAMBOO,Materials.HARD_HORN.get());
        var ties = java.util.List.of(Items.STRING,Items.LEATHER,Materials.PLANT_FIBER.get(),Bosses.FROST.get(),Bosses.EMBER.get(),Bosses.WIND.get(),
                Materials.REDCRAG_SCALE.get(),Materials.AETHER_CRYSTAL.get(),Materials.SINEW.get());
        var seen = new java.util.HashSet<String>();
        var heads = new java.util.HashSet<String>();
        for (String kind : java.util.List.of("sword","axe","pickaxe")) {
            for (var m : Equipment.materials()) {
                ItemStack head = Equipment.parts(Equipment.create(kind,m.name())).getFirst();
                String expected = TheAncientSouls.MOD_ID + ":item/gear/" + m.name() + "_" + kind;
                String main = sprite(mc,head);
                if (!main.equals(expected + (kind.equals("sword") ? "_blade" : "_head")))
                    throw new IllegalStateException("Wrong head sprite " + main);
                heads.add(main);
                for (var grip : grips) for (var tie : ties) {
                    ItemStack sample = Equipment.assemble(head.copy(),new ItemStack(grip),new ItemStack(tie));
                    String model = sprite(mc,sample);
                    if (!model.equals(expected)) throw new IllegalStateException("Wrong override " + model + " for " + expected);
                    int handle = mc.getItemColors().getColor(sample,1);
                    int binding = mc.getItemColors().getColor(sample,2);
                    seen.add(model + "/" + handle + "/" + binding);
                }
            }
        }
        int expected=3*Equipment.materials().size();
        if (heads.size()!=expected || seen.size()!=expected*grips.size()*ties.size())
            throw new IllegalStateException("Missing distinct gear " + heads.size()+"/"+seen.size());
        System.out.println("TAS_SMOKE_GEAR_OK "+heads.size()+" heads, "+seen.size()+" model and color combinations");
    }

    private static String sprite(Minecraft mc, ItemStack stack) {
        return mc.getItemRenderer().getModel(stack,mc.level,mc.player,0)
                .getParticleIcon(net.neoforged.neoforge.client.model.data.ModelData.EMPTY).contents().name().toString();
    }

    @SubscribeEvent
    public static void check(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("the_ancient_souls.smoke")) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen && mc.getOverlay() == null) {
            // Skip onboarding in the disposable smoke-test profile only.
            mc.setScreen(new TitleScreen(false));
        }
        if (++ticks > 2400)
            throw new IllegalStateException("TAS_SMOKE_TIMEOUT " + mc.screen);
        if (loading) {
            if (mc.level == null || mc.player == null || mc.getOverlay() != null) return;
            if (inWorld == 0 && mc.screen != null) return;
            ++inWorld;
            if (inWorld == 1) {
                var generator = mc.getSingleplayerServer().overworld().getChunkSource().getGenerator();
                if ((generator instanceof dev.theancientsouls.world.GreatRangesGenerator) != RANGES)
                    throw new IllegalStateException("Wrong preset");
                System.out.println("TAS_SMOKE_GENERATOR " + generator.getClass().getSimpleName());
            }
            if (inWorld == 18) wounds(mc, true);
            if (inWorld == 28) net.minecraft.client.Screenshot.grab(mc.gameDirectory,
                    "hearts_hud.png", mc.getMainRenderTarget(), msg -> {});
            if (inWorld == 30) net.minecraft.client.KeyMapping.click(
                com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_H));
            if (inWorld == 45) {
                if (mc.screen == null || !mc.screen.getClass().getSimpleName().equals("StatusScreen"))
                    throw new IllegalStateException("Status key failed: " + mc.screen);
                var p = mc.player;
                if (Trauma.count() != 6 || Trauma.hp(p, 2) != 0 || Trauma.hp(p, 5) != 5
                        || Math.abs(Trauma.displayedHealth(p) - p.getMaxHealth()*29/48f) > 0.01f)
                    throw new IllegalStateException("Missing synchronized body part HP");
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, "survival.png", mc.getMainRenderTarget(), msg -> {});
                System.out.println("TAS_SMOKE_HEARTS_OK 6 parts, full/half/empty on test injuries");
                wounds(mc, false);
            }
            if (inWorld == 52) {
                checkModels(mc);
                press(mc, "guide");
            }
            if (inWorld == 56) {
                if (!mc.screen.getClass().getSimpleName().equals("StatusScreen")) throw new IllegalStateException("No guide");
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, "guide.png", mc.getMainRenderTarget(), msg -> {});
                press(mc, "title");
            }
            if (inWorld == 63) {
                mc.screen.onClose();
                if (mc.screen != null) throw new IllegalStateException("Status screen close");
            }
            if (inWorld == 170 || inWorld == 280 || inWorld == 390) {
                var frames = dev.theancientsouls.performance.ClientPerformance.snapshot();
                var server = mc.getSingleplayerServer();
                var ticks = dev.theancientsouls.performance.Timings.from(server.getTickTimesNanos());
                if (frames.count() < 1 || ticks.count() < 1) throw new IllegalStateException("No telemetry");
                var rt = Runtime.getRuntime();
                System.out.printf(java.util.Locale.ROOT, "TAS_BENCH %d frames=%d median=%.2f p95=%.2f ticks=%d median=%.2f p95=%.2f heap=%dMiB%n",
                    inWorld, frames.count(), frames.medianMs(), frames.p95Ms(), ticks.count(), ticks.medianMs(), ticks.p95Ms(),
                    (rt.totalMemory() - rt.freeMemory()) >> 20);
            }
            if (inWorld >= 400 && combat(mc)) {
                System.out.println("TAS_SMOKE_WORLD_OK " + mc.level.dimension().location() + " " + mc.player.blockPosition());
                mc.level.disconnect();
                mc.disconnect();
                mc.stop();
            }
            return;
        }
        if (mc.isGameLoadFinished() && mc.getOverlay() == null && mc.screen instanceof TitleScreen) {
            int count = 0;
            var models = mc.getItemRenderer().getItemModelShaper();
            for (var id : BuiltInRegistries.ITEM.keySet()) {
                if (!id.getNamespace().equals(TheAncientSouls.MOD_ID)) continue;
                var item = BuiltInRegistries.ITEM.get(id);
                if (models.getItemModel(item) == mc.getModelManager().getMissingModel())
                    throw new IllegalStateException("Missing item model " + id);
                if (!net.minecraft.client.resources.language.I18n.exists(item.getDescriptionId()))
                    throw new IllegalStateException("Missing translation " + id);
                count++;
            }
            var profile = System.getProperty("the_ancient_souls.expectedMods", "");
            for (var id : profile.split(",")) {
                if (!id.isEmpty() && !net.neoforged.fml.ModList.get().isLoaded(id))
                    throw new IllegalStateException("Missing optional mod " + id);
            }
            System.out.println("TAS_SMOKE_OK title screen, models and item names: " + count + " profile=" + profile);
            loading = true;
            mc.options.pauseOnLostFocus = false;
            mc.options.renderDistance().set(5);
            mc.options.simulationDistance().set(5);
            var rules = new net.minecraft.world.level.GameRules();
            rules.getRule(net.minecraft.world.level.GameRules.RULE_SPAWN_RADIUS).set(0, null);
            var settings = new net.minecraft.world.level.LevelSettings("TAS smoke",
                net.minecraft.world.level.GameType.SURVIVAL, false, net.minecraft.world.Difficulty.HARD,
                false, rules, net.minecraft.world.level.WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("tas-smoke-" + System.currentTimeMillis(), settings,
                new net.minecraft.world.level.levelgen.WorldOptions(77113L, true, false),
                reg -> RANGES ? reg.registryOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET)
                    .getOrThrow(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.WORLD_PRESET,
                        dev.theancientsouls.world.GreatRangesGenerator.ID)).createWorldDimensions()
                    : net.minecraft.world.level.levelgen.presets.WorldPresets.createNormalWorldDimensions(reg), mc.screen);
        }
    }
}
