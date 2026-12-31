package dev.theancientsouls.landmarks;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SurfaceTombTests {
    @GameTest(template="empty",batch="surface_tomb")
    public static void snowyPlainsSpacing(GameTestHelper t) {
        // Existing surface sites in the seed 24, 22x22 snowy plains sample. The fifteenth
        // snow_tomb loot table belongs to a separate underground ossuary.
        int[][] sample={{-5,-9},{-5,5},{-4,-11},{-4,1},{-4,4},{0,8},{1,-6},{1,5},{3,-8},{4,2},
                {5,-10},{7,-3},{8,-1},{9,-6}};
        var random=new WorldgenRandom(new XoroshiroRandomSource(24L));
        int kept=0;
        for (var p:sample) {
            int x=p[0],z=p[1];
            // Historical index only. Production obtains the actual index from the generator.
            random.setFeatureSeed(random.setDecorationSeed(24L,x*16,z*16),6,
                    GenerationStep.Decoration.SURFACE_STRUCTURES.ordinal());
            t.assertTrue(random.nextFloat()<1f/11,"not a historical surface roll");
            if (!RoadsideSites.surfaceTomb(24L,x,z,6)) continue;
            kept++;
            for (int dx=-2;dx<=2;dx++) for (int dz=-2;dz<=2;dz++) {
                if (Math.abs(dx)<=1 && Math.abs(dz)<=1)
                    t.assertTrue(!RoadsideSites.waypoint(24L,x+dx,z+dz),"adjacent roadside supplies");
                if (dx!=0 || dz!=0)
                    t.assertTrue(!RoadsideSites.surfaceTomb(24L,x+dx,z+dz,6),"neighbouring tombs");
            }
        }
        t.assertTrue(kept>=4 && kept<=7,"snow tombs retained "+kept);
        System.out.println("TAS_SURFACE_TOMBS seed=24 before="+sample.length+" kept="+kept);
        t.succeed();
    }

    @GameTest(template="empty",batch="surface_tomb")
    public static void explicitFeatureStillHasChallenge(GameTestHelper t) {
        var level=t.getLevel();
        var center=new ChunkPos(t.absolutePos(BlockPos.ZERO)).getBlockAt(8,245,8);
        var plot=BlockPos.betweenClosed(center.offset(-3,-3,-3),center.offset(3,4,3));
        for (var p:plot) t.assertTrue(level.isEmptyBlock(p),"test plot occupied");
        try {
            for (var p:plot) if (p.getY()<center.getY()) level.setBlock(p,Blocks.STONE.defaultBlockState(),2);
            var feature=level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                    .get(ResourceLocation.fromNamespaceAndPath(TheAncientSouls.MOD_ID,"snow_tomb"));
            t.assertTrue(feature!=null && feature.place(level,level.getChunkSource().getGenerator(),level.random,center),
                    "direct placement was filtered");
            var at=center.north(2);
            t.assertTrue(level.getBlockEntity(at) instanceof BarrelBlockEntity barrel
                    && Landmarks.Site.TOMB.loot.equals(barrel.getLootTable())
                    && center.equals(Landmarks.challengeOrigin(level,at)),"missing tomb challenge or cache");
        } finally {
            for (var p:plot) level.setBlock(p,Blocks.AIR.defaultBlockState(),2);
        }
        t.succeed();
    }
}
