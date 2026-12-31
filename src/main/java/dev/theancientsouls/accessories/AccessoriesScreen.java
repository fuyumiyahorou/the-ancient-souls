package dev.theancientsouls.accessories;

import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.accessories.Accessories.*;
import static dev.theancientsouls.clienthud.Panels.label;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class AccessoriesScreen extends StorageScreen {
    static final KeyMapping PACK_KEY = dev.theancientsouls.clienthud.ClientKeys.PACK;
    private static final String[] LABELS={"back","belt","neck","ring1","ring2"};
    private boolean hoveringRing;
    // Recessed 12×12 inventory silhouettes, in rack order. Both rings use the same outline.
    private static final String[][] SHAPES={
            {"....####....","...##..##...","..########..",".##########.",".##......##.","###.####.###",
             "#.########.#","#.##....##.#","####.##.####",".###....###.",".##########.","..########.."},
            {"............","............","............","############","#....##....#","##.######.##",
             "##.#....#.##","####.##.####","...#....#...","...######...","............","............"},
            {"##........##","##........##",".#........#.",".##......##.","..##....##..","...##..##...",
             "....####....",".....##.....","....####....","...######...","....####....",".....##....."},
            {"....####....","...######...","....####....","..########..",".##......##.",".##......##.",
             ".##......##.",".##......##.",".##......##.","..##....##..","...######...","....####...."}
    };

    private static void silhouette(GuiGraphics g,int slot,int x,int y) {
        var rows=SHAPES[Math.min(slot,3)];
        for (int i=0;i<rows.length;i++) {
            String row=rows[i];
            for (int start=0;(start=row.indexOf('#',start))>=0;) {
                int end=row.indexOf('.',start);
                if (end<0) end=row.length();
                g.fill(x+start,y+i,x+end,y+i+1,0xff505050);
                start=end;
            }
        }
    }

    private int target(ItemStack stack) {
        int slot=role(stack);
        if (slot<0) return -1;
        if (slot==3) {
            if (item(3).is(stack.getItem()) || item(4).is(stack.getItem())) return -1;
            if (!item(3).isEmpty()) slot++;
        }
        // Rendering the outline must not revalidate an entire loaded pack every frame.
        // The actual placement always runs through WearSlot.mayPlace.
        return stack.getCount()==1 ? slot : -1;
    }

    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(MENU.get(),AccessoriesScreen::new);
        event.register(BACKPACK.get(),BackpackScreen::new);
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        Minecraft mc=Minecraft.getInstance();
        while (dev.theancientsouls.clienthud.ClientKeys.consume(PACK_KEY)) {
            if (mc.screen==null && mc.player!=null && mc.player.isAlive() && !mc.player.isSpectator())
                PacketDistributor.sendToServer(OPEN_PACK);
        }
    }

    @SubscribeEvent
    public static void inventory(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof InventoryScreen screen) {
            event.addListener(new AccessButton(screen,false));
            event.addListener(new AccessButton(screen,true));
        }
    }

    private static final class AccessButton extends Button {
        private final InventoryScreen screen;
        private final boolean pack;
        private final ItemStack icon;

        AccessButton(InventoryScreen screen,boolean pack) {
            super(0,0,20,18,text(pack?"pack":"title"),button -> {
                if (screen.getMenu().getCarried().isEmpty() && screen.getMenu().getCraftSlots().isEmpty()) {
                    if (pack) PacketDistributor.sendToServer(OPEN_PACK);
                    else PacketDistributor.sendToServer(OPEN);
                } else Minecraft.getInstance().player.displayClientMessage(text("clear"),true);
            },DEFAULT_NARRATION);
            this.screen=screen;
            this.pack=pack;
            icon=pack ? TRAVEL_PACK.toStack() : MINER_RING.toStack();
            setTooltip(Tooltip.create(pack && !PACK_KEY.isUnbound()
                    ? getMessage().copy().append(" ").append(dev.theancientsouls.clienthud.KeyCaps.key(PACK_KEY)) : getMessage()));
        }

        // The recipe book moves the inventory in its click handler. AbstractWidget tests
        // hover before renderWidget, and the next input can precede the next render.
        @Override public int getX() { return screen.getGuiLeft()+(pack?149:127); }
        @Override public int getY() { return screen.getGuiTop()+61; }

        // InventoryScreen renders only the book in narrow mode, but keeps its children.
        @Override public boolean isActive() {
            return super.isActive() && (screen.width >= 379 || !screen.getRecipeBookComponent().isVisible());
        }
        @Override public ComponentPath nextFocusPath(FocusNavigationEvent event) {
            return isActive() ? super.nextFocusPath(event) : null;
        }
        @Override public boolean keyPressed(int key,int scan,int modifiers) {
            return isActive() && super.keyPressed(key,scan,modifiers);
        }
        @Override public boolean isMouseOver(double mx,double my) {
            return isActive() && super.isMouseOver(mx,my);
        }
        @Override protected boolean clicked(double mx,double my) {
            return isActive() && super.clicked(mx,my);
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float tick) {
            super.renderWidget(g,mx,my,tick);
            g.renderItem(icon,getX()+2,getY()+1);
        }
        @Override public void renderString(GuiGraphics g,Font font,int color) {}
    }

    AccessoriesScreen(AccessoriesMenu menu,Inventory inventory,Component title) {
        super(menu,inventory,title);
    }

    @SubscribeEvent
    public static void ringPreview(ItemTooltipEvent event) {
        var stack=event.getItemStack();
        if (!(Minecraft.getInstance().screen instanceof AccessoriesScreen screen) || role(stack)!=3
                || event.getEntity()!=screen.inventory.player) return;
        var first=screen.item(3);
        var second=screen.item(4);
        // The Shift destination preview only applies to rings in the player inventory.
        if (stack==first || stack==second || !screen.inventory.items.contains(stack)) return;
        var lines=event.getToolTip();
        if (first.is(stack.getItem()) || second.is(stack.getItem())) {
            lines.add(text("duplicate").copy().withStyle(ChatFormatting.RED));
        } else {
            int target=screen.target(stack);
            if (target>=0) {
                boolean replace=!screen.item(target).isEmpty();
                lines.add(text(replace?"replace_ring":"equip_ring",text(LABELS[target])).copy()
                        .withStyle(replace ? ChatFormatting.GOLD : ChatFormatting.GREEN));
                if (replace) {
                    lines.add(screen.item(target).getHoverName().copy().withStyle(ChatFormatting.YELLOW));
                    lines.add(text("swap_worn").copy().withStyle(ChatFormatting.AQUA));
                }
            }
        }
        lines.add(text("unique_ring").copy().withStyle(ChatFormatting.GRAY));
    }

    @Override String help() { return hoveringRing ? "wear_rings" : "wear"; }
    @Override void drawUpper(GuiGraphics g,int mx,int my) {
        hoveringRing=false;
        int target=target(pointed);
        int worn=0;
        for (int i=0;i<SIZE;i++) if (!item(i).isEmpty()) worn++;
        row(g,title,text("worn",worn,SIZE),y+6,INK);
        g.fill(x+62,y+17,x+114,y+89,0xff828282);
        g.fill(x+63,y+18,x+114,y+89,0xffffffff);
        g.fill(x+63,y+18,x+113,y+88,0xff0d0d0d);
        InventoryScreen.renderEntityInInventoryFollowsMouse(g,x+63,y+18,x+113,y+88,30,0.0625f,mx,my,inventory.player);
        for (int i=0;i<SIZE;i++) {
            boolean right=i>=3;
            var slot=menu.getSlot(i);
            int sx=x+slot.x-1, sy=y+slot.y-1;
            slots(g,sx,sy,1);
            if (item(i).isEmpty()) silhouette(g,i,sx+3,sy+3);
            if (target==i || target>=3 && right && !menu.getCarried().isEmpty()) {
                int color=item(i).isEmpty()?0xff4a9931:0xffbb7218;
                g.renderOutline(sx-1,sy-1,20,20,color);
                g.renderOutline(sx,sy,18,18,color);
            }
            var name=text(LABELS[i]);
            if (right) right(g,name,sx-4,sy+5,32);
            else label(g,font,name.getString(),sx+22,sy+5,32,INK,false);
            if (mx>=sx && mx<sx+18 && my>=sy && my<sy+18) {
                if (item(i).isEmpty()) hover(name);
                else if (right) hoveringRing=true;
            }
        }
    }
}
