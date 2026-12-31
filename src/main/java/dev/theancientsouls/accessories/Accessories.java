package dev.theancientsouls.accessories;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentEvents;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.remains.StationInputs;
import dev.theancientsouls.souls.SkillEffects;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Accessories {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MOD_ID);
    static final Supplier<MenuType<AccessoriesMenu>> MENU = MENUS.register("accessories",
            () -> new MenuType<>(AccessoriesMenu::new, FeatureFlags.VANILLA_SET));
    static final Supplier<MenuType<AccessoriesMenu>> BACKPACK = MENUS.register("backpack",
            () -> new MenuType<>((id,inv) -> new AccessoriesMenu(id,inv,true), FeatureFlags.VANILLA_SET));
    public static final DeferredItem<Item> TRAVEL_PACK = item("travel_pack", 0, 9);
    public static final DeferredItem<Item> FRAME_PACK = item("frame_pack", 0, 18);
    public static final DeferredItem<Item> POUCH_BELT = item("pouch_belt", 1, 4);
    public static final DeferredItem<Item> WIND_AMULET = item("wind_amulet", 2, 0);
    public static final DeferredItem<Item> AETHER_AMULET = item("aether_amulet", 2, 0);
    public static final DeferredItem<Item> MINER_RING = item("miner_ring", 3, 0);
    public static final DeferredItem<Item> GUARD_RING = item("guard_ring", 3, 0);
    public static final DeferredItem<Item> HEARTH_RING = item("hearth_ring", 3, 0);
    public static final DeferredItem<Item> BREEZE_RING = item("breeze_ring", 3, 0);
    public static final DeferredItem<Item> ANTIDOTE_RING = item("antidote_ring", 3, 0);
    public static final DeferredItem<Item> STRIDE_RING = item("stride_ring", 3, 0);
    private static final String ANTIDOTE_READY = "antidote_ring_ready";
    public static final int SIZE = 5;
    private static final String KEY = "accessories";
    private static final String[] SLOTS = {"back", "belt", "neck", "ring_one", "ring_two"};
    private static final ResourceLocation WEIGHT = id("pack_load"), WIND = id("wind_amulet"),
            MINING = id("miner_ring"), GUARD = id("guard_ring");

    private Accessories() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        MENUS.register(bus);
        bus.addListener(Accessories::network);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES)
                for (var item : List.of(TRAVEL_PACK, POUCH_BELT, WIND_AMULET, AETHER_AMULET,
                        MINER_RING, GUARD_RING, HEARTH_RING, BREEZE_RING, ANTIDOTE_RING, STRIDE_RING))
                    event.accept(item.get());
        });
    }

    private static ResourceLocation id(String key) { return ResourceLocation.fromNamespaceAndPath(MOD_ID, key); }
    static Component text(String key, Object... args) {
        return Component.translatable("accessories." + MOD_ID + "." + key, args);
    }

    static final Open OPEN = new Open();
    record Open() implements CustomPacketPayload {
        static final Type<Open> TYPE = new Type<>(id("open_accessories"));
        @Override public Type<Open> type() { return TYPE; }
    }

    static final OpenPack OPEN_PACK = new OpenPack();
    record OpenPack() implements CustomPacketPayload {
        static final Type<OpenPack> TYPE = new Type<>(id("open_backpack"));
        @Override public Type<OpenPack> type() { return TYPE; }
    }

    private static void network(RegisterPayloadHandlersEvent event) {
        BeltUse.network(event);
        event.registrar("1").playToServer(Open.TYPE, StreamCodec.unit(OPEN), (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p && dev.theancientsouls.core.StateSync.owner(ctx,p)) open(p);
        });
        event.registrar("1").playToServer(OpenPack.TYPE, StreamCodec.unit(OPEN_PACK), (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p && dev.theancientsouls.core.StateSync.owner(ctx,p)) openPack(p);
        });
    }

    public static void open(ServerPlayer p) { open(p, false); }
    public static void openPack(ServerPlayer p) { open(p, true); }

    private static void open(ServerPlayer p, boolean pack) {
        if (!p.isAlive() || p.isSpectator() || p.isSleeping() || p.isUsingItem()
                || p.containerMenu != p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                || !p.inventoryMenu.getCraftSlots().isEmpty()) return;
        if (!readableRoot(p) || checked(p, live(p)) == null) {
            p.displayClientMessage(text("invalid"), true);
            return;
        }
        p.openMenu(new SimpleMenuProvider((id,inventory,player) -> new AccessoriesMenu(id,inventory,pack),
                text(pack ? "pack" : "title")));
    }

    private static DeferredItem<Item> item(String key, int slot, int capacity) {
        return ITEMS.registerItem(key, p -> new Wearable(p.stacksTo(1), slot, capacity, key));
    }

    public static Item neckCharm(Item.Properties properties, String key) {
        return new Wearable(properties.stacksTo(1), 2, 0, key);
    }

    /** Reject absent and mismatched neck slots before decoding any carried packs. */
    public static boolean wearsNeck(Player player, ResourceLocation id) {
        var rack = live(player);
        return rack.getCompound(SLOTS[2]).getString("id").equals(id.toString()) && checked(player,rack)!=null;
    }

    // Server-thread only. The tag is detached so external edits in place invalidate the
    // snapshot. Decoded stacks never escape to an editable menu, cursor or caller.
    private record Rack(CompoundTag tag, List<ItemStack> gear) {}
    private static final Map<Player,Rack> RACKS = new WeakHashMap<>();

    private static CompoundTag live(Player player) {
        return PlayerState.permanent(player).getCompound(KEY);
    }

    static boolean unchanged(Player player, CompoundTag expected) {
        return readableRoot(player) && expected.equals(live(player));
    }

    private static List<ItemStack> checked(Player player, CompoundTag tag) {
        if (!(player instanceof ServerPlayer p) || !p.serverLevel().getServer().isSameThread()) return decode(player,tag);
        var cached = RACKS.get(player);
        if (cached != null && cached.tag.equals(tag)) return cached.gear;
        var gear = decode(player,tag);
        if (gear != null) RACKS.put(player,new Rack(tag.copy(),gear));
        return gear;
    }

    static NonNullList<ItemStack> workingCopy(Player player, CompoundTag tag) {
        var gear = checked(player,tag);
        if (gear == null) return null;
        var result = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        for (int i=0;i<SIZE;i++) result.set(i,gear.get(i).copy());
        return result;
    }

    // The cached rack is replaced on commit or discarded on replace. Poll its
    // identity without copying or comparing a full inventory each player tick.
    static Object rackRevision(ServerPlayer p) {
        var rack=RACKS.get(p);
        if (rack==null && readableRoot(p)) {
            checked(p,live(p));
            rack=RACKS.get(p);
        }
        return rack;
    }

    private static boolean ring(Player player, DeferredItem<Item> type) {
        if (!player.isAlive() || player.isSpectator() || player.isRemoved()
                || player.level().isClientSide() || !player.getServer().isSameThread()) return false;
        var rack = live(player);
        if (!rack.contains(SLOTS[3]) && !rack.contains(SLOTS[4])) return false;
        var gear = checked(player,rack);
        return gear != null && (gear.get(3).is(type.get()) || gear.get(4).is(type.get()));
    }

    public static boolean warmth(Player p) { return ring(p, HEARTH_RING); }
    public static boolean cooling(Player p) { return ring(p, BREEZE_RING); }
    public static boolean stride(Player p) { return ring(p, STRIDE_RING); }

    static void detox(ServerPlayer player) {
        if (!player.hasEffect(MobEffects.POISON) || !ring(player, ANTIDOTE_RING)) return;
        var data = PlayerState.permanent(player);
        long now = player.serverLevel().getServer().overworld().getGameTime();
        if (data.getLong(ANTIDOTE_READY) > now || !player.removeEffect(MobEffects.POISON)) return;
        data.putLong(ANTIDOTE_READY, now + 1200);
        player.displayClientMessage(text("detox"), true);
    }

    private static final class Wearable extends Item {
        final int slot, capacity;
        final String key;

        Wearable(Properties properties, int slot, int capacity, String key) {
            super(properties);
            this.slot = slot;
            this.capacity = capacity;
            this.key = key;
        }

        @Override public boolean canFitInsideContainerItems(ItemStack stack) { return capacity == 0; }
        @Override @Deprecated public boolean canFitInsideContainerItems() { return capacity == 0; }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            if (capacity > 0) {
                var contents = contents(stack);
                int size = Accessories.capacity(stack);
                lines.add(text("used",contents.nonEmptyStream().count(),size).copy().withStyle(ChatFormatting.AQUA));
                lines.addAll(dev.theancientsouls.materials.GearReadout.describe(stack,null,false));
                if (slot==1) lines.add(text("wheel_key", Component.keybind("key."+MOD_ID+".belt"))
                        .copy().withStyle(ChatFormatting.YELLOW));
                lines.add(text("mass",weight(stack)).copy().withStyle(ChatFormatting.GRAY));
            } else lines.add(text(key, Component.keybind("key.sneak"), Component.keybind("key.jump"))
                    .copy().withStyle(ChatFormatting.AQUA));
            lines.add(text("entry").copy().withStyle(ChatFormatting.GRAY));
        }
    }

    private static final String STORAGE = MOD_ID+":storage";
    private static CompoundTag storage(ItemStack item) {
        return item.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound(STORAGE);
    }

    public static int capacity(ItemStack item) {
        if (!(item.getItem() instanceof Wearable gear) || gear.capacity==0) return 0;
        return Math.clamp(storage(item).getInt("size"),gear.capacity,gear.slot==0?27:8);
    }

    public static ItemStack mainMaterial(ItemStack item) {
        if (capacity(item)==0) return ItemStack.EMPTY;
        var data = storage(item);
        // All three pre-template recipes used leather. Leave the original components
        // untouched until the first expansion, including inside old grave snapshots.
        if (!data.contains("material")) return new ItemStack(Items.LEATHER);
        var id = ResourceLocation.tryParse(data.getString("material"));
        if (id==null) return ItemStack.EMPTY;
        return BuiltInRegistries.ITEM.getOptional(id).map(Item::getDefaultInstance).orElse(ItemStack.EMPTY);
    }

    private static boolean usable(ItemStack ingredient) {
        return !ingredient.isEmpty() && ItemStack.isSameItemSameComponents(ingredient,ingredient.getItem().getDefaultInstance())
                && EquipmentTemplate.BACKPACK.accepts(0,ingredient);
    }

    private static ItemStack sized(ItemStack product, ItemStack material, int size) {
        var info = storage(product);
        info.putString("material",BuiltInRegistries.ITEM.getKey(material.getItem()).toString());
        info.putInt("size",size);
        CustomData.update(DataComponents.CUSTOM_DATA,product,tag -> tag.put(STORAGE,info));
        return product;
    }

    public static ItemStack assemble(boolean belt, ItemStack mainMaterial) {
        if (!usable(mainMaterial)) return ItemStack.EMPTY;
        return sized((belt?POUCH_BELT:TRAVEL_PACK).toStack(),mainMaterial,belt?4:9);
    }

    /** Preview only. The assembly table owns both inputs and charges on commit. */
    public static ItemStack upgrade(ItemStack product, ItemStack material) {
        int size=capacity(product);
        if (size==0 || size>=(role(product)==0?27:8) || !valid(product,role(product))
                || !usable(material) || !ItemStack.isSameItemSameComponents(material,mainMaterial(product)))
            return ItemStack.EMPTY;
        var result=product.is(FRAME_PACK.get())?product.transmuteCopy(TRAVEL_PACK.get(),1):product.copy();
        return sized(result,material,size+1);
    }

    static int role(ItemStack stack) {
        return stack.getItem() instanceof Wearable gear ? gear.slot : -1;
    }

    static ItemContainerContents contents(ItemStack item) {
        return item.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
    }

    // Keep the old reader so existing bags and grave snapshots can still be emptied.
    private static boolean readableCargo(ItemStack stack) {
        return !stack.isEmpty() && stack.getCount() <= stack.getMaxStackSize() && role(stack) < 0
                && stack.canFitInsideContainerItems() && !stack.is(Items.BUNDLE)
                && !stack.has(DataComponents.CONTAINER) && !stack.has(DataComponents.BUNDLE_CONTENTS)
                && !stack.has(DataComponents.BLOCK_ENTITY_DATA)
                && stack.getCapability(Capabilities.ItemHandler.ITEM) == null;
    }

    private static boolean carriesInventory(CustomData entity) {
        return entity != null && (entity.contains("Items") || entity.contains("Inventory")
                || entity.contains("HandItems") || entity.contains("ArmorItems") || entity.contains("LootTable"));
    }

    private static boolean hiddenStorage(ItemStack stack) {
        return stack.has(DataComponents.CONTAINER_LOOT) || carriesInventory(stack.get(DataComponents.ENTITY_DATA))
                || carriesInventory(stack.get(DataComponents.BUCKET_ENTITY_DATA));
    }

    // Projectiles, installed parts and food remainders must be leaves. Don't follow
    // arbitrary chains of nested item components on a server-side inventory click.
    private static boolean plainPart(ItemStack stack) {
        var shots = stack.get(DataComponents.CHARGED_PROJECTILES);
        var food = stack.get(DataComponents.FOOD);
        return (shots == null || shots.isEmpty()) && EquipmentEvents.installedParts(stack).getSlots() == 0
                && (food == null || food.usingConvertsTo().isEmpty()) && !hiddenStorage(stack) && readableCargo(stack);
    }

    private static boolean safeRemainder(ItemStack stack) {
        var food = stack.get(DataComponents.FOOD);
        if (food == null || food.usingConvertsTo().isEmpty()) return true;
        var remainder = food.usingConvertsTo().get();
        return remainder.getCount() == 1 && plainPart(remainder);
    }

    public static boolean accepts(ItemStack stack) {
        if (hiddenStorage(stack) || !safeRemainder(stack) || !readableCargo(stack)) return false;
        var parts = EquipmentEvents.installedParts(stack);
        if (parts.getSlots() > 0) {
            if (Equipment.parts(stack).isEmpty()) return false;
            for (var part : parts.nonEmptyItems()) if (part.getCount() != 1 || !plainPart(part)) return false;
        }
        var shots = stack.get(DataComponents.CHARGED_PROJECTILES);
        if (shots != null) for (var shot : shots.getItems()) if (!plainPart(shot)) return false;
        return true;
    }

    static boolean valid(ItemStack stack, int slot) {
        return valid(stack, slot, false);
    }

    private static boolean valid(ItemStack stack, int slot, boolean restoring) {
        if (slot < 0 || slot >= SIZE) return false;
        if (stack.isEmpty()) return true;
        if (role(stack) != Math.min(slot,3) || stack.getCount() != 1
                || contents(stack).getSlots() > capacity(stack)) return false;
        if (!restoring && (hiddenStorage(stack) || !safeRemainder(stack) || stack.has(DataComponents.BUNDLE_CONTENTS)
                || stack.has(DataComponents.BLOCK_ENTITY_DATA) || stack.has(DataComponents.CHARGED_PROJECTILES)
                || EquipmentEvents.installedParts(stack).getSlots() > 0)) return false;
        for (var cargo : contents(stack).nonEmptyItems()) {
            if (!(restoring ? readableCargo(cargo) : accepts(cargo))) return false;
        }
        return true;
    }

    // The equipped item itself owns its contents. Only this small rack is stored in PlayerPersisted.
    // Do not put it in PlayerState's five-tick HUD snapshot.
    public static CompoundTag saved(Player player) {
        return live(player).copy();
    }

    // getCompound alone cannot distinguish absent legacy data from a wrong-type tag.
    public static boolean readableRoot(Player player) {
        var data = PlayerState.permanent(player);
        return !data.contains(KEY) || data.contains(KEY, Tag.TAG_COMPOUND);
    }

    public static NonNullList<ItemStack> decode(Player player, CompoundTag record) {
        var result = NonNullList.withSize(SIZE, ItemStack.EMPTY);
        int read = 0;
        for (int i = 0; i < SIZE; i++) {
            if (!record.contains(SLOTS[i])) continue;
            if (!record.contains(SLOTS[i], Tag.TAG_COMPOUND)) return null;
            var tag = record.getCompound(SLOTS[i]);
            var stack = ItemStack.parse(player.registryAccess(), tag).orElse(ItemStack.EMPTY);
            if (stack.isEmpty() || !valid(stack,i,true) || !stack.save(player.registryAccess()).equals(tag)) return null;
            result.set(i,stack);
            read++;
        }
        if (read != record.size() || !result.get(3).isEmpty() && result.get(4).is(result.get(3).getItem())) return null;
        return result;
    }

    public static CompoundTag encode(Player player, List<ItemStack> slots) {
        var record = new CompoundTag();
        for (int i=0; i<SIZE; i++) if (!slots.get(i).isEmpty())
            record.put(SLOTS[i], slots.get(i).save(player.registryAccess()));
        return record;
    }

    public static void replace(Player player, CompoundTag record) {
        if (!player.level().isClientSide()) RACKS.remove(player);
        var data = PlayerState.permanent(player);
        if (record.isEmpty()) data.remove(KEY);
        else data.put(KEY, record.copy());
    }

    // Validate only changed wearables. Reuse the already checked tag and decoded
    // stack for every other slot, including a loaded pack during a belt/ring edit.
    static CompoundTag commitRack(ServerPlayer player, CompoundTag expected, List<ItemStack> gear) {
        if (!unchanged(player,expected) || gear.size()!=SIZE
                || !gear.get(3).isEmpty() && gear.get(4).is(gear.get(3).getItem())) return null;
        var old=checked(player,expected);
        if (old==null) return null;
        var next=new CompoundTag();
        var verified=NonNullList.withSize(SIZE,ItemStack.EMPTY);
        try {
            for (int i=0;i<SIZE;i++) {
                var stack=gear.get(i);
                if (stack.isEmpty()) continue;
                if (ItemStack.matches(stack,old.get(i))) {
                    next.put(SLOTS[i],expected.get(SLOTS[i]));
                    verified.set(i,old.get(i));
                    continue;
                }
                var tag=stack.save(player.registryAccess());
                var parsed=ItemStack.parse(player.registryAccess(),tag).orElse(ItemStack.EMPTY);
                // Some third-party component codecs silently drop data on save.
                if (!ItemStack.matches(stack,parsed) || !valid(parsed,i,true)
                        || !parsed.save(player.registryAccess()).equals(tag)) return null;
                next.put(SLOTS[i],tag);
                verified.set(i,parsed);
            }
        } catch (RuntimeException invalidComponent) {
            return null;
        }
        if (!unchanged(player,expected)) return null;
        replace(player,next);
        RACKS.put(player,new Rack(next,verified));
        return next;
    }

    public static ItemStack equipped(Player player, int slot) {
        var gear = checked(player,live(player));
        return gear == null || slot < 0 || slot >= SIZE ? ItemStack.EMPTY : gear.get(slot).copy();
    }

    public static int limit(Player player) {
        return SkillEffects.loadLimit(PlayerState.skill(player,"gathering"));
    }

    static boolean storageItem(ItemStack stack) {
        return stack.getItem() instanceof Wearable gear && gear.capacity>0;
    }

    private static int weight(ItemStack item) {
        if (!storageItem(item)) return 0;
        long total = 0;
        for (var cargo : contents(item).nonEmptyItems()) {
            total += cargo.getMaxStackSize() == 1 ? 3L * cargo.getCount() : Math.ceilDiv(cargo.getCount(),
                    cargo.getItem() instanceof BlockItem ? 8 : 16);
            if (total >= Short.MAX_VALUE) return Short.MAX_VALUE;
        }
        // An imported stack can override the normal one-pack limit. Each copy
        // carries all its contents. Menu data slots use signed shorts.
        return (int)Math.min(Short.MAX_VALUE, total * item.getCount());
    }

    private static int bagLoad(Container items) {
        int mass = 0;
        for (int i=0; i<items.getContainerSize(); i++) mass += weight(items.getItem(i));
        return mass;
    }

    // Only temporary inputs that return to this player on close. A menu can also mirror the
    // inventory, preview an output (e.g. a renamed pack), or expose another container's goods.
    private static int stationLoad(AbstractContainerMenu menu) {
        var station = StationInputs.of(menu);
        if (station == null) return 0;
        int mass = 0;
        for (int i = 0; i < station.size(); i++) mass += weight(station.container().getItem(i));
        return mass;
    }

    static int rawLoad(Player p, List<ItemStack> gear) {
        return Math.min(Short.MAX_VALUE, weight(gear.get(0)) + weight(gear.get(1)) + bagLoad(p.getInventory())
                + bagLoad(p.inventoryMenu.getCraftSlots()) + weight(p.containerMenu.getCarried())
                + stationLoad(p.containerMenu));
    }

    // Round up 80% of the combined weight once, even when the contents span several packs.
    static int effectiveLoad(int raw, boolean lightened) {
        return lightened ? raw - raw / 5 : raw;
    }

    /** Share the server's existing load penalty without rescanning the rider's inventory. */
    public static double loadFactor(Player player) {
        var load = player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(WEIGHT);
        return load == null ? 1 : Math.clamp(1 + load.amount(), 0, 1);
    }

    static int penalty(int mass, int limit) {
        return Math.clamp(mass - limit, 0, 30);
    }

    private static void modifier(AttributeInstance attr, ResourceLocation id, double value, AttributeModifier.Operation op) {
        if (attr == null) return;
        var old = attr.getModifier(id);
        if (value == 0) {
            if (old != null) attr.removeModifier(id);
        } else if (old == null || old.amount() != value)
            attr.addOrUpdateTransientModifier(new AttributeModifier(id, value, op));
    }

    public static void refresh(Player player) {
        if (!(player instanceof ServerPlayer p)) return;
        var rack = live(p);
        var gear = checked(p, rack);
        if (gear == null || p.isSpectator() || !p.isAlive()) gear = NonNullList.withSize(SIZE,ItemStack.EMPTY);
        apply(p,rack,gear,true);
    }

    // A committed pocket edit has a verified rack and cannot change neck or
    // ring passives. Periodic refresh still reconciles all external changes.
    static void apply(ServerPlayer p,CompoundTag rack,List<ItemStack> gear,boolean passives) {
        boolean lightened = gear.get(2).is(AETHER_AMULET.get());
        int raw = rawLoad(p,gear), cap = limit(p);
        if (p.containerMenu instanceof AccessoriesMenu menu) menu.syncLoad(raw,cap,lightened,rack);
        int penalty = p.isCreative() || p.isSpectator() || !p.isAlive() ? 0 : penalty(effectiveLoad(raw,lightened),cap);
        var speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        var multiply = AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
        modifier(speed, WEIGHT, -penalty / 100.0, multiply);
        if (!passives) return;
        modifier(speed, WIND, gear.get(2).is(WIND_AMULET.get()) ? .04 : 0, multiply);
        boolean miner = gear.get(3).is(MINER_RING.get()) || gear.get(4).is(MINER_RING.get());
        boolean guard = gear.get(3).is(GUARD_RING.get()) || gear.get(4).is(GUARD_RING.get());
        modifier(p.getAttribute(Attributes.BLOCK_BREAK_SPEED), MINING, miner ? .08 : 0, multiply);
        modifier(p.getAttribute(Attributes.KNOCKBACK_RESISTANCE), GUARD, guard ? .1 : 0,
                AttributeModifier.Operation.ADD_VALUE);
    }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) { refresh(event.getEntity()); }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) RACKS.remove(p);
    }

    @SubscribeEvent
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) { refresh(event.getEntity()); }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) { refresh(event.getEntity()); }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && p.tickCount % 20 == 0) {
            refresh(p);
            detox(p);
        }
    }
}
