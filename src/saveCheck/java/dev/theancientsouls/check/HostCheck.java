package dev.theancientsouls.check;

import dev.theancientsouls.curse.host.CursedHost;
import dev.theancientsouls.curse.king.UndeadKing;
import dev.theancientsouls.illager.king.WarKing;
import dev.theancientsouls.end.army.EndLegion;
import dev.theancientsouls.myth.king.DragonKing;
import dev.theancientsouls.myth.king.DragonCourt;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.clientmap.ParchmentScreen;
import dev.theancientsouls.clientmap.MapSurvey;
import java.lang.reflect.Method;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Fixed gallery in the disposable smoke-test save. Exercise the registered renderers at native size. */
public final class HostCheck {
    private static final String[] SUBJECTS={"vampire_lord","blood_thrall","hollow_knight","bound_armor",
            "moon_wolf","feral_wolf","undead_king","war_king"};
    private record Frame(int id, BlockPos center, Vec3 eye, String name, float yaw, boolean windup) {}
    private static CompletableFuture<Frame> setup;
    private static CompletableFuture<Void> saved;
    private static CameraType camera;
    private static int index, fov, ticks, stable;
    private static boolean hidden, ready;
    private static double gamma;
    private static volatile Mob casting;
    private static final String[] LEGION={"end_monarch","end_soldier","end_construct"};
    private static boolean legion;
    private static boolean dragon;
    private static CompletableFuture<Void> awaken;
    private static Vec3 mapOrigin;
    private static int pinCount;
    public static boolean dragonking(Minecraft mc) {
        dragon=true;
        return tick(mc);
    }

    public static boolean legion(Minecraft mc) {
        legion=true;
        return tick(mc);
    }

    public static boolean tick(Minecraft mc) {
        if ((mc.screen != null && !(dragon && index==3 && mc.screen instanceof ParchmentScreen)) || mc.getOverlay() != null) return false;
        if (camera == null) {
            if (mc.player.tickCount < 25) return false;
            camera = mc.options.getCameraType();
            fov = mc.options.fov().get();
            gamma = mc.options.gamma().get();
            hidden = mc.options.hideGui;
            mc.getWindow().setWindowed(1280, 720);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = true;
            mc.options.gamma().set(.85);
            mc.options.fov().set(32);
            NeoForge.EVENT_BUS.addListener(HostCheck::capture);
            NeoForge.EVENT_BUS.addListener(HostCheck::hold);
        }
        mc.getToasts().clear();
        if (saved != null) {
            if (!saved.isDone()) return false;
            saved.join();
            saved = null;
            ticks = stable = 0;
            if (++index == (dragon?4:3*(legion?LEGION:SUBJECTS).length)) {
                if (dragon) mc.setScreen(null);
                mc.options.setCameraType(camera);
                mc.options.hideGui = hidden;
                mc.options.gamma().set(gamma);
                mc.options.fov().set(fov);
                casting=null;
                System.out.println((dragon?"TAS_DRAGON_ART_OK":legion?"TAS_LEGION_ART_OK":"TAS_HOST_ART_OK")+" shots="+index+" poses=front,side,action");
                return true;
            }
        }
        expect(++ticks<350,"host frame timeout "+index+" stable="+stable);
        if (dragon && index==3) return map(mc);
        if (ticks==1) {
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            var previous=setup==null?null:setup.join();
            int shot=index;
            setup=server.submit(()->prepare(server.getPlayerList().getPlayer(id),shot,previous));
            return false;
        }
        if (!setup.isDone()) return false;
        Frame frame=setup.join();
        ready=false;
        if (mc.player.getEyePosition().distanceToSqr(frame.eye)>.04 || mc.level.isEmptyBlock(frame.center.below())
                || !(mc.level.getEntity(frame.id) instanceof Mob subject) || !steady(subject,frame)) {
            stable=0;
            return false;
        }
        if (++stable<(index==0?50:14) || !acted(subject,frame)) return false;
        if (index%3==0) MobPixelCheck.verify(mc,frame.id);
        if (frame.windup) MobPixelCheck.alternate(mc,subject);
        ready=true;
        return false;
    }

    private static boolean map(Minecraft mc) {
        if (awaken==null) {
            var server=mc.getSingleplayerServer();
            var id=mc.player.getUUID();
            var previous=setup.join();
            mc.options.hideGui=false;
            awaken=server.submit(()->{
                expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"foreign map save");
                var player=server.getPlayerList().getPlayer(id);
                var level=player.serverLevel();
                casting=null;
                level.getEntity(previous.id).discard();
                player.setGameMode(GameType.CREATIVE);
                player.getAbilities().flying=true;
                player.onUpdateAbilities();
                for(var name:new String[]{"permafrost_drake","cataclysm_drake","tempest_drake"})
                    WorldPressure.record(level,"boss",name,4);
            });
            return false;
        }
        if (!awaken.isDone()) return false;
        awaken.join();
        var site=DragonCourt.marker(mc.getConnection(),mc.level);
        if (site==null || mc.player.isSpectator() || !MapSurvey.ready()) return false;
        if (mc.screen==null) {
            ParchmentScreen.open(null);
            expect(mc.screen instanceof ParchmentScreen,"cannot open dragon map");
            var map=(ParchmentScreen)mc.screen;
            pinCount=MapSurvey.pins().size();
            mapOrigin=mc.player.position();
            expect(!MapSurvey.explored(site.getX(),site.getZ()),"foreign terrain loaded");
            expect(map.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_G,0,0),"G not handled");
        }
        var map=(ParchmentScreen)mc.screen;
        expect(map.centerX()==site.getX() && map.centerZ()==site.getZ() && !map.editing()
                && pinCount==MapSurvey.pins().size() && !MapSurvey.explored(site.getX(),site.getZ())
                && mc.player.position().distanceToSqr(mapOrigin)<1,"marker unlocked land, moved the player or added a pin");
        if (++stable==18) {
            System.out.println("TAS_CROWN_MAP x="+site.getX()+" z="+site.getZ()+" pins="+pinCount+" explored=false");
            ready=true;
        }
        return false;
    }

    private static boolean steady(Mob subject,Frame frame) {
        return subject.isAlive() && !subject.isInvisible() && Math.abs(Mth.wrapDegrees(subject.yBodyRot-frame.yaw))<4;
    }

    private static boolean acted(Mob mob,Frame frame) {
        if (!frame.windup) return true;
        if (mob instanceof DragonKing king) return king.posture(0)!=0 && king.posture(1)!=0 && king.posture(2)!=0;
        if (mob instanceof EndLegion l) return EndLegion.officer(l)?l.move()==EndLegion.Move.CUT:mob.attackAnim>=.16f;
        if (mob instanceof CursedHost host) return host.kind.boss?host.windup()>0:mob.attackAnim>=.16f;
        if (mob instanceof WarKing king) return king.move()==WarKing.Move.CLEAVE && king.moveAge()==15;
        return mob instanceof UndeadKing king && king.move()==UndeadKing.Move.SUMMON && king.moveAge()==16;
    }

    private static void capture(RenderFrameEvent.Post event) {
        if (!ready) return;
        var mc=Minecraft.getInstance();
        if (dragon && index==3 && mc.screen instanceof ParchmentScreen) {
            ready=false;
            photograph(mc,"host_dragon_court");
            return;
        }
        if (mc.screen!=null || mc.getOverlay()!=null || mc.level==null) return;
        var frame=setup.join();
        if (!(mc.level.getEntity(frame.id) instanceof Mob subject) || !steady(subject,frame) || !acted(subject,frame)) return;
        ready=false;
        System.out.println("TAS_HOST_FRAME "+frame.name+" yaw="+subject.yBodyRot+" swing="+subject.attackAnim);
        photograph(mc,frame.name);
    }

    private static void photograph(Minecraft mc,String name) {
        var result=new CompletableFuture<Void>();
        saved=result;
        Screenshot.grab(mc.gameDirectory,name+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents text && text.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
    }

    private static Frame prepare(ServerPlayer player,int shot,Frame previous) {
        var world=player.serverLevel();
        expect(SaveCheck.WORLD_LABEL.equals(world.getServer().getWorldData().getLevelName()),"foreign save");
        var center=previous==null?player.chunkPosition().getBlockAt(8,248,8):previous.center;
        if (previous==null) {
            player.setGameMode(GameType.SPECTATOR);
            world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,world.getServer());
            world.setWeatherParameters(6000,0,false,false);
            world.setDayTime(4400);
            world.updateSkyBrightness();
            gallery(world,center);
        }
        casting=null;
        int pose=shot%3;
        var id=dragon?"elemental_dragon_king":(legion?LEGION:SUBJECTS)[shot/3];
        String name="host_"+id+(pose==0?"":pose==1?"_turn":"_action");
        float yaw=pose==0?16:pose==1?-84:-28;
        Mob mob=previous==null?null:(Mob)world.getEntity(previous.id);
        if (previous!=null) expect(mob!=null && mob.isAlive(),"lost "+previous.name);
        if (pose==0) {
            if (mob!=null) mob.discard();
            mob=switch(id) {
                case "elemental_dragon_king" -> DragonKing.TYPE.get().create(world);
                case "undead_king" -> UndeadKing.create(world);
                case "war_king" -> WarKing.create(world);
                case "end_monarch","end_soldier","end_construct" -> EndLegion.create(world,center,id);
                default -> CursedHost.create(world,center,id);
            };
            expect(mob!=null && BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath().equals(id),"wrong "+id);
            mob.setNoAi(true);
            mob.setPersistenceRequired();
            mob.moveTo(center.getX()+.5,center.getY(),center.getZ()+.5,yaw,0);
        }
        mob.setYRot(yaw);
        mob.setYBodyRot(yaw);
        mob.setYHeadRot(yaw);
        if (pose==2) casting=mob;
        if (pose==0) expect(world.addFreshEntity(mob),"cannot stage "+name);
        boolean tall=!(mob instanceof CursedHost);
        double distance=dragon?14:(tall?6.6:4.9)+(pose==2?.65:0);
        double rise=dragon?1.85:.28;
        Vec3 eye=center.getBottomCenter().add(0,(dragon?2.35:tall?1.58:1.05)+rise,distance);
        player.teleportTo(world,eye.x,eye.y-player.getEyeHeight(),eye.z,180,(float)Math.toDegrees(Math.atan2(rise,distance)));
        return new Frame(mob.getId(),center,eye,name,yaw,pose==2);
    }

    // Keep a real server-side swing for guards. Freeze only the synchronized pose channels for scripted casts.
    private static void hold(EntityTickEvent.Post event) {
        Mob actor=casting;
        if (actor==null || event.getEntity()!=actor) return;
        try {
            if (actor instanceof DragonKing king) {
                var aim=DragonKing.class.getDeclaredMethod("aim",int.class,int.class);
                aim.setAccessible(true);
                for (int i=0;i<3;i++) aim.invoke(king,i,((i-1)*18<<16) | ((i==1?19:4)<<8) | 24);
                return;
            }
            if (actor instanceof CursedHost host && !host.kind.boss) {
                if (host.tickCount%8==0) host.swing(InteractionHand.MAIN_HAND,true);
                return;
            }
            if (actor instanceof EndLegion l) {
                if (EndLegion.officer(l)) {
                    var pose=EndLegion.class.getDeclaredMethod("pose",EndLegion.Move.class,int.class);
                    pose.setAccessible(true);
                    pose.invoke(l,EndLegion.Move.CUT,15);
                } else if (l.tickCount%8==0) l.swing(InteractionHand.MAIN_HAND,true);
                return;
            }
            Method method;
            if (actor instanceof CursedHost host) {
                method=CursedHost.class.getDeclaredMethod("pose",int.class);
                method.setAccessible(true);
                method.invoke(actor,host.kind.faction==1?13:10);
            } else {
                Object action=actor instanceof WarKing?WarKing.Move.CLEAVE:UndeadKing.Move.SUMMON;
                method=actor.getClass().getDeclaredMethod("pose",action.getClass(),int.class);
                method.setAccessible(true);
                method.invoke(actor,action,actor instanceof WarKing?15:16);
            }
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("Cannot freeze host frame",e); }
    }

    private static void gallery(ServerLevel world, BlockPos center) {
        for (int x = -8; x < 8; x++) for (int z = -7; z < 8; z++) {
            boolean rim = Math.max(Math.abs(x), Math.abs(z)) == 4;
            var floor = rim ? Blocks.POLISHED_TUFF : Blocks.TUFF_BRICKS;
            world.setBlock(center.offset(x, -1, z), floor.defaultBlockState(), 2);
            if (z != -6 && !(z == -5 && Math.abs(x) == 4)) continue;
            for (int y = 0; y <= 7; y++) {
                var block = z == -6 ? Blocks.POLISHED_DEEPSLATE : y == 2 ? Blocks.OCHRE_FROGLIGHT
                        : y == 1 || y == 3 ? Blocks.CHISELED_TUFF : Blocks.TUFF_BRICKS;
                world.setBlock(center.offset(x, y, z), block.defaultBlockState(), 2);
            }
        }
    }
}


