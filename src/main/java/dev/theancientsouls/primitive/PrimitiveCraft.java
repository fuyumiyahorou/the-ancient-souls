package dev.theancientsouls.primitive;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.materials.Materials;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Optional field work. Inputs stay in the player's hand until the last server tick. */
@EventBusSubscriber(modid = MOD_ID)
public final class PrimitiveCraft {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> BARK = ITEMS.registerSimpleItem("bark_strip");
    public static final DeferredItem<Item> BARK_CORD = ITEMS.registerSimpleItem("bark_cord");
    public static final DeferredItem<Item> ROUGH_AXE = ITEMS.registerSimpleItem("rough_axe_edge");
    public static final DeferredItem<Item> ROUGH_PICK = ITEMS.registerSimpleItem("rough_pick_edge");
    public static final DeferredItem<Item> DRY_FLASK = ITEMS.registerSimpleItem("dry_flask");
    private static final String PREFIX = "primitive." + MOD_ID + ".";
    private static final Map<Player, Work> ACTIVE = new WeakHashMap<>();
    private static final Map<ServerLevel, Map<BlockPos, BlockState>> BARK_DROPS = new WeakHashMap<>();

    private PrimitiveCraft() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.INGREDIENTS)
                ITEMS.getEntries().forEach(item -> event.accept(item.get()));
        });
    }

    public enum Step {
        KNAP_AXE(1, 20, "rough_axe_edge"), KNAP_PICK(2, 30, "rough_pick_edge"),
        GRIND_AXE(1, 40, "stone_axe_head"), GRIND_PICK(1, 40, "stone_pickaxe_head"),
        DRY(1, 40, "dry_flask"), FIRE(1, 80, "flask");

        final int cost, ticks;
        final String output;

        Step(int cost, int ticks, String output) {
            this.cost = cost;
            this.ticks = ticks;
            this.output = output;
        }
    }

    private record Work(ResourceKey<Level> dimension, BlockPos pos, Direction face, Step step,
                        ItemStack held, ItemStack fiber, int started) {}

    private static boolean plainFiber(ItemStack stack) {
        return stack.is(Materials.PLANT_FIBER.get()) && stack.isComponentsPatchEmpty();
    }

    private static Item item(String name) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(MOD_ID, name)).orElseThrow();
    }

    private static Step step(ItemStack stack, Direction face) {
        if (stack.is(Materials.STONE_BLANK.get())) return face == Direction.UP ? Step.KNAP_AXE : Step.KNAP_PICK;
        if (stack.is(ROUGH_AXE.get())) return Step.GRIND_AXE;
        if (stack.is(ROUGH_PICK.get())) return Step.GRIND_PICK;
        if (stack.is(DRY_FLASK.get())) return Step.FIRE;
        if (stack.is(item("clay_flask"))) return Step.DRY;
        return null;
    }

    private static boolean stone(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.COBBLESTONE)
                || state.is(Blocks.COBBLED_DEEPSLATE) || state.is(Blocks.SANDSTONE)
                || state.is(Blocks.RED_SANDSTONE) || state.is(Blocks.SMOOTH_STONE);
    }

    private static boolean wall(Level level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        var state = level.getBlockState(pos);
        return (stone(state) || state.is(BlockTags.DIRT) || state.is(Blocks.CLAY) || state.is(Blocks.BRICKS))
                && Block.isShapeFullBlock(state.getCollisionShape(level, pos));
    }

    static boolean pit(Level level, BlockPos pos) {
        if (!wall(level, pos.below()) || !level.getBlockState(pos.above()).isAir()) return false;
        for (Direction side : Direction.Plane.HORIZONTAL)
            if (!wall(level, pos.relative(side))) return false;
        return true;
    }

    /** The same surface, kiln and stock checks drive both the reticle and server work. */
    public static Step candidate(Player player, BlockPos pos, Direction face) {
        var held = player.getMainHandItem();
        if (held.isEmpty() || !player.mayBuild() || !held.isComponentsPatchEmpty()
                || !player.level().hasChunkAt(pos)) return null;
        var step = step(held, face);
        if (step == null || held.getCount() < step.cost) return null;
        var level = player.level();
        var state = level.getBlockState(pos);
        boolean valid = switch (step) {
            case DRY -> CampfireBlock.isLitCampfire(state);
            case FIRE -> CampfireBlock.isLitCampfire(state) && pit(level, pos);
            default -> stone(state) && state.isFaceSturdy(level, pos, face);
        };
        return valid ? step : null;
    }

    private static boolean ready(Player player, Work work) {
        var level = player.level();
        var held = player.getMainHandItem();
        if (level.dimension() != work.dimension || !player.isAlive() || player.isSpectator() || !player.mayBuild()
                || !player.isShiftKeyDown() || player.isUsingItem() || player.isSleeping()
                || player.containerMenu != player.inventoryMenu || held != work.held
                || !player.canInteractWithBlock(work.pos, 0)) return false;
        if (work.fiber != ItemStack.EMPTY && (player.hasInfiniteMaterials() || player.getOffhandItem()!=work.fiber
                || !plainFiber(work.fiber))) return false;
        return candidate(player, work.pos, work.face) == work.step;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void start(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        if (event.getHand() != InteractionHand.MAIN_HAND || !player.isShiftKeyDown()) return;
        var held = player.getMainHandItem();
        if (held.isEmpty() || event.getFace() == null) return;
        var step = step(held, event.getFace());
        if (step == null) return;
        var level = player.level();
        var pos = event.getPos().immutable();
        var fiber = (step == Step.GRIND_AXE || step == Step.GRIND_PICK) && !player.hasInfiniteMaterials()
                && plainFiber(player.getOffhandItem()) ? player.getOffhandItem() : ItemStack.EMPTY;
        var work = new Work(level.dimension(), pos, event.getFace(), step, held, fiber, player.tickCount);
        if (!ready(player, work)) return;
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
        event.setCanceled(true);
        if (!level.isClientSide && ACTIVE.putIfAbsent(player, work) == null)
            progress(player, step, 0);
    }

    private static void progress(Player player, Step step, int elapsed) {
        player.displayClientMessage(Component.translatable(PREFIX + "work", item(step.output).getDescription(),
                elapsed * 100 / step.ticks, Component.keybind("key.sneak")), true);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        var player = event.getEntity();
        if (player.level().isClientSide || ACTIVE.isEmpty()) return;
        var work = ACTIVE.get(player);
        if (work == null) return;
        var step = work.step;
        int elapsed = player.tickCount - work.started;
        if (!ready(player, work) || elapsed < 0 || elapsed > step.ticks) {
            ACTIVE.remove(player);
            player.displayClientMessage(Component.translatable(PREFIX + "stopped"), true);
            return;
        }
        if (elapsed % 10 == 0) {
            progress(player, step, elapsed);
            var sound = switch (step) {
                case DRY, FIRE -> SoundEvents.CAMPFIRE_CRACKLE;
                case GRIND_AXE, GRIND_PICK -> SoundEvents.GRINDSTONE_USE;
                default -> SoundEvents.STONE_HIT;
            };
            player.level().playSound(null, work.pos, sound, SoundSource.BLOCKS, .55f, 1);
        }
        if (elapsed != step.ticks) return;
        ACTIVE.remove(player);
        var output = new ItemStack(item(step.output));
        if (work.fiber != ItemStack.EMPTY) {
            finishPair(player, work, output);
        } else if (!player.hasInfiniteMaterials() && work.held.getCount() == step.cost) {
            player.setItemInHand(InteractionHand.MAIN_HAND, output);
        } else if (player.getInventory().getFreeSlot() >= 0 || player.getInventory().getSlotWithRemainingSpace(output) >= 0) {
            if (player.getInventory().add(output)) work.held.consume(step.cost, player);
        } else {
            player.displayClientMessage(Component.translatable(PREFIX + "full"), true);
        }
    }

    // Reserve both outputs before spending either input. The two source slots are distinct,
    // and a last ingredient can be replaced in its own hand even with all 36 slots occupied.
    private static void finishPair(Player player, Work work, ItemStack head) {
        var inventory = player.getInventory();
        var patch = Equipment.FIELD_PATCH.toStack();
        int headSlot = work.held.getCount()==1 ? inventory.selected : inventory.getFreeSlot();
        int patchSlot = -1;
        if (work.fiber.getCount()>1) {
            patchSlot = inventory.getSlotWithRemainingSpace(patch);
            if (patchSlot<0) {
                for (int i=0; i<Inventory.INVENTORY_SIZE; i++) {
                    if (i!=headSlot && inventory.getItem(i).isEmpty()) {
                        patchSlot=i;
                        break;
                    }
                }
            }
        }
        if (headSlot<0 || work.fiber.getCount()>1 && patchSlot<0) {
            player.displayClientMessage(Component.translatable(PREFIX+"pair_full"),true);
            return;
        }
        if (headSlot!=inventory.selected) work.held.shrink(1);
        inventory.setItem(headSlot, head);
        if (patchSlot<0) {
            player.setItemInHand(InteractionHand.OFF_HAND, patch);
        } else {
            work.fiber.shrink(1);
            if (inventory.getItem(patchSlot).isEmpty()) inventory.setItem(patchSlot, patch);
            else inventory.getItem(patchSlot).grow(1);
        }
        inventory.setChanged();
        player.displayClientMessage(Component.translatable(PREFIX+"patched"),true);
    }

    /** Zero-hardness grass costs nothing in Item.mineBlock. Charge the actual hand, not the loot snapshot. */
    public static boolean cutGrass(Player player, ItemStack tool) {
        var held = player.getMainHandItem();
        if (!Equipment.isDagger(tool) || Equipment.broken(tool) || !ItemStack.matches(held,tool)
                || Equipment.parts(tool).isEmpty()) return false;
        held.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
        return true;
    }

    @SubscribeEvent
    public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!event.getEntity().level().isClientSide) ACTIVE.remove(event.getEntity());
    }

    // NeoForge snapshots are dispatched after useOn has replaced a real log, before the placement commits.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void strip(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof Player player)
                || player.isCreative() || player.isSpectator() || event.isCanceled()) return;
        var old = event.getBlockSnapshot().getState();
        if (!old.is(BlockTags.LOGS)) return;
        var stripped = AxeItem.getAxeStrippingState(old);
        if (stripped != null && stripped != old && event.getPlacedBlock() == stripped)
            BARK_DROPS.computeIfAbsent(level, ignored -> new HashMap<>()).put(event.getPos().immutable(), stripped);
    }

    @SubscribeEvent
    public static void commitBark(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) commitBark(level);
    }

    // A protection mod may still cancel the placement after the item has returned success.
    static void commitBark(ServerLevel level) {
        var pending = BARK_DROPS.remove(level);
        if (pending == null) return;
        pending.forEach((pos, expected) -> {
            if (level.hasChunkAt(pos) && level.getBlockState(pos) == expected)
                Block.popResource(level, pos, BARK.toStack());
        });
    }

    @SubscribeEvent
    public static void hint(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        String key = null;
        if (stack.is(Materials.STONE_BLANK.get())) key = "knap";
        else if (stack.is(ROUGH_AXE.get()) || stack.is(ROUGH_PICK.get())) key = "grind";
        else if (stack.is(BARK.get())) key = "bark";
        else if (stack.is(BARK_CORD.get())) key = "cord";
        else if (stack.is(DRY_FLASK.get())) key = "pit";
        else if (stack.is(item("clay_flask"))) key = "dry";
        if (key != null) event.getToolTip().add(Component.translatable(PREFIX + key, Component.keybind("key.sneak"), Component.keybind("key.use")).withStyle(ChatFormatting.GRAY));
        if ("grind".equals(key)) event.getToolTip().add(Component.translatable(PREFIX+"grind_patch").withStyle(ChatFormatting.GRAY));
        if (Equipment.isDagger(stack) && !Equipment.broken(stack))
            event.getToolTip().add(Component.translatable(PREFIX+"cut_grass").withStyle(ChatFormatting.GRAY));
    }
}
