package dev.theancientsouls.remains;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.theancientsouls.abyss.AbyssSite;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/**
 * Store both sides of a swap in the same player save. The visible marker contains
 * no items, soul balance, or authority and cannot be looted by another player.
 */
@EventBusSubscriber(modid = "the_ancient_souls")
public final class Remains {
    private static final String GRAVES = "the_ancient_souls:remains";
    private static final String SAFE = "the_ancient_souls:safe";
    private static final String COOLDOWN = "the_ancient_souls:swapped";
    private static final String CAPTURED = "the_ancient_souls:captured";
    private static final String LOGOUT_NOTICE = "the_ancient_souls:logout_notice";
    private static final String LAST_ID = GRAVES + "_last_id";
    private static final String RETIRED = GRAVES + "_retired";
    private static final String MARKER_OWNER = GRAVES + "_owner";
    // Server-thread hint only. A new session, respawn or dimension needs a first
    // check, even when the owner leaves the landing spot before the next second.
    // Store the dimension key in ordinary worlds and a region id in the Abyss.
    private static final Map<ServerPlayer, Object> SETTLED = new WeakHashMap<>();
    private static final String SITE = "AbyssSite";
    private static final int DELAY = 12;
    private static final int SWAP = -1;
    private static final int GATHER = -2;
    private static final String CURSOR = "Cursor";
    private static final String WORN = "Accessories";
    static final int FIRST_ACCESSORY = 42, END_ACCESSORY = FIRST_ACCESSORY + Accessories.SIZE;
    static final int FIRST_CRAFT = END_ACCESSORY, FIRST_STATION = FIRST_CRAFT + 4, END_INPUTS = FIRST_STATION + 9;
    private static final int PREVIEW_ROWS = (END_INPUTS + 8) / 9;
    static final int PREVIEW_SIZE = PREVIEW_ROWS * 9;
    static final MenuType<ChestMenu> CONTENTS = new MenuType<>(Remains::mirror, FeatureFlags.VANILLA_SET);
    private static final AttachmentType<Boolean> MARKER = AttachmentType.builder(() -> false)
            .sync(ByteBufCodecs.BOOL).build();

    private static ChestMenu mirror(int id, Inventory inventory) {
        return new ChestMenu(CONTENTS, id, inventory, new SimpleContainer(PREVIEW_SIZE), PREVIEW_ROWS);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.MENU, ResourceLocation.fromNamespaceAndPath(MOD_ID, "remains"), () -> CONTENTS);
        event.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,
                ResourceLocation.fromNamespaceAndPath(MOD_ID, "grave_marker"), () -> MARKER);
    }

    // Vanilla scoreboard tags are server-only. Rebuild one transient bit on each spawn/load
    // so legacy stands are recognized without disclosing an inventory or mutating its NBT.
    @SubscribeEvent
    public static void syncMarker(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof ArmorStand stand
                && stand.getTags().contains(GRAVES)) stand.setData(MARKER, true);
    }

    static boolean isMarker(Entity entity) {
        return entity instanceof ArmorStand && (entity.level().isClientSide()
                ? Boolean.TRUE.equals(entity.getExistingDataOrNull(MARKER)) : entity.getTags().contains(GRAVES));
    }

    // Entity sections and player records can be restored independently. A
    // stale UUID is not permission to adopt or retire another owner's stand.
    // Legacy stands have no stamp until the owner's next placement check.
    private static boolean compatibleMarker(ServerPlayer player, Entity entity) {
        if (!isMarker(entity)) return false;
        var data = entity.getPersistentData();
        return !data.contains(MARKER_OWNER)
                || data.hasUUID(MARKER_OWNER) && player.getUUID().equals(data.getUUID(MARKER_OWNER));
    }

    // A crash may commit the player file but leave an older entity section on
    // disk. Check the stand when its owner sees it, without scanning chunks or
    // loading offline players. Old unlabelled stands are adopted by placeMarker.
    @SubscribeEvent
    public static void reconcileMarker(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || !(event.getTarget() instanceof ArmorStand stand) || !isMarker(stand)) return;
        var owner = player.getUUID();
        var stamp = stand.getPersistentData();
        if (!stamp.hasUUID(MARKER_OWNER) || !owner.equals(stamp.getUUID(MARKER_OWNER))) return;
        var server = player.serverLevel().getServer();
        // Pairing can run inside addFreshEntity, before the new UUID has been
        // written into the grave. Never discard an entity inside that callback.
        server.tell(new TickTask(server.getTickCount(), () -> {
            if (stand.isRemoved() || !compatibleMarker(player, stand) || player.hasDisconnected()
                    || server.getPlayerList().getPlayer(owner) != player || player.level() != stand.level()) return;
            var records = persisted(player).getList(GRAVES, Tag.TAG_COMPOUND);
            for (int i = 0; i < records.size(); i++) {
                var grave = records.getCompound(i);
                if (grave.hasUUID("Marker") && stand.getUUID().equals(grave.getUUID("Marker"))) return;
            }
            stand.discard();
        }));
    }

    static Component text(String key, Object... args) {
        return Component.translatable("remains." + MOD_ID + "." + key, args);
    }

    private Remains() {}

    private static String dimension(ServerPlayer player) {
        return player.level().dimension().location().toString();
    }

    private static String safeKey(ServerPlayer player) {
        if (player.level().dimension() != AbyssGates.ABYSS) return dimension(player);
        return dimension(player) + "/" + AbyssSite.center(player.blockPosition()).asLong();
    }

    // Earlier saves have only Position. Resolve it without changing the grave fingerprint
    // used by ExchangeLog on login. A pending legacy grave may have neither field.
    static BlockPos graveSite(CompoundTag grave) {
        if (grave.contains(SITE, Tag.TAG_LONG)) return BlockPos.of(grave.getLong(SITE));
        if (grave.contains("Position", Tag.TAG_LONG)) return AbyssSite.center(BlockPos.of(grave.getLong("Position")));
        return null;
    }

    /** Only this owner's unsettled records count. Unknown pre-site graves cannot unlock arbitrary cities. */
    public static boolean hasAbyssGrave(ServerPlayer player, BlockPos origin) {
        var records=persisted(player).getList(GRAVES, Tag.TAG_COMPOUND);
        for (int i=0;i<records.size();i++) {
            var grave=records.getCompound(i);
            if (!owns(player,grave) || !AbyssGates.ABYSS.location().toString().equals(grave.getString("Dimension"))) continue;
            var site=graveSite(grave);
            if (site!=null && AbyssSite.same(origin,site)) return true;
        }
        return false;
    }

    /** 0.45.1 recorded one safe foothold per city, even after a normal return cleared HOME. */
    public static boolean visitedAbyssSite(ServerPlayer player, BlockPos origin) {
        var last=persisted(player).getCompound(SAFE);
        String key=AbyssGates.ABYSS.location()+"/"+origin.asLong();
        return last.contains(key,Tag.TAG_LONG) && AbyssSite.same(origin,BlockPos.of(last.getLong(key)));
    }

    static boolean localSite(ServerPlayer player, CompoundTag grave) {
        if (player.level().dimension() != AbyssGates.ABYSS) return true;
        var here = player.blockPosition();
        var site = graveSite(grave);
        return (site == null || AbyssSite.same(here, site))
                && AbyssGates.homeCenter(player).filter(home -> AbyssSite.same(here, home)).isPresent()
                && AbyssGates.reachable(player.serverLevel(), here);
    }

    static boolean localPosition(ServerPlayer player, BlockPos pos) {
        return player.level().dimension() != AbyssGates.ABYSS
                || AbyssSite.same(player.blockPosition(), pos) && AbyssGates.reachable(player.serverLevel(), pos);
    }

    static CompoundTag persisted(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();
        if (!data.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) {
            data.put(Player.PERSISTED_NBT_TAG, new CompoundTag());
        }
        return data.getCompound(Player.PERSISTED_NBT_TAG);
    }

    private static ListTag graves(ServerPlayer player) {
        CompoundTag data = persisted(player);
        if (!data.contains(GRAVES)) data.put(GRAVES, new ListTag());
        ListTag records = data.getList(GRAVES, Tag.TAG_COMPOUND);
        // Older saves used mutable list indices. Never reuse an id after a record is removed.
        if (!data.contains(LAST_ID)) {
            for (int i = 0; i < records.size(); i++) records.getCompound(i).putInt("Id", i + 1);
            data.putInt(LAST_ID, records.size());
        }
        return records;
    }

    private static LevelChunk loaded(ServerLevel world, BlockPos pos) {
        return world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean safe(ServerLevel world, BlockPos pos) {
        if (world.dimension() == AbyssGates.ABYSS && !AbyssGates.reachable(world, pos)) return false;
        if (!world.isInWorldBounds(pos) || !world.isInWorldBounds(pos.above())
                || !world.getWorldBorder().isWithinBounds(pos)) return false;
        var chunk = loaded(world, pos);
        if (chunk == null) return false;
        var floor = chunk.getBlockState(pos.below());
        return floor.isFaceSturdy(world, pos.below(), Direction.UP) && floor.getFluidState().isEmpty()
                && !floor.is(Blocks.MAGMA_BLOCK) && !floor.is(Blocks.CAMPFIRE)
                && !floor.is(Blocks.SOUL_CAMPFIRE) && !floor.is(Blocks.CACTUS)
                && !floor.is(Blocks.TNT) && !floor.is(Blocks.FROSTED_ICE) && !floor.is(Blocks.POWDER_SNOW)
                && chunk.getBlockState(pos).isAir() && chunk.getBlockState(pos.above()).isAir();
    }

    // Prefer a separate click target for each death, even when the other marker
    // belongs to a different player. A lone safe platform must still work.
    private static BlockPos nearbySpot(ServerLevel world, BlockPos pos) {
        BlockPos fallback = null;
        for (BlockPos candidate : BlockPos.withinManhattan(pos, 3, 3, 3)) {
            if (world.dimension() == AbyssGates.ABYSS && !AbyssSite.same(pos, candidate)) continue;
            if (!safe(world, candidate)) continue;
            if (world.getEntitiesOfClass(ArmorStand.class, new AABB(candidate), Remains::isMarker).isEmpty())
                return candidate.immutable();
            if (fallback == null) fallback = candidate.immutable();
        }
        return fallback;
    }

    private static BlockPos recoverableSpot(ServerPlayer player) {
        ServerLevel world = player.serverLevel();
        BlockPos pos = player.blockPosition();
        if (world.isInWorldBounds(pos)) {
            BlockPos nearby = nearbySpot(world, pos);
            if (nearby != null) return nearby;
        }
        CompoundTag data = persisted(player);
        CompoundTag last = (data.contains(SAFE) ? data : player.getPersistentData()).getCompound(SAFE);
        String key = safeKey(player);
        if (!last.contains(key, Tag.TAG_LONG)) key = dimension(player);
        if (last.contains(key, Tag.TAG_LONG)) {
            BlockPos previous = BlockPos.of(last.getLong(key));
            if (world.dimension() == AbyssGates.ABYSS && (!AbyssSite.same(pos, previous)
                    || !AbyssGates.reachable(world, previous))) return null;
            if (!world.isInWorldBounds(previous) || !world.getWorldBorder().isWithinBounds(previous)) return null;
            // Use the same local fallback as placeMarker when the last foothold has
            // collapsed. Unloaded terrain is checked only when the owner approaches.
            if (loaded(world, previous) == null || safe(world, previous)) return previous;
            return nearbySpot(world, previous);
        }
        return null;
    }

    // PlayerList saves before Player.remove closes both the personal and active menus.
    // Drain real inputs only. The preview never owns a stack, even when the recipe is complete.
    @SubscribeEvent
    public static void returnStationOnLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive()) return;
        var menu = player.containerMenu;
        var grid = player.inventoryMenu.getCraftSlots();
        var station = StationInputs.of(menu);
        if (grid.isEmpty() && (station == null || station.empty()) && menu.getCarried().isEmpty()) return;
        var inventory = player.getInventory();
        var next = new Inventory(player);
        next.selected = inventory.selected;
        for (int i = 0; i < inventory.getContainerSize(); i++) next.setItem(i, inventory.getItem(i).copy());
        var overflow = new CompoundTag();
        for (int i = 0; i < grid.getContainerSize(); i++) returnStack(next, grid.getItem(i), overflow, inputKey(i));
        if (station != null) for (int i = 0; i < station.size(); i++)
            returnStack(next, station.container().getItem(i), overflow, inputKey(4 + i));
        returnStack(next, menu.getCarried(), overflow, CURSOR);
        if (!overflow.isEmpty()) {
            // A complete inventory must never send an equipped pack or an
            // unfinished transaction to the ground while the owner is offline.
            overflow.put("Items", new ListTag());
            overflow.putInt("Selected", inventory.selected);
            overflow.putInt("Souls", 0);
            overflow.putBoolean("Exchanged", true);
            overflow.putBoolean("Logout", true);
            if (!appendGrave(player, overflow)) return;
            persisted(player).putInt(LOGOUT_NOTICE, overflow.getInt("Id"));
        }
        inventory.replaceWith(next);
        inventory.setChanged();
        for (int i = 0; i < grid.getContainerSize(); i++) grid.removeItemNoUpdate(i);
        if (station != null) for (int i = 0; i < station.size(); i++) station.container().removeItemNoUpdate(i);
        menu.setCarried(ItemStack.EMPTY);
    }

    // Stage on copies, preserving vanilla stack priority without Inventory.add's
    // creative overflow deletion or placeItemBackInInventory's drop fallback.
    private static void returnStack(Inventory next, ItemStack source, CompoundTag overflow, String key) {
        int left = source.getCount();
        while (left > 0) {
            int slot = next.getSlotWithRemainingSpace(source);
            if (slot < 0) slot = next.getFreeSlot();
            if (slot < 0) break;
            var target = next.getItem(slot);
            int moved = Math.min(left, next.getMaxStackSize(source) - target.getCount());
            if (moved <= 0) break;
            if (target.isEmpty()) next.setItem(slot, source.copyWithCount(moved));
            else target.grow(moved);
            left -= moved;
        }
        if (left > 0) overflow.put(key, source.copyWithCount(left).save(next.player.registryAccess()));
    }

    static boolean appendGrave(ServerPlayer player, CompoundTag grave) {
        grave.putString("Dimension", dimension(player));
        if (player.level().dimension() == AbyssGates.ABYSS) {
            var site = AbyssGates.homeCenter(player).orElseGet(() -> AbyssSite.center(player.blockPosition()));
            grave.putLong(SITE, site.asLong());
        }
        BlockPos pos = localSite(player, grave) ? recoverableSpot(player) : null;
        if (pos != null) grave.putLong("Position", pos.asLong());
        ListTag records = graves(player);
        int id = persisted(player).getInt(LAST_ID) + 1;
        grave.putInt("Id", id);
        grave.putUUID("Owner", player.getUUID());
        if (records != persisted(player).get(GRAVES) || !records.addTag(records.size(), grave)) return false;
        persisted(player).putInt(LAST_ID, id);
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || player.isSpectator() || event.isCanceled()
                || player.serverLevel().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
        // This guard belongs to the dying player instance, not the respawn clone.
        if (player.getPersistentData().getBoolean(CAPTURED)) return;
        Inventory inventory = player.getInventory();
        ItemStack cursor = player.containerMenu.getCarried();
        int souls = PlayerState.souls(player);
        var worn = Accessories.saved(player);
        var grid = player.inventoryMenu.getCraftSlots();
        var station = StationInputs.of(player.containerMenu);
        if (inventory.isEmpty() && cursor.isEmpty() && grid.isEmpty() && souls == 0 && worn.isEmpty()
                && (station == null || station.empty())) return;
        CompoundTag grave = new CompoundTag();
        if (!worn.isEmpty()) grave.put(WORN,worn);
        grave.put("Items", inventory.save(new ListTag()));
        // Vanilla drops the carried stack on menu close. Keep it separate so even
        // a full inventory can be restored with its original slot layout.
        if (!cursor.isEmpty()) grave.put(CURSOR, cursor.save(player.registryAccess()));
        // Independent indices let a partially occupied workstation coexist with the
        // player's crafting grid. Neither menu's result preview owns a stack.
        for (int i = 0; i < 4; i++) if (!grid.getItem(i).isEmpty())
            grave.put(inputKey(i), grid.getItem(i).save(player.registryAccess()));
        int stationSize = station == null ? 0 : Math.min(station.size(), END_INPUTS - FIRST_STATION);
        for (int i = 0; i < stationSize; i++) if (!station.container().getItem(i).isEmpty())
            grave.put(inputKey(4 + i), station.container().getItem(i).save(player.registryAccess()));
        grave.putInt("Souls", souls);
        grave.putInt("Selected", inventory.selected);
        if (!appendGrave(player, grave)) return;
        player.getPersistentData().putBoolean(CAPTURED, true);
        player.containerMenu.setCarried(ItemStack.EMPTY);
        for (int i = 0; i < 4; i++) grid.removeItemNoUpdate(i);
        // Closing the menu after death can only return stacks still present here.
        for (int i = 0; i < stationSize; i++) station.container().removeItemNoUpdate(i);
        inventory.clearContent();
        inventory.setChanged();
        if (!worn.isEmpty()) Accessories.replace(player,new CompoundTag());
        Accessories.refresh(player);
        PlayerState.setSouls(player, 0);
        placeMarker(player, grave);
        SETTLED.remove(player);
        player.sendSystemMessage(text("saved", location(player, grave), Component.keybind("key.the_ancient_souls.journal"), Component.keybind("key.sneak"), Component.keybind("key.use")).copy().withStyle(ChatFormatting.GOLD));
    }

    private static Component location(ServerPlayer player, CompoundTag grave) {
        var label = MemorialPage.dimensionLabel(grave.getString("Dimension")).copy().append(" ").append(grave.contains("Position", Tag.TAG_LONG)
                ? Component.literal(BlockPos.of(grave.getLong("Position")).toShortString()) : text("waiting"));
        var entrance = MemorialPage.entrance(player, grave);
        return entrance == null ? label : label.append(" · ").append(MemorialPage.entranceLabel(entrance));
    }

    private static void placeMarker(ServerPlayer player, CompoundTag grave) {
        if (!grave.contains("Position", Tag.TAG_LONG) || !localSite(player, grave)) return;
        ServerLevel world = player.serverLevel();
        BlockPos pos = BlockPos.of(grave.getLong("Position"));
        if (world.dimension() == AbyssGates.ABYSS) {
            if (!grave.contains(SITE, Tag.TAG_LONG)) grave.putLong(SITE, AbyssSite.center(pos).asLong());
            if (!localPosition(player, pos)) {
                retireMarker(player, grave);
                grave.remove("Marker");
                grave.remove("Position");
                return;
            }
        }
        if (loaded(world, pos) == null) return;
        if (grave.hasUUID("Marker")) {
            if (!world.areEntitiesLoaded(ChunkPos.asLong(pos))) return;
            Entity existing = world.getEntity(grave.getUUID("Marker"));
            if (compatibleMarker(player, existing)) {
                if (safe(world, pos) && existing.blockPosition().equals(pos)) {
                    if (!existing.getPersistentData().hasUUID(MARKER_OWNER))
                        existing.getPersistentData().putUUID(MARKER_OWNER, player.getUUID());
                    return;
                }
                existing.discard();
            }
            grave.remove("Marker");
        }
        if (!safe(world, pos)) {
            pos = nearbySpot(world, pos);
            if (pos == null) {
                grave.remove("Position");
                return;
            }
            grave.putLong("Position", pos.asLong());
        }
        ArmorStand marker = new ArmorStand(world, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        marker.setInvulnerable(true);
        marker.setNoGravity(true);
        // Also prevent dispensers from equipping the stand with real items.
        CompoundTag state = marker.saveWithoutId(new CompoundTag());
        state.putInt("DisabledSlots", 0x3f3f3f);
        marker.load(state);
        marker.setCustomName(text("marker", player.getGameProfile().getName()).copy().withStyle(ChatFormatting.GOLD));
        marker.setCustomNameVisible(true);
        marker.addTag(GRAVES);
        marker.getPersistentData().putUUID(MARKER_OWNER, player.getUUID());
        if (world.addFreshEntity(marker)) grave.putUUID("Marker", marker.getUUID());
    }

    // Player data can be replayed before the entity section is ready on login.
    // Only a marker reference survives a completed claim, never another copy of the loot.
    private static void retireMarker(ServerPlayer player, CompoundTag grave) {
        if (!grave.hasUUID("Marker")) return;
        var world = player.serverLevel();
        var id = grave.getUUID("Marker");
        var marker = world.getEntity(id);
        if (marker != null) {
            if (compatibleMarker(player, marker)) marker.discard();
            return;
        }
        var data = persisted(player);
        if (!data.contains(RETIRED)) data.put(RETIRED, new ListTag());
        var pending = new CompoundTag();
        pending.putUUID("Marker", id);
        pending.putString("Dimension", dimension(player));
        pending.putLong("Position", grave.getLong("Position"));
        data.getList(RETIRED, Tag.TAG_COMPOUND).add(pending);
    }

    private static void removeRetired(ServerPlayer player, CompoundTag data) {
        if (!data.contains(RETIRED)) return;
        var pending = data.getList(RETIRED, Tag.TAG_COMPOUND);
        var world = player.serverLevel();
        String dimension = dimension(player);
        for (int i = pending.size() - 1; i >= 0; --i) {
            var entry = pending.getCompound(i);
            if (!dimension.equals(entry.getString("Dimension")) || !entry.hasUUID("Marker")) continue;
            var marker = world.getEntity(entry.getUUID("Marker"));
            if (marker == null) {
                var pos = BlockPos.of(entry.getLong("Position"));
                if (!world.isPositionEntityTicking(pos) || !world.areEntitiesLoaded(ChunkPos.asLong(pos))) continue;
            } else if (compatibleMarker(player, marker)) marker.discard();
            pending.remove(i);
        }
        if (pending.isEmpty()) data.remove(RETIRED);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !player.isAlive()
                || player.isSpectator() || player instanceof FakePlayer) return;
        boolean periodic = player.tickCount % 20 == 0;
        if (!periodic && !player.onGround()) return;
        BlockPos pos = player.blockPosition();
        Object area = player.level().dimension() == AbyssGates.ABYSS
                ? AbyssSite.region(pos) : player.level().dimension();
        if (!periodic && area.equals(SETTLED.get(player))) return;
        boolean grounded = player.onGround() && safe(player.serverLevel(), pos);
        if (!periodic && !grounded) return;
        var data = persisted(player);
        if (periodic) {
            player.getPersistentData().remove(CAPTURED);
            removeRetired(player, data);
        }
        String current = dimension(player);
        if (grounded && (player.level().dimension() != AbyssGates.ABYSS
                || AbyssGates.homeCenter(player).filter(site -> AbyssSite.same(site, pos)).isPresent())) {
            if (!data.contains(SAFE)) data.put(SAFE, player.getPersistentData().getCompound(SAFE).copy());
            data.getCompound(SAFE).putLong(safeKey(player), pos.asLong());
        }
        ListTag records = graves(player);
        boolean waiting = false;
        for (int i = 0; i < records.size(); i++) {
            var grave = records.getCompound(i);
            if (!current.equals(grave.getString("Dimension")) || !owns(player, grave) || !localSite(player, grave)) continue;
            // Keep ordinary marker repairs on the slow path. A repair that lost
            // its last safe foothold may be relocated this very tick.
            if (periodic && grave.contains("Position", Tag.TAG_LONG)) placeMarker(player, grave);
            if (grave.contains("Position", Tag.TAG_LONG)) continue;
            if (grounded) {
                var nearby = nearbySpot(player.serverLevel(), pos);
                if (nearby != null) {
                    grave.putLong("Position", nearby.asLong());
                    placeMarker(player, grave);
                }
            }
            waiting |= !grave.contains("Position", Tag.TAG_LONG);
        }
        if (waiting) SETTLED.remove(player);
        else SETTLED.put(player, area);
    }

    @SubscribeEvent
    public static void attack(AttackEntityEvent event) {
        if (event.getTarget().getTags().contains(GRAVES)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void preventRename(PlayerInteractEvent.EntityInteract event) {
        if (isMarker(event.getTarget())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    @SubscribeEvent
    public static void interact(PlayerInteractEvent.EntityInteractSpecific event) {
        Entity target = event.getTarget();
        if (!isMarker(target)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getHand() != InteractionHand.MAIN_HAND
                || target.isRemoved() || target.level() != player.level()) return;
        ListTag records = graves(player);
        for (int i = 0; i < records.size(); i++) {
            CompoundTag grave = records.getCompound(i);
            if (grave.hasUUID("Marker") && target.getUUID().equals(grave.getUUID("Marker"))
                    && compatibleMarker(player, target)) {
                if (player.isShiftKeyDown()) recover(player, grave, GATHER);
                else if (grave.getBoolean("Exchanged")) inspect(player, grave);
                else recover(player, grave, SWAP);
                return;
            }
        }
        player.displayClientMessage(text("owner_only"), true);
    }

    private static boolean owns(ServerPlayer player, CompoundTag grave) {
        // Legacy records without Owner already live in this player's private save.
        return !grave.contains("Owner") || grave.hasUUID("Owner") && player.getUUID().equals(grave.getUUID("Owner"));
    }

    private static boolean coolingDown(ServerPlayer player) {
        long remaining = player.getPersistentData().getLong(COOLDOWN) - player.level().getGameTime();
        // A player file may be newer than a recovered world clock.
        return remaining > 0 && remaining <= DELAY;
    }

    private static boolean currentSession(ServerPlayer player) {
        return !(player instanceof FakePlayer) && !player.hasDisconnected()
                && player.serverLevel().getServer().getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private static boolean nearby(ServerPlayer player, CompoundTag grave) {
        return player.isAlive() && !player.isSpectator() && currentSession(player)
                && owns(player, grave)
                && dimension(player).equals(grave.getString("Dimension")) && grave.contains("Position", Tag.TAG_LONG)
                && localSite(player, grave)
                && localPosition(player, BlockPos.of(grave.getLong("Position")))
                && BlockPos.of(grave.getLong("Position")).closerToCenterThan(player.position(), 4.0);
    }

    private record Snapshot(Inventory inventory, ItemStack cursor, NonNullList<ItemStack> worn,
                            NonNullList<ItemStack> inputs) {}

    static String inputKey(int index) {
        return index < 4 ? "CraftInput" + index : "StationInput" + (index - 4);
    }

    private static NonNullList<ItemStack> readInputs(ServerPlayer player, CompoundTag grave) {
        var items = NonNullList.withSize(END_INPUTS - FIRST_CRAFT, ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) {
            String key = inputKey(i);
            if (!grave.contains(key)) continue;
            if (!(grave.get(key) instanceof CompoundTag tag)) return null;
            var item = ItemStack.parse(player.registryAccess(), tag).orElse(ItemStack.EMPTY);
            if (item.isEmpty() || !item.save(player.registryAccess()).equals(tag)) return null;
            items.set(i,item);
        }
        return items;
    }

    private static Snapshot readInventory(ServerPlayer player, CompoundTag grave) {
        if (grave.get("Items") instanceof ListTag stored
                && (stored.isEmpty() || stored.getElementType() == Tag.TAG_COMPOUND)
                && grave.contains("Selected", Tag.TAG_INT) && Inventory.isHotbarSlot(grave.getInt("Selected"))
                && grave.contains("Souls", Tag.TAG_INT) && grave.getInt("Souls") >= 0) {
            Inventory incoming = new Inventory(player);
            incoming.load(stored);
            incoming.selected = grave.getInt("Selected");
            var worn = Accessories.decode(player, grave.getCompound(WORN));
            var inputs = readInputs(player, grave);
            if (incoming.save(new ListTag()).equals(stored) && worn != null && inputs != null
                    && (!grave.contains(WORN) || grave.contains(WORN, Tag.TAG_COMPOUND))) {
                if (!grave.contains(CURSOR)) return new Snapshot(incoming, ItemStack.EMPTY, worn, inputs);
                if (grave.contains(CURSOR, Tag.TAG_COMPOUND)) {
                    ItemStack cursor = ItemStack.parse(player.registryAccess(), grave.getCompound(CURSOR)).orElse(ItemStack.EMPTY);
                    if (!cursor.isEmpty() && cursor.save(player.registryAccess()).equals(grave.get(CURSOR)))
                        return new Snapshot(incoming, cursor, worn, inputs);
                }
            }
        }
        player.sendSystemMessage(text("unreadable"));
        return null;
    }

    private static int recover(ServerPlayer player, CompoundTag grave, int action) {
        return recover(player, grave, action, false);
    }

    private static int recover(ServerPlayer player, CompoundTag grave, int action, boolean replay) {
        if (!nearby(player, grave)) {
            player.sendSystemMessage(text("return_to_marker"));
            return 0;
        }
        if (player.isUsingItem() || (action < 0 && player.containerMenu != player.inventoryMenu)
                || !player.containerMenu.getCarried().isEmpty()) return 0;
        if (!replay && action < 0 && coolingDown(player)) return 0;
        Snapshot snapshot = readInventory(player, grave);
        if (snapshot == null) return 0;
        Inventory incoming = snapshot.inventory();
        ItemStack cursor = snapshot.cursor();
        int souls = grave.getInt("Souls");
        var inputs = snapshot.inputs();
        boolean hadRemains = !incoming.isEmpty() || !cursor.isEmpty() || souls > 0
                || inputs.stream().anyMatch(stack -> !stack.isEmpty())
                || snapshot.worn().stream().anyMatch(stack -> !stack.isEmpty());
        long balance = (long) PlayerState.souls(player) + souls;
        if (balance > Integer.MAX_VALUE) {
            player.sendSystemMessage(text("overflow"));
            return 0;
        }

        Inventory live = player.getInventory();
        Inventory next = new Inventory(player);
        Inventory remaining;
        var liveWorn = Accessories.saved(player);
        var remainingWorn = snapshot.worn();
        if (action == SWAP) {
            if (grave.getBoolean("Logout") || !Accessories.readableRoot(player)
                    || Accessories.decode(player,liveWorn) == null) return 0;
            next.replaceWith(incoming);
            remaining = live;
        } else {
            next.replaceWith(live);
            boolean moved = false;
            for (int i = 0; i < incoming.getContainerSize(); i++) {
                if ((action != GATHER && action != i) || incoming.getItem(i).isEmpty()) continue;
                int slot = next.getFreeSlot();
                if (slot < 0) break;
                next.setItem(slot, incoming.removeItemNoUpdate(i));
                moved = true;
            }
            if (!cursor.isEmpty() && (action == GATHER || action == incoming.getContainerSize())) {
                int slot = next.getFreeSlot();
                if (slot >= 0) {
                    next.setItem(slot, cursor);
                    cursor = ItemStack.EMPTY;
                    moved = true;
                }
            }
            // A whole pack always moves as one stack, with its contents still attached.
            for (int i=0; i<Accessories.SIZE; i++) {
                if (action != GATHER && action != FIRST_ACCESSORY+i || remainingWorn.get(i).isEmpty()) continue;
                int dest = next.getFreeSlot();
                if (dest < 0) break;
                next.setItem(dest,remainingWorn.set(i,ItemStack.EMPTY));
                moved = true;
            }
            for (int i = 0; i < inputs.size(); i++) {
                if ((action != GATHER && action != FIRST_CRAFT + i) || inputs.get(i).isEmpty()) continue;
                int slot = next.getFreeSlot();
                if (slot < 0) break;
                next.setItem(slot, inputs.set(i, ItemStack.EMPTY));
                moved = true;
            }
            if (!moved && souls == 0) {
                player.displayClientMessage(text("full"), true);
                return 0;
            }
            remaining = incoming;
        }

        // Prepare both sides before the single server-thread commit. No packets or
        // entity callbacks until player inventory, persisted records and souls agree.
        ListTag items = remaining.save(new ListTag());
        int selected = remaining.selected;
        CompoundTag leftover = action == SWAP ? liveWorn : Accessories.encode(player, remainingWorn);
        if (!replay && !ExchangeLog.prepare(player, grave, action)) {
            player.sendSystemMessage(Component.translatable("message.the_ancient_souls.remains.write_failed")
                    .withStyle(ChatFormatting.RED));
            return 0;
        }
        live.replaceWith(next);
        live.setChanged();
        if (action == SWAP) Accessories.replace(player,grave.getCompound(WORN));
        if (leftover.isEmpty()) grave.remove(WORN);
        else grave.put(WORN,leftover);
        grave.put("Items", items);
        if (cursor.isEmpty()) grave.remove(CURSOR);
        grave.putInt("Selected", selected);
        grave.putInt("Souls", 0);
        grave.putInt("Revision", grave.getInt("Revision") + 1);
        if (action == SWAP) grave.putBoolean("Exchanged", true);
        PlayerState.setSouls(player, (int) balance);
        ExchangeLog.advance(player);
        if (action < 0) player.getPersistentData().putLong(COOLDOWN, player.level().getGameTime() + DELAY);
        boolean empty = items.isEmpty() && cursor.isEmpty() && leftover.isEmpty();
        for (int i = 0; i < inputs.size(); i++) {
            if (inputs.get(i).isEmpty()) grave.remove(inputKey(i));
            else empty = false;
        }
        if (empty) {
            graves(player).remove(grave);
            retireMarker(player, grave);
        }
        Accessories.refresh(player);
        dev.theancientsouls.trauma.Trauma.reconcile(player);
        if (hadRemains && !grave.getBoolean("Logout")) Milestone.MEMORIAL.mark(player);
        if (replay) return 1;
        if (action == SWAP) player.connection.send(new ClientboundSetCarriedItemPacket(live.selected));
        player.inventoryMenu.broadcastChanges();
        if (action < 0) {
            var message = text(action == SWAP ? "exchanged" : "gathered", souls).copy();
            if (!empty && grave.getBoolean("Exchanged")) message.append(text("inspect_again", Component.keybind("key.use")));
            player.sendSystemMessage(message);
        }
        return 1;
    }

    // Single-player hosts load level.dat, other players load their own .dat.
    // Wait for the final dimension and position, then replay only a matching prefix.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void resume(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !currentSession(player)) return;
        var data = persisted(player);
        if (data.contains(LOGOUT_NOTICE, Tag.TAG_INT)) {
            var overflow = findGrave(player, data.getInt(LOGOUT_NOTICE));
            data.remove(LOGOUT_NOTICE);
            if (overflow != null && overflow.getBoolean("Logout") && owns(player, overflow)) {
                if (dimension(player).equals(overflow.getString("Dimension"))) placeMarker(player, overflow);
                player.sendSystemMessage(text("logout_saved", location(player, overflow), Component.keybind("key.use")).copy().withStyle(ChatFormatting.GOLD));
            }
        }
        int applied = 0;
        var entries = ExchangeLog.pending(player);
        for (var entry : entries) {
            CompoundTag grave = findGrave(player, entry.getInt("Id"));
            int action = entry.getInt("Action");
            if (grave == null || action < GATHER || action >= END_INPUTS
                    || !ExchangeLog.matches(player, grave, entry)
                    || recover(player, grave, action, true) != 1) {
                ExchangeLog.abandon(player, entries);
                break;
            }
            applied++;
        }
        if (applied > 0) {
            player.connection.send(new ClientboundSetCarriedItemPacket(player.getInventory().selected));
            player.inventoryMenu.broadcastChanges();
            player.sendSystemMessage(Component.translatable("message.the_ancient_souls.remains.restored", applied)
                    .withStyle(ChatFormatting.GOLD));
        }
    }

    // The preview slots keep their original IDs. Each click commits one complete slot directly
    // to the player save. No cursor stack or delayed write-back on close/disconnect.
    private static void inspect(ServerPlayer player, CompoundTag grave) {
        if (!nearby(player, grave) || player.containerMenu != player.inventoryMenu
                || !player.inventoryMenu.getCarried().isEmpty()
                || coolingDown(player)) return;
        Snapshot snapshot = readInventory(player, grave);
        if (snapshot == null) return;
        Inventory inventory = snapshot.inventory();
        SimpleContainer preview = new SimpleContainer(PREVIEW_SIZE);
        for (int i = 0; i < inventory.getContainerSize(); i++) preview.setItem(i, inventory.getItem(i));
        preview.setItem(inventory.getContainerSize(), snapshot.cursor());
        for (int i=0; i<Accessories.SIZE; i++) preview.setItem(FIRST_ACCESSORY+i,snapshot.worn().get(i));
        for (int i = 0; i < snapshot.inputs().size(); i++) preview.setItem(FIRST_CRAFT+i,snapshot.inputs().get(i));
        player.openMenu(new SimpleMenuProvider((id, inv, owner) ->
                new ChestMenu(CONTENTS, id, inv, preview, PREVIEW_ROWS) {
                    private int revision = grave.getInt("Revision");

                    @Override
                    public boolean stillValid(Player viewer) {
                        return viewer == player && viewer.containerMenu == this
                                && nearby(player, grave) && grave.getInt("Revision") == revision
                                && graves(player).stream().anyMatch(tag -> tag == grave);
                    }

                    @Override
                    public boolean clickMenuButton(Player viewer, int slot) {
                        if (slot < 0 || slot >= END_INPUTS || !stillValid(viewer)
                                || preview.getItem(slot).isEmpty() || recover(player, grave, slot) != 1) return false;
                        preview.removeItemNoUpdate(slot);
                        revision = grave.getInt("Revision");
                        return true;
                    }

                    // The upper container holds copies. A direct ChestMenu transfer
                    // would mint a second stack without committing the grave slot.
                    @Override
                    public ItemStack quickMoveStack(Player viewer, int slot) {
                        return ItemStack.EMPTY;
                    }

                    @Override
                    public void clicked(int slot, int button, ClickType type, Player viewer) {
                        if (type == ClickType.PICKUP || type == ClickType.QUICK_MOVE) clickMenuButton(viewer, slot);
                    }
                }, text("title")));
    }

    private static CompoundTag findGrave(ServerPlayer player, int id) {
        ListTag records = graves(player);
        for (int i = 0; i < records.size(); i++) {
            CompoundTag grave = records.getCompound(i);
            if (grave.getInt("Id") == id) return grave;
        }
        return null;
    }

    private static int execute(ServerPlayer player, int id, int revision, int action) {
        CompoundTag grave = findGrave(player, id);
        if (grave != null && grave.getInt("Revision") == revision) return recover(player, grave, action);
        player.sendSystemMessage(text("outdated"));
        return 0;
    }

    // A physical proximity check is still required when a marker was removed or markers overlap.
    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        var root = Commands.literal("remains").executes(ctx -> {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            ListTag records = graves(player);
            int visible = 0;
            for (int i = 0; i < records.size(); i++) {
                var grave = records.getCompound(i);
                if (!owns(player, grave)) continue;
                visible++;
                String args = grave.getInt("Id") + " " + grave.getInt("Revision");
                player.sendSystemMessage(text("record", grave.getInt("Id"), location(player, grave),
                        grave.getInt("Souls"), grave.getBoolean("Logout") ? "—" : "/remains swap " + args,
                        "/remains gather " + args));
            }
            if (visible == 0) player.sendSystemMessage(text("no_records"));
            return visible;
        });
        for (int action : new int[]{SWAP, GATHER}) {
            root.then(Commands.literal(action == SWAP ? "swap" : "gather")
                    .then(Commands.argument("id", IntegerArgumentType.integer(1))
                            .executes(ctx -> execute(ctx.getSource().getPlayerOrException(),
                                    IntegerArgumentType.getInteger(ctx, "id"), 0, action))
                            .then(Commands.argument("revision", IntegerArgumentType.integer(0))
                                    .executes(ctx -> execute(ctx.getSource().getPlayerOrException(),
                                            IntegerArgumentType.getInteger(ctx, "id"),
                                            IntegerArgumentType.getInteger(ctx, "revision"), action)))));
        }
        event.getDispatcher().register(root);
    }
}
