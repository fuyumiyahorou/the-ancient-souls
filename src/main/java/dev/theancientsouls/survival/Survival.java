package dev.theancientsouls.survival;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.food.CampKitchen;
import dev.theancientsouls.food.Food;
import dev.theancientsouls.food.harvest.HarvestTable;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.myth.wild.MythDraught;
import dev.theancientsouls.traits.MaterialTraits;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Survival {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredItem<Item> CLAY = ITEMS.registerSimpleItem("clay_flask");
    private static final DeferredItem<Flask> EMPTY = ITEMS.register("flask", () -> new Flask(false, false));
    private static final DeferredItem<Flask> RAW = ITEMS.register("raw_water", () -> new Flask(true, false));
    private static final DeferredItem<Flask> CLEAN = ITEMS.register("clean_water", () -> new Flask(true, true));

    private Survival() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener(Survival::packets);
        bus.addListener(Survival::creative);
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FOOD_AND_DRINKS) {
            event.accept(CLAY.get());
            event.accept(EMPTY.get());
            event.accept(RAW.get());
            event.accept(CLEAN.get());
        }
    }

    public static float water(Player p) {
        CompoundTag v = PlayerState.vitals(p);
        return v.contains("water") ? v.getFloat("water") : 20;
    }

    public static void drink(Player p, float amount) {
        if (!p.level().isClientSide()) changeWater(PlayerState.vitals(p), amount);
    }

    // Up to 72,000 one-second deductions per full gauge. Keep the same numeric NBT
    // key for existing saves and HUD readers, but avoid a round trip through float.
    private static void changeWater(CompoundTag vitals, double amount) {
        double previous = vitals.contains("water") ? vitals.getDouble("water") : 20;
        double next = previous + amount;
        // A positive rounding residue would keep the last half-drop lit until the next tick.
        vitals.putDouble("water", next < 1e-9 ? 0 : Math.min(next, 20));
    }

    static void drain(CompoundTag vitals, int seconds, boolean sprinting, float temperature, int thirst) {
        int rate = (sprinting ? 2 : 1) + (temperature > 38 ? 1 : 0) + (thirst > 0 ? 3 : 0);
        changeWater(vitals, -(double) rate / seconds);
    }

    private static void untreated(Player p) {
        if (p.level().isClientSide()) return;
        var rules = Rules.forPlayer(p);
        drink(p, rules.waterPerDrink());
        if (p.isCreative()) return;
        CompoundTag v = PlayerState.vitals(p);
        if (p.getRandom().nextFloat() < rules.thirstPercent() / 100f) {
            v.putInt("thirst", 30);
            p.displayClientMessage(Component.translatable("survival." + MOD_ID + ".thirst"), true);
        }
        if (p.getRandom().nextFloat() < rules.infectionPercent() / 100f) {
            v.putInt("parasites", 60);
            p.displayClientMessage(Component.translatable("survival." + MOD_ID + ".parasites"), true);
        }
    }

    // Empty-hand right-click in air is sent only by the client. The request has no
    // position or amount; the authoritative check repeats the ray cast on the server.
    private record Sip() implements CustomPacketPayload {
        static final Type<Sip> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(MOD_ID, "sip"));
        @Override public Type<Sip> type() { return TYPE; }
    }

    private static void packets(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Sip.TYPE, StreamCodec.unit(new Sip()),
            (packet, context) -> {
                if (context.player() instanceof ServerPlayer p && dev.theancientsouls.core.StateSync.owner(context,p)) sip(p);
            });
    }

    public static boolean source(Player p) {
        var level = p.level();
        var view = new LoadedTerrain(level);
        var eye = p.getEyePosition();
        var end = eye.add(p.calculateViewVector(p.getXRot(), p.getYRot()).scale(p.blockInteractionRange()));
        var ray = new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, p);
        var hit = view.clip(ray);
        var pos = hit.getBlockPos();
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        var state = view.getBlockState(pos);
        var fluid = state.getFluidState();
        if (!fluid.isSource() || !fluid.is(FluidTags.WATER) || !level.mayInteract(p, pos)) return false;
        // The first hit can be the solid part of a waterlogged block. Only
        // allow the exposed fluid surface, using the same tie-break as Level.clip.
        var shape = ray.getBlockShape(state, view, pos);
        if (shape.isEmpty()) return true;
        var water = ray.getFluidShape(fluid, view, pos).clip(eye, end, pos);
        var solid = view.clipWithInteractionOverride(eye, end, pos, shape, state);
        return water != null && (solid == null
                || eye.distanceToSqr(water.getLocation()) < eye.distanceToSqr(solid.getLocation()));
    }

    private static boolean canDrink(Player p) {
        return p.isAlive() && !p.isSpectator() && !p.isSleeping();
    }

    // Leave the click to normal block/offhand use when a sip cannot replenish
    // water. Reject repeated requests before doing any terrain lookups.
    private static boolean canSip(Player p) {
        return canDrink(p) && !p.isUsingItem() && p.isShiftKeyDown() && p.getMainHandItem().isEmpty()
                && water(p) < 20 && p.level().getGameTime() >= PlayerState.vitals(p).getLong("nextSip");
    }

    @SubscribeEvent
    public static void empty(PlayerInteractEvent.RightClickEmpty event) {
        if (event.getHand() == InteractionHand.MAIN_HAND && event.getLevel().isClientSide()
                && canSip(event.getEntity()) && source(event.getEntity())) PacketDistributor.sendToServer(new Sip());
    }

    @SubscribeEvent
    public static void block(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() == InteractionHand.MAIN_HAND && canSip(event.getEntity()) && source(event.getEntity())) {
            if (!event.getLevel().isClientSide()) drinkSource(event.getEntity());
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        }
    }

    private static void sip(Player p) {
        if (canSip(p) && source(p)) drinkSource(p);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void melt(PlayerInteractEvent.RightClickBlock event) {
        if (event.getUseBlock()==TriState.FALSE || event.getUseItem()==TriState.FALSE) return;
        var p = event.getEntity();
        var stack = p.getItemInHand(event.getHand());
        boolean flask = stack.is(EMPTY.get());
        if (!flask && !stack.is(Items.SNOWBALL) && !stack.is(Items.SNOW_BLOCK)) return;
        var pos = event.getPos();
        var level = event.getLevel();
        if (!canDrink(p) || p.isCreative() || p.isUsingItem() || !p.canInteractWithBlock(pos, 0)) return;
        var view = new LoadedTerrain(level);
        var state = view.getBlockState(pos);
        if (!state.is(Blocks.CAMPFIRE) || !CampfireBlock.isLitCampfire(state)) return;
        // Intercept even on cooldown, so a second click cannot throw the remaining snowballs.
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide()));
        event.setCanceled(true);
        if (!(p instanceof ServerPlayer player) || p instanceof FakePlayer || player.connection == null
                || player.hasDisconnected() || player.isRemoved() || !level.getServer().isSameThread()
                || level.getServer().getPlayerList().getPlayer(player.getUUID()) != player
                || !level.mayInteract(p,pos) || p.containerMenu != p.inventoryMenu
                || !p.containerMenu.getCarried().isEmpty() || p.getCooldowns().isOnCooldown(stack.getItem())
                || level.getGameTime() < PlayerState.vitals(p).getLong("nextSip")) return;
        var hit = view.clip(new ClipContext(p.getEyePosition(), pos.getCenter().add(0,-.3,0),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) return;
        if (flask) {
            if (stack.getCount() != 1) return;
            var inv = p.getInventory();
            Item ingredient = inv.countItem(Items.SNOWBALL) >= 4 ? Items.SNOWBALL : Items.SNOW_BLOCK;
            int required = ingredient == Items.SNOWBALL ? 4 : 1;
            if (inv.countItem(ingredient) < required) {
                p.displayClientMessage(Component.translatable("survival." + MOD_ID + ".need_snow"), true);
                return;
            }
            for (int i = 0; required > 0 && i < inv.getContainerSize(); i++) {
                var snow = inv.getItem(i);
                if (!snow.is(ingredient)) continue;
                int used = Math.min(snow.getCount(), required);
                snow.shrink(used);
                required -= used;
            }
            p.setItemInHand(event.getHand(), CLEAN.toStack());
        } else {
            if (water(p) >= 20) return;
            int amount = Rules.forPlayer(p).waterPerDrink();
            drink(p, stack.is(Items.SNOWBALL) ? (amount + 1) / 2 : amount);
            stack.shrink(1);
        }
        Milestone.WATER.mark(p);
        PlayerState.vitals(p).putLong("nextSip", level.getGameTime() + 40);
        p.getInventory().setChanged();
        p.gameEvent(flask ? GameEvent.FLUID_PICKUP : GameEvent.DRINK);
        level.playSound(null, pos, flask ? SoundEvents.BOTTLE_FILL : SoundEvents.GENERIC_DRINK,
                SoundSource.PLAYERS, .8f, 1f);
        player.serverLevel().sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD,
                pos.getX()+.5, pos.getY()+.6, pos.getZ()+.5, 4, .12, .08, .12, .02);
    }

    private static void drinkSource(Player p) {
        PlayerState.vitals(p).putLong("nextSip", p.level().getGameTime() + 16);
        untreated(p);
        Milestone.WATER.mark(p);
        p.gameEvent(GameEvent.DRINK);
        p.level().playSound(null, p.blockPosition(), SoundEvents.GENERIC_DRINK, SoundSource.PLAYERS, 0.8f, 1f);
    }

    private static boolean bottledWater(ItemStack stack) {
        return stack.is(Items.POTION)
                && stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).is(Potions.WATER);
    }

    // Explicit servings: neither hunger points nor drink animations measure water.
    // Flasks settle in finishUsingItem, plain water bottles go through untreated().
    private static int hydration(Item item) {
        if (item == Items.POTION || item == Items.OMINOUS_BOTTLE || item instanceof MythDraught) return 2;
        if (item == Items.MILK_BUCKET || item == Items.BEETROOT_SOUP || item == Items.RABBIT_STEW
                || item == Food.STEW.get()) return 3;
        if (item == Items.MUSHROOM_STEW || item == Items.SUSPICIOUS_STEW || item == CampKitchen.SOUP.get()
                || item == Items.MELON_SLICE || item == Items.APPLE || item == Items.GOLDEN_APPLE
                || item == Items.ENCHANTED_GOLDEN_APPLE) return 2;
        if (item == Items.HONEY_BOTTLE || item == Items.SWEET_BERRIES || item == Items.GLOW_BERRIES
                || item == Items.CHORUS_FRUIT || item == Items.CARROT || item == Items.GOLDEN_CARROT
                || item == Items.BEETROOT) return 1;
        return HarvestTable.hydration(item);
    }

    // Vanilla potion bottles normally stack to one. With an increased stack
    // size PotionItem ignores a failed inventory insertion of the empty bottle.
    private record BottleUse(long tick, ItemStack hand, int bottles) {}
    private static final Map<ServerPlayer, BottleUse> BLOCKED_RETURNS = new WeakHashMap<>();

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeBottle(LivingEntityUseItemEvent.Tick event) {
        if (event.getDuration() != 1 || !(event.getEntity() instanceof ServerPlayer p)
                || p.hasInfiniteMaterials() || event.getItem().getCount() < 2 || !event.getItem().is(Items.POTION)) return;
        var inv = p.getInventory();
        if (inv.getFreeSlot() < 0 && inv.getSlotWithRemainingSpace(new ItemStack(Items.GLASS_BOTTLE)) < 0)
            BLOCKED_RETURNS.put(p, new BottleUse(p.level().getGameTime(), event.getItem(), inv.countItem(Items.GLASS_BOTTLE)));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void bottle(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        ItemStack stack = event.getItem();
        var result = event.getResultStack();
        // Finish supplies the pre-use stack, even when the last serving became a bowl,
        // bucket or bottle. A belt loan finishes in the offhand via this same event.
        if (stack.isEmpty() || (result.is(stack.getItem()) && result.getCount() >= stack.getCount())) return;
        if (stack.is(Items.POTION)) {
            var blocked = BLOCKED_RETURNS.remove(p);
            if (blocked != null && blocked.tick == p.level().getGameTime() && blocked.hand == result
                    && !p.hasInfiniteMaterials() && result.getCount() == stack.getCount() - 1
                    && p.getInventory().countItem(Items.GLASS_BOTTLE) == blocked.bottles)
                p.getInventory().placeItemBackInInventory(new ItemStack(Items.GLASS_BOTTLE));
        }
        if (!canDrink(p)) return;
        if (bottledWater(stack)) {
            untreated(p);
            return;
        }
        if (stack.is(Items.MILK_BUCKET)) {
            PlayerState.vitals(p).remove("thirst");
            PlayerState.vitals(p).remove("parasites");
        }
        int amount = hydration(stack.getItem());
        if (amount > 0) drink(p, amount);
    }

    static float environment(Player p) {
        return environment(p,ThermalExposure.sample(p));
    }

    static float environment(Player p, ThermalExposure.Sample sample) {
        return sample.air() + (p instanceof ServerPlayer server
            ? dev.theancientsouls.events.EventEncounters.heat(server) : 0);
    }

    static float thermalRing(Player p, float air) {
        if (air < 12 && Accessories.warmth(p)) return Math.min(12,air+4);
        if (air > 30 && Accessories.cooling(p)) return Math.max(30,air-4);
        return air;
    }

    public static float nextTemperature(float current, float air) {
        float target = 37 + (air < 12 ? (air - 12) * 0.35f : Math.max(0, air - 30) * 0.35f);
        return Mth.clamp(current + Mth.clamp((target - current) / 80f, -0.085f, 0.085f), 30f, 44f);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p instanceof FakePlayer || p.isSpectator()
                || p.isCreative() || !p.isAlive() || p.tickCount % 20 != 0) return;
        var rules = Rules.forPlayer(p);
        CompoundTag v = PlayerState.vitals(p);
        var outfit = MaterialTraits.outfit(p);
        float before = v.contains("temperature") ? v.getFloat("temperature") : 37;
        float temp = nextTemperature(before, thermalRing(p, outfit.adjustAir(environment(p))));
        temp = outfit.adjustBody(temp);
        if (outfit.sprint() > 0 && p.isSprinting())
            v.putFloat("stamina", Math.min(100, Combat.stamina(p) + outfit.sprint()));
        v.putFloat("temperature", temp);
        int thirst = v.getInt("thirst");
        int parasites = v.getInt("parasites");
        if (thirst > 0) v.putInt("thirst", thirst - 1);
        if (parasites > 0) v.putInt("parasites", parasites - 1);
        float previousWater = water(p);
        drain(v, rules.waterSeconds(), p.isSprinting(), temp, thirst);
        // Report the transition once, without continually replacing the player's action bar.
        if (before > 34.5f && temp <= 34.5f) Hazard.HYPOTHERMIA.alert(p);
        else if (before < 39.5f && temp >= 39.5f) Hazard.HEATSTROKE.alert(p);
        else if (previousWater > 0 && water(p) <= 0) Hazard.DEHYDRATION.alert(p);
        if (parasites > 0 && parasites % 5 == 1
                && p.getRandom().nextFloat() < rules.parasiteHitPercent() / 100f)
            Hazard.PARASITES.hurt(p);
        if (!p.isAlive() || p.tickCount % 100 != 0) return;
        if (temp <= 34.5f) Hazard.HYPOTHERMIA.hurt(p);
        else if (temp >= 39.5f) Hazard.HEATSTROKE.hurt(p);
        else if (water(p) <= 0) Hazard.DEHYDRATION.hurt(p);
    }

    private static final class Flask extends Item {
        private final boolean full;
        private final boolean safe;
        Flask(boolean full, boolean safe) {
            super(new Item.Properties().stacksTo(1));
            this.full = full;
            this.safe = safe;
        }

        @Override public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand) {
            ItemStack stack = p.getItemInHand(hand);
            if (!canDrink(p) || p.isUsingItem()) return InteractionResultHolder.pass(stack);
            if (full) return ItemUtils.startUsingInstantly(level, p, hand);
            if (!source(p)) return RainFill.start(p,hand,stack);
            level.playSound(p, p.blockPosition(), SoundEvents.BOTTLE_FILL, SoundSource.PLAYERS, 1, 1);
            level.gameEvent(p, GameEvent.FLUID_PICKUP, p.position());
            return InteractionResultHolder.sidedSuccess(ItemUtils.createFilledResult(stack, p, RAW.toStack()), level.isClientSide());
        }

        @Override public int getUseDuration(ItemStack stack, LivingEntity entity) { return full ? 32 : RainFill.TICKS; }
        @Override public UseAnim getUseAnimation(ItemStack stack) { return full ? UseAnim.DRINK : UseAnim.NONE; }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context,
                                              java.util.List<Component> lines, TooltipFlag flag) {
            if (!full) lines.add(CampSurvey.text("hint", RainFill.TICKS/20).copy()
                    .withStyle(net.minecraft.ChatFormatting.GRAY));
        }

        @Override public void onUseTick(Level level, LivingEntity user, ItemStack stack, int remaining) {
            if (!full && user instanceof ServerPlayer p) RainFill.tick(p,stack);
        }

        @Override public void onStopUsing(ItemStack stack, LivingEntity user, int remaining) {
            if (!full && user instanceof ServerPlayer p) RainFill.stop(p);
        }

        @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity user) {
            if (!(user instanceof Player p) || !stack.is(this) || !canDrink(p)) return stack;
            if (!full) return p instanceof ServerPlayer server ? RainFill.finish(server,stack,CLEAN.toStack()) : stack;
            if (safe) {
                if (!level.isClientSide()) {
                    drink(p, Rules.forPlayer(p).waterPerDrink());
                    if (stack.is(CLEAN.get())) Milestone.CLEAN.mark(p);
                }
            } else untreated(p);
            p.gameEvent(GameEvent.DRINK);
            return p.hasInfiniteMaterials() ? stack : ItemUtils.createFilledResult(stack, p, EMPTY.toStack());
        }
    }
}
