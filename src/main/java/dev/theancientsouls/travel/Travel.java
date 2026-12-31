package dev.theancientsouls.travel;

import dev.theancientsouls.abyss.AbyssSite;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.cartography.MapMarkers;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.guide.Milestone;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.RegisterEvent;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Travel {
    private Travel() {}

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    public static final DeferredBlock<Block> WAYSTONE = BLOCKS.registerSimpleBlock("waystone",
        BlockBehaviour.Properties.of().sound(SoundType.LODESTONE).strength(15, 1200)
            .pushReaction(PushReaction.BLOCK).noLootTable().lightLevel(s -> 12));
    private static final String SITES = "waystones";
    private static final String BIOMES = "waystone_biomes";
    private static final String PLACES = "waystone_places";
    private static final String NAMES = "waystone_names", PINS = "waystone_pins";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<BlockItem> BASE_WAYSTONE = ITEMS.registerItem("base_waystone",
            properties -> new BlockItem(WAYSTONE.get(), properties.stacksTo(1)) {
                @Override public String getDescriptionId() { return getOrCreateDescriptionId(); }
                @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context,
                                                     List<Component> lines, TooltipFlag flag) {
                    lines.add(text("base_hint", Component.keybind("key.use")));
                }
            });
    private record Start(ChunkPos chunk, int y) {}
    private static final Map<ServerLevel, Queue<Start>> PENDING = new WeakHashMap<>();

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(BASE_WAYSTONE.get());
        });
        bus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToServer(
                Edit.TYPE, Edit.CODEC, (msg, ctx) -> {
                    if (ctx.player() instanceof ServerPlayer p && dev.theancientsouls.core.StateSync.owner(ctx,p)) msg.handle(p);
                }));
    }

    // No position, dimension or owner supplied by the client. The quote names one visible row.
    public record Edit(int menu, int revision, int slot, boolean togglePin, String name) implements CustomPacketPayload {
        static final Type<Edit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "waystone_edit"));
        static final StreamCodec<io.netty.buffer.ByteBuf, Edit> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Edit::menu, ByteBufCodecs.VAR_INT, Edit::revision,
                ByteBufCodecs.VAR_INT, Edit::slot, ByteBufCodecs.BOOL, Edit::togglePin,
                ByteBufCodecs.stringUtf8(16), Edit::name, Edit::new);
        @Override public Type<Edit> type() { return TYPE; }
        boolean handle(ServerPlayer p) {
            var server = p.serverLevel().getServer();
            return server.isSameThread() && p.connection != null && p.connection.player == p
                    && p.connection.isAcceptingMessages() && !p.isChangingDimension() && !p.isRemoved()
                    && server.getPlayerList().getPlayer(p.getUUID()) == p
                    && p.containerMenu instanceof WaystoneMenu open && open.containerId == menu && open.edit(p,this);
        }
    }

    @SubscribeEvent
    public static void resumeTrip(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && player.containerMenu instanceof WaystoneMenu menu)
            menu.resume(player);
    }

    @SubscribeEvent
    public static void menus(RegisterEvent event) {
        event.register(Registries.MENU, ResourceLocation.fromNamespaceAndPath(MOD_ID, "waystone"), () -> WaystoneMenu.TYPE);
    }

    @SubscribeEvent
    public static void cartography(VillagerTradesEvent event) {
        if (event.getType() == VillagerProfession.CARTOGRAPHER) {
            event.getTrades().get(3).add(new VillagerTrades.TreasureMapForEmeralds(12,
                TagKey.create(Registries.STRUCTURE, ResourceLocation.fromNamespaceAndPath(MOD_ID, "on_igloo_maps")),
                "filled_map.the_ancient_souls.igloo", MapDecorationTypes.RED_X, 8, 10));
        }
    }

    // Observe only newly generated structure starts. Do not load neighbors or place blocks in the load callback.
    @SubscribeEvent
    public static void discovered(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel world) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        if (!event.isNewChunk()) {
            VillageWaystones.enqueue(world, chunk);
            return;
        }
        var registry = world.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (var entry : chunk.getAllStarts().entrySet()) {
            var id = registry.getKey(entry.getKey());
            var start = entry.getValue();
            if (id == null || !start.isValid() || !id.getNamespace().equals("minecraft")
                    || !(id.getPath().startsWith("village_") || WaystoneSite.VANILLA.contains(id.getPath()))) continue;
            var center = start.getPieces().getFirst().getBoundingBox().getCenter();
            if (id.getPath().startsWith("village_")) {
                if (!chunk.getPos().equals(start.getChunkPos())) continue;
                VillageWaystones.discover(chunk, event.isNewChunk(), center);
                VillageWaystones.enqueue(world, chunk);
            } else {
                PENDING.computeIfAbsent(world, key -> new ArrayDeque<>()).add(new Start(chunk.getPos(), center.getY()));
            }
            break;
        }
    }

    @SubscribeEvent
    public static void populate(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        VillageWaystones.drain(level);
        Queue<Start> pending = PENDING.get(level);
        if (pending == null) return;
        for (int n = 0; n < 4 && !pending.isEmpty(); n++) {
            Start start = pending.remove();
            if (level.getChunkSource().getChunkNow(start.chunk.x, start.chunk.z) == null) continue;
            place(level, start);
        }
    }

    private static void place(ServerLevel level, Start site) {
        // Stay inside the start chunk and keep a clear landing next to the stone.
        for (int i = 0; i < 64; i++) {
            int x = site.chunk.getMinBlockX() + 2 + (i * 23 + 1) % 12;
            int z = site.chunk.getMinBlockZ() + 2 + ((i * 23 + 1) / 12) % 12;
            int top = level.dimension() == Level.OVERWORLD && site.y > 0
                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) : site.y + 6;
            for (int dy = 0; dy < 15; dy++) {
                BlockPos pos = new BlockPos(x, top - dy, z);
                if (clear(level, pos) && clear(level, pos.east()) && level.getBlockState(pos.below()).getBlock() != Blocks.SNOW) {
                    level.setBlockAndUpdate(pos, WAYSTONE.get().defaultBlockState());
                    return;
                }
            }
        }
    }

    public static boolean clear(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos) || !level.isInWorldBounds(pos.above()) ||
                !level.getWorldBorder().isWithinBounds(pos)
                || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return false;
        if (!level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())) return false;
        var floor = pos.below();
        var ground = level.getBlockState(floor);
        if (!ground.isFaceSturdy(level, floor, Direction.UP) || !ground.getFluidState().isEmpty()
                || ground.is(Blocks.MAGMA_BLOCK) || ground.is(Blocks.CAMPFIRE)
                || ground.is(Blocks.SOUL_CAMPFIRE) || ground.is(Blocks.CACTUS)
                || ground.is(Blocks.POWDER_SNOW)) return false;
        // A FULL destination chunk need not be ticking. Sand can still look
        // solid for a few ticks after the support below an entire column goes.
        while (ground.getBlock() instanceof FallingBlock) {
            floor = floor.below();
            if (level.isOutsideBuildHeight(floor)) return false;
            ground = level.getBlockState(floor);
            if (FallingBlock.isFree(ground)) return false;
        }
        return !ground.is(Blocks.TNT) && !ground.is(Blocks.FROSTED_ICE);
    }

    private static CompoundTag network(ServerPlayer player, String key) {
        CompoundTag owner = PlayerState.permanent(player);
        if (!owner.contains(key, Tag.TAG_COMPOUND)) owner.put(key, new CompoundTag());
        CompoundTag all = owner.getCompound(key);
        String dimension = player.level().dimension().location().toString();
        if (!all.contains(dimension, Tag.TAG_COMPOUND)) all.put(dimension, new CompoundTag());
        return all.getCompound(dimension);
    }

    static boolean localSite(ServerPlayer player, BlockPos pos) {
        if (player.level().dimension() != AbyssGates.ABYSS) return true;
        return AbyssSite.same(player.blockPosition(), pos)
                && AbyssGates.homeCenter(player).filter(home -> AbyssSite.same(home, pos)).isPresent()
                && AbyssGates.reachable(player.serverLevel(), player.blockPosition())
                && AbyssGates.reachable(player.serverLevel(), pos);
    }

    static boolean active(ServerPlayer player, BlockPos stone) {
        if (!localSite(player, stone)) return false;
        var sites = network(player, SITES);
        String key = Long.toString(stone.asLong());
        return sites.contains(key, Tag.TAG_LONG) && sites.getLong(key) == stone.asLong();
    }

    static MutableComponent text(String key, Object... args) {
        return Component.translatable("waystone." + MOD_ID + "." + key, args);
    }

    // Keep the original long-valued activation records compatible with old saves. Store
    // biome IDs separately, so reading a name never requires loading a distant chunk.
    static Component name(ServerPlayer player, BlockPos pos) {
        var custom = alias(player,pos);
        if (!custom.isEmpty()) return Component.literal(custom);
        var id = ResourceLocation.tryParse(network(player, BIOMES).getString(Long.toString(pos.asLong())));
        if (id == null) return WAYSTONE.get().getName();
        var biome = Component.translatableWithFallback(id.toLanguageKey("biome"), id.getPath().replace('_', ' '));
        var place = network(player, PLACES).getString(Long.toString(pos.asLong()));
        return WaystoneSite.known(place) ? text("named", text("place." + place), biome) : biome;
    }

    public static boolean validName(String value) {
        return value != null && value.length() <= 16 && value.codePoints().noneMatch(c ->
                c == 0xA7 || Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                        || Character.getType(c) == Character.SURROGATE || Character.getType(c) == Character.LINE_SEPARATOR
                        || Character.getType(c) == Character.PARAGRAPH_SEPARATOR);
    }

    static String alias(ServerPlayer player, BlockPos pos) {
        String value = network(player, NAMES).getString(Long.toString(pos.asLong()));
        return validName(value) ? value.strip() : "";
    }

    static boolean pinned(ServerPlayer player, BlockPos pos) {
        return network(player, PINS).getBoolean(Long.toString(pos.asLong()));
    }

    /** Map the caller's activation history only. The network writer would create absent legacy tags.
     * Never probe an unloaded destination, rediscover a structure or send the biome/place cache. */
    public static void appendMapMarkers(ServerPlayer player, List<MapMarkers.Mark> marks) {
        var owner = player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG)
                .getCompound(MOD_ID);
        var level = player.serverLevel();
        String dimension = level.dimension().location().toString();
        var sites = owner.getCompound(SITES).getCompound(dimension);
        var names = owner.getCompound(NAMES).getCompound(dimension);
        var pins = owner.getCompound(PINS).getCompound(dimension);
        int inspected = 0;
        for (String key : sites.getAllKeys()) {
            if (marks.size() >= MapMarkers.MAX_MARKS || inspected++ >= MapMarkers.MAX_SCANNED_PER_SOURCE) break;
            if (!sites.contains(key, Tag.TAG_LONG) || !key.equals(Long.toString(sites.getLong(key)))) continue;
            var pos = BlockPos.of(sites.getLong(key));
            if (!level.isInWorldBounds(pos) || !localSite(player, pos)) continue;
            var alias = names.getString(key);
            marks.add(new MapMarkers.Mark(pos.getX(),pos.getY(),pos.getZ(),0,
                    validName(alias) ? alias.strip() : "",pins.getBoolean(key)));
        }
    }

    static void edit(ServerPlayer player, BlockPos pos, Edit request) {
        String key = Long.toString(pos.asLong());
        if (request.togglePin()) {
            var pins = network(player, PINS);
            if (pins.getBoolean(key)) pins.remove(key);
            else pins.putBoolean(key,true);
        } else {
            var names = network(player, NAMES);
            String value = request.name().strip();
            if (value.isEmpty()) names.remove(key);
            else names.putString(key,value);
        }
    }

    static Comparator<BlockPos> order(ServerPlayer player, BlockPos origin) {
        var pins = network(player, PINS);
        return Comparator.comparing((BlockPos pos) -> !pins.getBoolean(Long.toString(pos.asLong())))
                .thenComparingDouble(pos -> distance(origin, pos)).thenComparingLong(BlockPos::asLong);
    }

    static boolean accessible(ServerPlayer player, BlockPos pos, Vec3 hit) {
        var level = player.serverLevel();
        if (!player.isAlive() || player.hasDisconnected() || player.isSleeping() || player.isSpectator()
                || !player.canInteractWithBlock(pos, 0) || !localSite(player, pos)
                || !level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null
                || !level.getBlockState(pos).is(WAYSTONE.get())) return false;
        // Use the actual clicked face so that a partly visible stone still works.
        var ray = level.clip(new ClipContext(player.getEyePosition(), hit.lerp(pos.getCenter(), 0.001),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return ray.getType() == HitResult.Type.BLOCK && ray.getBlockPos().equals(pos);
    }

    @SubscribeEvent
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND ||
                !event.getLevel().getBlockState(event.getPos()).is(WAYSTONE.get())) return;
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        event.setCanceled(true);
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var origin = event.getPos().immutable();
        var hit = event.getHitVec().getLocation();
        if (!new AABB(origin).inflate(0.001).contains(hit) || !accessible(player, origin, hit)) return;
        CompoundTag network = network(player, SITES);
        String id = Long.toString(origin.asLong());
        player.serverLevel().getBiome(origin).unwrapKey().ifPresent(biome ->
                network(player, BIOMES).putString(id, biome.location().toString()));
        // Old activations acquire their names on a visit. Keep a discovered name even if the cache is later mined.
        var places = network(player, PLACES);
        if (!WaystoneSite.known(places.getString(id))) {
            String type = WaystoneSite.identify(player.serverLevel(), origin);
            if (!type.isEmpty()) places.putString(id, type);
        }
        if (!active(player, origin)) {
            network.putLong(id, origin.asLong());
            player.sendSystemMessage(text("activated", name(player, origin), origin.toShortString()));
        }
        Milestone.WAYSTONE.mark(player);
        var destinations = network.getAllKeys().stream()
                .filter(key -> network.contains(key, Tag.TAG_LONG) && key.equals(Long.toString(network.getLong(key))))
                .map(key -> BlockPos.of(network.getLong(key))).filter(pos -> !pos.equals(origin) && localSite(player, pos))
                .sorted(order(player, origin))
                .toList();
        player.openMenu(new SimpleMenuProvider((menuId, inventory, user) -> new WaystoneMenu(menuId, player, origin, hit, destinations),
                text("title", name(player, origin))));
    }

    static double distance(BlockPos a, BlockPos b) {
        return Math.hypot((double)a.getX() - b.getX(), (double)a.getZ() - b.getZ());
    }

    public static int cost(BlockPos a, BlockPos b) {
        return Rules.server().fare(distance(a, b));
    }
}
