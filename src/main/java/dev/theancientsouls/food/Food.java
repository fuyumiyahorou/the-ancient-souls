package dev.theancientsouls.food;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.food.harvest.HarvestTable;
import dev.theancientsouls.souls.SkillEffects;
import dev.theancientsouls.world.Climate;
import dev.theancientsouls.world.SeasonalSnow;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.BonemealEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID)
public final class Food {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredItem<Item> STEW = ITEMS.registerSimpleItem("hunter_stew",
        new Item.Properties().stacksTo(1).food(new FoodProperties.Builder().nutrition(10)
            .saturationModifier(0.7f).usingConvertsTo(Items.BOWL).build()));
    public static final DeferredItem<Item> CARROT = ITEMS.registerSimpleItem("baked_carrot",
        new Item.Properties().food(new FoodProperties.Builder().nutrition(5).saturationModifier(0.5f).build()));
    private static final AttachmentType<CompoundTag> HARVEST = AttachmentType
        .builder(() -> new CompoundTag()).serialize(CompoundTag.CODEC, data -> !data.isEmpty()).build();

    // Only crops actually offered a seasonal bonus this tick. No chunk references or saved data.
    private record BonusRolls(long tick, Long2ObjectOpenHashMap<BlockState> stages) {}
    private static final Map<ServerLevel, BonusRolls> GROWTH = new WeakHashMap<>();

    private Food() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener(SeasonalSnow::register);
        bus.addListener((RegisterEvent e) -> e.register(NeoForgeRegistries.Keys.ATTACHMENT_TYPES,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "crop_seasons"), () -> HARVEST));
        bus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.FOOD_AND_DRINKS) {
                e.accept(STEW.get());
                e.accept(CARROT.get());
            }
        });
    }

    public static int yieldPercent(Climate.Season season) {
        return switch (season) {
            case LONG_WINTER, WINTER -> 80;
            case DRY -> 90;
            case SPRING, SUMMER, SHORT_SUMMER, WET -> 120;
            default -> 100;
        };
    }

    public static int growthPercent(Climate.Season season) {
        return switch (season) {
            case LONG_WINTER, WINTER -> 75;
            case DRY -> 90;
            case SPRING, SUMMER, SHORT_SUMMER, WET -> 120;
            default -> 100;
        };
    }

    @SubscribeEvent
    public static void grow(CropGrowEvent.Pre e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        var crop = CropType.of(e.getState());
        if (crop == null || crop == CropType.PITCHER) return;
        var chunk = loaded(level, e.getPos());
        if (chunk == null || chunk.getBlockState(e.getPos()) != e.getState()) return;
        // Some harvesters reset age without firing placement or drop events. Even the
        // first growth attempt can reach maturity, so retire the old roll before it.
        if (crop.age != null && crop.stage(e.getState()) == crop.max - 1)
            clearImmature(chunk, e.getPos());
        if (e.getResult() != CropGrowEvent.Pre.Result.DEFAULT) return;
        var season = Climate.season(level, e.getPos());
        int slowdown = 100 - growthPercent(season) - HarvestTable.bonus(e.getState(),season);
        if (slowdown > 0 && level.random.nextInt(100) < slowdown)
            e.setResult(CropGrowEvent.Pre.Result.DO_NOT_GROW);
    }

    private static String key(BlockPos pos) {
        return Integer.toString(pos.getY() << 8 | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
    }

    static LevelChunk loaded(Level level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static void clearImmature(LevelChunk chunk, BlockPos pos) {
        var records = chunk.getExistingDataOrNull(HARVEST);
        if (records == null || records.isEmpty()) return;
        String k = key(pos);
        if (records.contains(k)) {
            records.remove(k);
            chunk.setUnsaved(true);
        }
    }

    // Roll the fractional part at maturity. Fortune and loot tables still supply the base count at harvest.
    private record Harvest(int percent, int roll) {
        int scale(int count, ServerLevel level) {
            int scaled = count * percent;
            int chance = roll < 0 ? level.random.nextInt(100) : roll;
            return Math.max(1, scaled / 100 + (chance < scaled % 100 ? 1 : 0));
        }

        static Harvest read(Tag saved, BlockState state) {
            // Pre-0.2 records have no roll. Reading them must not consume randomness while inspecting.
            if (saved instanceof IntTag rate && rate.getAsInt() > 0 && rate.getAsInt() <= 200)
                return new Harvest(rate.getAsInt(), -1);
            if (!(saved instanceof CompoundTag entry) || !entry.contains("roll", Tag.TAG_INT)
                    || !entry.getString("crop").equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()))
                return null;
            int rate = entry.getInt("percent"), roll = entry.getInt("roll");
            return rate > 0 && rate <= 200 && roll >= 0 && roll < 100 ? new Harvest(rate, roll) : null;
        }
    }

    // Commands and some no-drop removals skip BlockDropsEvent. Read only recorded positions,
    // directly from the chunk being loaded. Level lookups here could deadlock chunk promotion.
    @SubscribeEvent
    public static void reload(ChunkEvent.Load e) {
        if (!(e.getLevel() instanceof ServerLevel) || !(e.getChunk() instanceof LevelChunk chunk)) return;
        var records = chunk.getExistingDataOrNull(HARVEST);
        if (records == null) return;
        if (records.getAllKeys().removeIf(k -> {
            int packed;
            try {
                packed = Integer.parseInt(k);
            } catch (NumberFormatException invalid) {
                return true;
            }
            var pos = chunk.getPos().getBlockAt((packed >> 4) & 15, packed >> 8, packed & 15);
            var state = chunk.getBlockState(pos);
            var crop = CropType.of(state);
            return crop == null || !crop.ripe(state) || Harvest.read(records.get(k), state) == null;
        })) chunk.setUnsaved(true);
    }

    private static void remember(ServerLevel level, LevelChunk chunk, BlockPos pos, BlockState state) {
        var records = chunk.getData(HARVEST);
        var key = key(pos);
        if (Harvest.read(records.get(key), state) != null) return; // Replayed growth event.
        var entry = new CompoundTag();
        entry.putString("crop", BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        var season = Climate.season(level, pos);
        entry.putInt("percent", yieldPercent(season) + HarvestTable.bonus(state,season));
        entry.putInt("roll", level.random.nextInt(100));
        records.put(key, entry);
        chunk.setUnsaved(true);
    }

    /** Called at successful fruit set, never when a player places an intact gourd. */
    public static void fruitMatured(ServerLevel level, BlockPos pos, BlockState state) {
        var type = CropType.of(state);
        var chunk = loaded(level, pos);
        if (type != null && type.age == null && chunk != null && chunk.getBlockState(pos) == state)
            remember(level, chunk, pos, state);
    }

    /** A bush can be picked without breaking it. Preserve one berry to replant. */
    public static int pickedBerries(ServerLevel level, BlockPos pos, BlockState state, int vanillaCount) {
        return pickedBerries(level, pos, state, vanillaCount, null);
    }

    static int pickedBerries(ServerLevel level, BlockPos pos, BlockState state, int vanillaCount, Player picker) {
        if (CropType.of(state) != CropType.BERRY || !CropType.BERRY.ripe(state) || vanillaCount <= 0)
            return vanillaCount;
        Harvest harvest = take(level, pos, state);
        if (harvest == null) return vanillaCount;
        int count = vanillaCount == 1 ? 1 : 1 + harvest.scale(vanillaCount - 1, level);
        // The berry is its own seed. Only a recorded harvest can roll the perk.
        return extraSeed(level, picker) ? count + 1 : count;
    }

    private static boolean extraSeed(ServerLevel level, Player player) {
        if (player == null || player instanceof FakePlayer || player.isCreative() || player.isSpectator()
                || player.level() != level) return false;
        int chance = Math.min(50, Math.min(7, PlayerState.perk(player, "farming")) * 8);
        return chance > 0 && level.random.nextInt(100) < chance;
    }

    @SubscribeEvent
    public static void mature(CropGrowEvent.Post e) {
        BlockState state = e.getState();
        BlockPos pos = e.getPos();
        var crop = CropType.of(state);
        if (!(e.getLevel() instanceof ServerLevel level) || crop == null || crop == CropType.PITCHER || crop.age == null
                || CropType.of(e.getOriginalState()) != crop) return;
        var chunk = loaded(level, pos);
        if (chunk == null || chunk.getBlockState(pos) != state) return;
        // NeoForge 21.1 passes the updated state twice for nether wart.
        if (crop.stage(e.getOriginalState()) >= crop.stage(state)
                && !(crop == CropType.WART && e.getOriginalState() == state)) return;
        if (!crop.ripe(state)) {
            // Also cover growers which only post a successful growth event.
            clearImmature(chunk, pos);
            var season = Climate.season(level, pos);
            int bonus = growthPercent(season) + HarvestTable.bonus(state,season) - 100;
            if (bonus <= 0) return;
            // A second post can observe either the vanilla stage (miss) or our own
            // extra stage (hit). Neither gets a second roll. Genuine later growth
            // changes the stage. Use game time because the calendar can be paused.
            var rolls = GROWTH.get(level);
            if (rolls == null || rolls.tick != level.getGameTime()) {
                rolls = new BonusRolls(level.getGameTime(), new Long2ObjectOpenHashMap<>());
                GROWTH.put(level, rolls);
            }
            long key = pos.asLong();
            if (rolls.stages.put(key, state) == state) return;
            if (level.random.nextInt(100) < bonus) {
                level.setBlock(pos, crop.advance(state), Block.UPDATE_CLIENTS);
                state = chunk.getBlockState(pos);
                rolls.stages.put(key, state);
            }
        }
        if (CropType.of(state) == crop && crop.ripe(state)) remember(level, chunk, pos, state);
    }

    // Bone meal has only a pre-event. Run the normal crop operation once, including dispensers,
    // then check the actual result (beetroot can gain zero stages).
    static int bonemealBonusPercent(Player player) {
        if (player == null || player instanceof FakePlayer) return 0;
        return SkillEffects.growthChance(PlayerState.skill(player, "farming"));
    }

    private static boolean isStem(BlockState state) {
        return state.is(Blocks.MELON_STEM) || state.is(Blocks.PUMPKIN_STEM);
    }

    /** Only the root has a loot pool. Record it after vanilla has successfully grown both halves. */
    public static void pitcherGrown(ServerLevel level, BlockPos root, BlockState before) {
        var crop = CropType.PITCHER;
        if (CropType.of(before) != crop || crop.ripe(before)) return;
        var chunk = loaded(level, root);
        if (chunk == null) return;
        var lower = chunk.getBlockState(root);
        if (CropType.of(lower) != crop || crop.stage(lower) <= crop.stage(before)) return;
        clearImmature(chunk, root);
        if (!crop.ripe(lower)) return;
        var upper = chunk.getBlockState(root.above());
        if (CropType.pitcherTop(upper) && crop.ripe(upper)) remember(level, chunk, root, lower);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void fertilize(BonemealEvent e) {
        BlockState state = e.getState();
        BlockPos pos = e.getPos();
        if (CropType.pitcherTop(state)) {
            var chunk = loaded(e.getLevel(), pos);
            if (chunk == null || chunk.getBlockState(pos) != state) return;
            pos = pos.below();
            state = chunk.getBlockState(pos);
            if (CropType.of(state) != CropType.PITCHER) return;
        }
        var type = CropType.of(state);
        boolean stem = isStem(state);
        if (!(e.getLevel() instanceof ServerLevel level) || (!stem && (type == null || type.age == null))
                || !(state.getBlock() instanceof BonemealableBlock crop) || !e.isValidBonemealTarget()) return;
        var chunk = loaded(level, pos);
        if (chunk == null || chunk.getBlockState(pos) != state || e.getStack().isEmpty()) {
            e.setSuccessful(false);
            return;
        }
        if (crop.isBonemealSuccess(level, level.random, pos, state)) {
            if (!stem && !type.ripe(state)) clearImmature(chunk, pos);
            crop.performBonemeal(level, level.random, pos, state);
            BlockState grown = chunk.getBlockState(pos);
            var age = stem ? StemBlock.AGE : type.age;
            int max = stem ? StemBlock.MAX_AGE : type.max;
            if (type == CropType.PITCHER) {
                // A second vanilla attempt keeps light, free space and the upper half synchronized.
                if (CropType.of(grown) == type && type.stage(grown) > type.stage(state)
                        && crop.isValidBonemealTarget(level, pos, grown) && rollGrowthBonus(level, e.getPlayer()))
                    crop.performBonemeal(level, level.random, pos, grown);
            } else if (grown.is(state.getBlock()) && grown.getValue(age) < max && rollGrowthBonus(level, e.getPlayer())) {
                level.setBlock(pos, stem ? grown.setValue(age, grown.getValue(age) + 1) : type.advance(grown),
                        Block.UPDATE_CLIENTS);
                grown = chunk.getBlockState(pos);
                // Match StemBlock.performBonemeal: a newly mature stem gets one normal
                // fruiting attempt. Only GourdHarvest records fruit, at its own position.
                if (stem && grown.is(state.getBlock()) && grown.getValue(age) == max)
                    grown.randomTick(level, pos, level.random);
            }
            if (!stem && type != CropType.PITCHER && CropType.of(grown) == type && type.ripe(grown))
                remember(level, chunk, pos, grown);
        }
        e.getStack().shrink(1);
        e.setSuccessful(true);
    }

    private static boolean rollGrowthBonus(ServerLevel level, Player player) {
        if (player == null || player.level() != level || player.isSpectator()) return false;
        int chance = bonemealBonusPercent(player);
        return chance > 0 && level.random.nextInt(100) < chance;
    }

    private static Harvest take(ServerLevel level, BlockPos pos, BlockState state) {
        var chunk = loaded(level, pos);
        if (chunk == null) return null;
        var seasons = chunk.getExistingDataOrNull(HARVEST);
        if (seasons == null || seasons.isEmpty()) return null;
        String key = key(pos);
        Harvest saved = Harvest.read(seasons.get(key), state);
        if (saved == null) return null; // A delayed drop for a different crop cannot spend this harvest.
        seasons.remove(key);
        resetGrowth(level, pos);
        chunk.setUnsaved(true);
        return saved;
    }

    private static void resetGrowth(ServerLevel level, BlockPos pos) {
        var rolls = GROWTH.get(level);
        if (rolls != null && rolls.tick == level.getGameTime()) rolls.stages.remove(pos.asLong());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void uproot(BlockEvent.BreakEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !e.getPlayer().isCreative()) return;
        if (CropType.pitcherTop(e.getState())) take(level, e.getPos().below(), e.getState());
        else if (CropType.of(e.getState()) != null) take(level, e.getPos(), e.getState());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void plant(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        // A single dose can change a stem, grow fruit next door and attach the stem.
        // On rollback NeoForge restores all three snapshots, but not our attachment.
        if (e.isCanceled() && e instanceof BlockEvent.EntityMultiPlaceEvent multi
                && isStem(e.getBlockSnapshot().getState())) {
            for (var change : multi.getReplacedBlockSnapshots()) {
                if (!change.getState().isAir()) continue;
                var pos = change.getPos();
                var chunk = loaded(level, pos);
                if (chunk == null) continue;
                var fruit = chunk.getBlockState(pos);
                if (fruit.is(Blocks.MELON) || fruit.is(Blocks.PUMPKIN)) take(level, pos, fruit);
            }
            return;
        }
        var placed = e.getPlacedBlock();
        var crop = CropType.of(placed);
        if (crop == null) return;
        // Even an immature crop can be uprooted and replanted within the tick.
        if (!e.isCanceled() && crop.age != null && !crop.ripe(placed)) resetGrowth(level, e.getPos());
        // Clear stale entries on replant and if protection rolls back a bone meal use.
        var previous = e.getBlockSnapshot().getState();
        if (crop == CropType.TORCHFLOWER) {
            // A flower placed as decoration must never inherit a previous maturity roll.
            // Keep only a successful transition from a rooted seedling to a flower.
            boolean blooming = placed.is(Blocks.TORCHFLOWER) && previous.is(Blocks.TORCHFLOWER_CROP);
            if (e.isCanceled() ? blooming : !blooming) {
                var chunk = loaded(level, e.getPos());
                if (chunk != null) clearImmature(chunk, e.getPos());
            }
            return;
        }
        if (!e.isCanceled() && (!crop.ripe(placed) || crop.age == null)
                || e.isCanceled() && previous.is(placed.getBlock()) && !crop.ripe(previous)) take(level, e.getPos(), placed);
    }

    // Vanilla action bar only. Read on the server so changing seasons never reroll a harvest.
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void inspect(PlayerInteractEvent.RightClickBlock e) {
        var player = e.getEntity();
        if (e.getHand() != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || player.isSpectator()
                || !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()) return;
        var pos = e.getPos();
        var chunk = loaded(e.getLevel(), pos);
        if (chunk == null) return;
        BlockState state = chunk.getBlockState(pos);
        if (CropType.pitcherTop(state)) {
            pos = pos.below();
            state = chunk.getBlockState(pos);
            if (CropType.of(state) != CropType.PITCHER) return;
        }
        var crop = CropType.of(state);
        if (crop == null) return;
        if (e.getLevel() instanceof ServerLevel level) {
            var name = crop.produce.getDescription();
            String prefix = "farm." + MOD_ID + ".";
            Component message;
            if (crop.ripe(state)) {
                var records = chunk.getExistingDataOrNull(HARVEST);
                var saved = records == null ? null : Harvest.read(records.get(key(pos)), state);
                message = saved == null ? Component.translatable(prefix + "untracked", name)
                        : Component.translatable(prefix + "ripe", name, saved.percent);
            } else {
                var season = Climate.season(level, pos);
                if (season == Climate.Season.NONE) {
                    message = Component.translatable(prefix + "stage", name, state.getValue(crop.age), crop.max);
                } else {
                    var current = Component.translatable("hud." + MOD_ID + ".season." + season.name().toLowerCase(Locale.ROOT));
                    message = Component.translatable(prefix + "growing", name, state.getValue(crop.age), crop.max,
                        current, season.daysUntilChange(Climate.day(level)), yieldPercent(season) + HarvestTable.bonus(state,season));
                }
            }
            player.displayClientMessage(message, true);
        }
        e.setCancellationResult(InteractionResult.SUCCESS);
        e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOW, receiveCanceled = true)
    public static void harvest(BlockDropsEvent e) {
        var crop = CropType.of(e.getState());
        if (crop == null || !crop.ripe(e.getState())) return;
        Item food = crop.produce;
        var level = e.getLevel();
        // The saved record also gates the farming perk. Replayed events and untracked
        // pre-grown crops keep their existing drops without a second chance at seeds.
        Harvest harvest = take(level, e.getPos(), e.getState());
        if (e.isCanceled() || harvest == null || e.getDrops().isEmpty()) return;
        // Data packs can mix ordinary produce with named or component-bearing rewards.
        // Never multiply, shrink or turn those rewards into a plain overflow stack.
        ItemStack ordinary = food.getDefaultInstance();
        int total = 0;
        for (ItemEntity drop : e.getDrops()) {
            ItemStack stack = drop.getItem();
            if (ItemStack.isSameItemSameComponents(stack, ordinary)) total += stack.getCount();
        }
        if (total == 0) return;
        // Round once across all loot pools. Leave a planting item untouched for self-seeding crops.
        int reserved = food == crop.seed ? 1 : 0;
        if (total > reserved) {
            int edible = total - reserved;
            int delta = harvest.scale(edible, level) - edible;
            var drops = e.getDrops().listIterator(e.getDrops().size());
            while (drops.hasPrevious() && delta != 0) {
                ItemStack stack = drops.previous().getItem();
                if (!ItemStack.isSameItemSameComponents(stack, ordinary)) continue;
                int change = Math.clamp(delta, -stack.getCount(), Math.max(0, stack.getMaxStackSize() - stack.getCount()));
                stack.grow(change);
                if (stack.isEmpty()) drops.remove();
                delta -= change;
            }
            // A data pack may yield only full stacks. Preserve the bonus without overstacking.
            while (delta > 0) {
                int count = Math.min(delta, food.getDefaultMaxStackSize());
                var pos = e.getPos();
                e.getDrops().add(new ItemEntity(level, pos.getX()+0.5, pos.getY()+0.5, pos.getZ()+0.5,
                    new ItemStack(food, count)));
                delta -= count;
            }
        }
        // Keep ancient flower seed acquisition tied to sniffers.
        if (crop != CropType.TORCHFLOWER && crop != CropType.PITCHER
                && e.getBreaker() instanceof Player p && extraSeed(level, p)) {
            BlockPos pos = e.getPos();
            ItemStack seed = new ItemStack(crop.seed);
            e.getDrops().add(new ItemEntity(level, pos.getX()+0.5, pos.getY()+0.5, pos.getZ()+0.5, seed));
        }
    }
}
