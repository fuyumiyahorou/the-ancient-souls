package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.adventure.*;
import dev.theancientsouls.clienthud.AlmanacScreen;
import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.clienthud.PressureScreen;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.delve.*;
import dev.theancientsouls.ecology.RimeLurker;
import dev.theancientsouls.events.*;
import dev.theancientsouls.expedition.TrialSpire;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.realms.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenshotEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import org.lwjgl.glfw.GLFW;

/** Integrated server only. Synthetic site locations, real layout, activation, damage, receipts and network. */
final class AdventureCheck {
    private static final boolean WIDE=Boolean.getBoolean("tas.mapWide");
    private static final String LANG=Boolean.getBoolean("tas.uiEnglish")?"en":"zh";
    private static final String[] ROOMS={"delve","tide","ember","astral"};
    private static CompletableFuture<Void> pending;
    private static String capture;
    private static int step,ticks;
    private static BlockPos base,node,ridge;
    private static RimeLurker hunt;
    private static LocalPlayer previous;
    private static AdventureSync.Snapshot settled;
    private static int observed;

    private static void server(Minecraft mc,Consumer<ServerPlayer> task) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->task.accept(server.getPlayerList().getPlayer(id)));
    }

    private static void move(ServerPlayer p,ServerLevel level,BlockPos pos) {
        p.teleportTo(level,pos.getX()+.5,pos.getY(),pos.getZ()+.5,90,10);
        p.fallDistance=0;
        p.getAbilities().invulnerable=true;
        p.onUpdateAbilities();
    }

    private static void spire(ServerPlayer p) {
        var level=p.serverLevel();
        p.setGameMode(GameType.SURVIVAL);
        level.getServer().setDifficulty(Difficulty.NORMAL,true);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true,level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true,level.getServer());
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,level.getServer());
        level.setDayTime(18000);
        level.updateSkyBrightness();
        base=p.chunkPosition().getBlockAt(8,260,8);
        for (var pos:BlockPos.betweenClosed(base.offset(-6,-1,-6),base.offset(6,26,6)))
            level.setBlock(pos,(pos.getY()<=base.getY()?Blocks.DIRT:Blocks.AIR).defaultBlockState(),2);
        try {
            var build=TrialSpire.class.getDeclaredMethod("build",WorldGenLevel.class,BlockPos.class,int.class);
            build.setAccessible(true);
            expect(Boolean.TRUE.equals(build.invoke(null,level,base,1)),"spire placement");
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        move(p,level,base.above().east(2));
    }

    // Supply only the geometry metadata a structure piece would write, never the combat state.
    @SuppressWarnings("unchecked")
    private static void room(ServerPlayer p,int kind) {
        var server=p.serverLevel().getServer();
        node=base.east(kind==0?16:32).atY(kind<=1?250:205);
        var clip=BoundingBox.fromCorners(node.offset(-5,0,-5),node.offset(5,6,5));
        int r=kind==0?24:16;
        var center=node.offset(-r,1,r);
        var level=server.overworld();
        var tag=new CompoundTag();
        tag.putLong("Center",center.asLong());
        tag.putLong("LayoutSeed",711L);
        tag.putInt("Stage",3);
        tag.putInt("EntryY",center.getY()+8);
        if (kind==0) DelveLayout.build(level,clip,new DelveSite(center,3,711L));
        else {
            tag.putInt("Kind",kind);
            var realm=new RealmSite(center,kind,3,711L,center.offset(-16,8,-16));
            level=server.getLevel(realm.dimension());
            RealmLayout.build(level,clip,realm);
        }
        try {
            var site=(kind==0?DelveStructure.class:RealmStructure.class).getDeclaredField("SITE");
            site.setAccessible(true);
            var data=(Supplier<AttachmentType<CompoundTag>>)site.get(null);
            level.getChunkAt(node).setData(data.get(),tag);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        expect(level.getBlockState(node).is(Blocks.LODESTONE),"missing node "+kind);
        move(p,level,node.above());
        expect(AdventureSync.local(p).challenge().kind()==kind+2,"site not found "+kind);
    }

    private static void defeat(ServerPlayer p) {
        var state=AdventureSync.local(p).challenge();
        var mobs=p.serverLevel().getEntitiesOfClass(Mob.class,new AABB(p.blockPosition()).inflate(7),
                mob->mob.isAlive() && (state.tower()?mob.getPersistentData().contains("the_ancient_souls:spire_home")
                        :mob.getTags().contains("the_ancient_souls:delve_guard")));
        expect(!mobs.isEmpty() && mobs.size()==state.guards(),"guard count "+state+" / "+mobs.size());
        for (var mob:mobs) {
            mob.invulnerableTime=0;
            mob.hurt(p.damageSources().playerAttack(p),10000);
            expect(mob.isDeadOrDying(),"guard survived");
        }
        expect(AdventureSync.local(p).challenge().mask()==1,"missing seal "+state);
    }

    private static void platform(ServerPlayer p,BlockPos pos) {
        var level=p.serverLevel().getServer().overworld();
        for (var b:BlockPos.betweenClosed(pos.offset(-3,-1,-3),pos.offset(3,-1,3)))
            level.setBlock(b,Blocks.SEA_LANTERN.defaultBlockState(),2);
        move(p,level,pos);
    }

    private static void warning(ServerPlayer p) {
        var level=p.serverLevel();
        var chunk=p.chunkPosition();
        var server=level.getServer();
        try {
            server.getCommands().getDispatcher().execute("fillbiome "+chunk.getMinBlockX()+" 292 "+chunk.getMinBlockZ()
                    +" "+chunk.getMaxBlockX()+" 308 "+chunk.getMaxBlockZ()+" minecraft:frozen_peaks",
                    p.createCommandSourceStack().withPermission(2).withSuppressedOutput());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) { throw new IllegalStateException(e); }
        WorldPressure.record(level,"boss","trailui",3);
        expect(WorldEvents.start(level,ridge,EventKind.HUNT),"mountain warning "+ridge);
    }

    private static void strike(ServerPlayer p) {
        var level=p.serverLevel();
        level.getServer().getWorldData().overworldData().setGameTime(WorldEvents.current(level).start());
        PlayerState.permanent(p).putLong("hunt_echo_special",level.getGameTime());
        for (int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Items.STONE,64));
        p.inventoryMenu.broadcastChanges();
        hunt=RimeLurker.TYPE.get().create(level);
        hunt.setPos(ridge.west(2).getBottomCenter());
        EventHooks.finalizeMobSpawn(hunt,level,level.getCurrentDifficultyAt(ridge),MobSpawnType.NATURAL,null);
        expect(EventEncounters.id(hunt)==WorldEvents.current(level).id() && level.addFreshEntity(hunt),"hunt mark");
        hunt.setNoAi(true);
        expect(hunt.hurt(level.damageSources().playerAttack(p),2) && hunt.isAlive(),"first hit");
    }

    private static void shot(String name) {
        pending=new CompletableFuture<>();
        capture=name;
    }

    private static void frame(RenderFrameEvent.Post event) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        if (mc.getOverlay()!=null) return;
        var save=pending;
        Screenshot.grab(mc.gameDirectory,"adventure_"+LANG+"_"+capture+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                save.complete(null);
            else save.completeExceptionally(new IllegalStateException(message.getString()));
        });
        capture=null;
    }

    private static void pixels(ScreenshotEvent event) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        var image=event.getImage();
        int w=mc.getWindow().getGuiScaledWidth(), h=mc.getWindow().getGuiScaledHeight();
        boolean status=mc.screen instanceof EventStatusScreen;
        int x=status?(w-304)/2+12:21, y=status?(h-230)/2+82:h/2-20;
        int width=status?277:65;
        expect(image.getWidth()==(WIDE?1280:640) && image.getHeight()==(WIDE?720:480)
                && image.getWidth()==2*w && image.getHeight()==2*h,"incorrect frame size");
        int count=0, color=Panels.GOLD;
        for (int i=x*2;i<(x+width)*2;i++) for (int j=y*2;j<(y+10)*2;j++) {
            int pixel=image.getPixelRGBA(i,j);
            if (Math.abs((pixel&255)-(color>>16&255))<=3 && Math.abs((pixel>>8&255)-(color>>8&255))<=3
                    && Math.abs((pixel>>16&255)-(color&255))<=3) count++;
        }
        expect(count>=12,"missing rendered title "+capture+" pixels="+count);
        System.out.println("TAS_TRAIL_FRAME "+LANG+" "+capture+" "+image.getWidth()+"x"+image.getHeight()+" pixels="+count);
    }

    private static void click(Minecraft mc,int x) {
        expect(mc.screen.mouseClicked((mc.screen.width-304)/2+x,(mc.screen.height-230)/2+210,0),"button "+x);
    }

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        if (mc.player==null || mc.player.tickCount<30 || mc.getOverlay()!=null) return false;
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        var snapshot=AdventureSync.current(mc.player);
        var c=snapshot.challenge();
        var r=snapshot.rewards();
        var info=PlayerState.event(mc.player);
        expect(++ticks<360,"adventure timeout "+step+" "+mc.screen+" "+snapshot+" "+info);
        if (ticks<7) return false;
        if (step>=5 && step<=24) {
            int kind=(step-5)/5;
            switch ((step-5)%5) {
                case 0 -> {
                    if (kind>=2) previous=mc.player;
                    server(mc,p->room(p,kind));
                }
                case 1 -> {
                    if (c.kind()!=kind+2 || c.wing()!=0 || !ChallengeHud.visible()) return false;
                    expect(c.mask()==0 && c.guards()==0 && !c.locked(),"unvisited room "+c);
                    if (kind>=2) {
                        expect(previous!=mc.player && previous.getId()==mc.player.getId()
                                && previous.level().dimension()!=mc.player.level().dimension()
                                && AdventureSync.current(previous).challenge().kind()==0,"stale player at "+kind);
                        previous=null;
                        observed=0;
                    }
                    server(mc,p->expect(DelveBattle.activate(p,node),"activate "+kind));
                }
                case 2 -> {
                    boolean visible=c.kind()==kind+2 && c.guards()>0 && ChallengeHud.visible();
                    if (kind>=2 && observed>0)
                        expect(visible && settled==snapshot,"lost unchanged player snapshot at "+kind);
                    if (!visible) return false;
                    if (kind>=2) {
                        if (observed++==0) settled=snapshot;
                        if (observed<16) return false;
                        settled=null;
                        System.out.println("TAS_TRAIL_OWNER "+mc.player.getId()+" "+snapshot.dimension()+" stable="+observed);
                    }
                    shot(ROOMS[kind]);
                }
                case 3 -> server(mc,AdventureCheck::defeat);
                case 4 -> {
                    if (c.kind()!=kind+2 || c.guards()!=0 || c.mask()!=1 || !c.cleared()) return false;
                    if (kind==0) shot("seal");
                }
            }
        } else switch (step) {
            case 0 -> {
                if (mc.screen!=null) return false;
                NeoForge.EVENT_BUS.addListener(AdventureCheck::frame);
                NeoForge.EVENT_BUS.addListener(AdventureCheck::pixels);
                server(mc,AdventureCheck::spire);
            }
            case 1 -> {
                if (!c.tower() || c.floor()!=1 || c.guards()!=1 || !ChallengeHud.visible()) return false;
                shot("spire");
            }
            case 2 -> server(mc,AdventureCheck::defeat);
            case 3 -> {
                if (!c.tower() || !c.cleared() || c.guards()!=0) return false;
                server(mc,p->platform(p,base.west(16)));
            }
            case 4,26 -> {
                if (c.kind()!=0 || ChallengeHud.visible()) return false;
            }
            case 25 -> server(mc,p->{
                ridge=base.atY(300);
                platform(p,ridge);
            });
            case 27 -> server(mc,AdventureCheck::warning);
            case 28 -> {
                if (!info.getBoolean("warning") || !info.getBoolean("inside")) return false;
                expect(info.getInt("radius")>0 && info.getInt("centerX")==ridge.getX()
                        && info.getInt("centerZ")==ridge.getZ(),"personal circle");
                KeyMapping.click(dev.theancientsouls.clienthud.ClientKeys.JOURNAL.getKey());
            }
            case 29 -> {
                if (!(mc.screen instanceof dev.theancientsouls.clienthud.JournalScreen journal)) return false;
                expect(journal.mouseClicked(journal.width/2+72,journal.height/2-29,0),"journal calendar");
            }
            case 30 -> {
                expect(mc.screen instanceof AlmanacScreen,"calendar");
                click(mc,152);
            }
            case 31 -> {
                expect(mc.screen instanceof EventStatusScreen && info.getBoolean("warning")
                        && r.offer()!=null && r.status()==EventBounty.Status.NONE,"warning screen");
                shot("warning");
            }
            case 32 -> server(mc,AdventureCheck::strike);
            case 33 -> {
                if (r.status()!=EventBounty.Status.QUALIFIED || info.getBoolean("warning") || ticks<15) return false;
                expect(mc.screen instanceof EventStatusScreen,"contribution screen");
                shot("contribution");
            }
            case 34 -> server(mc,p->{
                hunt.invulnerableTime=0;
                hunt.hurt(p.damageSources().playerAttack(p),10000);
                expect(!hunt.isAlive() && AdventureSync.local(p).rewards().status()==EventBounty.Status.QUEUED,"debt");
            });
            case 35 -> {
                if (r.status()!=EventBounty.Status.QUEUED) return false;
                expect(r.pending().size()==1 && r.pending().getFirst().equals(r.offer()),"receipt detail");
                mc.screen.onClose();
                expect(mc.screen instanceof AlmanacScreen,"back to calendar");
                PressureScreen.open(mc.screen);
            }
            case 36 -> {
                if (!(mc.screen instanceof PressureScreen)) return false;
                click(mc,152);
            }
            case 37 -> {
                expect(mc.screen instanceof EventStatusScreen && r.pending().size()==1,"progress entry");
                shot("pending");
            }
            case 38 -> server(mc,p->{
                // The slain lurker drops ordinary loot too. Free a row on an isolated perch
                // so neither pickups nor hopper-like accessories can win the next free slot.
                platform(p,ridge.east(16));
                for (int i=9;i<18;i++) p.getInventory().setItem(i,ItemStack.EMPTY);
                p.inventoryMenu.broadcastChanges();
            });
            case 39 -> {
                if (r.status()!=EventBounty.Status.PAID || !r.pending().isEmpty()) return false;
                shot("paid");
            }
            case 40 -> {
                mc.screen.onClose();
                expect(mc.screen instanceof PressureScreen,"back to pressure");
                mc.setScreen(null);
                server(mc,p->{
                    var reward=WorldEvents.rules().reward(EventKind.HUNT);
                    expect(p.getInventory().countItem(reward.getItem())==reward.getCount(),"actual payment");
                    expect(WorldEvents.stop(p.serverLevel()),"stop hunt");
                });
            }
            case 41 -> {
                if (r.status()!=EventBounty.Status.NONE || r.offer()!=null) return false;
                System.out.println("TAS_TRAILUI_OK "+LANG+" wide="+WIDE+" spire delve tide ember astral exit warning qualified queued paid");
                return true;
            }
            default -> throw new IllegalStateException("step "+step);
        }
        step++;
        ticks=0;
        return false;
    }
}
