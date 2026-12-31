package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.landmarks.Landmarks;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent.BossBarColor;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;

/** Two JVMs share a disposable world. The second pass never places blocks or summons a replacement. */
@EventBusSubscriber(modid = "tas_save_check", value = Dist.CLIENT)
final class GuardianShots {
    private enum Site {
        SNOW("snow", "snow_tomb", Level.OVERWORLD, EntityType.STRAY, BossBarColor.BLUE, 196, 0, -2),
        FIRE("fire", "ruined_foundry", Level.NETHER, EntityType.BLAZE, BossBarColor.RED, 153, 2, -1),
        SKY("sky", "crystal_hollow_dungeon", Level.END, EntityType.PHANTOM, BossBarColor.PURPLE, 121, 0, -3);

        final String id, marker;
        final ResourceKey<Level> dimension;
        final EntityType<?> type;
        final BossBarColor bar;
        final BlockPos center, cache;

        Site(String id, String marker, ResourceKey<Level> dimension, EntityType<?> type, BossBarColor bar,
             int height, int dx, int dz) {
            this.id = id;
            this.marker = marker;
            this.dimension = dimension;
            this.type = type;
            this.bar = bar;
            center = new BlockPos(248, height, 248);
            cache = center.offset(dx, 0, dz);
        }
    }

    private record Frame(int entity, UUID uuid, Vec3 camera, CompoundTag gear) {}
    private static final boolean AUDIT = Boolean.getBoolean("tas.guardianAudit");
    private static final Site[] ROUTE = AUDIT ? new Site[]{Site.SKY, Site.FIRE, Site.SNOW} : Site.values();
    private static CompletableFuture<Frame> setup;
    private static CompletableFuture<Void> saved;
    private static CompletableFuture<Boolean> flushing;
    private static int quietSince = -1;
    private static int index, elapsed, stable, originalFov;
    private static boolean entered, side, verified, barSeen;
    private static double originalGamma;
    private static CameraType cameraType;
    private static ParticleStatus particles;
    private static String expectedBar;

    @SubscribeEvent
    public static void bar(CustomizeGuiOverlayEvent.BossEventProgress event) {
        if (expectedBar == null || index >= ROUTE.length) return;
        var bar = event.getBossEvent();
        if (bar.getColor() == ROUTE[index].bar && bar.getProgress() > 0
                && bar.getName().getString().equals(expectedBar)) barSeen = true;
    }

    // The camera crosses dimensions much faster than a player. Let the integrated
    // server service outstanding generation tasks before entering vanilla's unload loop.
    private static boolean finish(Minecraft mc) {
        if (flushing != null) {
            if (!flushing.isDone()) return false;
            if (flushing.join()) return true;
        }
        var server = mc.getSingleplayerServer();
        flushing = server.submit(() -> {
            int tick = server.getTickCount();
            for (var site : ROUTE) {
                var map = server.getLevel(site.dimension).getChunkSource().chunkMap;
                int cx = site.center.getX() >> 4, cz = site.center.getZ() >> 4;
                for (int x = cx - 20; x <= cx + 20; x++) for (int z = cz - 20; z <= cz + 20; z++) {
                    var holder = map.getVisibleChunkIfPresent(net.minecraft.world.level.ChunkPos.asLong(x, z));
                    if (holder != null && holder.getGenerationRefCount() != 0) {
                        quietSince = -1;
                        return false;
                    }
                }
            }
            if (quietSince < 0) quietSince = tick;
            if (tick - quietSince < 60) return false;
            server.saveEverything(true, true, false);
            System.out.println("TAS_CHECK_GUARDIAN_SAVE quiet=" + (tick - quietSince) + " flush=true");
            return true;
        });
        return false;
    }

    static boolean tick(Minecraft mc) {
        if (index >= ROUTE.length) {
            expect(++elapsed < 2000, "waiting for guardian terrain");
            return finish(mc);
        }
        expect(++elapsed < 1200, "guardian deadline at " + ROUTE[index] + " stable=" + stable
                + " client=" + verified + " bar=" + barSeen + " screen=" + mc.screen);
        if (elapsed < 24 || mc.screen != null) return false;
        if (cameraType == null) {
            originalFov = mc.options.fov().get();
            originalGamma = mc.options.gamma().get();
            cameraType = mc.options.getCameraType();
            particles = mc.options.particles().get();
            mc.getWindow().setWindowed(1280, 720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.particles().set(ParticleStatus.MINIMAL);
            mc.options.gamma().set(.85);
            mc.options.hideGui = !AUDIT;
        }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            stable = 0;
            if (!AUDIT && !side) {
                side = true;
                return false;
            }
            setup = null;
            expectedBar = null;
            side = entered = verified = barSeen = false;
            if (++index == ROUTE.length) {
                mc.options.hideGui = false;
                mc.options.gamma().set(originalGamma);
                mc.options.fov().set(originalFov);
                mc.options.setCameraType(cameraType);
                mc.options.particles().set(particles);
                System.out.println("TAS_CHECK_GUARDIANS " + (AUDIT ? "reload" : "summon") + " ticks=" + elapsed);
                return finish(mc);
            }
        }
        Site site = ROUTE[index];
        if (setup == null) {
            mc.options.fov().set(AUDIT ? 53 : site == Site.SKY ? 40 : 42);
            var server = mc.getSingleplayerServer();
            UUID owner = mc.player.getUUID();
            boolean arrive = !entered;
            entered = true;
            setup = server.submit(() -> prepare(server.getPlayerList().getPlayer(owner), site, arrive));
            return false;
        }
        if (!setup.isDone()) return false;
        Frame frame = setup.join();
        if (frame == null) {
            // The chunk can be present before EntityStorage has read its contents.
            setup = null;
            return false;
        }
        if (mc.level.dimension() != site.dimension || mc.player.position().distanceToSqr(frame.camera) > .1
                || !mc.level.getBlockState(site.cache).is(Blocks.BARREL)
                || !(mc.level.getEntity(frame.entity) instanceof Mob mob)
                || !mob.getUUID().equals(frame.uuid) || mob.getType() != site.type
                || !GuardianIdentity.isGuardian(mob) || !gear(mob).equals(frame.gear)
                || mob instanceof Phantom phantom && phantom.getPhantomSize() != 4) {
            stable = 0;
            return false;
        }
        if (!verified) {
            MobPixelCheck.guardian(mc, mob);
            verified = true;
            expectedBar = mob.getDisplayName().getString();
            System.out.println("TAS_CHECK_GUARDIAN_CLIENT " + site + " uuid=" + frame.uuid + " identity=true gear=true");
        }
        // Only the disposable client's pose changes. Keep the live models and their vanilla animation.
        float yaw = side ? 67 : AUDIT ? 13 : 0;
        mob.setYRot(yaw);
        mob.yRotO = mob.yBodyRotO = mob.yBodyRot = mob.yHeadRotO = mob.yHeadRot = yaw;
        // Use the brief gap between the rotating rods for a clear view of the mask.
        if (site == Site.FIRE) mob.tickCount = side ? 76 : 59;
        if (++stable < (side ? 18 : 52) || AUDIT && !barSeen) return false;
        if (!AUDIT && mob instanceof Phantom phantom) {
            // Near wing downstrokes run into the bottom of a close side view.
            double flap = Math.cos(Math.toRadians((phantom.getUniqueFlapTickOffset() + mob.tickCount - .5) * 7.448451));
            if (side ? flap > -.15 || flap < -.55 : flap > -.65) return false;
        }
        String file = "guardian_" + site.id + (AUDIT ? "_battle" : side ? "_side" : "_front");
        var result = new CompletableFuture<Void>();
        saved = result;
        Screenshot.grab(mc.gameDirectory, file + ".png", mc.getMainRenderTarget(), message -> {
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success")) {
                System.out.println("TAS_CHECK_GUARDIAN_SHOT " + file + " uuid=" + frame.uuid + " bar=" + AUDIT);
                result.complete(null);
            } else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
        return false;
    }

    private static Frame prepare(ServerPlayer player, Site site, boolean arrive) {
        var world = player.serverLevel().getServer().getLevel(site.dimension);
        BlockPos center = site.center;
        if (arrive) {
            world.getChunkAt(center);
            if (!AUDIT) {
                if (site == Site.SNOW) {
                    world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, world.getServer());
                    world.setDayTime(17500);
                }
                shrine(world, site);
            }
            expect(center.equals(Landmarks.challengeOrigin(world, site.cache)), "missing original cache " + site);
            player.setGameMode(GameType.SURVIVAL);
            var stand = site.cache.south().above().getBottomCenter();
            player.teleportTo(world, stand.x, stand.y, stand.z, 180, 56);
            return null;
        }
        // Do not test the second offering until this chunk tracks newly added entities.
        if (!world.isPositionEntityTicking(center)) return null;
        String key = "tas_save_check:guardian_" + site.id;
        var data = PlayerState.permanent(player);
        Mob mob;
        if (AUDIT) {
            var snapshot = data.getCompound(key);
            expect(snapshot.hasUUID("uuid"), "missing previous guardian record " + site);
            if (!(world.getEntity(snapshot.getUUID("uuid")) instanceof Mob loaded)) return null;
            mob = loaded;
            expect(snapshot.getCompound("gear").equals(gear(mob)), "reloaded equipment changed " + site);
        } else {
            offer(player, site.cache);
            var bosses = world.getEntitiesOfClass(Mob.class, new AABB(center).inflate(12), GuardianIdentity::isGuardian);
            expect(bosses.size() == 1, "expected one guardian at " + site + ", found " + bosses.size());
            mob = bosses.getFirst();
            expect(mob.getTarget() == player, "guardian did not engage at " + site);
            var snapshot = new CompoundTag();
            snapshot.putUUID("uuid", mob.getUUID());
            snapshot.put("gear", gear(mob));
            data.put(key, snapshot);
            mob.setTarget(null);
            mob.setNoAi(true);
            mob.setNoGravity(true);
            mob.setSilent(true);
            mob.setDeltaMovement(Vec3.ZERO);
        }
        expect(mob.getType() == site.type && GuardianIdentity.isGuardian(mob) && mob.isAlive()
                && mob.isPersistenceRequired(), "wrong guardian at " + site);
        if (site == Site.SNOW) {
            expect(Equipment.isEquipment(mob.getMainHandItem()) && Equipment.isEquipment(mob.getItemBySlot(EquipmentSlot.HEAD)),
                    "missing modular sword or helmet");
        }
        if (mob instanceof Phantom phantom) expect(phantom.getPhantomSize() == 4, "lost phantom scale");
        System.out.println("TAS_CHECK_GUARDIAN_SERVER " + site + " uuid=" + mob.getUUID() + " reload=" + AUDIT
                + " equipment=" + gear(mob).getAllKeys());
        if (!AUDIT) player.setGameMode(GameType.SPECTATOR);
        boolean sky = site == Site.SKY;
        double distance = AUDIT ? 5.4 : sky ? 4.55 : 3.85;
        double eye = AUDIT ? 2.62 : sky ? 6.9 : 2.42;
        double target = sky ? 5.32 : 2.05;
        double offset = AUDIT ? sky ? 1.05 : .64 : 0;
        var camera = center.getBottomCenter().add(offset, eye - player.getEyeHeight(), distance);
        float pitch = (float)Math.toDegrees(Math.atan2(eye - target, distance));
        player.teleportTo(world, camera.x, camera.y, camera.z, 180, pitch);
        return new Frame(mob.getId(), mob.getUUID(), camera, gear(mob));
    }

    private static CompoundTag gear(Mob mob) {
        var tag = new CompoundTag();
        for (var slot : EquipmentSlot.values()) {
            ItemStack stack = mob.getItemBySlot(slot);
            if (!stack.isEmpty()) tag.put(slot.getName(), stack.save(mob.registryAccess()));
        }
        return tag;
    }

    private static void offer(ServerPlayer player, BlockPos cache) {
        var hit = new BlockHitResult(cache.getCenter().add(0, .5, 0), Direction.UP, cache, false);
        player.setShiftKeyDown(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_SHARD, 2));
        for (int i = 0; i < 2; i++) {
            var result = player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
            expect(result == InteractionResult.SUCCESS && player.getMainHandItem().getCount() == 1,
                    "wrong offering cost on attempt " + (i + 1) + " at " + cache);
        }
        player.setShiftKeyDown(false);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    /** Each set fits inside the cache chunk and leaves a clear aisle south of the altar. */
    private static void shrine(ServerLevel world, Site site) {
        var c = site.center;
        boolean snow = site == Site.SNOW;
        boolean sky = site == Site.SKY;
        Block floor = sky ? Blocks.END_STONE_BRICKS : snow ? Blocks.STONE_BRICKS : Blocks.POLISHED_BLACKSTONE_BRICKS;
        Block trim = sky ? Blocks.PURPUR_BLOCK : snow ? Blocks.PACKED_ICE : Blocks.RED_NETHER_BRICKS;
        Block column = sky ? Blocks.PURPUR_PILLAR : snow ? Blocks.DEEPSLATE_BRICKS : Blocks.POLISHED_BASALT;
        Block cap = sky ? Blocks.CHISELED_QUARTZ_BLOCK : snow ? Blocks.CHISELED_STONE_BRICKS : Blocks.CHISELED_POLISHED_BLACKSTONE;
        Block lamp = sky ? Blocks.SEA_LANTERN : snow ? Blocks.SEA_LANTERN : Blocks.SHROOMLIGHT;
        Block accent = sky ? Blocks.AMETHYST_BLOCK : snow ? Blocks.BLUE_ICE : Blocks.MAGMA_BLOCK;
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                int radius = Math.max(Math.abs(x), Math.abs(z));
                Block tile = radius == 2 || Math.abs(x) == 5 ? trim : floor;
                if (Math.abs(x) == 3 && z % 3 == 0) tile = lamp;
                if (radius == 2 && Math.abs(x) == 2 && Math.abs(z) == 2) tile = accent;
                world.setBlock(c.offset(x, 0, z), tile.defaultBlockState(), 2);
            }
            // The End arch is open to the void. The other two sites have recessed masonry.
            if (!sky) {
                for (int y = 1; y <= 7; y++) {
                    Block block = Math.abs(x) == 2 || y == 5 ? trim : column;
                    if (Math.abs(x) == 4 && y < 5) block = accent;
                    if (x == 0 && y == 4) block = cap;
                    world.setBlock(c.offset(x, y, -7), block.defaultBlockState(), 2);
                }
            }
        }
        for (int sign : new int[]{-1, 1}) {
            for (int z : new int[]{-5, -1, 3}) {
                int x = sign * (z == -5 ? 3 : 5);
                int top = sky ? 9 : 6;
                for (int y = 1; y <= top; y++) {
                    Block block = y == 1 || y == top ? cap : y == top - 1 ? trim : column;
                    world.setBlock(c.offset(x, y, z), block.defaultBlockState(), 2);
                }
                world.setBlock(c.offset(x, 2, z+1), cap.defaultBlockState(), 2);
                world.setBlock(c.offset(x, 3, z+1), (sky ? Blocks.END_ROD : snow ? Blocks.SOUL_LANTERN : Blocks.LANTERN).defaultBlockState(), 2);
                if (sky) {
                    world.setBlock(c.offset(x, 6, z), lamp.defaultBlockState(), 2);
                    world.setBlock(c.offset(x, top+1, z), accent.defaultBlockState(), 2);
                    world.setBlock(c.offset(x, top+2, z), Blocks.AMETHYST_CLUSTER.defaultBlockState(), 2);
                }
            }
            for (int y = 1; y <= 4; y++) {
                world.setBlock(c.offset(5 * sign, y, -5), (y == 3 ? lamp : accent).defaultBlockState(), 2);
            }
            world.setBlock(c.offset(sign * 2, 1, -4), trim.defaultBlockState(), 2);
            world.setBlock(c.offset(sign * 2, 2, -4), (sky ? Blocks.AMETHYST_CLUSTER : snow ? Blocks.SNOW : Blocks.GILDED_BLACKSTONE).defaultBlockState(), 2);
            world.setBlock(c.offset(sign * 2, sky ? 8 : 5, -5), cap.defaultBlockState(), 2);
        }
        for (int x = -2; x <= 2; x++)
            world.setBlock(c.offset(x, sky ? 9 : 6, -5), (x == 0 ? lamp : trim).defaultBlockState(), 2);
        // Indirect fill light on the camera side of the subject.
        world.setBlock(c.offset(0, sky ? 7 : 4, 2), Blocks.LIGHT.defaultBlockState(), 2);
        world.setBlock(site.cache, Blocks.BARREL.defaultBlockState(), 2);
        var barrel = (BarrelBlockEntity)world.getBlockEntity(site.cache);
        var name = net.minecraft.network.chat.Component.translatable("container.the_ancient_souls.relic_cache");
        var named = new ItemStack(Items.BARREL);
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, name);
        barrel.applyComponentsFromItemStack(named);
        barrel.getPersistentData().putString("the_ancient_souls:shrine", site.marker);
        String table = site.marker.replace("_dungeon", "");
        barrel.setLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                ResourceLocation.fromNamespaceAndPath("the_ancient_souls", "chests/" + table)), world.getSeed());
        barrel.setChanged();
    }
}
