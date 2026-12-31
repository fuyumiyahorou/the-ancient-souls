package dev.theancientsouls.potential;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.food.harvest.HarvestTable;
import dev.theancientsouls.trauma.Trauma;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.StatAwardEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** One ledger for both sources. No item, recipe list or random target is supplied by a network peer. */
@EventBusSubscriber(modid = MOD_ID)
public final class Potential {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> CRYSTAL = ITEMS.registerSimpleItem("potential_crystal", new Item.Properties());
    public static final DeferredItem<Item> ESSENCE = ITEMS.registerSimpleItem("life_essence");
    public static final DeferredItem<Item> HEART_FRAGMENT = ITEMS.registerSimpleItem("ancient_heart_fragment");
    public static final DeferredItem<Item> CORE = ITEMS.registerSimpleItem("ancient_life_core");
    public static final int FOODS_PER_POINT = 5;
    // Even with base HP and gear added, float spacing stays <= 1/128 HP so small
    // armor-reduced hits and tenths of a point of recovery remain representable.
    public static final int SAFE_PART = 1 << 16;
    private static final String KEY = "potential";
    private static final int PARTS = 6;
    static final int MEAL_SLOT = -2;

    private Potential() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.INGREDIENTS) {
                e.accept(CRYSTAL.get());
                e.accept(ESSENCE.get());
                e.accept(HEART_FRAGMENT.get());
                e.accept(CORE.get());
            }
        });
    }

    private static CompoundTag data(Player player) {
        var root = PlayerState.permanent(player);
        if (!root.contains(KEY, Tag.TAG_COMPOUND)) {
            var ledger = new CompoundTag();
            ledger.putIntArray("parts", new int[PARTS]);
            root.put(KEY, ledger);
        }
        return root.getCompound(KEY);
    }

    private static int[] parts(CompoundTag tag) {
        var raw = tag.getIntArray("parts");
        var copy = new int[PARTS];
        for (int i = 0; i < Math.min(raw.length, PARTS); i++) copy[i] = Math.clamp(raw[i], 0, SAFE_PART);
        return copy;
    }

    public static int permanent(Player player, int part) {
        var raw = data(player).getIntArray("parts");
        return part >= 0 && part < PARTS && part < raw.length ? Math.clamp(raw[part], 0, SAFE_PART) : 0;
    }

    public static long spent(Player player) {
        long total = 0;
        for (int n : parts(data(player))) total += n;
        return total;
    }

    public static int stage(Player player) { return Math.clamp(PlayerState.perk(player, KEY), 0, 3); }

    public static long limit(int stage) {
        return switch (stage) {
            case 1 -> 12L;
            case 2 -> 24L;
            case 3 -> Long.MAX_VALUE;
            default -> 6L;
        };
    }

    public static int foodCount(Player player) {
        var tag = data(player);
        if (player.level().isClientSide()) return Math.max(0, tag.getInt("foodCount"));
        return tag.get("foods") instanceof CompoundTag foods ? foods.size() : 0;
    }

    public static int pending(Player player) {
        return Math.clamp(data(player).getInt("pending"), 0, foodCount(player) / FOODS_PER_POINT);
    }

    /** Already eaten servings reserve quota until the player chooses a limb. */
    public static int mealPoints(Player player) {
        return Math.clamp(data(player).getInt("mealPoints"),0,PARTS*SAFE_PART);
    }

    private static long room(Player player) {
        return Math.min(limit(stage(player)),PARTS*(long)SAFE_PART)-spent(player)-mealPoints(player);
    }

    public static boolean canEatHeartPie(Player player) {
        return player.isCreative() || player.isAlive() && !player.isSpectator()
                && revision(player)<Long.MAX_VALUE-1 && room(player)>0;
    }

    public static long revision(Player player) { return data(player).getLong("revision"); }

    /** Only the current price travels to the owner. A missing client quote disables purchase. */
    public static int cost(Player player) {
        return player.level().isClientSide() ? data(player).getInt("cost") : PotentialRules.current().price(spent(player));
    }

    public static CompoundTag snapshot(Player player) {
        var display = new CompoundTag();
        display.putIntArray("parts", parts(data(player)));
        display.putInt("pending", pending(player));
        display.putInt("mealPoints",mealPoints(player));
        display.putLong("revision", revision(player));
        display.putInt("foodCount", foodCount(player));
        display.putInt("cost",cost(player));
        return display;
    }

    public static int slot(Player player) {
        return mealPoints(player)>0 ? MEAL_SLOT : slot(player, CRYSTAL.get(), cost(player));
    }

    static int slot(Player player, Item material, int price) {
        if (price < 1 || price > 64) return -1;
        var inv = player.getInventory();
        if (payable(player.getMainHandItem(),material,price)) return inv.selected;
        if (payable(player.getOffhandItem(),material,price)) return Inventory.SLOT_OFFHAND;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) if (payable(inv.getItem(i),material,price)) return i;
        return -1;
    }

    private static boolean payable(net.minecraft.world.item.ItemStack stack, Item material, int price) {
        return stack.is(material) && stack.getCount() >= price && stack.getCount() <= stack.getMaxStackSize();
    }

    private static boolean canConfirm(Player player) {
        return player.isAlive() && !player.isSpectator()
                && !player.isSleeping() && !player.isUsingItem() && !player.getCooldowns().isOnCooldown(CRYSTAL.get())
                && player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty()
                && Trauma.hp(player, 0) > 0 && Trauma.hp(player, 1) > 0
                && revision(player) != Long.MAX_VALUE;
    }

    static boolean canSpend(Player player, int points) {
        return canConfirm(player) && points>0 && points<=room(player);
    }

    /** Local eligibility for the status panel. The server separately checks the exact stack and session. */
    public static boolean canAllocate(Player player, int part) {
        return part >= 0 && part < PARTS && permanent(player, part)<SAFE_PART && canConfirm(player)
                && (mealPoints(player)>0 ? spent(player)<limit(stage(player)) : room(player)>0 && slot(player)>=0);
    }

    static void allocate(ServerPlayer player, int part) {
        int meals=mealPoints(player);
        if (meals>0) data(player).putInt("mealPoints",meals-1);
        allocatePlan(player, AdvancedAllocation.step(0, part, 1));
    }

    static void allocatePlan(ServerPlayer player, int plan) {
        var tag = data(player);
        var values = parts(tag);
        var previous = values.clone();
        for (int part = 0; part < PARTS; part++) values[part] += AdvancedAllocation.at(plan, part);
        commit(player, tag, previous, values);
    }

    private static void commit(ServerPlayer player, CompoundTag tag, int[] previous, int[] values) {
        tag.putIntArray("parts", values);
        tag.putLong("revision", tag.getLong("revision") + 1);
        Trauma.grow(player, previous);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) redeem(player);
    }

    /** Called on perk change, login and every fifth new meal. Full stages bank the entire reward. */
    public static void redeem(ServerPlayer player) {
        int bank = pending(player);
        if (bank == 0 || !player.isAlive() || revision(player) == Long.MAX_VALUE) return;
        long room = room(player);
        if (room <= 0) return;
        Trauma.reconcile(player);
        var tag = data(player);
        var values = parts(tag);
        var previous = values.clone();
        int[] targets = new int[PARTS];
        int count = 0;
        for (int i = 0; i < PARTS; i++) if (values[i] < SAFE_PART) targets[count++] = i;
        int granted = 0;
        while (granted < bank && granted < room && count > 0) {
            int index = player.getRandom().nextInt(count);
            if (++values[targets[index]] == SAFE_PART) targets[index] = targets[--count];
            granted++;
        }
        if (granted == 0) return;
        tag.putInt("pending", bank - granted);
        commit(player, tag, previous, values);
    }

    @SubscribeEvent
    public static void start(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getItem().is(HarvestTable.HEART_PIE.get())
                && !canEatHeartPie(player)) {
            event.setCanceled(true);
            player.displayClientMessage(Component.translatable("hud."+MOD_ID+".growth.capped"),true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void eat(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var stack = event.getItem();
        if (stack.isEmpty()) return;
        var food = stack.get(DataComponents.FOOD);
        var original = stack.getItem().components().get(DataComponents.FOOD);
        if (food == null || food.nutrition() <= 0 || original == null || original.nutrition() <= 0) return;
        // Finish carries a pre-use copy. A bowl or glass bottle may replace the final serving.
        var result = event.getResultStack();
        if (result.is(stack.getItem()) && result.getCount() >= stack.getCount()) return;
        taste(player, stack.getItem());
    }

    // Placed cakes (including candle cakes) consume a slice without finishing an ItemStack.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void cake(StatAwardEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getValue() > 0
                && event.getStat() == Stats.CUSTOM.get(Stats.EAT_CAKE_SLICE)) taste(player, Items.CAKE);
    }

    private static void taste(ServerPlayer player, Item item) {
        if (!player.isAlive() || player.isSpectator() || player.isCreative()) return;
        var tag = data(player);
        long revision = tag.getLong("revision");
        if (revision == Long.MAX_VALUE) return;
        var foods = tag.getCompound("foods");
        String key = BuiltInRegistries.ITEM.getKey(item).toString();
        // Reserve the manual point before testing a diversity milestone. The latter can always wait.
        if (item==HarvestTable.HEART_PIE.get() && canEatHeartPie(player)) {
            int points=mealPoints(player)+1;
            tag.putInt("mealPoints",points);
            tag.putLong("revision",revision+1);
            player.sendSystemMessage(Component.translatable("potential."+MOD_ID+".meal",points));
        }
        if (foods.contains(key)) return;
        int bank = pending(player);
        foods.putBoolean(key, true);
        tag.put("foods", foods);
        Component message;
        if (foods.size() % FOODS_PER_POINT == 0) {
            var before = parts(tag);
            tag.putInt("pending", bank + 1);
            redeem(player);
            message = Component.translatable("potential." + MOD_ID + ".banked", foods.size(), pending(player));
            for (int i = 0; i < PARTS; i++) if (permanent(player, i) > before[i]) {
                message = Component.translatable("potential." + MOD_ID + ".gained", foods.size(),
                        Component.translatable("hud." + MOD_ID + ".part." + i));
                break;
            }
        } else {
            message = Component.translatable("potential." + MOD_ID + ".tasted",
                    item.getDescription(), foods.size(), FOODS_PER_POINT - foods.size() % FOODS_PER_POINT);
        }
        if (tag.getLong("revision") == revision) tag.putLong("revision", revision + 1);
        player.displayClientMessage(message, true);
    }
}
