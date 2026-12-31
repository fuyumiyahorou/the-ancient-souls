package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.bosses.Bosses;
import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.landmarks.Landmarks;
import dev.theancientsouls.remains.MemorialPage;
import dev.theancientsouls.souls.SoulOrb;
import dev.theancientsouls.trauma.Trauma;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Normal seed 77113, first RouteCheck dungeon. No structure placement or injected drops.
 * A second launch must load the same three live entities before collecting anything. */
final class TombParity {
    private static final BlockPos CACHE = new BlockPos(4184, 61, 5379);
    private static final BlockPos GRAVE = CACHE.offset(4, 0, 1);
    private static final BlockPos AISLE = CACHE.offset(5, 0, 3);
    private static final AABB ROOM = new AABB(CACHE.south(5)).inflate(7, 3, 7);
    private static final String SNAPSHOT = "tas_save_check:tomb";
    private static final int NUGGETS = 3, SOULS = 11;

    private enum Stage { ARRIVE, DEATH, OFFER, FIGHT, LOOT, VIEW, SAVE, COLLECT, VERIFY, DONE }
    private record View(UUID orb, UUID plate, UUID marker, Vec3 eye) {}
    private record Step(Stage stage, View view) {
        Step(Stage stage) { this(stage, null); }
    }

    // Only the integrated server accesses these, including the two server event handlers.
    private static Mob guard;
    private static Vec3 start;
    private static float damage;
    private static boolean path;
    private static int hitTick;

    @SubscribeEvent
    public static void navigation(ServerTickEvent.Post event) {
        if (guard != null && guard.getTarget() instanceof ServerPlayer && guard.getNavigation().isInProgress())
            path = true;
    }

    @SubscribeEvent
    public static void hit(LivingDamageEvent.Post event) {
        if (guard != null && event.getSource().getDirectEntity() == guard
                && event.getEntity() instanceof ServerPlayer && event.getNewDamage() > 0 && damage == 0) {
            damage = event.getNewDamage();
            hitTick = guard.tickCount;
        }
    }

    // Render callbacks and tick() share the client thread. Keep these probes out of other fixtures.
    private static UUID drawnGuardian;
    private static int graveDraws, elapsed;
    private static CompletableFuture<Step> job;
    private static Stage stage = Stage.ARRIVE;
    private static View view;
    private static CameraType camera;
    private static ParticleStatus particles;
    private static int fov;
    private static boolean hidden, photographed;

    @SubscribeEvent
    public static void guardian(RenderLivingEvent.Post<?, ?> event) {
        if (GuardianIdentity.isGuardian(event.getEntity())) drawnGuardian = event.getEntity().getUUID();
    }

    // GraveRenderer replaces the armor stand with block models and cancels the vanilla draw.
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void marker(RenderLivingEvent.Pre<?, ?> event) {
        if (view != null && event.isCanceled() && view.marker.equals(event.getEntity().getUUID())) graveDraws++;
    }

    static boolean tick(Minecraft mc, boolean reopen) {
        expect(++elapsed < 1200, "tomb parity timeout: " + stage + " guardian=" + drawnGuardian
                + " graveDraws=" + graveDraws + " screen=" + mc.screen);
        if (job != null) {
            if (!job.isDone()) return false;
            Step result = job.join();
            job = null;
            if (stage != result.stage) elapsed = 0;
            stage = result.stage;
            view = result.view;
        }
        if (mc.screen != null || !mc.player.isAlive()) return false;
        if (camera == null) {
            if (mc.player.tickCount < 20) return false;
            NeoForge.EVENT_BUS.register(TombParity.class);
            camera = mc.options.getCameraType();
            particles = mc.options.particles().get();
            fov = mc.options.fov().get();
            hidden = mc.options.hideGui;
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.particles().set(ParticleStatus.ALL);
            mc.options.fov().set(70);
            mc.options.hideGui = true;
        }
        if (stage == Stage.DONE) {
            if (reopen && (mc.player.getInventory().countItem(Bosses.FROST.get()) != 1
                    || mc.player.getInventory().countItem(Items.GOLD_NUGGET) != NUGGETS
                    || !mc.level.getEntitiesOfClass(SoulOrb.class, ROOM).isEmpty()
                    || !mc.level.getEntitiesOfClass(ArmorStand.class, ROOM).isEmpty())) return false;
            mc.options.setCameraType(camera);
            mc.options.particles().set(particles);
            mc.options.fov().set(fov);
            mc.options.hideGui = hidden;
            NeoForge.EVENT_BUS.unregister(TombParity.class);
            System.out.println("TAS_TOMB_PARITY_OK reopen=" + reopen + " sameUUIDs=" + (reopen ? "true" : "pending")
                    + " graveDraws=" + graveDraws + " collected=" + reopen);
            return true;
        }
        if (stage == Stage.FIGHT && drawnGuardian != null && !photographed) {
            // Read the completed frame, not the half-rendered framebuffer inside RenderLivingEvent.
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                var dir = Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
                image.writeToFile(dir.resolve("tomb_parity_fight.png"));
                photographed = true;
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
        if (stage == Stage.VIEW) {
            if (elapsed < 32 || elapsed % 5 != 0 || graveDraws < 2 || !visible(mc, reopen)) return false;
            stage = reopen ? Stage.COLLECT : Stage.SAVE;
            elapsed = 0;
        }
        if (stage == Stage.OFFER && !mc.level.getBlockState(CACHE).is(Blocks.BARREL)) return false;
        var server = mc.getSingleplayerServer();
        UUID owner = mc.player.getUUID(), drawn = photographed ? drawnGuardian : null;
        Stage next = stage;
        job = server.submit(() -> advance(server.getPlayerList().getPlayer(owner), next, reopen, drawn));
        return false;
    }

    private static Step advance(ServerPlayer p, Stage stage, boolean reopen, UUID drawn) {
        if (p == null || !p.isAlive()) return new Step(stage);
        var w = p.serverLevel();
        boolean ready = w.isPositionEntityTicking(CACHE) && w.areEntitiesLoaded(ChunkPos.asLong(CACHE));
        switch (stage) {
            case ARRIVE -> {
                expect(w.dimension() == Level.OVERWORLD && w.getSeed() == 77113L, "wrong tomb fixture");
                System.out.println("TAS_TOMB_WORLD reopen=" + reopen + " save=" + worldName(p) + " seed=" + w.getSeed());
                w.getChunkAt(CACHE);
                expect(CACHE.south(2).equals(Landmarks.challengeOrigin(w, CACHE))
                        && w.getBlockState(CACHE.south(2).below()).is(Blocks.BLUE_ICE), "missing natural dungeon");
                if (reopen) {
                    expect(p.isSpectator() && PlayerState.permanent(p).contains(SNAPSHOT), "missing saved spectator");
                    return new Step(Stage.LOOT);
                }
                expect(p.getInventory().isEmpty() && PlayerState.souls(p) == 0 && !p.isSpectator(), "dirty fixture");
                p.setRespawnPosition(Level.OVERWORLD, CACHE.south(), 0, true, false);
                p.teleportTo(w, GRAVE.getX()+.5, GRAVE.getY(), GRAVE.getZ()+.5, 0, 0);
                return new Step(Stage.DEATH);
            }
            case DEATH -> {
                if (!ready) return new Step(stage);
                expect(p.blockPosition().equals(GRAVE), "unsafe death position");
                p.getInventory().setItem(0, new ItemStack(Items.GOLD_NUGGET, NUGGETS));
                PlayerState.setSouls(p, SOULS);
                p.kill();
                expect(MemorialPage.read(p, 0).total() == 1, "death did not create a grave");
                return new Step(Stage.OFFER);
            }
            case OFFER -> {
                if (!ready || p.tickCount < 65) return new Step(stage);
                expect(p.getInventory().isEmpty() && PlayerState.souls(p) == 0, "duplicate after death");
                var supplies = (BarrelBlockEntity) w.getBlockEntity(CACHE.offset(-5, 0, 6));
                expect(supplies != null && supplies.countItem(Items.AMETHYST_SHARD) == 1, "missing offering");
                for (int slot = 0; slot < supplies.getContainerSize(); ++slot) {
                    if (supplies.getItem(slot).is(Items.AMETHYST_SHARD)) {
                        p.setItemInHand(InteractionHand.MAIN_HAND, supplies.removeItem(slot, 1));
                        break;
                    }
                }
                p.setShiftKeyDown(true);
                var hit = new BlockHitResult(CACHE.getCenter().add(0, .5, 0), Direction.UP, CACHE, false);
                var result = p.gameMode.useItemOn(p, w, p.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
                p.setShiftKeyDown(false);
                var guards = w.getEntitiesOfClass(Mob.class, ROOM, GuardianIdentity::isGuardian);
                expect(result == InteractionResult.SUCCESS && p.getMainHandItem().isEmpty()
                        && guards.size() == 1 && guards.getFirst().getType() == EntityType.STRAY, "snow challenge");
                guard = guards.getFirst();
                start = guard.position();
                // Let the actual melee goal navigate and inflict a nonlethal wound on hard difficulty.
                p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 600, 3, false, false));
                p.teleportTo(w, AISLE.getX()+.5, AISLE.getY(), AISLE.getZ()+.5, 90, 10);
                return new Step(Stage.FIGHT);
            }
            case FIGHT -> {
                expect(guard.isAlive() && guard.tickCount < 300, "melee timeout path=" + path + " hurt=" + damage
                        + " at=" + guard.position() + " drawn=" + drawn);
                if (damage == 0 || !guard.getUUID().equals(drawn)) return new Step(stage);
                float wound = 0;
                for (int i = 0; i < 6; i++) wound += Trauma.max(i) - Trauma.hp(p, i);
                expect(path && guard.position().distanceTo(start) >= 2.5 && wound > 0
                        && p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "melee path or injury missing");
                System.out.println("TAS_TOMB_FIGHT natural=true path=true rendered=true firstHitTick=" + hitTick
                        + " damage=" + damage + " wound=" + wound + " distance=" + guard.position().distanceTo(start));
                // One controlled lethal hit. Spectator prevents both pickups while the save is closed.
                expect(guard.hurt(w.damageSources().playerAttack(p), 1000) && guard.isDeadOrDying(), "counterattack");
                guard = null;
                p.setGameMode(GameType.SPECTATOR);
                return new Step(Stage.LOOT);
            }
            case LOOT -> {
                if (!ready || !w.getEntitiesOfClass(Mob.class, ROOM, GuardianIdentity::isGuardian).isEmpty())
                    return new Step(stage);
                var ids = inventory(p);
                if (reopen) expect(ids.equals(PlayerState.permanent(p).getCompound(SNAPSHOT)), "reloaded IDs or counts");
                else PlayerState.permanent(p).put(SNAPSHOT, ids);
                Vec3 orb = w.getEntity(ids.getUUID("orb")).position();
                Vec3 eye = orb.add(-3.75, 1.75, 0);
                p.teleportTo(w, eye.x, eye.y - p.getEyeHeight(), eye.z, -90, (float)Math.toDegrees(Math.atan2(1.75, 3.75)));
                return new Step(Stage.VIEW, new View(ids.getUUID("orb"), ids.getUUID("plate"), ids.getUUID("marker"), eye));
            }
            case SAVE, COLLECT -> {
                var ids = PlayerState.permanent(p).getCompound(SNAPSHOT);
                expect(ids.equals(inventory(p)), "drops changed during rendering");
                if (!reopen) {
                    w.getServer().saveEverything(true, true, false);
                    return new Step(Stage.DONE);
                }
                Vec3 pos = w.getEntity(ids.getUUID("plate")).position();
                p.teleportTo(w, pos.x, pos.y, pos.z, 0, 0);
                p.setGameMode(GameType.SURVIVAL);
                var commands = w.getServer().getCommands();
                for (int attempt = 0; attempt < 2; ++attempt)
                    commands.performPrefixedCommand(p.createCommandSourceStack(), "remains gather " + ids.getInt("grave") + " 0");
                return new Step(Stage.VERIFY);
            }
            case VERIFY -> {
                if (!w.getEntitiesOfClass(SoulOrb.class, ROOM).isEmpty() || !plates(w).isEmpty()) return new Step(stage);
                expect(p.getInventory().countItem(Bosses.FROST.get()) == 1
                        && p.getInventory().countItem(Items.GOLD_NUGGET) == NUGGETS
                        && PlayerState.souls(p) == SOULS + Rules.server().bossSouls()
                        && MemorialPage.read(p, 0).total() == 0 && markers(w).isEmpty(), "recovery conservation");
                System.out.println("TAS_TOMB_RECOVER plate=1 nuggets=" + NUGGETS + " souls=" + PlayerState.souls(p)
                        + " gathers=2 records=0 orbs=0 markers=0");
                return new Step(Stage.DONE);
            }
            default -> throw new IllegalStateException("client stage " + stage);
        }
    }

    private static String worldName(ServerPlayer p) {
        return p.serverLevel().getServer().getWorldPath(LevelResource.ROOT)
                .toAbsolutePath().normalize().getFileName().toString();
    }

    private static List<ItemEntity> plates(Level w) {
        return w.getEntitiesOfClass(ItemEntity.class, ROOM, e -> e.getItem().is(Bosses.FROST.get()));
    }

    private static List<ArmorStand> markers(Level w) {
        return w.getEntitiesOfClass(ArmorStand.class, ROOM, e -> e.getTags().contains("the_ancient_souls:remains"));
    }

    private static CompoundTag inventory(ServerPlayer p) {
        var w = p.serverLevel();
        var orbs = w.getEntitiesOfClass(SoulOrb.class, ROOM);
        var plates = plates(w);
        var markers = markers(w);
        var records = MemorialPage.read(p, 0);
        expect(p.isSpectator() && PlayerState.souls(p) == 0 && p.getInventory().isEmpty()
                && orbs.size() == 1 && plates.size() == 1 && plates.getFirst().getItem().getCount() == 1
                && markers.size() == 1 && records.total() == 1, "tomb counts orbs=" + orbs.size()
                + " plates=" + plates.size() + " markers=" + markers.size() + " records=" + records.total());
        var grave = records.entries().getFirst();
        int value = orbs.getFirst().saveWithoutId(new CompoundTag()).getInt("SoulValue");
        expect(value == Rules.server().bossSouls() && grave.souls() == SOULS && grave.items() == NUGGETS
                && GRAVE.equals(grave.position()) && GRAVE.equals(markers.getFirst().blockPosition()), "wrong grave or orb");
        var state = new CompoundTag();
        state.putString("world", worldName(p));
        state.putUUID("owner", p.getUUID());
        state.putUUID("orb", orbs.getFirst().getUUID());
        state.putUUID("plate", plates.getFirst().getUUID());
        state.putUUID("marker", markers.getFirst().getUUID());
        state.putInt("grave", grave.id());
        state.putInt("value", value);
        return state;
    }

    private static boolean visible(Minecraft mc, boolean reopen) {
        if (mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(view.eye) > .01) return false;
        var orbs = mc.level.getEntitiesOfClass(SoulOrb.class, ROOM);
        var plates = plates(mc.level);
        var markers = mc.level.getEntitiesOfClass(ArmorStand.class, ROOM);
        if (orbs.size() != 1 || plates.size() != 1 || markers.size() != 1
                || !orbs.getFirst().getUUID().equals(view.orb) || !plates.getFirst().getUUID().equals(view.plate)
                || !markers.getFirst().getUUID().equals(view.marker)) return false;
        // SoulOrb uses NoopRenderer. Check actual cyan flame pixels around its projected position,
        // not just whether the tracking packet arrived. The grave's lantern is off-axis.
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int x0 = image.getWidth()/2, y0 = image.getHeight()/2, radius = image.getHeight()/24;
            int cyan = 0;
            for (int y = y0-radius; y <= y0+radius; y++) for (int x = x0-radius; x <= x0+radius; x++) {
                int abgr = image.getPixelRGBA(x, y);
                int r = abgr & 255, g = abgr >> 8 & 255, b = abgr >> 16 & 255;
                if (g > 95 && g > r + 45 && b > r + 45) cyan++;
            }
            if (cyan < 4 && elapsed < 130) return false;
            var dir = Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
            String file = "tomb_parity_" + (reopen ? "reopen" : "first") + ".png";
            image.writeToFile(dir.resolve(file));
            expect(cyan >= 4, "soul flame missing around screen center in " + file);
            System.out.println("TAS_TOMB_VISIBLE reopen=" + reopen + " cyan=" + cyan + " graveDraws=" + graveDraws
                    + " orb=" + view.orb + " plate=" + view.plate + " marker=" + view.marker + " file=" + file);
            return true;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
