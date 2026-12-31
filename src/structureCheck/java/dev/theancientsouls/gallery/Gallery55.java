package dev.theancientsouls.gallery;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

/** In-engine architecture contact sheets. Only assembled by -PverifySave=caves -Pgallery55='.*'. */
public final class Gallery55 {
    private record Site(String name,BiConsumer<ServerLevel,BlockPos> draw,double[] views) {}
    private static final List<Site> sites=new ArrayList<>();
    private static final Pattern filter=Pattern.compile(System.getProperty("tas.gallery55",".*").replace(',', '|'));
    private static int index,view,stable,frames;
    private static boolean ready,saved;
    private static CompletableFuture<Vec3> move;
    private static CameraType camera;
    private static boolean hide;
    private static int fov;
    private static double gamma;

    public static void add(String name,BiConsumer<ServerLevel,BlockPos> build,double... views) {
        expect(name.matches("[A-Za-z0-9_-]+") && sites.stream().noneMatch(s->s.name.equals(name)) &&
                views.length>=6 && views.length%6==0,"Invalid gallery entry "+name);
        if (filter.matcher(name).matches()) sites.add(new Site(name,build,views));
    }

    public static void pad(ServerLevel level,BlockPos c,int radius,int thickness,Block block) {
        for (BlockPos p:BlockPos.betweenClosed(c.offset(-radius,1-thickness,-radius),c.offset(radius,0,radius)))
            level.setBlock(p,block.defaultBlockState(),Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
    }

    private static Vec3 prepare(ServerPlayer player,Site site,int i,int v) {
        ServerLevel level=player.serverLevel();
        var c=new BlockPos(8+(i%7)*192,205,8+(i/7)*240);
        if(i==0 && v==0) {
            player.setGameMode(GameType.SPECTATOR);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,level.getServer());
            level.setDayTime(4300);
            level.setWeatherParameters(30000,0,false,false);
        }
        if (v==0) {
            System.out.println("TAS_GALLERY_BUILD "+site.name+" "+c);
            int zMax=site.name.equals("abyss")?6:2;
            int xMax=site.name.equals("delve")?5:2;
            if(site.name.equals("delve"))zMax=4;
            for(int x=-2;x<=xMax;x++)for(int z=-zMax;z<=zMax;z++)level.getChunkAt(c.offset(x*16,0,z*16));
            site.draw.accept(level,c);
        }
        double[] a=site.views;
        Vec3 eye=Vec3.atBottomCenterOf(c).add(a[v],a[v+1],a[v+2]);
        Vec3 dir=Vec3.atBottomCenterOf(c).add(a[v+3],a[v+4],a[v+5]).subtract(eye);
        float yaw=(float)Math.toDegrees(Math.atan2(-dir.x,dir.z));
        float pitch=(float)Math.toDegrees(Math.atan2(-dir.y,dir.horizontalDistance()));
        player.teleportTo(level,eye.x,eye.y-player.getEyeHeight(),eye.z,yaw,pitch);
        return eye;
    }

    private static void expect(boolean pass,String message) { if(!pass)throw new IllegalStateException(message); }

    public static boolean tick(Minecraft mc) {
        if(camera==null) {
            try {
                for (var group:List.of("Tower","Abyss","Skill","Myth","King","End","Trail","Waypoint"))
                    Class.forName("dev.theancientsouls.gallery."+group+"Sites").getMethod("collect").invoke(null);
                dev.theancientsouls.adventure.frontier.FrontierGallery.collect();
            } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
            expect(!sites.isEmpty(),"empty gallery");
            camera=mc.options.getCameraType();
            hide=mc.options.hideGui;
            fov=mc.options.fov().get();
            gamma=mc.options.gamma().get();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui=true;
            mc.options.fov().set(76);
            mc.options.gamma().set(1.0);
            NeoForge.EVENT_BUS.addListener(Gallery55::capture);
        }
        if(saved) {
            frames++;
            view+=6;
            if(view==sites.get(index).views.length){index++;view=0;}
            move=null;
            saved=false;
            stable=0;
        }
        if(index>=sites.size()){
            mc.options.hideGui=hide;
            mc.options.setCameraType(camera);
            mc.options.fov().set(fov);
            mc.options.gamma().set(gamma);
            System.out.println("TAS_GALLERY_OK sites="+sites.size()+" shots="+frames);
            return true;
        }
        if(move==null) {
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            move=server.submit(()->prepare(server.getPlayerList().getPlayer(id),sites.get(index),index,view));
        }
        if(move.isDone() && mc.player.getEyePosition().distanceToSqr(move.join())<0.04 &&
                mc.level.hasChunkAt(mc.player.blockPosition())) ready=++stable>=(view==0?34:11);
        return false;
    }

    private static void capture(RenderFrameEvent.Post e) {
        if(!ready)return;
        Minecraft mc=Minecraft.getInstance();
        if(mc.screen!=null || mc.getOverlay()!=null)return;
        ready=false;
        try(var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            var dir=Files.createDirectories(mc.gameDirectory.toPath().resolve("../verify55/gallery").normalize());
            image.writeToFile(dir.resolve(sites.get(index).name+"_"+(view/6)+".png"));
            saved=true;
        } catch(java.io.IOException e1) { throw new IllegalStateException(e1); }
    }
}
