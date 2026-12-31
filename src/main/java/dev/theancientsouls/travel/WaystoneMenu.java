package dev.theancientsouls.travel;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.guide.Milestone;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;

import static dev.theancientsouls.travel.Travel.text;

/** Server-owned list, synchronized through read-only slots. The server alone resolves a destination. */
final class WaystoneMenu extends ChestMenu {
    static final int PAGE_SIZE = 18;
    static final MenuType<ChestMenu> TYPE = new MenuType<>(WaystoneMenu::mirror, FeatureFlags.VANILLA_SET);

    private static ChestMenu mirror(int id, Inventory inventory) {
        return new ChestMenu(TYPE, id, inventory, new SimpleContainer(27), 3);
    }

    private static final String[] COMPASS = {"east", "se", "south", "sw", "west", "nw", "north", "ne"};
    private static final List<Direction> LANDINGS = List.of(
            Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.UP);
    private static final int MAX_WAIT = 300;
    // Vanilla reuses container IDs after 100 opens. Keep quotes distinct across
    // menus too. Five low bits encode the slot and the client reserves zero.
    private static final AtomicInteger QUOTES = new AtomicInteger();
    // Hold the chosen footprint through nested payment callbacks and the first
    // few ticks of arrival. Never retain a reference back to the level or player.
    private record Arrival(UUID player, int tick, AABB box) {}
    private static final Map<ServerLevel, List<Arrival>> ARRIVALS = new WeakHashMap<>();
    // A ticket belongs to one open menu. Cancelling a trip must not cancel a second player's trip.
    private static final TicketType<UUID> ARRIVAL = TicketType.create("the_ancient_souls:waystone", UUID::compareTo, MAX_WAIT + 20);
    private enum Phase { SELECT, LOADING, COMMITTING, CLOSED }
    private final Set<ChunkPos> tickets = new HashSet<>();
    private UUID session;
    private Phase phase = Phase.SELECT;
    private int started;
    private final List<BlockPos> sites;
    private final ServerPlayer owner;
    private final ServerLevel world;
    private final BlockPos origin;
    private final Vec3 hit;
    private BlockPos selected;
    private int page;
    private int revision;
    private int lastLevel;
    private Rules fareRules;
    private final int[] quotedFares = new int[PAGE_SIZE];
    private int selectedFare;

    WaystoneMenu(int id, ServerPlayer player, BlockPos origin, Vec3 hit, List<BlockPos> destinations) {
        super(TYPE, id, player.getInventory(), new SimpleContainer(27), 3);
        this.origin = origin;
        this.hit = hit;
        owner = player;
        world = player.serverLevel();
        sites = new ArrayList<>(destinations);
        refresh();
    }

    @Override public boolean stillValid(Player player) {
        return phase != Phase.CLOSED && player == owner && owner.serverLevel() == world && Travel.accessible(owner, origin, hit)
                && Travel.active(owner, origin);
    }

    @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }

    // These slots only mirror display data. The vanilla inventory packet handler
    // dispatches clicked() even on a state-id mismatch, without our quote revision.
    // WaystoneScreen uses the versioned button channel for all actions.
    @Override public boolean isValidSlotIndex(int slot) { return false; }

    private void icon(int slot, Item item, Component label, ChatFormatting style, Component... lore) {
        var stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, label.copy().withStyle(style));
        if (lore.length > 0) stack.set(DataComponents.LORE, new ItemLore(List.of(lore)));
        getContainer().setItem(slot, stack);
    }

    static Component bearing(BlockPos origin, BlockPos target) {
        int dx = target.getX() - origin.getX(), dz = target.getZ() - origin.getZ();
        if (dx == 0 && dz == 0) return text(target.getY() > origin.getY() ? "up" : "down");
        return text(COMPASS[Math.floorMod(Math.round(Math.atan2(dz, dx) * 4 / Math.PI), 8)]);
    }

    // An unloaded site is unverified, not destroyed. Confirming it is the only action
    // which may load its chunk. Never erase permanent activation after a failed trip.
    private boolean unavailable(BlockPos target) {
        if (!world.isInWorldBounds(target) || !world.getWorldBorder().isWithinBounds(target)
                || !Travel.active(owner, target)) return true;
        var chunk = world.getChunkSource().getChunkNow(target.getX() >> 4, target.getZ() >> 4);
        return chunk != null && !chunk.getBlockState(target).is(Travel.WAYSTONE.get());
    }

    private void refresh() {
        var pricing = Rules.server();
        fareRules = pricing;
        revision = QUOTES.updateAndGet(n -> n == 0x3ffffff ? 1 : n + 1);
        lastLevel = owner.experienceLevel;
        getContainer().clearContent();
        if (sites.isEmpty()) icon(4, Items.MAP, text("empty"), ChatFormatting.YELLOW, text("explore",Component.keybind("key.use")));
        for (int i = 0; i < PAGE_SIZE && page * PAGE_SIZE + i < sites.size(); i++) {
            var target = sites.get(page * PAGE_SIZE + i);
            int fee = pricing.fare(Travel.distance(origin, target));
            quotedFares[i] = fee;
            int blocks = (int)Math.ceil(Travel.distance(origin, target));
            boolean missing = unavailable(target);
            boolean poor = fee > owner.experienceLevel;
            Component name = Travel.name(owner, target);
            Component title = text("site", name, bearing(origin, target));
            icon(i, missing ? Items.BARRIER : target.equals(selected) ? Items.ENDER_EYE : Items.ENDER_PEARL,
                    title, missing ? ChatFormatting.RED : poor ? ChatFormatting.GRAY : ChatFormatting.AQUA,
                    Component.literal(target.toShortString()), text("fare", blocks, fee),
                    missing ? text("unavailable") : poor ? text("insufficient", fee) : text("select"));
            var point = getContainer().getItem(i);
            point.set(DataComponents.ITEM_NAME, name);
            var coordinates = new CompoundTag();
            coordinates.putLong("position", target.asLong());
            coordinates.putInt("fare", fee);
            coordinates.putString("alias", Travel.alias(owner,target));
            coordinates.putBoolean("pin", Travel.pinned(owner,target));
            coordinates.putBoolean("chosen", target.equals(selected));
            point.set(DataComponents.CUSTOM_DATA, CustomData.of(coordinates));
        }
        if (page > 0) icon(18, Items.ARROW, text("previous"), ChatFormatting.YELLOW);
        if ((page + 1) * PAGE_SIZE < sites.size()) icon(26, Items.ARROW, text("next"), ChatFormatting.YELLOW);
        icon(20, Items.COMPASS, text("origin", Travel.name(owner, origin)), ChatFormatting.GOLD,
                Component.literal(origin.toShortString()), text("balance", owner.experienceLevel));
        var details = new CompoundTag();
        details.putLong("position", origin.asLong());
        details.putString("alias", Travel.alias(owner,origin));
        details.putBoolean("pin", Travel.pinned(owner,origin));
        details.putInt("page", page);
        details.putInt("count", sites.size());
        details.putInt("revision", revision);
        getContainer().getItem(20).set(DataComponents.CUSTOM_DATA, CustomData.of(details));
        getContainer().getItem(20).set(DataComponents.ITEM_NAME, Travel.name(owner,origin));
        if (selected != null) {
            int fee = selectedFare;
            if (phase == Phase.LOADING) icon(22, Items.CLOCK, text("loading"), ChatFormatting.YELLOW);
            else if (unavailable(selected)) icon(22, Items.BARRIER, text("unavailable"), ChatFormatting.RED);
            else if (owner.experienceLevel < fee) icon(22, Items.GRAY_DYE, text("insufficient", fee), ChatFormatting.GRAY);
            else icon(22, Items.LIME_DYE, text("confirm", Travel.name(owner, selected)), ChatFormatting.GREEN,
                    Component.literal(selected.toShortString()), text("fare", (int)Math.ceil(Travel.distance(origin, selected)), fee));
        }
        icon(24, Items.RED_DYE, text("cancel"), ChatFormatting.RED);
        super.broadcastChanges();
    }

    @Override public void broadcastChanges() {
        if (fareChanged()) { invalidateFare(); return; }
        if (phase == Phase.SELECT && owner.experienceLevel != lastLevel) refresh();
        else super.broadcastChanges();
    }

    private boolean fareChanged() {
        var current = Rules.server();
        if (Objects.equals(fareRules, current)) return false;
        if ((phase == Phase.LOADING || phase == Phase.COMMITTING) && selected != null) {
            if (selectedFare != current.fare(Travel.distance(origin, selected))) return true;
            fareRules = current;
            return false;
        }
        for (int i = 0; i < PAGE_SIZE && page * PAGE_SIZE + i < sites.size(); i++)
            if (quotedFares[i] != current.fare(Travel.distance(origin, sites.get(page * PAGE_SIZE + i)))) return true;
        fareRules = current;
        return false;
    }

    private void invalidateFare() {
        if (phase == Phase.SELECT) {
            selected = null;
            selectedFare = 0;
            refresh();
        } else if (phase == Phase.LOADING || phase == Phase.COMMITTING) fail(text("fare_changed"));
    }

    boolean edit(ServerPlayer player, Travel.Edit request) {
        if (phase != Phase.SELECT || request.revision() != revision || owner.containerMenu != this
                || !stillValid(player) || !getCarried().isEmpty() || player.isUsingItem()
                || !Travel.validName(request.name()) || request.togglePin() && !request.name().isEmpty()) return false;
        if (fareChanged()) { invalidateFare(); return false; }
        BlockPos target = origin;
        int index = page * PAGE_SIZE + request.slot();
        if (request.slot() != 20) {
            if (request.slot() < 0 || request.slot() >= PAGE_SIZE || index >= sites.size()) return false;
            target = sites.get(index);
            if (!target.equals(selected) || !Travel.active(owner,target)) return false;
        }
        Travel.edit(owner,target,request);
        if (request.togglePin() && !target.equals(origin)) {
            sites.remove(index);
            int insert = java.util.Collections.binarySearch(sites,target,Travel.order(owner,origin));
            sites.add(insert < 0 ? -insert-1 : insert,target);
        }
        // An edit always invalidates the previous travel quote, including after reordering.
        selected = null;
        selectedFare = 0;
        refresh();
        return true;
    }

    @Override public boolean clickMenuButton(Player player, int request) {
        if (request >>> 5 != revision || owner.containerMenu != this || !stillValid(player)) return false;
        if (fareChanged()) { invalidateFare(); return false; }
        int slot = request & 31;
        if (phase != Phase.SELECT && !(phase == Phase.LOADING && slot == 24)) return false;
        if (slot < PAGE_SIZE && page * PAGE_SIZE + slot >= sites.size()) return false;
        if (slot >= PAGE_SIZE && slot != 18 && slot != 22 && slot != 24 && slot != 26) return false;
        clicked(slot, 0, ClickType.PICKUP, player);
        return true;
    }

    @Override public void clicked(int slot, int button, ClickType type, Player player) {
        if (owner.containerMenu != this || !stillValid(player) || type != ClickType.PICKUP || button != 0) return;
        if (fareChanged()) { invalidateFare(); return; }
        if (slot == 24) { owner.closeContainer(); return; }
        if (phase != Phase.SELECT) return;
        if (slot >= 0 && slot < PAGE_SIZE && page * PAGE_SIZE + slot < sites.size()) {
            selected = sites.get(page * PAGE_SIZE + slot);
            selectedFare = quotedFares[slot];
        }
        else if (slot == 18 && page > 0) { page--; selected = null; selectedFare = 0; }
        else if (slot == 26 && (page + 1) * PAGE_SIZE < sites.size()) { page++; selected = null; selectedFare = 0; }
        else if (slot == 22 && selected != null) {
            if (selectedFare != Travel.cost(origin, selected)) { invalidateFare(); return; }
            phase = Phase.LOADING;
            started = world.getServer().getTickCount();
            resume(owner);
            if (phase != Phase.LOADING) return;
        }
        refresh();
    }

    @Override public void removed(Player player) {
        stop();
        super.removed(player);
    }

    private void stop() {
        phase = Phase.CLOSED;
        for (var chunk : tickets) world.getChunkSource().removeRegionTicket(ARRIVAL, chunk, 0, session);
        tickets.clear();
    }

    private void fail(Component reason) {
        stop();
        if (owner.containerMenu == this) owner.closeContainer();
        owner.displayClientMessage(reason.copy().withStyle(ChatFormatting.RED), true);
    }

    // getChunkFuture(..., true) on the server thread also waits. Use radius-zero FULL tickets
    // instead, then poll the normal cache on subsequent ticks. Never force a ticking region.
    private boolean ready(ChunkPos chunk, boolean entities) {
        // A block callback may have closed the menu during the landing search.
        // Do not acquire any new tickets after removed() released the session.
        if (phase == Phase.CLOSED || owner.containerMenu != this) return false;
        var source = world.getChunkSource();
        if (source.getChunkNow(chunk.x, chunk.z) != null && (!entities || world.areEntitiesLoaded(chunk.toLong())))
            return true;
        if (tickets.add(chunk)) {
            if (session == null) session = UUID.randomUUID();
            source.addRegionTicket(ARRIVAL, chunk, 0, session);
        }
        return false;
    }

    // Vanilla collision queries include one extra block on each side for overhanging shapes.
    private boolean collisionAreaReady(AABB box) {
        int left = (Mth.floor(box.minX - 1e-7) - 1) >> 4, right = (Mth.floor(box.maxX + 1e-7) + 1) >> 4;
        int top = (Mth.floor(box.minZ - 1e-7) - 1) >> 4, bottom = (Mth.floor(box.maxZ + 1e-7) + 1) >> 4;
        boolean loaded = true;
        for (int x = left; x <= right; x++) for (int z = top; z <= bottom; z++)
            loaded &= ready(new ChunkPos(x, z), true);
        return loaded;
    }

    private List<Arrival> arrivals() {
        var claims = ARRIVALS.computeIfAbsent(world, level -> new ArrayList<>());
        int now = world.getServer().getTickCount();
        claims.removeIf(claim -> now - claim.tick() >= 4);
        return claims;
    }

    private boolean safeToOccupy(AABB box) {
        if (box.maxY > world.getMaxBuildHeight() || box.minY < world.getMinBuildHeight()) return false;
        for (var claim : arrivals()) {
            if (!claim.player().equals(owner.getUUID()) && claim.box().intersects(box)) return false;
        }
        for (var player : world.getServer().getPlayerList().getPlayers()) {
            if (player == owner || player.serverLevel() != world || !player.isAlive() || player.isSpectator()) continue;
            if (player.getBoundingBox().intersects(box)) return false;
        }
        // noCollision ignores most living mobs, primed TNT and falling blocks.
        // Check the full standing volume again after the payment hook.
        return world.noCollision(owner, box) && !world.containsAnyLiquid(box)
                && world.getEntities(owner, box, e -> e.isAlive() && !e.isSpectator()
                    && (e instanceof LivingEntity || e instanceof PrimedTnt || e instanceof FallingBlockEntity)).isEmpty()
                && world.getBlockStates(box.deflate(1e-7)).noneMatch(state ->
                    owner.getType().isBlockDangerous(state) || state.is(Blocks.NETHER_PORTAL)
                        || state.is(Blocks.END_PORTAL) || state.is(Blocks.END_GATEWAY));
    }

    private void commit(BlockPos target, BlockPos pos, AABB chosen, int price) {
        // Collision hooks can close a menu or trigger another interaction.
        if (phase != Phase.LOADING || owner.containerMenu != this) return;
        if (fareChanged() || price != selectedFare) { invalidateFare(); return; }
        phase = Phase.COMMITTING;
        int balance = owner.experienceLevel;
        Vec3 departure = owner.position();
        var claim = new Arrival(owner.getUUID(), world.getServer().getTickCount(), chosen);
        var queue = arrivals();
        queue.add(claim);
        boolean arrived = false;
        try {
            // The same cancellable hook used by Player.giveExperienceLevels must
            // run before moving. Never accept a different price from the quote.
            var charge = NeoForge.EVENT_BUS.post(new PlayerXpEvent.LevelChange(owner, -price));
            if (phase != Phase.COMMITTING || owner.containerMenu != this) return;
            if (fareChanged()) { invalidateFare(); return; }
            if (charge.isCanceled() || charge.getLevels() != -price || owner.experienceLevel != balance) {
                fail(text("payment"));
                return;
            }
            if (!departure.equals(owner.position()) || !stillValid(owner)) { fail(text("unavailable")); return; }
            // An event may move the rider or veto dismounting. Finish that
            // callback here, before the last check of the world and the fare.
            if (owner.isPassenger()) owner.stopRiding();
            if (phase != Phase.COMMITTING || owner.containerMenu != this) return;
            if (fareChanged()) { invalidateFare(); return; }
            if (owner.isPassenger() || !stillValid(owner) || unavailable(target)
                    || !ready(new ChunkPos(target), false)) { fail(text("unavailable")); return; }
            Vec3 landing = Vec3.atBottomCenterOf(pos);
            var box = owner.getDimensions(Pose.STANDING).makeBoundingBox(landing);
            if (!Travel.localSite(owner, pos) || !Travel.clear(world, pos) || !world.getWorldBorder().isWithinBounds(box)
                    || !collisionAreaReady(box) || !safeToOccupy(box)) { fail(text("unsafe")); return; }
            if (phase != Phase.COMMITTING || owner.containerMenu != this) return;
            if (fareChanged()) { invalidateFare(); return; }
            if (owner.experienceLevel != balance) { fail(text("payment")); return; }
            if (!owner.teleportTo(world, landing.x, landing.y, landing.z, Set.of(), owner.getYRot(), owner.getXRot())
                    || owner.serverLevel() != world || !owner.position().equals(landing)) {
                fail(text("unsafe"));
                return;
            }
            // A pending trip may finish inside PlayerTickEvent.Post. The vanilla
            // connection restores its firstGood position after doTick returns.
            // Make that baseline the arrival even before the client acknowledges.
            owner.connection.resetPosition();
            owner.setDeltaMovement(Vec3.ZERO);
            owner.resetFallDistance();
            arrived = true;
            // Sync the approved debit once, preserving progress within the level.
            owner.setExperienceLevels(balance - price);
            Milestone.TRAVEL.mark(owner);
            if (owner.containerMenu == this) owner.closeContainer();
        } finally {
            if (!arrived) queue.remove(claim);
            stop();
        }
    }

    void resume(ServerPlayer player) {
        if (phase != Phase.LOADING || player != owner || owner.containerMenu != this) return;
        if (fareChanged()) { invalidateFare(); return; }
        if (!stillValid(owner)) { owner.closeContainer(); return; }
        if (world.getServer().getTickCount() - started >= MAX_WAIT) { fail(text("timeout")); return; }
        BlockPos target = selected;
        if (origin.equals(target) || unavailable(target)) { fail(text("unavailable")); return; }
        int price = Travel.cost(origin, target);
        if (price != selectedFare) { invalidateFare(); return; }
        if (owner.experienceLevel < price) { fail(text("insufficient", price)); return; }
        // unavailable() has inspected the actual stone if and only if its chunk is present.
        if (!ready(new ChunkPos(target), false)) return;

        // No search through walls, across a pit or into a sealed room one floor below.
        // Load a bordering chunk only when the next possible landing crosses its edge.
        for (Direction direction : LANDINGS) {
            BlockPos pos = target.relative(direction);
            if (!Travel.localSite(owner, pos) || !world.isInWorldBounds(pos) || !world.getWorldBorder().isWithinBounds(pos)) continue;
            if (!ready(new ChunkPos(pos), false)) return;
            if (!Travel.clear(world, pos) || pos.equals(owner.blockPosition())) continue;
            Vec3 landing = Vec3.atBottomCenterOf(pos);
            var box = owner.getDimensions(Pose.STANDING).makeBoundingBox(landing);
            if (!world.getWorldBorder().isWithinBounds(box)) continue;
            if (!collisionAreaReady(box)) return;
            if (!safeToOccupy(box)) continue;
            commit(target, pos, box, price);
            return;
        }
        fail(text("unsafe"));
    }
}
