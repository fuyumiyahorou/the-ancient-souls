package dev.theancientsouls.trauma;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.serialization.MapCodec;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemNameBlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** A renewable dressing and a cheap way to recover one disabled limb in the field. */
@EventBusSubscriber(modid = MOD_ID)
public final class FieldMedicine {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredBlock<YarrowCrop> CROP = BLOCKS.register("yarrow_crop",
            () -> new YarrowCrop(BlockBehaviour.Properties.ofFullCopy(Blocks.WHEAT)));
    public static final DeferredItem<ItemNameBlockItem> SEEDS = ITEMS.register("yarrow_seeds",
            () -> new ItemNameBlockItem(CROP.get(), new Item.Properties()));
    public static final DeferredItem<Item> YARROW = ITEMS.registerSimpleItem("yarrow");
    public static final DeferredItem<Item> DRESSING = ITEMS.register("herbal_dressing", () -> new Trauma.Bandage(3, true));
    public static final DeferredItem<Item> ADVANCED_BANDAGE = ITEMS.register("advanced_bandage", () -> new Trauma.Bandage(6, false));
    public static final DeferredItem<Item> EMERGENCY_BANDAGE = ITEMS.register("emergency_bandage", () -> new Trauma.Bandage(10, false));
    public static final DeferredItem<Item> SPLINT = ITEMS.register("splint", Splint::new);
    public static final DeferredItem<Item> PAIN_PATCH = ITEMS.register("pain_patch", PainPatch::new);
    static final int RELIEF = 400, COOLDOWN = 1200;
    static final int HERBAL_POINTS = 8;
    static final int FIXATION_POINTS = 3;

    private FieldMedicine() {}

    // AnvilMenu merges two identical damageable items without checking isRepairable.
    // Leave the single-input rename operation available.
    @SubscribeEvent
    public static void preventRepair(AnvilUpdateEvent event) {
        if (event.getLeft().getItem() instanceof MedicalItem && !event.getRight().isEmpty())
            event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void glean(BlockDropsEvent event) {
        var state = event.getState();
        if (!(state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN))
                || !(event.getBreaker() instanceof ServerPlayer player) || player instanceof FakePlayer
                || player.isCreative() || player.isSpectator() || !event.getTool().isEmpty()
                || !event.getLevel().getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)
                || event.getLevel().random.nextInt(16) != 0) return;
        var pos = event.getPos();
        event.getDrops().add(new ItemEntity(event.getLevel(), pos.getX() + .5, pos.getY() + .5,
                pos.getZ() + .5, SEEDS.toStack()));
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.NATURAL_BLOCKS) event.accept(SEEDS.get());
            if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) event.accept(YARROW.get());
            if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
                event.accept(PAIN_PATCH.get());
                event.accept(SPLINT.get());
                event.accept(Trauma.BANDAGE.get());
                event.accept(DRESSING.get());
                event.accept(ADVANCED_BANDAGE.get());
                event.accept(EMERGENCY_BANDAGE.get());
            }
        });
    }

    public static final class YarrowCrop extends CropBlock {
        private static final MapCodec<YarrowCrop> CODEC = simpleCodec(YarrowCrop::new);
        private YarrowCrop(BlockBehaviour.Properties properties) { super(properties); }
        @Override public MapCodec<YarrowCrop> codec() { return CODEC; }
        @Override protected ItemLike getBaseSeedId() { return SEEDS.get(); }
    }

    abstract static class MedicalItem extends Item {
        private final boolean legacyStack;

        MedicalItem(Properties properties, boolean legacyStack) {
            super(properties.setNoRepair());
            this.legacyStack = legacyStack;
        }

        @Override public int getMaxStackSize(ItemStack stack) {
            int limit = super.getMaxStackSize(stack);
            return legacyStack ? MedicalSupplies.stackLimit(stack, limit) : limit;
        }

        @Override public boolean isEnchantable(ItemStack stack) { return false; }
        @Override public boolean supportsEnchantment(ItemStack stack, Holder<Enchantment> enchantment) { return false; }
        @Override public boolean isBookEnchantable(ItemStack stack, ItemStack book) { return false; }
    }

    private static final class PainPatch extends MedicalItem {
        PainPatch() { super(new Properties().durability(3), true); }

        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            var stack = player.getItemInHand(hand);
            if (level.isClientSide()) return InteractionResultHolder.success(stack);
            if (!(player instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator() || p.isSleeping()
                    || p.isUsingItem() || p.isChangingDimension() || p.containerMenu != p.inventoryMenu
                    || !stack.is(this) || stack.isEmpty()) return InteractionResultHolder.fail(stack);
            var state = dev.theancientsouls.core.PlayerState.vitals(p);
            long now = level.getGameTime();
            long wait = state.getLong("pain_cooldown") - now;
            if (wait > 0 && wait <= COOLDOWN) {
                p.displayClientMessage(Trauma.message("patch_wait",(wait+19)/20), true);
                return InteractionResultHolder.fail(stack);
            }
            if (!Trauma.legDisabled(p) && !Trauma.armsDisabled(p)) {
                p.displayClientMessage(Trauma.message("patch_none"), true);
                return InteractionResultHolder.fail(stack);
            }
            // Absolute game ticks survive a reconnect without dirtying the HUD every tick.
            state.putLong("pain_relief", now+RELIEF);
            state.putLong("pain_cooldown", now+COOLDOWN);
            MedicalSupplies.spend(p, stack);
            p.displayClientMessage(Trauma.message("patch_applied", RELIEF/20), true);
            p.playNotifySound(net.minecraft.sounds.SoundEvents.BUNDLE_INSERT,
                    net.minecraft.sounds.SoundSource.PLAYERS,.75f,1.15f);
            return InteractionResultHolder.consume(stack);
        }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(Trauma.message("patch_use", Component.keybind("key.use"), RELIEF/20).copy().withStyle(ChatFormatting.GRAY));
            lines.add(Trauma.message("patch_limit", COOLDOWN/20).copy().withStyle(ChatFormatting.GOLD));
            MedicalSupplies.usesTooltip(stack, lines);
        }
    }

    private static final class Splint extends MedicalItem {
        Splint() { super(new Properties().durability(3), true); }

        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            var stack = player.getItemInHand(hand);
            if (player instanceof ServerPlayer server) Care.use(server, hand);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(Trauma.message("fixation", MedicalSupplies.SPLINT_BASE, MedicalSupplies.SPLINT_PERCENT)
                    .copy().withStyle(ChatFormatting.GRAY));
            lines.add(Trauma.message("splint_use", Component.keybind("key.sneak"), Component.keybind("key.use"))
                    .copy().withStyle(ChatFormatting.DARK_GRAY));
            MedicalSupplies.usesTooltip(stack, lines);
        }
    }
}
