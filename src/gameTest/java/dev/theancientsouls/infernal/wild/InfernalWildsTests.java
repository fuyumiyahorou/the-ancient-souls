package dev.theancientsouls.infernal.wild;

import dev.theancientsouls.infernal.wild.InfernalWilds.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class InfernalWildsTests {
    private static final String BATCH="infernal_wilds";

    private static BlockPos patch(GameTestHelper t) {
        var level=t.getLevel();
        var c=t.absolutePos(new BlockPos(16,5,16));
        c=c.offset(8-(c.getX()&15),0,8-(c.getZ()&15));
        for (var p:BlockPos.betweenClosed(c.offset(-6,-1,-6),c.offset(6,7,6)))
            level.setBlock(p,(p.getY()<=c.getY()?Blocks.NETHERRACK:Blocks.AIR).defaultBlockState(),2);
        return c;
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void infernalFreshOutcropsRespectShoreAndOre(GameTestHelper t) {
        t.assertTrue(WildFeature.fresh(ChunkStatus.CARVERS,false,false)
                && !WildFeature.fresh(ChunkStatus.FEATURES,false,false)
                && !WildFeature.fresh(ChunkStatus.FULL,false,false)
                && !WildFeature.fresh(ChunkStatus.CARVERS,true,false)
                && !WildFeature.fresh(ChunkStatus.CARVERS,false,true),"fresh-generation boundary");
        for (int cell=-4;cell<=4;cell++) {
            int sites=0;
            for (int dx=0;dx<4;dx++) for (int dz=0;dz<4;dz++)
                if (WildFeature.candidate(77113,4*cell+dx,-4*cell+dz)) sites++;
            t.assertTrue(sites==1,"candidate count "+sites);
        }
        var level=t.getLevel();
        var c=patch(t);
        t.assertTrue(!WildFeature.build(level,c,Kind.LAVA),"inland lava nest");
        level.setBlock(c.south(2),Blocks.ANCIENT_DEBRIS.defaultBlockState(),2);
        t.assertTrue(!WildFeature.build(level,c,Kind.BASIN) && level.getBlockState(c).is(Blocks.NETHERRACK)
                && level.getBlockState(c.south(2)).is(Blocks.ANCIENT_DEBRIS),"overwrote ore or partially committed");
        for (var kind:Kind.values()) {
            c=patch(t);
            if (kind==Kind.LAVA)
                for (int x=-2;x<=2;x++) level.setBlock(c.offset(x,0,6),Blocks.LAVA.defaultBlockState(),2);
            t.assertTrue(WildFeature.build(level,c,kind) && level.getBlockState(c).is(kind.nest())
                    && !WildFeature.build(level,c,kind),"missing or duplicate "+kind);
            t.assertTrue(level.isEmptyBlock(c.above()) && level.isEmptyBlock(c.above(3)),"blocked resident");
            switch (kind) {
                case BONE -> t.assertTrue(level.getBlockState(c.offset(2,6,0)).is(Blocks.BONE_BLOCK)
                        && level.getBlockState(c.offset(0,5,1)).is(Blocks.BONE_BLOCK),"rib arch and spinal ridge");
                case LAVA -> t.assertTrue(level.getBlockState(c.south(6)).is(Blocks.LAVA)
                        && level.getBlockState(c.offset(-4,5,-2)).is(Blocks.MAGMA_BLOCK)
                        && level.getBlockState(c.offset(2,3,-3)).is(Blocks.MAGMA_BLOCK),"shore orientation");
                case BASIN -> t.assertTrue(level.getBlockState(c.offset(3,1,3)).isSolid()
                        && level.getBlockState(c.offset(-3,4,-3)).isSolid(),"cold caldera");
            }
            for (int i=-4;i<=4;i++) for (int h=1;h<=3;h++)
                t.assertTrue(level.isEmptyBlock(c.offset(0,h,i)),"blocked nest approach "+kind);
        }
        c=patch(t);
        for (int x=-2;x<=2;x++) for (int z=4;z<=6;z++)
            level.setBlock(c.offset(x,0,z),Blocks.LAVA.defaultBlockState(),2);
        level.setBlock(c.above(),Blocks.BASALT.defaultBlockState(),2);
        level.setBlock(c.above(2),Blocks.BLACKSTONE.defaultBlockState(),2);
        level.setBlock(c.north(2).above(4),Blocks.NETHER_QUARTZ_ORE.defaultBlockState(),2);
        t.assertTrue(!WildFeature.build(level,c.above(2),Kind.LAVA,2),"bank ore overwritten");
        level.setBlock(c.north(2).above(4),Blocks.BASALT.defaultBlockState(),2);
        t.assertTrue(WildFeature.build(level,c.above(2),Kind.LAVA,2)
                && level.getBlockState(c.south(4)).is(Blocks.LAVA)
                && level.getBlockState(c.south(4).above()).is(Blocks.BASALT)
                && level.isEmptyBlock(c.north(2).above(4)),"raised shoreline or preserved lava");
        t.succeed();
    }

    @GameTest(template="empty",batch="site_rematch")
    public static void wildLedgerCooldownAndReload(GameTestHelper t) {
        var access=t.getLevel().registryAccess();
        var claims=new WildClaims();
        var home=new BlockPos(8,62,-8);
        var owner=java.util.UUID.randomUUID();
        var second=java.util.UUID.randomUUID();
        t.assertTrue(claims.reserve(home,owner) && !claims.reserve(home,second)
                && !claims.finish(home,second,true,14) && claims.finish(home,owner,true,15)
                && !claims.finish(home,owner,true,80),"duplicate or foreign guardian settlement");
        claims=WildClaims.load(claims.save(new CompoundTag(),access),access);
        t.assertTrue(!claims.available(home) && !claims.reserve(home,second) && claims.cleared(home)
                && !claims.readyForRematch(home,24014) && claims.readyForRematch(home,24015)
                && !claims.readyForRematch(home.above(),24016),"wild altar cooldown or home lost on reload");
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void wildTerritoryRetreatAndReload(GameTestHelper t) {
        var level=t.getLevel();
        var home=patch(t).above();
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        for (var kind:Kind.values()) {
            var mob=kind.type().create(level);
            mob.bind(home);
            mob.setPos(home.getBottomCenter().add(2,0,0));
            p.setPos(home.getBottomCenter().add(6.51,0,0));
            mob.setTarget(p);
            t.assertTrue(mob.getTarget()==null && !mob.canAttack(p),"bypass aggro "+kind);
            p.setPos(home.getBottomCenter().add(6.49,0,0));
            mob.setTarget(p);
            mob.advance();
            t.assertTrue(mob.getTarget()==p && mob.beat()==1,"territory entry "+kind);
            p.setPos(home.getBottomCenter().add(6.51,0,0));
            mob.advance();
            t.assertTrue(mob.getTarget()==null && mob.beat()==0 && mob.getDeltaMovement().x<0,"retreat "+kind);
            mob.move(MoverType.SELF,new Vec3(60,0,0));
            t.assertTrue(mob.inside(mob.position()) && mob.getBoundingBox().maxX<home.getX()+7,
                    "knockback left resident chunk "+kind);
            var copy=kind.type().create(level);
            copy.load(mob.saveWithoutId(new CompoundTag()));
            t.assertTrue(copy.isPersistenceRequired() && copy.inside(home.getBottomCenter()) && !copy.canAttack(p)
                    && copy.beat()==0 && !copy.canUsePortal(false),"bound state on reload "+kind);
            for (int i=0;i<28;i++) {
                copy.advance();
                copy.move(MoverType.SELF,copy.getDeltaMovement());
            }
            t.assertTrue(copy.position().subtract(home.getBottomCenter()).horizontalDistance()<.4,"return home "+kind);
        }
        var distant=new BlockPos(12000008,49,-12000008);
        var nether=level.getServer().getLevel(Level.NETHER);
        var source=nether.getChunkSource();
        t.assertTrue(source.getChunkNow(distant.getX()>>4,distant.getZ()>>4)==null
                && !WildNest.wake(nether,distant,Kind.BONE)
                && source.getChunkNow(distant.getX()>>4,distant.getZ()>>4)==null,"wake forced distant chunk");
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void threeWildAttacksAndEscape(GameTestHelper t) {
        var level=t.getLevel();
        var home=patch(t).above();
        for (var kind:Kind.values()) {
            var mob=kind.type().create(level);
            mob.bind(home);
            mob.setPos(home.getBottomCenter());
            var p=t.makeMockPlayer(GameType.SURVIVAL);
            p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            p.setHealth(100);
            p.setPos(home.getBottomCenter().add(0,0,1.6));
            mob.setTarget(p);
            int impact=switch (kind) { case BONE -> 38; case LAVA -> 30; case BASIN -> 47; };
            for (int i=1;i<impact;i++) mob.advance();
            t.assertTrue(p.getHealth()==100,"early hit "+kind);
            mob.advance();
            t.assertTrue(p.getHealth()<100 && p.isOnFire()==(kind==Kind.LAVA),"missing characteristic hit "+kind);
            float hp=p.getHealth();
            p.invulnerableTime=0;
            p.setPos(home.getBottomCenter().add(0,0,6.6));
            for (int i=0;i<95;i++) mob.advance();
            t.assertTrue(mob.getTarget()==null && p.getHealth()==hp && level.getBlockState(home.below()).is(Blocks.NETHERRACK),
                    "attack escaped territory or altered blocks "+kind);
        }
        t.succeed();
    }
}
