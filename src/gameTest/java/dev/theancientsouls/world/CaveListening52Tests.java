package dev.theancientsouls.world;

import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.trauma.CareSession;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CaveListening52Tests {
    @GameTest(template="den_site",batch="listen52",skyAccess=true)
    public static void retiredSurveyKeepsCooldown(GameTestHelper t) {
        var level=t.getLevel();
        var at=t.absolutePos(new BlockPos(16,8,16));
        level.setBlock(at,Blocks.DIRT.defaultBlockState(),2);
        for (boolean clone:new boolean[]{false,true}) {
            var p=CareSession.join(t);
            try {
                p.setPos(at.above().getBottomCenter());
                p.setItemInHand(InteractionHand.MAIN_HAND,Materials.STONE_BLANK.toStack());
                p.setShiftKeyDown(true);
                var hit=new BlockHitResult(at.getCenter(),Direction.UP,at,false);
                CaveListening.listen(new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,at,hit));
                t.assertTrue(CaveListening.pending(p),"no queued survey");
                if (clone) {
                    var replacement=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,
                            p.getGameProfile(),p.clientInformation());
                    replacement.setId(p.getId());
                    t.assertTrue(!CaveListening.pending(replacement),"reused entity id got old survey");
                    CaveListening.clonePlayer(new PlayerEvent.Clone(replacement,p,true));
                    t.assertTrue(!CaveListening.pending(p) && CaveListening.remaining(replacement)==200,
                            "clone lost cooldown or retained old job");
                }
            } finally {
                CareSession.leave(p);
            }
            t.assertTrue(!CaveListening.pending(p) && CaveListening.remaining(p)==200,"logout retained task or erased cooldown");
        }
        t.succeed();
    }
}
