package dev.theancientsouls.check;

import dev.theancientsouls.myth.east.EasternMyths.Kind;
import dev.theancientsouls.myth.east.EasternBeast;
import dev.theancientsouls.myth.east.EasternMyths;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.Mth;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

final class EastCheck {
    private record Shot(String suffix,float yaw,int beat) {}
    private static CameraType camera;
    private static int fov,index,ticks,stable;
    private static boolean hidden,ready;
    private static double gamma;
    private static CompletableFuture<Integer> setup;
    private static CompletableFuture<Void> saved;

    private static Shot shot(Kind kind) {
        return switch (index%3) {
            case 0 -> new Shot("",16,0);
            case 1 -> new Shot("_turn",-89,0);
            default -> new Shot("_strike",-35,31);
        };
    }

    static boolean tick(Minecraft mc) {
        if (mc.screen!=null || mc.getOverlay()!=null || mc.player.tickCount<25) return false;
        if (camera==null) {
            camera=mc.options.getCameraType();
            fov=mc.options.fov().get();
            gamma=mc.options.gamma().get();
            hidden=mc.options.hideGui;
            mc.getWindow().setWindowed(1280,720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.gamma().set(.85);
            mc.options.fov().set(30);
            NeoForge.EVENT_BUS.addListener(EastCheck::capture);
        }
        mc.getToasts().clear();
        if (saved!=null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved=null;
            ticks=stable=0;
            if (++index==Kind.values().length*3) {
                mc.options.setCameraType(camera);
                mc.options.hideGui=hidden;
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                System.out.println("TAS_EAST_ART_OK species=5 poses=15");
                return true;
            }
        }
        expect(++ticks<400,"east pose timed out "+index);
        var kind=Kind.values()[index/3];
        var shot=shot(kind);
        if (ticks==1) {
            var server=mc.getSingleplayerServer();
            var player=mc.player.getUUID();
            int previous=setup==null?-1:setup.join();
            setup=server.submit(()->stage(server.getPlayerList().getPlayer(player),previous,kind,shot));
            return false;
        }
        if (!setup.isDone()) return false;
        ready=false;
        if (!(mc.level.getEntity(setup.join()) instanceof EasternBeast mob)
                || mob.kind!=kind || mob.beat()!=shot.beat || mob.reborn()!=(kind==Kind.PHOENIX && shot.beat>0)
                || Math.abs(Mth.wrapDegrees(mob.yBodyRot-shot.yaw))>=4 || mc.player.getEyeY()<244) {
            stable=0;
            return false;
        }
        int wait=index%3==0?46:18;
        if (++stable==wait) {
            if (index%3==0) MobPixelCheck.verify(mc,mob.getId());
            else MobPixelCheck.alternate(mc,mob);
        }
        ready=stable>=wait;
        return false;
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.getOverlay()!=null) return;
        ready=false;
        var result=new CompletableFuture<Void>();
        saved=result;
        var kind=Kind.values()[index/3];
        Screenshot.grab(mc.gameDirectory,kind.id+shot(kind).suffix+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }
    private static int stage(ServerPlayer player,int previous,Kind kind,Shot shot) {
        var level=player.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName()),"foreign world");
        var mob=previous<0?null:(EasternBeast)level.getEntity(previous);
        if (mob==null || mob.kind!=kind) {
            if (mob!=null) mob.discard();
            var c=player.chunkPosition().getBlockAt(8,244,8);
            player.setGameMode(GameType.SPECTATOR);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.setWeatherParameters(6000,0,false,false);
            level.setDayTime(5200);
            level.updateSkyBrightness();
            for (int x=-8;x<=8;x++) for (int z=-7;z<=9;z++) {
                var ground=switch (kind) {
                    case PHOENIX -> Blocks.OAK_PLANKS;
                    case XUANWU,JIAO -> Blocks.PRISMARINE;
                    case ZHU -> Blocks.DEEPSLATE_TILES;
                    case TIGER -> Blocks.GRASS_BLOCK;
                };
                level.setBlock(c.offset(x,-1,z),ground.defaultBlockState(),2);
                if (z==-6) for (int y=0;y<8;y++)
                    level.setBlock(c.offset(x,y,z),(Math.abs(x)%4==3?Blocks.OAK_LOG:Blocks.MOSS_BLOCK)
                            .defaultBlockState(),2);
            }
            mob=kind.type().create(level);
            mob.setNoAi(true);
            mob.moveTo(c.getX()+.5,c.getY(),c.getZ()+.5,shot.yaw,0);
            bind(level.getChunkAt(c),c,mob);
            expect(level.addFreshEntity(mob),"east gallery spawn "+kind);
        }
        mob.setYRot(shot.yaw);
        mob.setYBodyRot(shot.yaw);
        mob.setYHeadRot(shot.yaw);
        if (shot.beat>0) {
            try {
                var pose=EasternBeast.class.getDeclaredMethod("pose",int.class,boolean.class,boolean.class);
                pose.setAccessible(true);
                pose.invoke(mob,shot.beat,kind==Kind.PHOENIX,false);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        double aim=kind==Kind.TIGER?.81:1;
        double distance=kind==Kind.PHOENIX?9.1:kind==Kind.TIGER?5.62:6.15;
        double offset=kind==Kind.XUANWU?1.34:.46;
        player.teleportTo(level,mob.getX(),mob.getY()+aim+offset-player.getEyeHeight(),mob.getZ()+distance,
                180,(float)Math.toDegrees(Math.atan2(offset,distance)));
        return mob.getId();
    }
    @SuppressWarnings("unchecked")
    private static void bind(net.minecraft.world.level.chunk.LevelChunk chunk,BlockPos c,EasternBeast mob) {
        try {
            var field=EasternMyths.class.getDeclaredField("SITE");
            field.setAccessible(true);
            var site=(Supplier<AttachmentType<CompoundTag>>)field.get(null);
            var data=new CompoundTag();
            data.putString("Kind",mob.kind.id);
            data.putLong("Home",c.asLong());
            data.putUUID("Resident",mob.getUUID());
            chunk.setData(site.get(),data);
            var bind=EasternBeast.class.getDeclaredMethod("bind",BlockPos.class);
            bind.setAccessible(true);
            bind.invoke(mob,c);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
