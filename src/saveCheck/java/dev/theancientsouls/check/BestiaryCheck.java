package dev.theancientsouls.check;

import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.bestiary.Bestiary;
import dev.theancientsouls.bestiary.BestiarySync;
import dev.theancientsouls.clienthud.BestiaryScreen;
import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.core.PlayerState;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import static dev.theancientsouls.check.SaveCheck.expect;

/** Hidden, disposable client. One real personal unlock before seeding an all-model gallery. */
final class BestiaryCheck {
    private static final String LANG=Boolean.getBoolean("tas.uiEnglish")?"en":"zh";
    private static final List<String> failed=new ArrayList<>();
    private static int step,ticks,index,beforeTurn;
    private static CompletableFuture<Void> pending;
    private static String capture;

    private static void server(Minecraft mc,Consumer<ServerPlayer> work) {
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        pending=server.submit(()->{
            expect(SaveCheck.WORLD_LABEL.equals(server.getWorldData().getLevelName()),"disposable bestiary only");
            work.accept(server.getPlayerList().getPlayer(id));
        });
    }

    private static void gallery(ServerPlayer player) {
        var permanent=PlayerState.permanent(player);
        var book=permanent.getCompound("bestiary");
        expect(book.getCompound("zombie").getInt("kills")==1,"real zombie kill not saved");
        for (var entry:Bestiary.entries()) if (!book.contains(entry.id())) {
            var row=new CompoundTag();
            row.putInt("kills",1);
            row.putBoolean("firstDefeated",true);
            row.putInt("variants",(entry.boss()?16:1)|(entry.subtype()?32:0));
            book.put(entry.id(),row);
        }
        permanent.put("bestiary",book);
    }

    private static void kill(ServerPlayer player) {
        expect(!player.isCreative() && !player.isSpectator(),"survival test");
        var mob=EntityType.ZOMBIE.create(player.serverLevel());
        mob.setPos(player.getX()+1,player.getY(),player.getZ());
        mob.setNoAi(true);
        expect(player.serverLevel().addFreshEntity(mob),"zombie spawn");
        mob.hurt(player.damageSources().playerAttack(player),5000f);
        expect(mob.isDeadOrDying(),"zombie kill");
    }

    private static void shoot(String name) {
        Minecraft.getInstance().getToasts().clear();
        pending=new CompletableFuture<>();
        capture=name;
    }

    private static void frame(RenderFrameEvent.Post event) {
        if (capture==null) return;
        var mc=Minecraft.getInstance();
        if (mc.getOverlay()!=null) return;
        String name=capture;
        capture=null;
        try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            expect(image.getWidth()==640 && image.getHeight()==480 && mc.screen.width==320
                    && mc.screen.height==240,"bestiary narrow screen");
            var dir=Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots"));
            image.writeToFile(dir.resolve("bestiary_"+LANG+"_"+name+".png"));
            if (!name.equals("status")) {
                var book=(BestiaryScreen)mc.screen;
                if (name.equals("locked")) {
                    expect(book.selectedId().isEmpty() && !book.previewReady(),"locked model leaked");
                } else {
                    var r=book.previewBox();
                    var b=book.modelBounds();
                    boolean fits=b.width()>0 && b.height()>0 && b.left()>=r.left()+2 && b.right()<=r.right()-2
                            && b.top()>=r.top()+2 && b.bottom()<=r.bottom()-2;
                    int count=0,edge=0,pixels=1;
                    for (int y=r.top()*2+2;y<r.bottom()*2-2;y++) for (int x=r.left()*2;x<r.right()*2;x++) {
                        int pixel=image.getPixelRGBA(x,y)&0xffffff;
                        pixels=31*pixels+pixel;
                        if (pixel==0x202020) continue;
                        count++;
                        if (x<r.left()*2+4 || x>=r.right()*2-4 || y<r.top()*2+4 || y>=r.bottom()*2-4) edge++;
                    }
                    if (name.equals("before_turn")) beforeTurn=pixels;
                    if (name.equals("rotated")) expect(beforeTurn!=pixels,"drag did not change the actual preview");
                    boolean ok=book.previewReady() && fits && count>8 && edge==0;
                    System.out.println("BESTIARY "+LANG+" "+name+" rendered="+ok+" pixels="+count+
                            " clipped="+edge+" geometry="+b+" box="+r+" pages="+book.detailPages());
                    if (!ok) failed.add(name);
                }
            }
            pending.complete(null);
        } catch (IOException|RuntimeException|AssertionError error) {
            pending.completeExceptionally(error);
        }
    }

    private static void rebind(InputConstants.Type type,int code) {
        ClientKeys.BESTIARY.setKey(type.getOrCreate(code));
        KeyMapping.resetMapping();
        KeyMapping.click(ClientKeys.BESTIARY.getKey());
    }

    private static void count(BestiaryScreen book,int column,Predicate<Bestiary.Entry> test) {
        book.filter(column).onPress();
        expect(book.results()==Bestiary.entries().stream().filter(test).count(),"bestiary filter "+column);
    }

    private static void filters(BestiaryScreen book) {
        for (var dim:List.of("overworld","nether","end","abyss"))
            count(book,1,e->e.dimension().equals(dim));
        count(book,1,e->true);
        for (var tier:List.of("wild","elite","boss","myth"))
            count(book,2,e->e.tier().equals(tier));
        count(book,2,e->true);
        for (var affinity:Affinity.values()) count(book,3,e->e.affinities().contains(affinity));
        count(book,3,e->true);
        count(book,1,e->e.dimension().equals("overworld"));
        count(book,2,e->e.dimension().equals("overworld") && e.tier().equals("wild"));
        for (int col=1;col<=2;col++) for (int i=0;i<4;i++) book.filter(col).onPress();
        expect(book.results()==Bestiary.entries().size(),"filter reset");
        String first=book.selectedId();
        expect(book.keyPressed(GLFW.GLFW_KEY_PAGE_DOWN,0,0) && !book.selectedId().equals(first),"list next");
        expect(book.mouseScrolled(20,110,0,1) && book.selectedId().equals(first),"list scroll back");
    }

    private static void status(Minecraft mc) {
        var status=mc.screen;
        expect(status.getClass().getSimpleName().equals("StatusScreen")
                && status.mouseClicked(status.width/2,status.height/2+96,0),"H journal");
        var parent=mc.screen;
        expect(parent instanceof dev.theancientsouls.clienthud.JournalScreen,"journal screen");
        var entry=parent.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.getMessage().getContents() instanceof TranslatableContents t
                        && t.getKey().equals("journal.the_ancient_souls.bestiary")).findFirst().orElseThrow();
        expect(entry.getMessage().getString().contains(ClientKeys.bestiary().getString()),"journal binding");
        entry.onPress();
        expect(mc.screen instanceof BestiaryScreen && mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0)
                && mc.screen==parent,"journal return");
        parent.onClose();
        expect(mc.screen==status,"H return");
        status.onClose();
    }

    static boolean tick(Minecraft mc,boolean reopen) {
        if (Boolean.getBoolean("tas.adultAudit")) return AdultAudit.tick(mc);
        expect(++ticks<3600,"bestiary timeout "+step+" "+index+" "+mc.screen);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        var book=mc.screen instanceof BestiaryScreen b?b:null;
        int total=Bestiary.entries().size();
        switch (step) {
            case 0 -> {
                if (mc.screen!=null || ticks<15 || mc.getOverlay()!=null) return false;
                NeoForge.EVENT_BUS.addListener(BestiaryCheck::frame);
                expect(ClientKeys.BESTIARY.matches(GLFW.GLFW_KEY_K,0),"K binding");
                for (var key:mc.options.keyMappings) if (key!=ClientKeys.BESTIARY)
                    expect(!ClientKeys.BESTIARY.same(key),"K conflict "+key.getName());
                KeyMapping.click(ClientKeys.BESTIARY.getKey());
            }
            case 1 -> {
                if (book==null || !BestiarySync.ready() || book.results()!=total) return false;
                if (reopen) {
                    if (book.unlocked()!=total) return false;
                    expect(BestiarySync.kills("zombie")==1 && BestiarySync.variants("zombie")!=0
                            && book.select("zombie"),"reopened zombie");
                    shoot("reopen");
                    step=16;
                    return false;
                }
                expect(book.unlocked()==0 && !book.select("zombie") && book.selectedKills()==null
                        && book.stageLabel().isEmpty(),"fresh journal");
                book.searchBox().setValue("zombie");
                expect(book.results()==0,"unseen name oracle");
                book.searchBox().setValue("");
                for (var affinity:Affinity.values()) count(book,3,e->false);
                count(book,3,e->true);
                shoot("locked");
            }
            case 2 -> {
                expect(book.keyPressed(GLFW.GLFW_KEY_K,0,0) && mc.screen==null,"close K");
                rebind(InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_I);
            }
            case 3 -> {
                if (book==null) return false;
                book.keyPressed(GLFW.GLFW_KEY_K,0,0);
                expect(mc.screen==book && book.keyPressed(GLFW.GLFW_KEY_I,0,0) && mc.screen==null,"rebind I");
                rebind(InputConstants.Type.MOUSE,3);
            }
            case 4 -> {
                if (book==null) return false;
                expect(book.mouseClicked(0,0,3) && mc.screen==null,"mouse close");
                ClientKeys.BESTIARY.setToDefault();
                KeyMapping.resetMapping();
                KeyMapping.click(ClientKeys.STATUS.getKey());
            }
            case 5 -> {
                if (mc.screen==null) return false;
                shoot("status");
            }
            case 6 -> {
                status(mc);
                KeyMapping.click(ClientKeys.BESTIARY.getKey());
            }
            case 7 -> {
                if (book==null || !BestiarySync.ready()) return false;
                server(mc,BestiaryCheck::kill);
            }
            case 8 -> {
                if (book.unlocked()!=1) return false;
                expect(BestiarySync.kills("zombie")==1,"absolute delta");
                count(book,0,e->e.id().equals("zombie"));
                count(book,0,e->!e.id().equals("zombie"));
                count(book,0,e->true);
                for (var query:List.of("僵尸","ZoMbIe","诅咒","CURSE",Bestiary.byId("zombie").habitat().getString())) {
                    book.searchBox().setValue(query);
                    expect(book.results()==1 && book.select("zombie"),"personal search "+query);
                }
                book.searchBox().setValue("");
                expect(book.select("zombie"),"zombie");
                shoot("delta");
            }
            case 9 -> {
                book.onClose();
                server(mc,BestiaryCheck::gallery);
            }
            case 10 -> KeyMapping.click(ClientKeys.BESTIARY.getKey());
            case 11 -> {
                if (book==null || !BestiarySync.ready() || book.unlocked()!=total) return false;
                if (index==0) filters(book);
                if (index<total) {
                    var id=Bestiary.entries().get(index++).id();
                    expect(book.select(id) && book.selectedId().equals(id),"gallery selection "+id);
                    boolean abyss=Bestiary.byId(id).dimension().equals("abyss");
                    String seals=LANG.equals("zh")?"魂印开门":"Seals";
                    expect(!book.stageLabel().isBlank() && abyss==book.stageLabel().equals(seals),"entry gate "+id);
                    shoot(id);
                    return false;
                }
                expect(book.select("ender_dragon"),"dragon selection");
                shoot("before_turn");
            }
            case 12 -> {
                var r=book.previewBox();
                int x=r.left()+16,y=r.top()+20;
                expect(book.mouseClicked(x,y,0) && book.mouseDragged(x+52,y+15,0,52,15),"dragon turn");
                book.mouseReleased(x+52,y+15,0);
                shoot("rotated");
            }
            case 13 -> {
                // Dedicated layout stress fixture, after the entire normal gallery has been captured.
                book.onClose();
                server(mc,player->{
                    var record=PlayerState.permanent(player).getCompound("bestiary").getCompound("ender_dragon");
                    record.putInt("kills",Integer.MAX_VALUE);
                    record.putInt("variants",63);
                });
            }
            case 14 -> KeyMapping.click(ClientKeys.BESTIARY.getKey());
            case 15 -> {
                if (book==null || !BestiarySync.ready() || book.unlocked()!=total) return false;
                expect(book.select("ender_dragon") && BestiarySync.kills("ender_dragon")==Integer.MAX_VALUE
                        && BestiarySync.variants("ender_dragon")==63,"saturated count fixture");
                var display=book.selectedKills();
                expect(display.badge().equals(LANG.equals("zh")?"21.4亿":"2.1B")
                        && display.caption().contains(display.badge())
                        && display.hint().getString().contains(Integer.toString(Integer.MAX_VALUE)),
                        "compact and exact kill labels "+display);
                expect(mc.font.width(display.badge())<=40 && mc.font.width(display.caption())<=display.captionWidth()
                        && display.iconSize()>=8 && display.captionWidth()+2+6*display.iconSize()
                        +(book.detailPages()>1?59:0)<=book.previewBox().width()+66,"six-badge layout "+display);
                shoot("max_count");
            }
            case 16 -> {
                expect(failed.isEmpty(),"bestiary rendering failures "+failed);
                book.onClose();
                System.out.println("BESTIARY "+LANG+" total="+total+" gallery="+index+" reopen="+reopen+
                        " zombie="+BestiarySync.kills("zombie"));
                return true;
            }
            default -> throw new IllegalStateException();
        }
        step++;
        return false;
    }
}
