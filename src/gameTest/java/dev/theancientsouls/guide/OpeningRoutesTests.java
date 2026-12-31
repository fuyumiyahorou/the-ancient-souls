package dev.theancientsouls.guide;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.materials.Materials;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.guide.Milestone.*;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class OpeningRoutesTests {
    @GameTest(template="empty",batch="opening_routes")
    public static void guideRoutesFollowObservedSupplies(GameTestHelper test) {
        var level=test.getLevel();
        var player=new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),"route-test"),
                ClientInformation.createDefault());
        var saved=PlayerState.permanent(player);
        saved.putLong("guide",Long.MIN_VALUE);
        saved.putLong("guide_extra",Long.MIN_VALUE);
        saved.putLong("guide_phase2",Long.MIN_VALUE);
        var tools=OpeningRoute.TOOLS;
        test.assertTrue(tools.next(bits(player))==STONE,"unknown bit moved opening goal");
        player.getInventory().setItem(9,Materials.PLANT_FIBER.toStack(2));
        player.getInventory().setItem(10,Items.RED_BED.getDefaultInstance());
        GuideDiscovery.scan(player);
        test.assertTrue(tools.next(bits(player))==STONE && tools.count(bits(player))==1,"out-of-order fibre");
        test.assertTrue(OpeningRoute.CAMP.count(bits(player))==1 && OpeningRoute.CAMP.next(bits(player))==FIRE,
                "bed must be recognised independently of campfire");
        player.getInventory().setItem(11,Materials.STONE_BLANK.toStack());
        GuideDiscovery.scan(player);
        test.assertTrue(tools.next(bits(player))==TABLE && player.getInventory().getItem(9).getCount()==2,
                "advance without consuming supplies");
        // Scans can legitimately record world-stage observations in the third word.
        test.assertTrue(bits(player)==(Long.MIN_VALUE|STONE.bit()|FIBER.bit()|BED.bit())
                && extraBits(player)==Long.MIN_VALUE && (phase2Bits(player)&Long.MIN_VALUE)!=0,"unrelated save bits changed");
        test.succeed();
    }

    @GameTest(template="empty",batch="opening_routes")
    public static void guideRoutesAcceptEveryDiscoveryOrder(GameTestHelper test) {
        for (var route:OpeningRoute.values()) {
            int total=route.steps.size();
            for (int subset=0;subset<1<<total;subset++) {
                long discovered=Long.MIN_VALUE|MEMORIAL.bit();
                Milestone first=null;
                for (int i=0;i<total;i++) {
                    if ((subset&(1<<i))!=0) discovered|=route.steps.get(i).bit();
                    else if (first==null) first=route.steps.get(i);
                }
                test.assertTrue(route.count(discovered)==Integer.bitCount(subset) && route.next(discovered)==first,
                        route.key+" incorrect progress at "+subset);
            }
        }
        test.succeed();
    }
}
