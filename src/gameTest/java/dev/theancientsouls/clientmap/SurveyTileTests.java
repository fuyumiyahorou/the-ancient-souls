package dev.theancientsouls.clientmap;

import dev.theancientsouls.TheAncientSouls;
import java.io.IOException;
import java.util.Arrays;
import java.nio.file.Files;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Pure format/edge tests: no client texture or world is constructed on the game-test server. */
@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SurveyTileTests {
    private static void reject(GameTestHelper test,int x,int z,byte[] bytes) {
        try {
            SurveyFiles.decode(x,z,bytes);
            test.fail("Accepted invalid map sheet");
        } catch (IOException expected) {
            // Header, lengths, checksum and decoded cell validation all use the same failure path.
        }
    }

    @GameTest(template="empty",batch="tas_survey")
    public static void signedSheetAndDamage(GameTestHelper test) throws IOException {
        var tile=new SurveyTile(-1,-2);
        test.assertTrue(SurveyTile.index(-1,-257)==65535 && SurveyTile.index(-256,-512)==0,"negative tile coordinates");
        tile.put(-256,-512,SurveyInk.VOID,SurveyTile.VOID);
        tile.put(-1,-257,SurveyInk.ROCK,-61);
        var snapshot=tile.snapshot();
        tile.put(-1,-257,SurveyInk.SNOW,151);
        byte[] encoded=SurveyFiles.encode(snapshot);
        var copy=SurveyFiles.decode(-1,-2,encoded);
        test.assertTrue(copy.known.cardinality()==2 && !copy.known.get(1)
                && copy.ink[0]==SurveyInk.VOID && copy.height[65535]==-61 && copy.ink[65535]==SurveyInk.ROCK,
                "survey snapshot, mask or signed height lost");
        reject(test,-2,-1,encoded);
        reject(test,-1,-2,Arrays.copyOf(encoded,encoded.length-1));
        encoded[encoded.length-1]^=1;
        reject(test,-1,-2,encoded);
        tile.put(-1,-257,200,120);
        reject(test,-1,-2,SurveyFiles.encode(tile));
        tile.put(-1,-257,SurveyInk.VOID,120);
        reject(test,-1,-2,SurveyFiles.encode(tile));
        reject(test,-1,-2,new byte[1<<19]);
        test.succeed();
    }

    @GameTest(template="empty",batch="tas_survey")
    public static void localDamageKeepsOriginal(GameTestHelper test) throws IOException {
        var dir=Files.createTempDirectory("tas-sheet-check");
        var file=dir.resolve("r.0.0.tas");
        var adjacent=dir.resolve("r.0.1.tas");
        var tile=new SurveyTile(0,1);
        tile.put(3,258,SurveyInk.GRASS,64);
        var valid=SurveyFiles.encode(tile);
        var damaged=valid.clone();
        damaged[damaged.length-1]^=1;
        try {
            test.assertTrue(SurveyFiles.validated(file,b->SurveyFiles.decode(0,0,b))==null,"missing sheet not empty");
            Files.write(file,damaged);
            Files.write(adjacent,valid);
            test.assertTrue(SurveyFiles.validated(file,b->SurveyFiles.decode(0,0,b))==null && Files.notExists(file),
                    "invalid sheet exposed");
            try (var entries=Files.list(dir)) {
                var backup=entries.filter(p->p.getFileName().toString().startsWith("r.0.0.tas.damaged-")).findFirst().orElseThrow();
                test.assertTrue(Arrays.equals(damaged,Files.readAllBytes(backup)),"damaged original discarded");
            }
            var other=SurveyFiles.validated(adjacent,b->SurveyFiles.decode(0,1,b));
            test.assertTrue(other.known.cardinality()==1 && other.height[SurveyTile.index(3,258)]==64,
                    "bad sheet affected adjacent region");
        } finally {
            try (var entries=Files.list(dir)) {
                for (var path:entries.toList()) Files.deleteIfExists(path);
            }
            Files.deleteIfExists(dir);
        }
        test.succeed();
    }

    @GameTest(template="empty",batch="tas_survey")
    public static void stableBayerCoverage(GameTestHelper test) {
        for (int distance=0;distance<=SurveyTile.FADE+1;distance++) {
            int count=0;
            for (int z=-2;z<2;z++) for (int x=-2;x<2;x++) {
                boolean on=SurveyTile.show(x,z,distance);
                if (on) count++;
                test.assertTrue(on==SurveyTile.show(x+256,z-256,distance),"Bayer phase reset at seam");
                if (on) test.assertTrue(SurveyTile.show(x,z,distance+1),"coverage decreased inwards");
            }
            test.assertTrue(count==Math.clamp(2*distance-1,0,16),"unexpected edge coverage "+distance+": "+count);
        }
        test.succeed();
    }
}
