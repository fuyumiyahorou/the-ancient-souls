package dev.theancientsouls.check;

import dev.theancientsouls.materials.Materials;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Gui;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Black-box interaction. Finds existing generated stairs, never writes blocks or calls the listening code. */
public final class Listen51Check {
    private static final int[][] SITES={{12784,7456},{11152,7040},{-2560,-14592}};
    private static final String PREFIX="listen.the_ancient_souls.";
    private static final TicketType<ChunkPos> TICKET=TicketType.create("tas_save_check:listen51",
            Comparator.comparingLong(ChunkPos::toLong));
    private static final ArrayList<ChunkPos> tickets=new ArrayList<>();
    private static CompletableFuture<Void> pending;
    private static int stage,ticks,site,requests;
    private static BlockPos pillar,origin,lip;
    private static Direction forward;
    private static String expectedKey,reported;
    private static long rounded;

    private static void server(Minecraft mc,Consumer<ServerPlayer> action) {
        var host=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=host.submit(()->action.accept(host.getPlayerList().getPlayer(id)));
    }

    private static void release(ServerLevel w) {
        for (var q:tickets) w.getChunkSource().removeRegionTicket(TICKET,q,0,q);
        tickets.clear();
    }

    private static void scan(ServerPlayer p) {
        var w=p.serverLevel();
        expect(++requests<3000,"listen51 FULL timeout");
        if (tickets.isEmpty()) {
            expect(site<SITES.length,"no naturally generated two-lane staircase in survey plots");
            expect(SaveCheck.WORLD_LABEL.equals(w.getServer().getWorldData().getLevelName()) && w.getSeed()==77113L
                    && w.getChunkSource().getGenerator().getClass().getSimpleName().equals("GreatRangesGenerator"),
                    "use fresh -Pranges -PseedNumber=77113");
            p.setGameMode(GameType.SPECTATOR);
            w.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,w.getServer());
            w.setDayTime(4200);
            w.setWeatherParameters(6000,0,false,false);
            var anchor=SITES[site++];
            for (int dx=-7;dx<7;dx++) for (int dz=-7;dz<7;dz++) {
                var q=new ChunkPos((anchor[0]>>4)+dx,(anchor[1]>>4)+dz);
                tickets.add(q);
                w.getChunkSource().addRegionTicket(TICKET,q,0,q);
            }
            return;
        }
        for (var q:tickets) if (w.getChunkSource().getChunkNow(q.x,q.z)==null) return;
        var center=SITES[site-1];
        var markers=new ArrayList<BlockPos>();
        for (int x=center[0]-88;x<center[0]+88;x++) for (int z=center[1]-88;z<center[1]+88;z++) {
            var cap=new BlockPos(x,w.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)-1,z);
            if (w.getBlockState(cap).is(Blocks.ANDESITE) && w.getBlockState(cap.below()).is(Blocks.COBBLESTONE)
                    && w.getBlockState(cap.below(2)).is(Blocks.COBBLESTONE)) markers.add(cap.below(3));
        }
        markers.sort(Comparator.comparingDouble(a->a.distSqr(new BlockPos(center[0],70,center[1]))));
        System.out.println("TAS_LISTEN51_SCAN site="+site+" caps="+markers.size());
        for (var base:markers) for (Direction d:Direction.Plane.HORIZONTAL) if (inspect(w,base,d)) {
            p.setGameMode(GameType.SURVIVAL);
            p.setItemInHand(InteractionHand.MAIN_HAND,Materials.STONE_BLANK.toStack());
            p.teleportTo(w,origin.getX()+.5,origin.getY()+1,origin.getZ()+.5,d.toYRot(),90);
            System.out.println("TAS_LISTEN51_SITE pillar="+pillar+" lip="+lip+" origin="+origin+" expected="+expectedKey+" "+rounded);
            return;
        }
        release(w);
    }

    private static boolean inspect(ServerLevel w,BlockPos base,Direction d) {
        var right=d.getClockWise();
        var top=base.relative(right);
        BlockPos mouth=null;
        for (int i=0;i<=8;i++) {
            var a=top.relative(d,i).below(i);
            for (var floor:new BlockPos[]{a,a.relative(right)}) {
                if (!w.getBlockState(floor).isCollisionShapeFullBlock(w,floor)
                        || !w.isEmptyBlock(floor.above()) || !w.isEmptyBlock(floor.above(2))
                        || !w.isEmptyBlock(floor.above(3))) return false;
            }
            if (mouth==null && w.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,a.getX(),a.getZ())>a.getY()+1)
                mouth=a.relative(d.getOpposite()).above();
        }
        if (mouth==null) return false;
        // Choose an unobstructed spot on the centreline. Both exposed lanes round to the same sector.
        for (int back:new int[]{7,8,6,9,10}) {
            var cell=top.relative(d.getOpposite(),back);
            var ground=cell.atY(w.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,cell.getX(),cell.getZ())-1);
            var s=w.getBlockState(ground);
            if (!(s.is(BlockTags.SAND)||s.is(BlockTags.DIRT)||s.is(Blocks.GRAVEL)||s.is(Blocks.SNOW_BLOCK))
                    || !s.isCollisionShapeFullBlock(w,ground) || !w.isEmptyBlock(ground.above()) || !w.isEmptyBlock(ground.above(2))) continue;
            boolean open=true;
            int y=ground.getY();
            for (int i=1;i<=back;i++) {
                var path=ground.relative(d,i);
                int h=w.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,path.getX(),path.getZ())-1;
                if (Math.abs(h-y)>1 || Math.abs(h-base.getY())>2 || !w.getFluidState(path.atY(h)).isEmpty()) { open=false; break; }
                y=h;
            }
            if (!open) continue;
            pillar=base;
            origin=ground;
            lip=mouth;
            forward=d;
            expectedKey=PREFIX+d.getName().substring(0,1);
            rounded=10*Math.round(Math.hypot(lip.getX()-origin.getX(),lip.getZ()-origin.getZ())/10);
            return true;
        }
        return false;
    }

    private static Component overlay(Minecraft mc) {
        try {
            var field=Gui.class.getDeclaredField("overlayMessageString");
            field.setAccessible(true);
            return (Component)field.get(mc.gui);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private static void shot(Minecraft mc,String what) {
        var written=new CompletableFuture<Void>();
        pending=written;
        String file="listen51_"+what+"_"+mc.getLanguageManager().getSelected()+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents c && c.getKey().equals("screenshot.success")) {
                System.out.println("TAS_LISTEN51_IMAGE "+file);
                written.complete(null);
            } else written.completeExceptionally(new IllegalStateException(msg.getString()));
        });
    }

    public static boolean tick(Minecraft mc) {
        if (mc.player==null || mc.getOverlay()!=null) return false;
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        expect(++ticks<3500,"listen51 timeout stage "+stage);
        switch(stage) {
            case 0 -> {
                if (ticks<20) return false;
                if (origin==null) { server(mc,Listen51Check::scan); return false; }
            }
            case 1 -> {
                if (ticks<40 || mc.screen!=null || !mc.player.getMainHandItem().is(Materials.STONE_BLANK.get())
                        || !mc.player.blockPosition().equals(origin.above()) || !mc.level.getBlockState(pillar.above(3)).is(Blocks.ANDESITE)) return false;
                mc.options.keyShift.setDown(true);
            }
            case 2 -> {
                if (ticks<8 || !mc.player.isShiftKeyDown()) return false;
                expect(mc.hitResult instanceof BlockHitResult hit && hit.getBlockPos().equals(origin)
                        && hit.getDirection()==Direction.UP,"not aiming at ground "+mc.hitResult);
                var result=mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,(BlockHitResult)mc.hitResult);
                expect(result.consumesAction(),"stone use rejected");
                mc.player.setXRot(10);
            }
            case 3 -> {
                expect(ticks<240,"no listening result "+overlay(mc));
                var msg=overlay(mc);
                if (msg==null || !(msg.getContents() instanceof TranslatableContents c)
                        || !c.getKey().startsWith(PREFIX) || c.getKey().equals(PREFIX+"start")) return false;
                expect(c.getKey().equals(PREFIX+"found") && c.getArgs().length==2,"unexpected feedback "+msg);
                var dir=c.getArgs()[0];
                expect(dir instanceof Component label && label.getContents() instanceof TranslatableContents key
                        && key.getKey().equals(expectedKey) && Long.parseLong(c.getArgs()[1].toString())==rounded,
                        "wrong listening sector/distance "+msg+" for "+origin+" -> "+lip);
                reported=msg.getString();
                mc.options.keyShift.setDown(false);
            }
            case 4 -> {
                if (ticks<9) return false;
                expect(overlay(mc)!=null && overlay(mc).getString().equals(reported),"feedback disappeared before screenshot");
                shot(mc,"feedback");
            }
            case 5 -> server(mc,p->{
                expect(!p.isCreative() && !p.isSpectator() && p.getMainHandItem().is(Materials.STONE_BLANK.get())
                        && p.getMainHandItem().getCount()==1,"survival or held stone changed");
                var at=pillar.relative(forward.getClockWise()).relative(forward.getOpposite());
                p.teleportTo(p.serverLevel(),at.getX()+.5,at.getY()+1,at.getZ()+.5,forward.toYRot(),32);
            });
            case 6 -> {
                if (ticks<62) return false;
                shot(mc,"entrance");
            }
            case 7 -> server(mc,p->{
                var at=pillar.relative(forward.getClockWise()).relative(forward,3).below(3);
                p.teleportTo(p.serverLevel(),at.getX()+.5,at.getY()+1,at.getZ()+.5,forward.toYRot(),48);
            });
            case 8 -> {
                if (ticks<22) return false;
                expect(mc.player.isAlive() && mc.player.blockPosition().getY()==pillar.getY()-2,"camera not on real stair");
                shot(mc,"stairs");
            }
            case 9 -> server(mc,p->release(p.serverLevel()));
            case 10 -> {
                System.out.println("TAS_LISTEN51_OK pillar="+pillar+" lip="+lip+" origin="+origin+" reported="+reported);
                return true;
            }
            default -> throw new IllegalStateException("listen51 stage "+stage);
        }
        ticks=0;
        stage++;
        return false;
    }
}
