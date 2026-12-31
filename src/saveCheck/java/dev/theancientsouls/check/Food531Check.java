package dev.theancientsouls.check;

import dev.theancientsouls.clienthud.GuideScreen;
import dev.theancientsouls.food.harvest.HarvestTable;
import dev.theancientsouls.guide.Milestone;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Browse each real client recipe once. No inventory, recipe unlocks or OS cursor input. */
final class Food531Check {
    private static final String MOD="the_ancient_souls";
    private static final Set<String> SHOTS=Set.of("cooked_game_meat","cooked_stinger_tail","cooked_snare_bud",
            "cooked_drake_meat","bug_salad","tail_skewer","game_stew","bud_toast");
    private static final Set<String> seen=new HashSet<>();
    private static final List<String> raw=HarvestTable.wildIngredients();
    private static int index=-1, meals, roasts, shots;
    private static boolean rendered;
    private static String frame;
    private static CompletableFuture<Void> capture;
    private static double oldX,oldY;

    private static void draw(RenderFrameEvent.Post event) {
        var mc=Minecraft.getInstance();
        if (rendered || mc.getOverlay()!=null || !(mc.screen instanceof GuideScreen book)
                || book.selectedNode()!=Milestone.DISHES || book.recipeIndex()!=index) return;
        rendered=true;
        if (frame==null) return;
        capture=new CompletableFuture<>();
        var done=capture;
        Screenshot.grab(mc.gameDirectory,frame+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents tr && tr.getKey().equals("screenshot.success"))
                done.complete(null);
            else done.completeExceptionally(new IllegalStateException(message.getString()));
        });
        frame=null;
        shots++;
    }

    private static void cursor(Minecraft mc,double mx,double my) {
        try {
            var x=MouseHandler.class.getDeclaredField("xpos");
            var y=MouseHandler.class.getDeclaredField("ypos");
            x.setAccessible(true);
            y.setAccessible(true);
            x.setDouble(mc.mouseHandler,mx);
            y.setDouble(mc.mouseHandler,my);
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }

    // Inspect actual article geometry: localized headings can widen the diagram.
    private static void hoverResult(Minecraft mc,GuideScreen book) {
        try {
            var field=GuideScreen.class.getDeclaredField("layout");
            field.setAccessible(true);
            var layout=field.get(book);
            int[] coord=new int[3];
            int i=0;
            for (String name:List.of("recipeX","recipeY","recipeWidth")) {
                var method=layout.getClass().getDeclaredMethod(name);
                method.setAccessible(true);
                coord[i++]=(int)method.invoke(layout);
            }
            int x=42+coord[0]+56+(coord[2]-56)/2+14, y=32+coord[1]+51;
            cursor(mc,(x+.25)*mc.getWindow().getScreenWidth()/book.width,
                    (y+.25)*mc.getWindow().getScreenHeight()/book.height);
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }

    private static void tip(Minecraft mc,ItemStack item,String kind) {
        var tooltip=Screen.getTooltipFromItem(mc,item);
        var line=tooltip.stream().filter(c->c.getContents() instanceof TranslatableContents tr
                && tr.getKey().equals("harvest."+MOD+"."+kind)).findFirst()
                .orElseThrow(()->new IllegalStateException("missing "+kind+" on "+item));
        expect(!line.getString().contains(MOD) && !line.getString().contains("%s"),"untranslated "+line);
    }

    static boolean tick(Minecraft mc) {
        if (mc.player.tickCount<25) return false;
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (index<0) {
            if (mc.screen!=null) return false;
            mc.options.guiScale().set(2);
            mc.getWindow().setWindowed(640,480);
            mc.resizeDisplay();
            oldX=mc.mouseHandler.xpos();
            oldY=mc.mouseHandler.ypos();
            var book=GuideScreen.openAt(null,Milestone.DISHES);
            mc.setScreen(book);
            int n=book.recipeSteps();
            expect(book.width==320 && book.height==240 && raw.size()==11 && HarvestTable.wildRecipes().size()==25
                    && n==54,"cookbook size "+n);
            expect(book.mouseScrolled(251,120,0,1) && book.recipeIndex()==n-1,"backward wrap");
            expect(book.mouseScrolled(251,120,0,-1) && book.recipeIndex()==0,"forward wrap");
            NeoForge.EVENT_BUS.addListener(Food531Check::draw);
            index=0;
            return false;
        }
        if (!rendered || capture!=null && !capture.isDone()) return false;
        if (capture!=null) { capture.join(); capture=null; }
        var book=(GuideScreen)mc.screen;
        if (++index==book.recipeSteps()) {
            expect(meals==41 && roasts==11 && seen.size()==53 && shots==SHOTS.size()
                    && seen.containsAll(SHOTS) && seen.containsAll(HarvestTable.wildRecipes())
                    && seen.contains("heart_pie"),"incomplete food coverage "+seen);
            cursor(mc,oldX,oldY);
            book.onClose();
            System.out.println("TAS_FOOD531_OK pages="+index+" dishes="+meals+" roasts="+roasts
                    +" pie=1 shots="+shots+" lang="+mc.getLanguageManager().getSelected());
            return true;
        }
        expect(book.mouseScrolled(251,120,0,-1) && book.recipeIndex()==index,"wheel page "+index);
        rendered=false;
        var product=book.recipeProduct();
        var id=BuiltInRegistries.ITEM.getKey(product.getItem());
        var path=id.getPath();
        expect(id.getNamespace().equals(MOD) && seen.add(path) && !product.getHoverName().getString().contains(MOD),
                "invalid product "+index+" "+id);
        if (path.startsWith("cooked_")) {
            String source=path.substring(7);
            expect(raw.contains(source),"raw food "+source);
            var input=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD,source)).getDefaultInstance();
            expect(!input.isEmpty() && !input.getHoverName().getString().contains(MOD),"missing input "+source);
            tip(mc,input,"wild");
            roasts++;
        } else if (path.equals("heart_pie")) tip(mc,product,"heart_pie");
        else {
            tip(mc,product,"meal");
            meals++;
        }
        if (index==53) expect(path.equals("bud_toast"),"last dish "+path);
        if (SHOTS.contains(path)) {
            // Keep the actual slots visible on recipe examples. Two additional plates show the tooltip.
            if (path.equals("cooked_drake_meat") || path.equals("bug_salad")) hoverResult(mc,book);
            else cursor(mc,1,1);
            frame="food531_"+(mc.getLanguageManager().getSelected().startsWith("en")?"en":"zh")+"_"+path;
        } else cursor(mc,1,1);
        return false;
    }
}
