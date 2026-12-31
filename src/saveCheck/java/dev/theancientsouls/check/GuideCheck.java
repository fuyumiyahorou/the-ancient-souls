package dev.theancientsouls.check;

import static dev.theancientsouls.check.SaveCheck.expect;
import static dev.theancientsouls.guide.Milestone.*;
import com.mojang.blaze3d.platform.InputConstants;
import dev.theancientsouls.clienthud.AlmanacScreen;
import dev.theancientsouls.clienthud.BalanceScreen;
import dev.theancientsouls.clienthud.GuideScreen;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.food.harvest.HarvestTable;
import dev.theancientsouls.materials.Materials;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.lwjgl.glfw.GLFW;

/** Read all chapters before doing anything. Then earn distant milestones out of order with the guide closed. */
final class GuideCheck {
    private static final boolean EN = Boolean.getBoolean("tas.uiEnglish");
    private static final String[] TABS = {"tools","camp","forge","life","trails","worlds",
            "frontier","ruins","growth","tiers","events",
            "journey","empires","flightpaths","pantry","gates"};
    private static final Milestone[][] ROUTES = {
        {STONE,FIBER,TABLE,AXE,PICK,WOOD,IRON}, {CLAY,FLASK,FIRE,WATER,CLEAN,BED,MEAL},
        {BRONZE,STEEL,SWORD,MAIL,LEDGER,RUNE,RECYCLE}, {BANDAGE,TREAT,SOUL,SKILL,PERK,CHARM,MEMORIAL},
        {PACK,MAP,WAYSTONE,TRAVEL,HORN,FROST,SCALE}, {NETHER,EMBER,EMBERSTEEL,END,CRYSTAL,WING,GUARDIAN},
        {PRESSURE,ORES,SPIRE}, {MAZE,SANCTUM,CITADEL,COURT}, {POTENTIAL,FRAMES,SETS},
        {STANDARD,ADVANCED,PINNACLE}, {HUNT,TIDE,DRIFT},
        {STAGES,CREDIT,AFFINITIES,SLAYERS,SEVEN_ORES,WINGSITES,BLOOD_MOON,LOCAL_EVENTS},
        {SIEGE,WAR_KING,TRIBES,GOLD_COURT,MARSHAL,TOMBS,OUTER,DRAGON},
        {HUNTERS,INFERNAL,EAST,WEST,ELDER_DRAKES,KING_HEADS,TAMING,FLIGHT},
        {BLUEPRINTS,FITTINGS,REGALIA,GREATER_RUNES,RELICS,CROPS,DISHES,VITALITY},
        {SEALS,ARCHIVE,GATE,DARK_MAP,VANGUARD,REARGUARD,FRAGMENT,FINALE}
    };
    private static int chapter=ROUTES.length-1, remaining;
    private static final java.util.Set<Milestone> visited = java.util.EnumSet.noneOf(Milestone.class);
    private static final long LAST = WING.bit()|IRON.bit();
    private static final long FINISH = LAST|FLASK.bit()|CLEAN.bit()|STONE.bit()|FIBER.bit()|AXE.bit();
    private static int stage, ticks, entries, pages, charts, rendered;
    private static int figure = -1;
    private static boolean drawn, covered;

    private static void checkAlloyFigure(GuideScreen view, Milestone node) {
        String[] sequence = switch (node) {
            case STEEL -> new String[]{"steel_blend","steel_ingot","frost_flux","violet_steel_blend",
                    "violet_steel_ingot","dark_steel_blend","dark_steel_ingot","steel_grip","steel_long_shaft","steel_short_grip"};
            case FROST -> new String[]{"frost_flux","frost_iron_blend","frost_iron_ingot",
                    "frost_iron_grip","frost_iron_long_shaft","frost_iron_short_grip"};
            case EMBERSTEEL -> new String[]{"frost_flux","ember_steel_blend","ember_steel_ingot"};
            case CRYSTAL -> new String[]{"white_gold_blend","white_gold_ingot","red_gold_blend","red_gold_ingot",
                    "violet_gold_blend","violet_gold_ingot","dark_gold_blend","dark_gold_ingot"};
            default -> null;
        };
        if (sequence == null) return;
        var product = view.recipeProduct();
        var expected = sequence[view.recipeIndex()];
        int count = expected.endsWith("_gold_blend") ? 2 : expected.endsWith("_blend") ? 4 : 1;
        expect(BuiltInRegistries.ITEM.getKey(product.getItem()).equals(
                ResourceLocation.fromNamespaceAndPath("the_ancient_souls",expected)) && product.getCount()==count,
                "alloy figure "+node+" "+view.recipeIndex()+" expected "+count+" "+expected+" got "+product);
    }

    private static void afterRender(net.neoforged.neoforge.client.event.ScreenEvent.Render.Post event) {
        if (stage==6 && event.getScreen() instanceof GuideScreen view && view.selectedNode()!=null
                && view.recipeIndex()==figure) drawn=true;
    }

    // One step per completed frame, even when several client ticks precede a single render.
    private static boolean waitForFigures(Minecraft mc, Milestone node) {
        if (!drawn) return true;
        var view=screen(mc);
        int total=view.recipeSteps();
        if (covered) return false;
        if (figure>=0) {
            checkAlloyFigure(view,node);
            rendered++;
        }
        if (total>1) {
            int w=Math.min(436,view.width-8);
            int next=(figure+1)%total;
            expect(view.mouseScrolled((view.width+w)/2-65,view.height/2,0,-1)
                    && view.recipeIndex()==next, "unreachable figure "+next+" of "+node);
            if (next!=0) {
                drawn=false;
                figure=next;
                ticks=1;
                return true;
            }
        }
        if (figure>=0 && total>1) {
            covered=true;
            showExample(mc,node);
            figure=view.recipeIndex();
            drawn=false;
            ticks=1;
            return true;
        }
        return false;
    }
    private static CompletableFuture<Void> pending;

    private static void server(Minecraft mc, Consumer<ServerPlayer> step) {
        var id = mc.player.getUUID();
        var server = mc.getSingleplayerServer();
        pending = server.submit(() -> step.accept(server.getPlayerList().getPlayer(id)));
    }
    private static void click(Minecraft mc, String key) {
        click(mc, BalanceCheck.button(mc,key), key);
    }

    private static void click(Minecraft mc,Button button,String key) {
        int x=button.getX()+button.getWidth()/2, y=button.getY()+button.getHeight()/2;
        expect(button.active && mc.screen.mouseClicked(x,y,0),"click "+key);
        mc.screen.mouseReleased(x,y,0);
    }
    private static void closeGuide(Minecraft mc) {
        mc.screen.onClose();
        expect(mc.screen!=null && mc.screen.getClass().getSimpleName().equals("StatusScreen"),"guide return to body");
        mc.screen.onClose();
        expect(mc.screen==null,"exit guide");
    }

    private static void tab(Minecraft mc,int i) {
        int desired = i < 6 ? 0 : i < 11 ? 1 : 2;
        for (int j=0; j<2 && screen(mc).chapterPage()!=desired; j++) {
            var turn=mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> b.getMessage().getContents() instanceof TranslatableContents t
                        && t.getKey().equals("guide.the_ancient_souls.volume")).findFirst().orElseThrow();
            int x=turn.getX()+5, y=turn.getY()+5;
            expect(turn.visible && turn.active && mc.screen.mouseClicked(x,y,0),"unreachable volume "+i);
            mc.screen.mouseReleased(x,y,0);
        }
        expect(desired==screen(mc).chapterPage(),"wrong volume "+i);
        click(mc,"guide.chapter."+TABS[i]);
    }
    private static GuideScreen screen(Minecraft mc) {
        expect(mc.screen instanceof GuideScreen,"expected guide, got "+mc.screen);
        return (GuideScreen)mc.screen;
    }
    private static int expectedRecipes(Milestone node) {
        return switch (node) {
            case STONE, WATER, TREAT, SOUL, SKILL, PERK, MEMORIAL, TRAVEL, SCALE, EMBER, WING, GUARDIAN -> 0;
            case TABLE, IRON, CLAY, LEDGER, RUNE, RECYCLE, MAP, WAYSTONE, HORN, END, SPIRE, COURT, POTENTIAL, STANDARD, ADVANCED, HUNT, TIDE, DRIFT -> 1;
            case FIRE, CLEAN, BRONZE, NETHER, SANCTUM, CITADEL, PACK -> 2;
            case FIBER, WOOD, FLASK, BED, MEAL, PRESSURE, EMBERSTEEL -> 3;
            case AXE, PICK, FRAMES -> 4;
            case ORES, MAZE, SETS, PINNACLE -> 5;
            case MAIL, FROST -> 6;
            case BANDAGE -> 8;
            case CHARM, CRYSTAL -> 8;
            case STEEL -> 10;
            case SWORD -> 15;
            case STAGES,CREDIT,AFFINITIES,SLAYERS,WINGSITES,BLOOD_MOON,LOCAL_EVENTS,
                 SIEGE,WAR_KING,TRIBES,TOMBS,OUTER,HUNTERS,INFERNAL,
                 EAST,TAMING,FLIGHT,GREATER_RUNES,SEALS,ARCHIVE,GATE,
                 DARK_MAP,VANGUARD,REARGUARD,FRAGMENT -> 1;
            case GOLD_COURT,MARSHAL,DRAGON,KING_HEADS,VITALITY,FINALE -> 2;
            case REGALIA -> 3;
            case SEVEN_ORES,WEST,ELDER_DRAKES -> 4;
            case RELICS -> 5;
            case CROPS -> 9;
            case DISHES -> 18 + HarvestTable.wildIngredients().size() + HarvestTable.wildRecipes().size();
            case BLUEPRINTS -> 1 + EquipmentTemplate.values().length;
            // The flow diagram precedes 101 armour/bow cores and three shield shapes per material.
            case FITTINGS -> 1 + 101 + 3 * Equipment.materials().size();
        };
    }
    private static Button arrow(GuideScreen screen,String label) {
        for (var child : screen.children())
            if (child instanceof Button b && b.visible && label.equals(b.getMessage().getString())) return b;
        return null;
    }
    private static void checkHint(Minecraft mc, String suffix, Milestone node) {
        var view = screen(mc);
        var hint = view.navigationHint();
        var key = "guide.the_ancient_souls." + suffix;
        expect(hint.getContents() instanceof TranslatableContents t && t.getKey().equals(key)
                && !hint.getString().equals(key) && mc.font.width(hint) <= Math.min(436,view.width-8)-18,
                "guide footer mismatch or overflow " + node + " " + hint.getString());
    }

    private static void checkPages(Minecraft mc, Milestone node) {
        var view=screen(mc);
        int w=view.width, h=view.height;
        // A large monitor may fit the entire article. Also exercise the smallest supported layout.
        boolean compact=EN && node==SWORD && arrow(view,">")==null;
        if (compact) view.resize(mc,320,240);
        try {
            var back=arrow(view,"<");
            var next=arrow(view,">");
            if (node==SETS || node==PINNACLE || node==POTENTIAL) expect(next!=null,"new guide text missing "+node);
            if (EN && node==SWORD) expect(next!=null,"English melee controls never paginated");
            boolean figures = view.recipeSteps()>1;
            checkHint(mc,next==null ? (figures ? "recipe" : "return")
                    : (figures ? "scroll.both" : "scroll.text"), node);
            int step = view.recipeIndex();
            boolean turned = view.mouseScrolled(view.width/2-62,view.height/2,0,-1);
            expect(turned==(next!=null) && step==view.recipeIndex(),"text wheel crossed into figures "+node);
            if (next==null) return;
            expect(back!=null && back.active && view.mouseScrolled(view.width/2-62,view.height/2,0,1),
                    "cannot return by text wheel "+node);
            expect(back!=null && !back.active && next.active,"first text page "+node);
            int turns=0;
            while (next.active) {
                int x=next.getX()+9, y=next.getY()+9;
                expect(++turns<=32 && view.mouseClicked(x,y,0),"cannot reach last text page "+node);
                view.mouseReleased(x,y,0);
            }
            expect(back.active && view.selectedNode()==node,"article selection changed "+node);
            for (int i=0;i<turns;i++) {
                int x=back.getX()+9, y=back.getY()+9;
                expect(back.active && view.mouseClicked(x,y,0),"cannot return to first text page "+node);
                view.mouseReleased(x,y,0);
            }
            expect(!back.active && next.active && view.selectedNode()==node,"text page wrap "+node);
            System.out.println("TAS_GUIDE_TEXT "+node+" pages="+(turns+1)+" width="+view.width);
        } finally {
            if (compact) view.resize(mc,w,h);
        }
    }
    private static void showExample(Minecraft mc, Milestone node) {
        var view=screen(mc);
        int w=Math.min(436,view.width-8);
        if (node==SETS) {
            var next=arrow(view,">");
            int turns=0;
            while (next.active)
                expect(++turns<=32 && view.mouseScrolled(view.width/2-52,view.height/2,0,-1),"set comparison scroll");
            expect(turns>=2 && view.selectedNode()==SETS,"missing armor chart");
            checkHint(mc,"sets.hint",node);
        } else if (node==ORES || node==STEEL || node==FROST || node==EMBERSTEEL) {
            int example=node==STEEL ? 3 : 1;
            for (int i=0;i<example;i++)
                expect(view.mouseScrolled((view.width+w)/2-65,view.height/2,0,-1),"guide example "+node);
        }
    }
    private static void read(Minecraft mc, Milestone node) {
        // Chapter and point may have the same translated title (e.g. Stages).
        String point="guide.the_ancient_souls."+node.key();
        Button b=mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.visible && button.getMessage().getContents() instanceof TranslatableContents t
                        && t.getKey().equals(point)).findFirst().orElseThrow();
        expect(mc.font.width(b.getMessage())<=56,"node caption "+node);
        var target=Component.translatable("guide.the_ancient_souls."+node.key()+".task");
        var note=GuideScreen.note(node);
        expect(!note.getString().startsWith("guide.") && !target.getString().startsWith("guide.")
                && mc.font.split(target,218).size()<=2,"missing/overflowing text "+node);
        String kind=switch (node) {
            case HUNT -> "hunt";
            case TIDE -> "tide";
            case DRIFT -> "drift";
            default -> null;
        };
        if (node.phase2()) {
            expect(!note.getString().contains("%1$s") && !note.getString().contains("%%"),"format "+node);
            for (int i=0; i<3; i++) {
                String key="guide.the_ancient_souls."+node.key()+".flow."+i;
                var label=Component.translatable(key).getString();
                expect(!label.isBlank() && !label.equals(key) && mc.font.width(label)<=109,"diagram "+node+" "+label);
            }
        }
        if (kind != null) {
            String name=Component.translatable("event.the_ancient_souls."+kind).getString();
            expect(!name.startsWith("event.") && note.getString().contains(name),"event guidance missing "+kind);
        }
        click(mc,b,point);
        expect(screen(mc).selectedNode()==node,"locked or misplaced "+node);
    }
    private static void shot(Minecraft mc,String name) {
        var saved=new CompletableFuture<Void>();
        pending=saved;
        String file="guide_"+name+(EN?"_en":"")+".png";
        Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->{
            if (msg.getContents() instanceof TranslatableContents t && "screenshot.success".equals(t.getKey()))
                saved.complete(null);
            else saved.completeExceptionally(new IllegalStateException(msg.getString()));
        });
        System.out.println("TAS_GUIDE_VIEW "+file+" "+mc.screen.width+"x"+mc.screen.height+" bits="+bits(mc.player));
    }
    private static void verify(ServerPlayer p,long expected) {
        expect(bits(p)==expected && PlayerState.souls(p)==0 && p.totalExperience==0 && p.experienceLevel==0,
                "unexpected progress or reward "+bits(p)+" expected="+expected);
        expect(p.getInventory().isEmpty() && p.containerMenu.getCarried().isEmpty(),"extra items");
        System.out.println("TAS_GUIDE_SERVER flags="+bits(p)+" items=0 xp=0 souls=0");
    }
    private static void prepare(ServerPlayer p) {
        verify(p,0);
        var base=p.blockPosition().atY(181);
        var w=p.serverLevel();
        for (var pos: BlockPos.betweenClosed(base.offset(-4,-1,-4),base.offset(4,4,4))) {
            int dy=pos.getY()-base.getY();
            w.setBlock(pos, (dy==-1?Blocks.SPRUCE_PLANKS:Blocks.AIR).defaultBlockState(),2);
        }
        w.setBlock(base.south(2),Materials.ASSEMBLY_TABLE.get().defaultBlockState(),2);
        p.teleportTo(w,base.getX()+.5,181,base.getZ()+.5,0,0);
        p.fallDistance=0;
    }

    private static void tools(ServerPlayer p) {
        var inv=p.getInventory();
        inv.clearContent();
        inv.setItem(0,Materials.STONE_BLANK.toStack());
        inv.setItem(1,new ItemStack(Items.STICK));
        inv.setItem(2,Materials.PLANT_FIBER.toStack());
        inv.selected=0;
        inv.setChanged();
        p.inventoryMenu.broadcastFullState();
    }
    private static void work(ServerPlayer p) {
        var inv=p.getInventory();
        expect(inv.getItem(0).is(Materials.STONE_BLANK.get()),"wrong blank");
        // Craft the head, then use the pre-placed table without acquiring a table item.
        var menu=p.inventoryMenu;
        var pick=net.minecraft.world.inventory.ClickType.PICKUP;
        menu.clicked(36,0,pick,p);
        menu.clicked(1,0,pick,p);
        expect(!menu.getSlot(0).getItem().isEmpty(),"no result");
        menu.clicked(0,0,pick,p);
        menu.clicked(36,0,pick,p);
        var at=p.blockPosition().south(2);
        AssemblyFixture.assembleSelected(p,at);
        expect(dev.theancientsouls.equipment.Equipment.isEquipment(p.getMainHandItem())
                && inv.getItem(1).isEmpty() && inv.getItem(2).isEmpty(),"axe assembly "+p.getMainHandItem());
        System.out.println("TAS_GUIDE_ASSEMBLED "+p.getMainHandItem()+" on pre-placed table");
    }
    private static void holdWater(ServerPlayer p) {
        p.getInventory().clearContent();
        var item=BuiltInRegistries.ITEM.get(ResourceLocation.parse("the_ancient_souls:clean_water"));
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(item));
        PlayerState.vitals(p).putFloat("water",5);
        p.inventoryMenu.broadcastFullState();
    }
    private static void next() { ticks=0; stage++; }

    static boolean tick(Minecraft mc, boolean audit) {
        mc.getToasts().clear();
        mc.gui.getChat().clearMessages(false);
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        var p=mc.player;
        if (++ticks>240) throw new IllegalStateException("TAS_CHECK_FAIL guide step "+stage+" bits="+bits(p)+" screen="+mc.screen);
        if (ticks<(stage==0?40:stage==6?2:7)) return false;
        switch(stage) {
            case 0 -> {
                if(mc.screen!=null) return false;
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(GuideCheck::afterRender);
                mc.getWindow().setWindowed(640,480);
                server(mc,audit?u->verify(u,FINISH):GuideCheck::prepare);
            }
            case 1,12,19 -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_H));
            case 2,13,20 -> {
                if (stage == 2) {
                    var status = mc.screen;
                    long before = bits(p);
                    click(mc, "hud.aid.recipe");
                    expect(screen(mc).selectedNode() == BANDAGE && screen(mc).recipeSteps() > 0, "no emergency recipe");
                    expect(mc.screen.mouseClicked(10, 10, 1) && mc.screen == status && bits(p) == before,
                            "bandage shortcut changed guide progress or did not return to status");
                    System.out.println("TAS_BANDAGE_SHORTCUT return=status flags=" + before);
                }
                click(mc,"hud.guide");
            }
            case 3 -> {
                expect(bits(p)==(audit?FINISH:0),"opening sync");
                expect(!BalanceCheck.button(mc,"guide.close").getMessage().getString().startsWith("guide."),"close label");
                shot(mc,audit?"reopen":"first");
                if (audit) { stage=26; ticks=0; return false; }
            }
            case 4 -> {
                var view=screen(mc);
                int x=view.width/2,y=view.height/2;
                for (int i=15;i>=0;i--) {
                    expect(view.mouseScrolled(x,y,0,1),"wheel across chapter "+i);
                    expect(view.chapterPage()==(i<6?0:i<11?1:2),"wheel volume "+i);
                }
                for (int i=1;i<=16;i++) {
                    expect(view.keyPressed(GLFW.GLFW_KEY_PAGE_DOWN,0,0),"page down "+i);
                    expect(view.chapterPage()==(i<6 || i==16?0:i<11?1:2),"key volume "+i);
                }
                expect(view.keyPressed(GLFW.GLFW_KEY_PAGE_UP,0,0) && view.chapterPage()==2,"wrap to third volume");
                tab(mc,5);
            }
            case 5 -> shot(mc,"worlds");
            case 6 -> {
                // Last to first. None of the points may require a visit to any earlier node.
                var previous = screen(mc).selectedNode();
                if (previous!=null && waitForFigures(mc,previous)) return false;
                if (remaining>0 || chapter>=0) {
                    if (previous == STAGES || previous == AFFINITIES || previous == FITTINGS || previous == DISHES
                            || previous == GATE || previous == FLIGHT || previous == CRYSTAL || previous == STEEL || previous == WOOD
                            || previous == FROST || previous == EMBERSTEEL || previous == MAIL || previous == PERK || previous == RUNE
                            || previous == HUNT || previous == TIDE || previous == DRIFT || previous == ORES
                            || previous == MAZE || previous == SETS || previous == POTENTIAL || previous == PINNACLE) shot(mc,previous.key());
                    if (previous!=null) mc.screen.onClose();
                    if (remaining==0) {
                        tab(mc,chapter);
                        remaining=ROUTES[chapter--].length;
                    }
                    var node=ROUTES[chapter+1][--remaining];
                    expect(visited.add(node),"duplicate guide entry "+node);
                    read(mc,node);
                    int n=screen(mc).recipeSteps();
                    expect(n==expectedRecipes(node),"wrong recipe count "+node+" got "+n+" expected "+expectedRecipes(node));
                    checkPages(mc,node);
                    figure=screen(mc).recipeIndex();
                    covered=drawn=false;
                    if (n>0) charts++;
                    pages+=n;
                    System.out.println("TAS_GUIDE_NODE "+node+" steps="+n);
                    entries++;
                    ticks=0;
                    return false;
                }
                mc.screen.onClose();
                System.out.println("TAS_GUIDE_BROWSED entries="+entries+" charts="+charts+" pages="+pages+" rendered="+rendered);
                int pageWidth=mc.font.width(Component.translatable("guide.the_ancient_souls.text_page",32,32));
                int figureWidth=mc.font.width(Component.translatable("guide.the_ancient_souls.figure",12,12));
                expect(pageWidth<=42 && figureWidth<=49,
                        "guide counters overflow: text="+pageWidth+"/42 figure="+figureWidth+"/49");
                expect(entries==values().length && visited.size()==98 && bits(p)==0 && extraBits(p)==0
                        && phase2Bits(p)==0 && charts==86
                        && pages==java.util.Arrays.stream(values()).mapToInt(GuideCheck::expectedRecipes).sum()
                        && rendered==pages,"bad guide coverage or reading awarded a task");
                server(mc,u->verify(u,0));
            }
            case 7 -> read(mc,TABLE);
            case 8 -> shot(mc,"table");
            case 9 -> { read(mc,AXE); }
            case 10 -> shot(mc,"axe");
            case 11 -> {
                int w=Math.min(436,mc.screen.width-8);
                expect(mc.screen.mouseScrolled((mc.screen.width+w)/2-65,mc.screen.height/2,0,-1),"recipe steps");
                mc.screen.onClose();
                expect(screen(mc).selectedNode()==null,"guide overview");
                closeGuide(mc);
                server(mc,u->{
                    verify(u,0);
                    u.getInventory().add(new ItemStack(Items.ELYTRA));
                    u.getInventory().add(new ItemStack(Items.IRON_INGOT));
                });
            }
            case 14 -> {
                if(bits(p)!=LAST) return false;
                shot(mc,"skip");
            }
            case 15 -> {
                tab(mc,5);
                expect(WING.done(p) && !END.done(p),"independent end item");
            }
            case 16 -> shot(mc,"wings");
            case 17 -> { closeGuide(mc); server(mc,GuideCheck::tools); }
            case 18 -> {
                if (!STONE.done(p) || !FIBER.done(p)) return false;
                server(mc,GuideCheck::work);
            }
            case 21 -> {
                if (!AXE.done(p)) return false;
                expect(!TABLE.done(p) && !PICK.done(p),"auto-filled earlier nodes");
                shot(mc,"tools");
            }
            case 22 -> {
                closeGuide(mc);
                server(mc,GuideCheck::holdWater);
            }
            case 23 -> {
                if(!FLASK.done(p) || p.getMainHandItem().isEmpty()) return false;
                expect(!CLEAN.done(p),"holding water counted as drinking");
                mc.gameMode.useItem(p,InteractionHand.MAIN_HAND);
                mc.options.keyUse.setDown(true);
            }
            case 24 -> {
                if(!CLEAN.done(p)) return false;
                mc.options.keyUse.setDown(false);
                expect(bits(p)==FINISH && !WATER.done(p),"independent drinking");
                server(mc,u->{u.getInventory().clearContent();verify(u,FINISH);});
            }
            case 25 -> { return true; }
            case 26 -> tab(mc,1);
            case 27 -> shot(mc,"camp");
            case 28 -> read(mc,CLEAN);
            case 29 -> shot(mc,"water");
            case 30 -> { click(mc,"balance.title"); expect(mc.screen instanceof BalanceScreen,"rules"); mc.screen.onClose(); }
            case 31 -> {
                expect(screen(mc).selectedNode()==CLEAN,"lost detail on rules return");
                click(mc,"hud.almanac.title");
                expect(mc.screen instanceof AlmanacScreen,"almanac");
                mc.screen.onClose();
            }
            case 32 -> { expect(screen(mc).selectedNode()==CLEAN,"almanac return");tab(mc,2); }
            case 33 -> shot(mc,"forge");
            case 34 -> read(mc,SWORD);
            case 35 -> shot(mc,"sword");
            case 36 -> { click(mc,"guide.back");tab(mc,3); }
            case 37 -> shot(mc,"life");
            case 38 -> read(mc,MEMORIAL);
            case 39 -> shot(mc,"remains");
            case 40 -> tab(mc,4);
            case 41 -> shot(mc,"trails");
            case 42 -> read(mc,PACK);
            case 43 -> shot(mc,"pack");
            case 44 -> { mc.screen.mouseClicked(2,2,1); click(mc,"hud.title"); expect(mc.screen.getClass().getSimpleName().equals("StatusScreen"),"body return"); }
            case 45 -> server(mc,u->verify(u,FINISH));
            case 46 -> { expect(bits(p)==FINISH,"reopen sync");return true; }
            default -> throw new IllegalStateException("unexpected step "+stage);
        }
        next();
        return false;
    }
}
