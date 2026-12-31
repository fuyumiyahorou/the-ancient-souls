package dev.theancientsouls.infernal.wild;

import com.mojang.serialization.MapCodec;
import dev.theancientsouls.infernal.wild.InfernalWilds.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** A saved block tick, installed only by fresh worldgen. The marker is consumed on a successful birth. */
final class WildNest extends Block {
    private static final MapCodec<WildNest> CODEC=simpleCodec(WildNest::new);
    WildNest(Properties properties) { super(properties); }
    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
        if (level.dimension()!=Level.NETHER || !WildFeature.centered(pos)) return;
        for (var kind:Kind.values()) if (state.is(kind.nest())) {
            if (level.getDifficulty()==Difficulty.PEACEFUL || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                    || level.getNearestPlayer(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5,24,true)==null
                    || !wake(level,pos,kind))
                level.scheduleTick(pos,this,120+random.nextInt(40));
            return;
        }
    }

    static boolean wake(ServerLevel level,BlockPos floor,Kind kind) {
        return deploy(level,floor,kind,true)!=null;
    }

    static WildGuardian deploy(ServerLevel level,BlockPos floor,Kind kind,boolean initial) {
        if (level.dimension()!=Level.NETHER || !WildFeature.centered(floor)
                || level.getChunkSource().getChunkNow(floor.getX()>>4,floor.getZ()>>4)==null
                || level.getDifficulty()==Difficulty.PEACEFUL || !level.getServer().isSameThread()
                || initial && !level.getBlockState(floor).is(kind.nest())) return null;
        var home=floor.above();
        var ledger=WildClaims.get(level,kind);
        if (!ledger.available(home) || !initial && !ledger.cleared(home)) return null;
        var boss=kind.type().create(level);
        if (boss==null) return null;
        boss.bind(home);
        for (var offset:new Direction[]{Direction.UP,Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST}) {
            var at=offset==Direction.UP?home:home.relative(offset,3);
            if (!level.getBlockState(at.below()).isFaceSturdy(level,at.below(),Direction.UP)) continue;
            boss.moveTo(at.getX()+.5,at.getY(),at.getZ()+.5,0,0);
            if (!level.getWorldBorder().isWithinBounds(boss.getBoundingBox()) || !level.noCollision(boss)
                    || !level.isUnobstructed(boss) || level.containsAnyLiquid(boss.getBoundingBox())) continue;
            var natural=switch (kind) {
                case BONE -> Blocks.BONE_BLOCK;
                case LAVA -> Blocks.BLACKSTONE;
                case BASIN -> Blocks.POLISHED_BASALT;
            };
            if (initial && !level.setBlock(floor,natural.defaultBlockState(),Block.UPDATE_CLIENTS)) return null;
            if (ledger.join(level,home,boss)) return boss;
            if (initial) level.setBlock(floor,kind.nest().defaultBlockState(),Block.UPDATE_CLIENTS);
            return null;
        }
        return null;
    }
}
