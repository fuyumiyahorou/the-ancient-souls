package dev.theancientsouls.world;

import dev.theancientsouls.expedition.Visitor;
import dev.theancientsouls.materials.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CaveListeningTests {
    private static void box(ServerLevel level,BlockPos first,BlockPos last,Block block) {
        for (var pos:BlockPos.betweenClosed(first,last)) level.setBlock(pos,block.defaultBlockState(),2);
    }

    private static BlockPos search(GameTestHelper t,BlockPos origin) {
        var scan=new CaveListeningSurvey(origin);
        int slices=1;
        int before=t.getLevel().getChunkSource().getLoadedChunksCount();
        while (!scan.advance(t.getLevel())) t.assertTrue(++slices<1700,"unbounded scan");
        t.assertTrue(before==t.getLevel().getChunkSource().getLoadedChunksCount(),"scan loaded chunks");
        return scan.entrance();
    }

    // GameTest normally caps the cell with a barrier. It must be open to the surface heightmap.
    @GameTest(template="den_site",batch="cave_listening",skyAccess=true)
    public static void dryMouthBeatsPitsAndWater(GameTestHelper t) {
        var level=t.getLevel();
        BlockPos origin=t.absolutePos(new BlockPos(16,8,16));
        box(level,origin.offset(-14,0,-14),origin.offset(14,0,14),Blocks.GRASS_BLOCK);
        var flat=new CaveListeningSurvey(origin);
        t.assertTrue(!flat.advance(level),"flat area did not split work across ticks");
        // The small opening also exposes a walkable void under the floating test platform.
        // The bottom of this shaft has no three-step outdoor access and must be rejected.
        box(level,origin.offset(-1,-1,-3),origin.offset(1,0,-2),Blocks.AIR);
        box(level,origin.north(3).below(4),origin.north(3).below(2),Blocks.AIR);
        level.setBlock(origin.north(3).below(5),Blocks.STONE.defaultBlockState(),2);
        // A closer flooded passage to the west and a real dry one to the east.
        for (int sign:new int[]{-1,1}) {
            int start=sign<0?-3:6;
            box(level,origin.offset(start,1,-1),origin.offset(start+sign*7,6,1),Blocks.STONE);
            box(level,origin.offset(start,1,0),origin.offset(start+sign*6,2,0),Blocks.AIR);
        }
        level.setBlock(origin.west(5).above(),Blocks.WATER.defaultBlockState(),2);
        var first=search(t,origin);
        t.assertTrue(origin.east(5).equals(first),"expected "+origin.east(5)+", found "+first);
        t.assertTrue(level.getBlockState(origin.west(5).above()).is(Blocks.WATER),"changed water");
        // Replace the void with natural terrain. Leave a shallow depression and a one-block well.
        box(level,origin.offset(-14,-5,-14),origin.offset(14,-1,14),Blocks.STONE);
        box(level,origin.offset(-1,-1,-3),origin.offset(1,0,-2),Blocks.AIR);
        box(level,origin.north(3).below(4),origin.north(3).below(2),Blocks.AIR);
        t.assertTrue(origin.east(5).equals(search(t,origin)),"dry entrance missed on solid terrain");
        level.setBlock(origin.west(5).above(),Blocks.AIR.defaultBlockState(),2);
        t.assertTrue(origin.west(2).equals(search(t,origin)),"did not choose nearest entrance");
        level.setBlock(origin.west(4).above(2),Blocks.STONE.defaultBlockState(),2);
        t.assertTrue(origin.east(5).equals(search(t,origin)),"one-block crawl gap accepted");
        box(level,origin.offset(6,4,-1),origin.offset(13,6,1),Blocks.AIR);
        BlockPos found=search(t,origin);
        t.assertTrue(found==null || !found.closerThan(origin,12),"thin overhang accepted");
        t.assertTrue(CaveListening.direction(1,-1).equals("ne") && CaveListening.direction(-1,0).equals("w"),
                "incorrect heading");
        t.succeed();
    }

    private static PlayerInteractEvent.RightClickBlock click(ServerPlayer player,BlockPos at,Direction face) {
        var hit=new BlockHitResult(Vec3.atCenterOf(at).relative(face,0.5),face,at,false);
        return new PlayerInteractEvent.RightClickBlock(player,InteractionHand.MAIN_HAND,at,hit);
    }

    @GameTest(template="den_site",batch="cave_listening",skyAccess=true)
    public static void snowAndGrassCoverTrailCave(GameTestHelper t) {
        var level=t.getLevel();
        var middle=t.absolutePos(new BlockPos(15,20,15));
        var chunk=level.getChunkAt(middle);
        var site=new TrailCave.Site(chunk.getPos(),middle.getY(),0,0);
        try (var visitor=new Visitor(level,"snow-listener")) {
            var p=visitor.p;
            p.setShiftKeyDown(true);
            p.setItemInHand(InteractionHand.MAIN_HAND,Materials.STONE_BLANK.toStack());
            for (var top:new Block[]{Blocks.SNOW_BLOCK,Blocks.GRASS_BLOCK}) {
                var cover=top==Blocks.SNOW_BLOCK?Blocks.SNOW:Blocks.SHORT_GRASS;
                box(level,site.at(1,2,20),site.at(14,13,1),Blocks.STONE);
                box(level,site.at(1,2,0),site.at(14,13,0),top);
                box(level,site.at(1,2,-1),site.at(14,13,-3),Blocks.AIR);
                var start=site.at(1,4,0);
                level.setBlock(start.above(),cover.defaultBlockState(),2);
                var plan=new TrailCave(chunk,site);
                t.assertTrue(plan.trace(),"TrailCave could not cut "+top);
                plan.changes.forEach((pos,block)->level.setBlock(pos,block.defaultBlockState(),2));
                // The last exposed stair may collect snow again after the cut.
                var lip=site.at(6,4,3);
                level.setBlock(lip.above(),cover.defaultBlockState(),2);
                p.setPos(Vec3.atBottomCenterOf(start.above()));
                t.assertTrue(CaveListening.matches(click(p,start.above(),Direction.UP)),"cover rejected "+top);
                var found=search(t,start);
                t.assertTrue(lip.equals(found),"missed covered switchback "+top+" expected "+lip+", found "+found);
                t.assertTrue(level.getBlockState(lip.above()).is(cover),"removed surface cover");
            }
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch="cave_listening",skyAccess=true)
    public static void listeningRespectsCraftsAndCooldown(GameTestHelper t) {
        var level=t.getLevel();
        BlockPos at=t.absolutePos(new BlockPos(16,8,16));
        try (var visitor=new Visitor(level,"listener")) {
            var p=visitor.p;
            p.setPos(Vec3.atBottomCenterOf(at.above()));
            var stack=Materials.STONE_BLANK.toStack(2);
            p.setItemInHand(InteractionHand.MAIN_HAND,stack);
            level.setBlock(at,Blocks.DIRT.defaultBlockState(),2);
            t.assertTrue(!CaveListening.matches(click(p,at,Direction.UP)),"plain interaction intercepted");
            p.setShiftKeyDown(true);
            t.assertTrue(!CaveListening.matches(click(p,at,Direction.WEST)),"side intercepted");
            level.setBlock(at,Blocks.STONE.defaultBlockState(),2);
            t.assertTrue(!CaveListening.matches(click(p,at,Direction.UP)),"knapping intercepted");
            level.setBlock(at.below(),Blocks.STONE.defaultBlockState(),2);
            level.setBlock(at,Blocks.GRAVEL.defaultBlockState(),2);
            level.setBlock(at.above(4),Blocks.STONE.defaultBlockState(),2);
            t.assertTrue(!CaveListening.matches(click(p,at,Direction.UP)),"underground accepted");
            level.setBlock(at.above(4),Blocks.AIR.defaultBlockState(),2);
            stack.set(DataComponents.CUSTOM_NAME,Component.literal("named"));
            t.assertTrue(!CaveListening.matches(click(p,at,Direction.UP)),"modified blank accepted");
            stack.remove(DataComponents.CUSTOM_NAME);
            var use=click(p,at,Direction.UP);
            t.assertTrue(CaveListening.matches(use),"exposed gravel not recognised");
            NeoForge.EVENT_BUS.post(use);
            t.assertTrue(use.isCanceled() && CaveListening.remaining(p)==200,"no listening cooldown");
            NeoForge.EVENT_BUS.post(click(p,at,Direction.UP));
            t.assertTrue(stack.getCount()==2 && level.getBlockState(at).is(Blocks.GRAVEL),"damaged item or ground");
        }
        t.succeed();
    }
}
