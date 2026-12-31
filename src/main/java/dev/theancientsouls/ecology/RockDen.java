package dev.theancientsouls.ecology;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A naturally generated den. One scheduled block tick, no ticking block entity or global den list. */
public final class RockDen extends Block {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, MOD_ID);
    private static final MapCodec<RockDen> CODEC = simpleCodec(RockDen::new);
    public static final DeferredBlock<RockDen> BLOCK = BLOCKS.registerBlock("rock_den", RockDen::new,
            BlockBehaviour.Properties.of().strength(3.5F, 6F).sound(SoundType.DEEPSLATE)
                    .requiresCorrectToolForDrops().pushReaction(PushReaction.BLOCK));
    static final int TERRITORY = 16;
    static final int RECOVERY = 24000;

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        FEATURES.register("rock_den", DenFeature::new);
        FEATURES.register(bus);
    }

    private RockDen(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.OCCUPIED, false));
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.OCCUPIED);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        int delay = check(level, pos, random);
        if (delay > 0 && level.getBlockState(pos).is(this)) level.scheduleTick(pos, this, delay);
    }

    // Vanilla saves the remaining scheduled delay with the chunk. No wall clock or daylight dependence.
    static int check(ServerLevel level, BlockPos pos, RandomSource random) {
        BlockState state = level.getBlockState(pos);
        if (!state.is(BLOCK.get()) || level.dimension() != Level.OVERWORLD) return 0;
        if (state.getValue(BlockStateProperties.OCCUPIED)) {
            // A wild beast in the same territory also postpones repopulation.
            if (!RockBeast.alone(level, pos)) return 400 + random.nextInt(200);
            level.setBlock(pos, state.setValue(BlockStateProperties.OCCUPIED, false), Block.UPDATE_CLIENTS);
            return RECOVERY;
        }
        if (level.getDifficulty() != Difficulty.PEACEFUL
                && level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            var player = level.getNearestPlayer(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, TERRITORY - 1, true);
            if (player != null && wake(level, pos, player)) return 400 + random.nextInt(200);
        }
        return 80 + random.nextInt(80);
    }

    static boolean wake(ServerLevel level, BlockPos pos, Player player) {
        var state = level.getBlockState(pos);
        if (!state.is(BLOCK.get()) || state.getValue(BlockStateProperties.OCCUPIED)
                || player.level() != level || !player.isAlive() || player.isSpectator() || player.isCreative()) return false;
        var at = pos.above();
        var destination = at.getCenter();
        double range = player.distanceToSqr(destination);
        if (range < 16 || range > (TERRITORY - 1) * (TERRITORY - 1)
                || !level.getWorldBorder().isWithinBounds(at) || level.canSeeSky(at)
                || level.getBrightness(LightLayer.BLOCK, at) > 7
                || !level.isEmptyBlock(at) || !level.isEmptyBlock(at.above())) return false;
        var other = player.blockPosition();
        if (!level.hasChunksAt(Math.min(at.getX(), other.getX()), Math.min(at.getZ(), other.getZ()),
                Math.max(at.getX(), other.getX()), Math.max(at.getZ(), other.getZ()))) return false;
        if (level.clip(new ClipContext(player.getEyePosition(), destination, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS || !RockBeast.alone(level, pos)) return false;

        var beast = RockBeast.TYPE.get().create(level, null, at, MobSpawnType.TRIGGERED, false, false);
        if (beast == null || beast.isSpawnCancelled() || !level.noCollision(beast) || !level.isUnobstructed(beast)) return false;
        beast.leadDen(pos);
        if (!beast.canAttack(player)) return false;
        beast.setTarget(player);
        if (!level.addFreshEntity(beast)) return false;
        if (level.getBlockState(pos).is(BLOCK.get()))
            level.setBlock(pos, state.setValue(BlockStateProperties.OCCUPIED, true), Block.UPDATE_CLIENTS);
        return true;
    }
}
