package dev.theancientsouls.clienthud;

import dev.theancientsouls.enchant.EnchantmentGrid;
import dev.theancientsouls.enchant.RuneTiers;
import dev.theancientsouls.equipment.ArmorSets;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.LocalArmorTooltip;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.workshop.Workshop;
import dev.theancientsouls.workshop.WorkshopRules;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Read-only view of the same snapshot used by assembly, enchanting and the skill requirements. */
final class WorkshopScreen extends Screen {
    private static final int ROWS = 7;
    private static final String[] TABS = {"materials","weights","runes"};
    private static final WorkshopRules BASE = WorkshopRules.DEFAULTS;
    private static final int[] PART_COLORS = {0xff83e3f0,0xffffca68,0xffcf9cff,0xff96e68f};
    private record Share(ItemStack icon, int current, int base) {}
    private record Row(String id, Component name, ItemStack icon, String value, String base, int mask,
                       List<Component> details, boolean changed, List<Share> shares) {}
    private final List<Row> rows = new ArrayList<>();
    private final Screen parent;
    private final net.minecraft.client.player.LocalPlayer owner=net.minecraft.client.Minecraft.getInstance().player;
    private int inspected=-1;
    private boolean valid() { return JournalScreen.current(minecraft,owner); }
    @Override public void tick() { if (!valid()) minecraft.setScreen(null); }
    @Override public void mouseMoved(double mx,double my) {
        inspected=-1;
        super.mouseMoved(mx,my);
    }
    private final Button[] tabs = new Button[3];
    private Button prev, next;
    private WorkshopRules shown;
    private int x,y,tab,page;

    static Component tr(String key,Object... args) { return Component.translatable("workshop."+MOD_ID+"."+key,args); }
    WorkshopScreen(Screen parent) {
        super(tr("title"));
        this.parent=parent;
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(valid()?parent:null); }

    @Override protected void init() {
        x=(width-304)/2;
        y=(height-230)/2;
        for (int i=0;i<tabs.length;i++) {
            int id=i;
            tabs[i]=addRenderableWidget(Button.builder(tr(TABS[i]),b -> {
                tab=id;
                page=0;
                refresh();
            }).bounds(x+10+i*96,y+23,92,20).build());
        }
        prev=addRenderableWidget(Button.builder(Component.literal("<"),b -> flip(-1)).bounds(x+10,y+201,36,20).build());
        next=addRenderableWidget(Button.builder(Component.literal(">"),b -> flip(1)).bounds(x+119,y+201,36,20).build());
        addRenderableWidget(Button.builder(net.minecraft.network.chat.CommonComponents.GUI_BACK,b -> onClose()).bounds(x+165,y+201,129,20).build());
        refresh();
    }

    private void flip(int by) {
        inspected=-1;
        page=Math.clamp(page+by,0,(rows.size()-1)/ROWS);
        prev.active=page>0;
        next.active=(page+1)*ROWS<rows.size();
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (!rows.isEmpty() && (key==org.lwjgl.glfw.GLFW.GLFW_KEY_UP || key==org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN)) {
            boolean down=key==org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN;
            int target=inspected<0 ? (down?page*ROWS:Math.min((page+1)*ROWS,rows.size())-1)
                    : Math.floorMod(inspected+(down?1:-1),rows.size());
            flip(target/ROWS-page);
            inspected=target;
            clearFocus();
            return true;
        }
        inspected=-1;
        if (key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP || key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_DOWN) {
            flip(key==org.lwjgl.glfw.GLFW.GLFW_KEY_PAGE_UP?-1:1);
            return true;
        }
        return super.keyPressed(key,scan,mods);
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if (dy==0 || mx<x+10 || mx>=x+294 || my<y+44 || my>=y+198) return false;
        flip(dy<0?1:-1);
        return true;
    }

    private String material(WorkshopRules.Material m) {
        return m==null ? "—" : tr("grade",m.level(),m.width(),m.height()).getString();
    }
    private String rune(WorkshopRules.Rune r) {
        return r==null ? "—" : RuneTiers.label(r.tier()).getString()+" · "+tr("cap",tr(r.shape()),r.cap()).getString();
    }
    private void template(EquipmentTemplate type,boolean old) {
        String id=old?"legacy_sword":type.coreTemplate().name().toLowerCase(Locale.ROOT);
        var parts=new ArrayList<Component>();
        var shares=new ArrayList<Share>();
        var base=new ArrayList<String>();
        for(int column=0;column<type.size();column++) {
            if (old && column==2) continue;
            String role=type.roleKey(column);
            int weight=shown.weights().get(id).get(role);
            int original=BASE.weights().get(id).get(role);
            var options=type.options(column);
            shares.add(new Share(options.isEmpty()?ItemStack.EMPTY:options.getFirst(),weight,original));
            base.add(original+"%");
            int color=PART_COLORS[shares.size()-1]&0xffffff;
            parts.add(type.role(column).copy().append("  "+weight+"%").withStyle(style -> style.withColor(color)));
        }
        boolean changed=!shown.weights().get(id).equals(BASE.weights().get(id));
        if (changed) parts.add(tr("weight_bars"));
        rows.add(new Row(id,old?tr("legacy"):type.label(),shares.getFirst().icon,
                "",String.join(" / ",base),0,parts,changed,shares));
    }

    private void refresh() {
        shown=Workshop.current();
        rows.clear();
        for(int i=0;i<tabs.length;i++) tabs[i].active=i!=tab;
        if (tab==0) {
            var icons=new LinkedHashMap<String,ItemStack>();
            // Storage recipes use raw supplies, not graded equipment parts (see PartGrades).
            for(var type:EquipmentTemplate.values()) {
                if (type.storage()) continue;
                for(int i=0;i<type.size();i++) for(var item:type.options(i)) {
                    String key=PartGrades.key(item);
                    if (shown.materials().containsKey(key)) icons.putIfAbsent(key,item);
                }
            }
            icons.forEach((id,icon) -> {
                var details=new ArrayList<Component>();
                details.add(icon.getHoverName());
                if (ArmorSets.bonus(id,2)>0) {
                    details.add(tr("frame_rule"));
                }
                var current=shown.materials().get(id);
                var original=BASE.materials().get(id);
                rows.add(new Row(id,tr("material."+id),icon,material(current),material(original),
                        0,details,!current.equals(original),List.of()));
            });
        } else if (tab==1) {
            for(var type:EquipmentTemplate.values()) if (!type.storage()) template(type,false);
            template(EquipmentTemplate.SWORD,true);
        } else {
            var registry=minecraft.level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
            for(var id:shown.runes().keySet().stream().sorted().toList()) {
                var entry=registry.get(ResourceLocation.parse(id));
                var r=shown.runes().get(id);
                var name=entry==null?Component.literal(id):entry.description();
                var prefix=RuneTiers.label(r.tier()).getString()+" · ";
                if (name.getString().startsWith(prefix)) name=Component.literal(name.getString().substring(prefix.length()));
                int mask=EnchantmentGrid.previewMask(r.shape());
                var original=BASE.runes().get(id);
                var details=new ArrayList<Component>();
                details.add(Component.literal(rune(r)));
                details.add(tr("family",r.family(),Integer.bitCount(mask)));
                // The visible tier, shape and cap may all match despite a different family.
                if (original!=null && !original.family().equals(r.family()))
                    details.add(tr("default_family",original.family()));
                rows.add(new Row(id,name,ItemStack.EMPTY,rune(r),rune(original),mask,details,
                        !r.equals(original),List.of()));
            }
        }
        rows.sort(Comparator.comparing(Row::changed).reversed());
        flip(0);
    }

    private void grid(GuiGraphics g,Row row,int top) {
        var m=shown.materials().get(row.id);
        int left=x+279-m.width()*3/2, y0=top+10-m.height()*3/2;
        g.fill(left-1,y0-1,left+m.width()*3,y0+m.height()*3,0xff101014);
        for (int column=0;column<m.width();column++) for(int r=0;r<m.height();r++) {
            int px=left+column*3, py=y0+r*3;
            g.fill(px,py,px+2,py+2,row.changed?0xff88ed97:0xff83e3f0);
        }
    }

    private void weights(GuiGraphics g,Row row,int top) {
        int left=x+135, width=152;
        Panels.label(g,font,row.name.getString(),x+37,top+6,94,row.changed?Panels.GREEN:0xffffff);
        // Slot widths are equal for readability. Bar boundaries use cumulative percentages
        // so every valid 1% share is visible and the last segment ends at exactly 100%.
        int current=0, base=0;
        for(int i=0;i<row.shares.size();i++) {
            Share part=row.shares.get(i);
            int slot=left+i*width/row.shares.size();
            int color=PART_COLORS[i];
            var pose=g.pose();
            pose.pushPose();
            pose.translate(slot,top+1,0);
            pose.scale(.625f,.625f,1);
            g.renderItem(part.icon,0,0);
            pose.popPose();
            Panels.label(g,font,part.current+"%",slot+12,top+2,width/row.shares.size()-14,color);
            int next=current+part.current, prior=base+part.base;
            g.fill(left+width*current/100,top+12,left+width*next/100,top+16,color);
            if (row.changed) g.fill(left+width*base/100,top+17,left+width*prior/100,top+19,
                    0xff000000 | ((color&0xfefefe)>>>1));
            current=next;
            base=prior;
        }
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float tick) {
        super.renderBackground(g,mx,my,tick);
        g.blitSprite(Panels.PANEL,x,y,304,230);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        if (!valid()) return;
        if (shown!=Workshop.current()) { page=0; refresh(); }
        super.render(g,mx,my,tick);
        boolean fallback=Workshop.clientFallback();
        var status=Component.translatable("balance."+MOD_ID+"."+(fallback?"fallback":shown.equals(BASE)?"standard":"custom"));
        Panels.label(g,font,title.getString(),x+11,y+9,136,0xffffff);
        Panels.label(g,font,status.getString(),x+293-Math.min(141,font.width(status)),y+9,141,fallback?Panels.RED:Panels.AQUA);
        Panels.inset(g,x+10,y+47,284,150);
        Row hover=null;
        for(int i=0;i<ROWS && page*ROWS+i<rows.size();i++) {
            var row=rows.get(page*ROWS+i);
            int top=y+49+21*i;
            if (inspected>=0 ? inspected==page*ROWS+i : mx>=x+12 && mx<x+292 && my>=top && my<top+20) {
                hover=row;
                g.fill(x+12,top,x+292,top+20,0x38ffffff);
            } else if(i%2==1) g.fill(x+12,top,x+292,top+20,0x11000000);
            if (!row.icon.isEmpty()) g.renderItem(row.icon,x+16,top+2);
            if (row.changed) g.fill(x+12,top+2,x+14,top+18,0xff88ed97);
            if (tab==1) {
                weights(g,row,top);
                continue;
            }
            if (tab==0) grid(g,row,top);
            for(int j=0;j<13;j++) if ((row.mask & (1<<j))!=0) {
                int a=x+17+5*(j%5), b=top+3+5*(j/5);
                g.fill(a,b,a+4,b+4,row.changed()?0xff88ed97:0xff83e3f0);
            }
            int valueWidth=Math.min(153,font.width(row.value));
            int right=tab==0?266:287;
            Panels.label(g,font,row.name.getString(),x+37,top+6,right-42-valueWidth,0xffffff);
            Panels.label(g,font,row.value,x+right-valueWidth,top+6,valueWidth,row.changed()?Panels.GREEN:Panels.GOLD);
        }
        g.drawCenteredString(font,(page+1)+" / "+Math.ceilDiv(rows.size(),ROWS),x+82,y+207,0xffffff);
        if (hover!=null) {
            var lines=new ArrayList<net.minecraft.util.FormattedCharSequence>();
            lines.addAll(font.split(hover.name,175));
            if (tab==0 && ArmorSets.bonus(hover.id,2)>0) {
                var set=new ArrayList<Component>();
                LocalArmorTooltip.describeMaterial(set,hover.id,minecraft.player);
                for (var line:set) lines.addAll(font.split(line,175));
            }
            for (var detail:hover.details) lines.addAll(font.split(detail,175));
            if(hover.changed()) lines.addAll(font.split(tr("default",hover.base),175));
            lines.addAll(font.split(Component.literal(hover.id).withStyle(net.minecraft.ChatFormatting.GRAY),175));
            g.renderTooltip(font,lines,inspected<0?mx:x+70,inspected<0?my:y+55+21*(inspected%ROWS));
        }
    }
}
