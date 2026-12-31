package dev.theancientsouls.golden.court;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

import com.mojang.logging.LogUtils;
import dev.theancientsouls.golden.tribe.TribalSite;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The headless GameTestServer uses seed 0. Sample registered placement cells, never start chunks. */
@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class GoldenSurveyTests {
    private static final int WIDTH=24, SAMPLES=WIDTH*WIDTH;

    @GameTest(template="empty",batch="golden_survey",timeoutTicks=750)
    public static void reachableNetherSites(GameTestHelper t) {
        new Survey(t).step();
    }

    private static final class Survey {
        final GameTestHelper test;
        final ServerLevel level;
        final RandomSpreadStructurePlacement court,tribe;
        final int[] capitals=new int[5];
        int index,courtCandidates,tribeCandidates,courts;
        long courtCost,tribeCost;
        String first="-";

        Survey(GameTestHelper test) {
            this.test=test;
            level=test.getLevel().getServer().getLevel(Level.NETHER);
            court=placement("golden_court");
            tribe=placement("tribal_seat");
        }

        private RandomSpreadStructurePlacement placement(String id) {
            var sets=level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET);
            return (RandomSpreadStructurePlacement)sets.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,id)).placement();
        }

        void step() {
            long start=System.nanoTime();
            // The two grids cover equal numbers of placement cells, with their real spacing and salts.
            // Keep each callback bounded even on a cold server.
            for (int i=0;i<12 && index<SAMPLES;i++) {
                int x=101+index%WIDTH,z=-151+index/WIDTH;
                long before=System.nanoTime();
                sample(court,x,z);
                long middle=System.nanoTime();
                sample(tribe,x,z);
                courtCost+=middle-before;
                tribeCost+=System.nanoTime()-middle;
                index++;
                if (System.nanoTime()-start>8_000_000) break;
            }
            if (index<SAMPLES) {
                test.runAfterDelay(1,this::step);
                return;
            }
            int total=Arrays.stream(capitals).sum();
            LogUtils.getLogger().info(String.format(Locale.ROOT,
                    "GoldenSurvey seed=%d cells=%d per set, court spacing=%d candidates=%d reachable=%d (%.2f%% of cells) "
                    +"first=%s active=%.2fms, tribes spacing=%d candidates=%d reachable=%d (%.2f%% of cells) "
                    +"[redgold,bloodfang,ash,blackrock,furnace]=%s active=%.2fms",
                    level.getSeed(),SAMPLES,court.spacing(),courtCandidates,courts,100.0*courts/SAMPLES,first,
                    courtCost/1e6,tribe.spacing(),tribeCandidates,total,100.0*total/SAMPLES,Arrays.toString(capitals),
                    tribeCost/1e6));
            test.assertTrue(courtCandidates>0 && tribeCandidates>0 && courts>0 && total>0,
                    "no reachable court or tribal capital in surveyed cells");
            test.succeed();
        }

        private void sample(RandomSpreadStructurePlacement placement,int x,int z) {
            var source=level.getChunkSource();
            var pos=placement.getPotentialStructureChunk(level.getSeed(),x*placement.spacing(),z*placement.spacing());
            if (!placement.isStructureChunk(source.getGeneratorState(),pos.x,pos.z)) return;
            var loaded=source.getChunkNow(pos.x,pos.z);
            if (placement==court) {
                courtCandidates++;
                var site=GoldenCourt.survey(level,pos);
                if (site!=null && ++courts==1)
                    first=site.seat().toShortString()+"->"+site.at(0,site.rise(),site.span()).toShortString();
            } else {
                tribeCandidates++;
                int id=TribalSite.survey(level,pos);
                if (id>=0) capitals[id]++;
            }
            test.assertTrue(source.getChunkNow(pos.x,pos.z)==loaded,"survey loaded "+pos);
        }
    }
}
