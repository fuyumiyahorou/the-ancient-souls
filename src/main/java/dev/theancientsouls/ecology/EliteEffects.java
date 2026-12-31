package dev.theancientsouls.ecology;

import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import dev.theancientsouls.expedition.PressureCombat;
import net.neoforged.neoforge.registries.DeferredRegister;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

public final class EliteEffects {
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, MOD_ID);
    private static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> PARTICLES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, MOD_ID);
    static final Supplier<Block> SILK = BLOCKS.register("fleeting_web", FleetingWeb::new);
    static final Supplier<SimpleParticleType> FLAME = PARTICLES.register("violet_flame", () -> new SimpleParticleType(false));
    private static final String LAST_WEB = MOD_ID + ":webbed_at";
    private static final int DURATION = 40;
    private static final BooleanProperty CAVE = BooleanProperty.create("cave");
    // No neighbour callbacks across a chunk border. Silk has no support, redstone or fluid dependencies.
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private EliteEffects() {}

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        PARTICLES.register(bus);
    }

    static void ensnare(Mob attacker, LivingEntity target) {
        if (!(target.level() instanceof ServerLevel level) || attacker.level() != level || !target.isAlive()
                || target instanceof Spider || target instanceof Player p && (p.isCreative() || p.isSpectator())) return;
        long now = level.getGameTime();
        var data = target.getPersistentData();
        long elapsed = now - data.getLong(LAST_WEB);
        if (data.contains(LAST_WEB) && elapsed >= 0 && elapsed < 2 * DURATION) return;
        var pos = target.blockPosition();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        // Only one form of movement control per hit. Breaking silk ends the restriction immediately.
        if (chunk != null && chunk.getBlockState(pos).is(SILK.get())) return;
        boolean placed = false;
        if (target.isAddedToLevel() && chunk != null && level.isInWorldBounds(pos)
                && level.getWorldBorder().isWithinBounds(pos) && PressureCombat.nonDestructive(level, attacker)) {
            var current = chunk.getBlockState(pos);
            if (current.is(Blocks.AIR) || current.is(Blocks.CAVE_AIR))
                placed = level.setBlock(pos, SILK.get().defaultBlockState().setValue(CAVE, current.is(Blocks.CAVE_AIR)), FLAGS);
        }
        if (placed || target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, DURATION, 1)))
            data.putLong(LAST_WEB, now);
    }

    // Scheduled block ticks are saved with the chunk, including the remaining delay.
    // Vanilla discards the tick if the player has already removed or replaced this block.
    private static final class FleetingWeb extends WebBlock {
        FleetingWeb() {
            super(BlockBehaviour.Properties.of().sound(SoundType.COBWEB).noCollission().noOcclusion()
                    .strength(.1F).noLootTable().pushReaction(PushReaction.DESTROY));
            registerDefaultState(defaultBlockState().setValue(CAVE, false));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(CAVE);
        }

        @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
            if (!level.isClientSide() && !old.is(this)) level.scheduleTick(pos, this, DURATION);
        }

        @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            if (level.getBlockState(pos).is(this))
                level.setBlock(pos, (state.getValue(CAVE) ? Blocks.CAVE_AIR : Blocks.AIR).defaultBlockState(), FLAGS);
        }

        @Override protected void entityInside(BlockState state, Level level, BlockPos pos, net.minecraft.world.entity.Entity entity) {
            if (!(entity instanceof Spider)) super.entityInside(state, level, pos, entity);
        }
    }
}
