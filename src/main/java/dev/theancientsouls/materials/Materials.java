package dev.theancientsouls.materials;

import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.equipment.GearPolicy;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class Materials {
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, TheAncientSouls.MOD_ID);
    static final java.util.function.Supplier<MenuType<AssemblyMenu>> ASSEMBLY_MENU = MENUS.register("assembly_table",
            () -> new MenuType<>(AssemblyMenu::new, FeatureFlags.VANILLA_SET));
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(TheAncientSouls.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TheAncientSouls.MOD_ID);
    public static final DeferredBlock<AssemblyTableBlock> ASSEMBLY_TABLE = BLOCKS.registerBlock(
            "assembly_table", AssemblyTableBlock::new, BlockBehaviour.Properties.of().strength(1.5F).sound(SoundType.WOOD));
    public static final DeferredBlock<Block> DEEPSLATE_TIN_ORE = BLOCKS.registerSimpleBlock("deepslate_tin_ore",
            BlockBehaviour.Properties.ofFullCopy(Blocks.DEEPSLATE_IRON_ORE));
    public static final DeferredBlock<Block> DEEPSLATE_FROST_IRON_ORE = BLOCKS.registerSimpleBlock("deepslate_frost_iron_ore",
            BlockBehaviour.Properties.ofFullCopy(Blocks.DEEPSLATE_IRON_ORE).strength(5.5F, 3.0F));
    public static final DeferredBlock<Block> TIN_ORE = BLOCKS.registerSimpleBlock("tin_ore",
            BlockBehaviour.Properties.of().strength(3.0F).requiresCorrectToolForDrops());
    public static final DeferredBlock<Block> FROST_IRON_ORE = BLOCKS.registerSimpleBlock("frost_iron_ore",
            BlockBehaviour.Properties.of().strength(4.0F).requiresCorrectToolForDrops());
    public static final DeferredBlock<Block> AETHER_ORE = BLOCKS.registerSimpleBlock("aether_ore",
            BlockBehaviour.Properties.ofFullCopy(Blocks.END_STONE).strength(3.5F, 9.0F)
                    .requiresCorrectToolForDrops().sound(SoundType.AMETHYST).lightLevel(state -> 6));
    public static final DeferredItem<Item> AETHER_CRYSTAL = ITEMS.registerSimpleItem("aether_crystal");
    public static final DeferredItem<Item> SINEW = ITEMS.registerSimpleItem("sinew");
    public static final DeferredItem<Item> HARD_HORN = ITEMS.registerSimpleItem("hard_horn");
    // No block items. These are single-use natural deposits, including when mined with Silk Touch.
    public static final DeferredBlock<Block> LOOSE_STONES = BLOCKS.register("loose_stones",
            () -> new ForagePile(BlockBehaviour.Properties.of().strength(0.15F).noCollission().sound(SoundType.STONE)));
    public static final DeferredBlock<Block> DRY_BRANCHES = BLOCKS.register("dry_branches",
            () -> new ForagePile(BlockBehaviour.Properties.of().instabreak().noCollission().sound(SoundType.WOOD)));

    public static final DeferredItem<Item> STONE_BLANK = ITEMS.registerSimpleItem("stone_blank");
    public static final DeferredItem<Item> PLANT_FIBER = ITEMS.registerSimpleItem("plant_fiber");
    public static final DeferredItem<Item> REDCRAG_SCALE = ITEMS.registerSimpleItem("redcrag_scale",
            new Item.Properties().fireResistant());
    public static final DeferredItem<Item> EMBER_CORE = ITEMS.registerSimpleItem("ember_core");
    public static final DeferredItem<Item> FROST_FLUX = ITEMS.registerSimpleItem("frost_flux");
    public static final DeferredItem<Item> FROST_IRON_BLEND = ITEMS.registerSimpleItem("frost_iron_blend");
    public static final DeferredItem<Item> FLAME_GLAND = ITEMS.registerSimpleItem("flame_gland", new Item.Properties().fireResistant());
    public static final DeferredItem<Item> FROST_MARROW = ITEMS.registerSimpleItem("frost_marrow", new Item.Properties().fireResistant());
    public static final DeferredItem<Item> STORM_SAC = ITEMS.registerSimpleItem("storm_sac", new Item.Properties().fireResistant());
    public static final DeferredItem<Item> UMBRAL_MARROW = ITEMS.registerSimpleItem("umbral_marrow", new Item.Properties().fireResistant());
    public static final DeferredItem<Item> TIN_INGOT = ITEMS.registerSimpleItem("tin_ingot");
    public static final DeferredItem<Item> BRONZE_INGOT = ITEMS.registerSimpleItem("bronze_ingot");
    public static final DeferredItem<Item> STEEL_INGOT = ITEMS.registerSimpleItem("steel_ingot");
    public static final DeferredItem<Item> EMBER_STEEL_INGOT = ITEMS.registerSimpleItem("ember_steel_ingot");
    public static final DeferredItem<Item> FROST_IRON_INGOT = ITEMS.registerSimpleItem("frost_iron_ingot");
    public static final DeferredItem<Item> VIOLET_STEEL_INGOT = ITEMS.registerSimpleItem("violet_steel_ingot");
    public static final DeferredItem<Item> DARK_STEEL_INGOT = ITEMS.registerSimpleItem("dark_steel_ingot");
    public static final DeferredItem<Item> WHITE_GOLD_INGOT = ITEMS.registerSimpleItem("white_gold_ingot");
    public static final DeferredItem<Item> RED_GOLD_INGOT = ITEMS.registerSimpleItem("red_gold_ingot");
    public static final DeferredItem<Item> VIOLET_GOLD_INGOT = ITEMS.registerSimpleItem("violet_gold_ingot");
    public static final DeferredItem<Item> DARK_GOLD_INGOT = ITEMS.registerSimpleItem("dark_gold_ingot");
    public static final DeferredItem<Item> HARDWOOD = ITEMS.registerSimpleItem("hardwood");
    public static final DeferredItem<Item> EBONY = ITEMS.registerSimpleItem("ebony");

    private Materials() {}

    public static void register(IEventBus modBus) {
        ITEMS.registerSimpleBlockItem(ASSEMBLY_TABLE);
        ITEMS.registerSimpleBlockItem(TIN_ORE);
        ITEMS.registerSimpleBlockItem(DEEPSLATE_TIN_ORE);
        ITEMS.registerSimpleBlockItem(DEEPSLATE_FROST_IRON_ORE);
        ITEMS.registerSimpleBlockItem(AETHER_ORE);
        ITEMS.registerSimpleBlockItem(FROST_IRON_ORE);
        for (String name : new String[]{"raw_tin", "raw_frost_iron", "bronze_blend", "steel_blend",
                "ember_steel_blend", "violet_steel_blend", "dark_steel_blend", "white_gold_blend",
                "red_gold_blend", "violet_gold_blend", "dark_gold_blend"}) {
            ITEMS.registerSimpleItem(name);
        }
        ITEMS.registerItem("fire_drill", FireDrillItem::new);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        MENUS.register(modBus);
        SurfaceForage.register(modBus);
        modBus.addListener(Materials::creativeItems);
        NeoForge.EVENT_BUS.addListener(Materials::starterTooltip);
        NeoForge.EVENT_BUS.addListener(Materials::logHint);
        NeoForge.EVENT_BUS.addListener(Materials::logSpeed);
        NeoForge.EVENT_BUS.addListener(Materials::breakLog);
        NeoForge.EVENT_BUS.addListener(Materials::forage);
        NeoForge.EVENT_BUS.addListener(Materials::emberCore);
    }

    private static void creativeItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
            ITEMS.getEntries().forEach(item -> event.accept(item.get()));
        }
    }

    private static boolean needsAxe(Player player, BlockState state) {
        if ((!state.is(BlockTags.LOGS) && !state.is(BlockTags.BAMBOO_BLOCKS))
                || player.isCreative() || player.isSpectator()) return false;
        ItemStack held = player.getMainHandItem();
        return !held.canPerformAction(ItemAbilities.AXE_DIG) || GearPolicy.disabled(held);
    }

    private static void starterTooltip(ItemTooltipEvent event) {
        if (event.getItemStack().is(AETHER_CRYSTAL.get()) || event.getItemStack().is(AETHER_ORE.asItem())) {
            event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.aether_source").withStyle(ChatFormatting.GRAY));
            event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.aether_uses").withStyle(ChatFormatting.GRAY));
        }
        if (event.getItemStack().is(SINEW.get()) || event.getItemStack().is(HARD_HORN.get())) {
            String part = event.getItemStack().is(SINEW.get()) ? "sinew" : "hard_horn";
            event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls."+part).withStyle(ChatFormatting.GRAY));
        }
        if (event.getItemStack().is(PLANT_FIBER.get())) {
            event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.fiber_sources").withStyle(ChatFormatting.GRAY));
            event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.fiber_bed").withStyle(ChatFormatting.GRAY));
        }
        if (!event.getItemStack().is(STONE_BLANK.get())) return;
        event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.knap").withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.first_tools").withStyle(ChatFormatting.GRAY));
        event.getToolTip().add(Component.translatable("tooltip.the_ancient_souls.fallen_logs").withStyle(ChatFormatting.GRAY));
    }

    private static void logHint(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START || event.getLevel().isClientSide()) return;
        Player player = event.getEntity();
        if (player.canInteractWithBlock(event.getPos(), 1) && event.getLevel().hasChunkAt(event.getPos())
                && needsAxe(player, event.getLevel().getBlockState(event.getPos()))) {
            player.displayClientMessage(Component.translatable("message.the_ancient_souls.needs_axe"), true);
        }
    }

    private static void logSpeed(PlayerEvent.BreakSpeed event) {
        if (needsAxe(event.getEntity(), event.getState())) event.setCanceled(true);
    }

    // Also check at harvest in case the player changed tools after starting the break.
    private static void breakLog(BlockEvent.BreakEvent event) {
        if (needsAxe(event.getPlayer(), event.getState())) event.setCanceled(true);
    }

    private static void forage(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof Player player) || player.isCreative() || player.isSpectator()
                || event.isCanceled() || !event.getLevel().getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS)) return;
        BlockState state = event.getState();
        var tool = event.getTool();
        if (!tool.isEmpty()) {
            // Keep vanilla seeds intact. Harvesting a transplant must not also produce fibre.
            if ((state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS))
                    && !tool.canPerformAction(ItemAbilities.SHEARS_DIG)
                    && tool.getEnchantmentLevel(event.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SILK_TOUCH)) == 0) {
                if (dev.theancientsouls.primitive.PrimitiveCraft.cutGrass(player, tool)) {
                    var pos = event.getPos();
                    event.getDrops().add(new ItemEntity(event.getLevel(), pos.getX()+.5, pos.getY()+.5,
                            pos.getZ()+.5, new ItemStack(PLANT_FIBER.get(), 2)));
                } else if (event.getLevel().random.nextInt(4) != 0) addDrop(event, PLANT_FIBER.get());
            }
            return;
        }
        boolean stony = state.is(Blocks.GRAVEL) || state.is(Blocks.COARSE_DIRT);
        boolean soil = state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.SAND)
                || state.is(Blocks.RED_SAND);
        if (stony || soil && event.getLevel().random.nextInt(4) == 0) {
            // Finding a blank consumes the substrate. Moving or dropping gravel cannot reset it.
            Item substrate = state.is(Blocks.GRASS_BLOCK) ? Items.DIRT : state.getBlock().asItem();
            event.getDrops().removeIf(drop -> drop.getItem().is(substrate));
            addDrop(event, STONE_BLANK.get());
        } else if (state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS) || state.is(Blocks.FERN)
                || state.is(Blocks.LARGE_FERN) || state.is(Blocks.DEAD_BUSH) || state.is(BlockTags.LEAVES)) {
            addDrop(event, PLANT_FIBER.get());
            if (state.is(BlockTags.LEAVES) || state.is(Blocks.DEAD_BUSH) || event.getLevel().random.nextBoolean())
                addDrop(event, Items.STICK);
        }
    }

    private static void addDrop(BlockDropsEvent event, Item item) {
        BlockPos pos = event.getPos();
        event.getDrops().add(new ItemEntity(event.getLevel(), pos.getX() + 0.5, pos.getY() + 0.5,
                pos.getZ() + 0.5, new ItemStack(item)));
    }

    private static void emberCore(LivingDropsEvent event) {
        var mob = event.getEntity();
        if (mob.getType() != EntityType.BLAZE || event.isCanceled() || !(mob.level() instanceof ServerLevel level)
                || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT)
                || event.getDrops().stream().anyMatch(drop -> drop.getItem().is(EMBER_CORE.get()))
                || mob.getRandom().nextInt(4) != 0) return;
        var drop = new ItemEntity(level, mob.getX(), mob.getY(), mob.getZ(), EMBER_CORE.toStack());
        drop.setDefaultPickUpDelay();
        event.getDrops().add(drop);
    }
}
