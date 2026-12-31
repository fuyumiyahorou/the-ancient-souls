package dev.theancientsouls.inventoryops;

import dev.theancientsouls.accessories.AccessoriesScreen;
import dev.theancientsouls.accessories.BackpackScreen;
import dev.theancientsouls.clienthud.KeyCaps;
import dev.theancientsouls.enchant.RuneScreen;
import dev.theancientsouls.materials.AssemblyScreen;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.Slot;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ScreenEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.inventoryops.InventoryGrid.Action;

/** The two toolbars act on their own region. Neither uses a remembered mouse target. */
final class InventoryToolbar {
    private static final int SIZE=8, STEP=SIZE+1;
    private final Screen screen;
    private final BiConsumer<Slot,Action> enqueue;
    private final KeyMapping sort,transfer;
    private final boolean itemList=ModList.get().isLoaded("jei");
    private final ToolButton[] buttons=new ToolButton[8];
    private InventoryGrid grid;

    InventoryToolbar(Screen screen,BiConsumer<Slot,Action> enqueue,KeyMapping sort,KeyMapping transfer) {
        this.screen=screen;
        this.enqueue=enqueue;
        this.sort=sort;
        this.transfer=transfer;
    }

    void init(ScreenEvent.Init.Post event) {
        for (int i=0;i<buttons.length;i++) {
            buttons[i]=new ToolButton(i);
            event.addListener(buttons[i]);
        }
    }

    void layout(InventoryGrid current) {
        grid=current;
        for (var button:buttons) button.visible=false;
        if (grid==null) return;
        boolean paired=!grid.storage().isEmpty();
        if (paired) place(true,grid.storage(),true);
        place(false,grid.main(),paired);
    }

    private void place(boolean storage,List<Slot> slots,boolean paired) {
        int left,right,firstY;
        int titleEnd=-1;
        boolean book=screen instanceof RecipeUpdateListener recipes && recipes.getRecipeBookComponent().isVisible();
        if (screen instanceof AbstractContainerScreen<?> menu) {
            left=menu.getGuiLeft();
            right=left+menu.getXSize();
            firstY=menu.getGuiTop()+slots.getFirst().y;
            // The book, equipment panel and custom workstations use their header for other controls.
            if (!(screen instanceof BackpackScreen || screen instanceof AccessoriesScreen || screen instanceof InventoryScreen
                    || screen instanceof AssemblyScreen || screen instanceof RuneScreen)) {
                Minecraft mc=Minecraft.getInstance();
                int titleWidth=mc.font.width(storage?screen.getTitle():mc.player.getInventory().getDisplayName());
                titleEnd=storage && menu.getMenu() instanceof DispenserMenu
                        ? left+(right-left+titleWidth)/2 : left+(storage?8:slots.getFirst().x)+titleWidth;
            }
        } else return;

        for (int mode=screen.width<360?1:0;mode<=1;mode++) {
            boolean compact=mode==1;
            int length=STEP*((compact?1:3)+(paired?1:0))-1;
            int edge=right-8-length;
            int titleY=firstY-8-SIZE/2;
            if (titleEnd>=0 && edge>=titleEnd+4 && fits(edge,titleY,length,SIZE)) {
                show(storage,paired,compact,edge,titleY,false);
                return;
            }
            // A horizontal row in narrow margins keeps the arrows adjacent to short, single-row grids.
            int y=firstY+(16-SIZE)/2;
            if (!itemList && fits(right+2,y,length,SIZE)) {
                show(storage,paired,compact,right+2,y,false);
                return;
            }
            if (!book && fits(left-2-length,y,length,SIZE)) {
                show(storage,paired,compact,left-2-length,y,false);
                return;
            }
            if (!itemList && fits(right+2,y,SIZE,length)) {
                show(storage,paired,compact,right+2,y,true);
                return;
            }
            int x=left-2-SIZE;
            if (x<0 && (screen instanceof RuneScreen || screen instanceof AssemblyScreen)) x=0;
            if (!book && fits(x,y,SIZE,length)) {
                show(storage,paired,compact,x,y,true);
                return;
            }
        }
    }

    private boolean fits(int x,int y,int w,int h) {
        if (x<0 || y<0 || x+w>screen.width || y+h>screen.height) return false;
        for (var child:screen.children()) {
            if (child instanceof AbstractWidget other && other.visible
                    && x<other.getRight() && x+w>other.getX() && y<other.getBottom() && y+h>other.getY()) return false;
        }
        if (screen instanceof AbstractContainerScreen<?> menu) {
            for (Slot slot:menu.getMenu().slots) {
                int sx=menu.getGuiLeft()+slot.x, sy=menu.getGuiTop()+slot.y;
                if (x<sx+16 && x+w>sx && y<sy+16 && y+h>sy && slot.isActive()) return false;
            }
        }
        return true;
    }

    private void show(boolean storage,boolean paired,boolean compact,int x,int y,boolean vertical) {
        for (int i=0;i<(paired?4:3);i++) {
            if (compact && (i==1 || i==2)) continue;
            var button=buttons[(storage?0:4)+i];
            button.setPosition(x,y);
            button.visible=true;
            button.update(compact);
            if (vertical) y+=STEP;
            else x+=STEP;
        }
    }

    private static MutableComponent text(String key) {
        return Component.translatable("inventoryops."+MOD_ID+"."+key);
    }

    private static Action action(int index,boolean compact) {
        return switch(index%4) {
            case 0 -> !compact?Action.SORT:InventoryClient.ctrl()?Action.COLUMNS:InventoryClient.shift()?Action.ROWS:Action.SORT;
            case 1 -> Action.ROWS;
            case 2 -> Action.COLUMNS;
            default -> InventoryClient.shift()?Action.MATCHING:Action.ALL;
        };
    }

    private void click(int index) {
        if (grid==null || !buttons[index].visible) return;
        List<Slot> slots=index<4?grid.storage():grid.main();
        if (!slots.isEmpty()) enqueue.accept(slots.getFirst(),action(index,buttons[index].compact));
    }

    private final class ToolButton extends Button {
        private final int index;
        private final boolean storage;
        private boolean compact,hasKeys;
        private Action displayed;

        ToolButton(int index) {
            super(0,0,SIZE,SIZE,Component.empty(),ignored->InventoryToolbar.this.click(index),DEFAULT_NARRATION);
            this.index=index;
            storage=index<4;
            visible=false;
        }

        void update(boolean folded) {
            Action next=action(index,folded);
            boolean keys=InventoryClient.keysEnabled();
            if (displayed==next && compact==folded && keys==hasKeys) return;
            displayed=next;
            compact=folded;
            hasKeys=keys;
            var tip=text(storage?"storage":"main");
            if (!next.sorting()) tip.append(" → ").append(text(storage?"main":"storage"));
            tip.append("\n").append(description(next));
            if (!next.sorting()) {
                tip.append("\n").append(description(next==Action.ALL?Action.MATCHING:Action.ALL).withColor(0xAAAAAA));
            } else if (compact) {
                for (Action other:List.of(Action.SORT,Action.ROWS,Action.COLUMNS))
                    if (other!=next) tip.append("\n").append(description(other).withColor(0xAAAAAA));
            }
            setMessage(tip);
            setTooltip(Tooltip.create(tip));
        }

        private MutableComponent description(Action a) {
            var label=text(switch(a) {
                case SORT -> "sort";
                case ROWS -> "rows";
                case COLUMNS -> "columns";
                case MATCHING -> storage?"take_matching":"store_matching";
                default -> storage?"take":"store";
            });
            KeyMapping binding=a.sorting()?sort:transfer;
            Component modifier=a==Action.COLUMNS?KeyCaps.fixed("ctrl"):
                    a==Action.ROWS || a==Action.MATCHING?KeyCaps.fixed("shift"):null;
            if (hasKeys && !binding.isUnbound()) {
                var key=KeyCaps.key(binding);
                label.append(" ").append(modifier==null?key:KeyCaps.chord(modifier,key));
            } else if (modifier!=null && (compact || !a.sorting()))
                label.append(" ").append(KeyCaps.chord(modifier,KeyCaps.fixed("left")));
            return label;
        }

        // Keep the vanilla outer pixel (including its hover/focus outline). At this size
        // the bevel would consume the glyph, so give the inner six pixels a solid face.
        @Override public void renderString(GuiGraphics g,Font font,int color) {
            int x=getX()+1,y=getY()+1;
            boolean hot=isHoveredOrFocused();
            g.fill(x,y,x+6,y+6,hot?0xff65719d:0xff505050);
            int ink=hot?0xffffffff:0xffe4e4e4;
            switch (displayed) {
                case SORT -> {
                    for (int i=0;i<6;i+=2) g.fill(x,y+i,x+6-i,y+i+1,ink);
                }
                case ROWS, COLUMNS -> {
                    for (int i=0;i<6;i+=2) {
                        if (displayed==Action.ROWS) g.fill(x,y+i,x+6,y+i+1,ink);
                        else g.fill(x+i,y,x+i+1,y+6,ink);
                    }
                }
                default -> {
                    if (displayed==Action.MATCHING) {
                        g.fill(x+1,y,x+2,y+4,ink);
                        int head=y+(storage?2:1);
                        g.fill(x,head,x+3,head+1,ink);
                        g.fill(x+4,y,x+6,y+1,0xffffde75);
                        g.fill(x+4,y+2,x+6,y+3,0xffffde75);
                    } else {
                        g.fill(x+2,y,x+4,y+4,ink);
                        for (int i=1;i<=2;i++) {
                            int row=y+(storage?3-i:i);
                            g.fill(x+2-i,row,x+3-i,row+1,ink);
                            g.fill(x+3+i,row,x+4+i,row+1,ink);
                        }
                    }
                    g.fill(x,y+4,x+1,y+5,ink);
                    g.fill(x+5,y+4,x+6,y+5,ink);
                    g.fill(x,y+5,x+6,y+6,ink);
                }
            }
        }
    }
}
