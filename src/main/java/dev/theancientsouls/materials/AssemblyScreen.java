package dev.theancientsouls.materials;

import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Honing;
import dev.theancientsouls.equipment.HoningText;
import dev.theancientsouls.equipment.PartGrades;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.materials.AssemblyMenu.*;

/** Vanilla manages real stacks and dragging. Plans and results are read-only previews. */
@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class AssemblyScreen extends AbstractContainerScreen<AssemblyMenu> {
    private static final int WIDTH = 296, HEIGHT = 224;
    private static final int GOLD = 0xffdc80, CYAN = 0x91ebef, WHITE = 0xffffff, GRAY = 0xcdcdcd;
    private static final int MISSING = 0xff9586;
    private static final ResourceLocation PANEL = ResourceLocation.withDefaultNamespace("popup/background");
    private static final ResourceLocation SLOT = ResourceLocation.withDefaultNamespace("container/slot");
    private static final ResourceLocation FRAME = ResourceLocation.withDefaultNamespace("gamemode_switcher/slot");
    private static final ResourceLocation ARROW = ResourceLocation.withDefaultNamespace("container/furnace/burn_progress");
    private static final EquipmentTemplate[] TEMPLATES = EquipmentTemplate.values();
    private final Inventory inventory;
    private final List<Button> pickers = new ArrayList<>();
    private final List<Button> filters = new ArrayList<>();
    private int category;

    private static int category(EquipmentTemplate type) {
        if (type.armor() || type.shield()) return 1;
        return switch (type) {
            case SWORD, DAGGER, AXE, DOUBLE_AXE, SPEAR, TRIDENT, MACE, BOW, CROSSBOW -> 0;
            default -> 2;
        };
    }

    private void filter(int group) {
        category=group;
        for (int i=0;i<filters.size();i++) {
            filters.get(i).visible=choosing;
            filters.get(i).active=i!=group;
        }
        for (var template:TEMPLATES)
            pickers.get(template.ordinal()).visible=choosing && category(template)==group;
    }
    private final List<ItemStack> icons = new ArrayList<>();
    private final List<List<ItemStack>> samples=new ArrayList<>();
    private boolean choosing, deleting;
    private int deleteRequest;
    private int shownConfirmation=-1;
    private int measuredRequest=-1, measuredTick=-1;
    private List<AssemblyStats.Change> measurements=List.of();
    private int detailsPage;
    private boolean paging;
    private int pageX, pageY, pageCount;
    private Button template, back;
    private Button assemble, dismantle, confirm;
    private Button parts, less, more;
    private Button modify, honing, cancelEdit;
    private Button nextPatterns, groupPrev, groupNext, corePrev, coreNext;
    private final List<Button> operations = new ArrayList<>(), roles = new ArrayList<>();
    private final List<Button> patterns = new ArrayList<>();
    private Button save, open, one, all, forget, erase;

    @SubscribeEvent
    public static void register(RegisterMenuScreensEvent event) {
        event.register(Materials.ASSEMBLY_MENU.get(), AssemblyScreen::new);
    }

    private AssemblyScreen(AssemblyMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = WIDTH;
        imageHeight = HEIGHT;
        this.inventory = inventory;
    }

    @Override public void onClose() {
        if (choosing) showPicker(false);
        else if (deleting) askForget(false);
        else if (menu.planning() && menu.getCarried().isEmpty()) send(CLOSE_PLAN);
        else super.onClose();
    }

    private ItemStack expectedWork=ItemStack.EMPTY;
    private Component receipt=Component.empty();
    private int receiptUntil;

    private boolean secondBlade() {
        return menu.serviceColumn()==1 && Equipment.isBattleAxe(menu.getSlot(INPUT).getItem());
    }

    private Component path(int index) {
        return HoningText.name(menu.getSlot(4).getItem(),Honing.Improvement.values()[index],secondBlade());
    }

    private void send(int action) {
        if (action==CONFIRM && menu.confirmationRequest()!=shownConfirmation) return;
        expectedWork=ItemStack.EMPTY;
        if (action==CONFIRM && menu.honing() && menu.ready() && menu.getCarried().isEmpty()
                && Accessories.capacity(menu.getSlot(INPUT).getItem())==0) {
            // A click is only a request. Display a receipt after the server sends the actual upgraded workpiece.
            expectedWork=menu.getSlot(PREVIEW).getItem().copy();
            receipt=HoningText.success(menu.getSlot(4).getItem(),
                    Honing.Improvement.valueOf(menu.operation().name()),secondBlade());
            receiptUntil=inventory.player.tickCount+45;
        }
        if (minecraft.gameMode != null && menu.getCarried().isEmpty())
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, menu.request(action));
    }

    private Button button(String label, int action, int x, int y, int w) {
        return control(text(label), b -> send(action), x, y, w, 20);
    }

    private Button control(Component title, Button.OnPress press, int x, int y, int w, int h) {
        return addRenderableWidget(new Button(Button.builder(title, press).bounds(leftPos+x, topPos+y, w, h)) {
            @Override public void renderString(GuiGraphics g, Font font, int color) {
                Panels.centered(g, font, getMessage().getString(), getX()+getWidth()/2,
                    getY()+(getHeight()-font.lineHeight)/2+1, getWidth()-6, color);
            }
        });
    }

    @Override protected void init() {
        super.init();
        modify=button("modify_tab",MODIFY_TAB,66,9,34);
        honing=button("hone_tab",HONE_TAB,102,9,60);
        nextPatterns=button("parts_more",NEXT_PATTERNS,12,9,52);
        groupPrev=control(Component.literal("<"),b->send(GROUP_PREV),15,38,18,18);
        groupNext=control(Component.literal(">"),b->send(GROUP_NEXT),145,38,18,18);
        corePrev=control(Component.literal("<"),b->send(CORE_PREV),168,38,18,18);
        coreNext=control(Component.literal(">"),b->send(CORE_NEXT),263,38,18,18);
        cancelEdit=control(CommonComponents.GUI_CANCEL,b->send(ASSEMBLE_TAB),12,9,52,20);
        operations.clear();
        this.roles.clear();
        for (int i=0; i<4; i++) {
            final int column=i;
            operations.add(control(path(i),b->send(column==3 ? SPECIALIZE : CHOOSE_ACTION+column+1),
                    12+68*i,79,66,17));
            this.roles.add(control(Component.empty(),b->send(CHANGE_ROLE+column),102+46*i,36,44,16));
        }
        parts = button("parts_tab", PART_TAB, 164, 9, 34);
        assemble = button("build_tab", ASSEMBLE_TAB, 200, 9, 38);
        dismantle = button("split_tab", DISASSEMBLE_TAB, 240, 9, 44);
        less = control(Component.literal("−"),b->send(PART_LESS),184,166,20,18);
        more = control(Component.literal("+"),b->send(PART_MORE),264,166,20,18);
        patterns.clear();
        var roles=List.of(EquipmentTemplate.AXE.role(0),EquipmentTemplate.PICKAXE.role(0),
                EquipmentTemplate.SWORD.role(0),EquipmentTemplate.SWORD.role(2));
        for (int i=0; i<4; i++) {
            int action=PART_SELECT+i;
            var button=addRenderableWidget(new Button(Button.builder(roles.get(i),b->send(action))
                    .bounds(leftPos+111+26*i,topPos+53,24,24)) {
                @Override public void renderString(GuiGraphics g, Font font, int color) {}
            });
            patterns.add(button);
        }
        confirm = button("confirm", CONFIRM, 184, 192, 100);
        template = control(menu.template().label(), b -> showPicker(true), 12, 9, 52, 20);
        back = control(CommonComponents.GUI_BACK, b -> onClose(), 218, 9, 66, 20);
        save = control(text("plan_save"), b -> send(SAVE_PLAN), 184, 99, 48, 16);
        open = control(text("plan_open"), b -> send(OPEN_PLAN), 236, 99, 48, 16);
        one = button("plan_one", MAKE_ONE, 184, 169, 100);
        all = button("plan_all", MAKE_ALL, 184, 192, 100);
        forget = control(text("plan_forget"), b -> askForget(true), 142, 9, 72, 20);
        // Confirmation is on the opposite side, out of reach of an accidental second click.
        erase = control(CommonComponents.GUI_YES, b -> {
            if (deleting && deleteRequest == menu.request(FORGET_PLAN)) send(FORGET_PLAN);
            else askForget(false);
        }, 12, 9, 66, 20);
        pickers.clear();
        filters.clear();
        int[] positions=new int[3];
        for (int i=0;i<3;i++) {
            int group=i;
            filters.add(control(text("filter."+i),b->filter(group),12+i*92,35,88,20));
        }
        icons.clear();
        samples.clear();
        for (var blueprint : TEMPLATES) {
            int i = positions[category(blueprint)]++;
            var entry = control(blueprint.label(), b -> {
                send(templateButton(blueprint));
                showPicker(false);
            }, 31+(i%3)*92, 64+(i/3)*28, 69, 19);
            pickers.add(entry);
            var inputs = new ArrayList<ItemStack>(blueprint.size());
            for (int column=0; column<blueprint.size(); column++) inputs.add(blueprint.options(column).getFirst());
            samples.add(inputs);
            icons.add(blueprint.assemble(inputs));
        }
        showPicker(choosing);
    }

    private void showPicker(boolean show) {
        if (show && !menu.getCarried().isEmpty()) return;
        choosing = show;
        menu.hideSlots(show);
        hoveredSlot = null;
        setFocused(null);
        filter(category(menu.template()));
        updateControls();
    }

    private void askForget(boolean ask) {
        if (ask && !menu.getCarried().isEmpty()) return;
        deleting = ask;
        if (ask) deleteRequest = menu.request(FORGET_PLAN);
        setFocused(null);
        updateControls();
    }

    private void updateControls() {
        boolean plan = menu.planning();
        boolean normal = !choosing && !plan;
        boolean free = menu.getCarried().isEmpty();
        boolean split = menu.disassembling();
        boolean craft = menu.makingParts();
        if (!plan || deleteRequest != menu.request(FORGET_PLAN)) deleting = false;
        boolean editing=menu.modifying();
        modify.visible=normal && !menu.grindstoneOnly();
        modify.active=free && (!editing || menu.honing());
        honing.visible=normal && !menu.grindstoneOnly();
        honing.active=free && !menu.honing() && (!editing || !menu.getSlot(INPUT+1).hasItem());
        cancelEdit.visible=normal && editing;
        cancelEdit.active=free;
        var old=editing ? Equipment.parts(menu.getSlot(INPUT).getItem()) : List.<ItemStack>of();
        var schema=EquipmentTemplate.forParts(old);
        for (int i=0; i<4; i++) {
            var action=operations.get(i);
            action.visible=normal && menu.honing()
                    && (i==0 || Accessories.capacity(menu.getSlot(INPUT).getItem())==0);
            action.active=action.visible && free && i+1!=menu.operation().ordinal();
            if (action.visible) action.setMessage(path(i));
            var button=roles.get(i);
            button.visible=normal && editing && schema!=null && i<old.size();
            button.active=button.visible && free && i!=menu.serviceColumn();
            if (button.visible) button.setMessage(schema.role(schema==EquipmentTemplate.SWORD && old.size()==3 && i==2 ? 3 : i));
        }
        template.visible = normal && !craft && !editing;
        parts.visible = assemble.visible = normal && !menu.grindstoneOnly();
        dismantle.visible = confirm.visible = normal;
        parts.active = free && !craft;
        less.visible = more.visible = normal && craft;
        nextPatterns.visible=normal && craft;
        nextPatterns.active=free;
        nextPatterns.setMessage(text(menu.makingCores() ? "parts_back" : menu.partIndex()>=4 ? "parts_cores" : "parts_more"));
        groupPrev.visible=groupNext.visible=corePrev.visible=coreNext.visible=normal && menu.makingCores();
        groupPrev.active=groupNext.active=free && menu.groupCount()>1;
        corePrev.active=coreNext.active=free && menu.variantCount()>1;
        less.active = free && menu.quantity()>1;
        more.active = free && menu.quantity()<menu.batchLimit();
        for (int i=0; i<patterns.size(); i++) {
            var button=patterns.get(i);
            button.visible=normal && craft && !menu.makingCores();
            button.active=free && menu.partIndex()%4!=i;
            if (button.visible) {
                var patternSchema=menu.partIndex()>=4 ? (i%2==0 ? EquipmentTemplate.SPEAR : EquipmentTemplate.DAGGER)
                        : i==0 ? EquipmentTemplate.AXE : i==1 ? EquipmentTemplate.PICKAXE : EquipmentTemplate.SWORD;
                button.setMessage(patternSchema.role(menu.partIndex()>=4 ? i/2 : i==3 ? 2 : 0));
            }
        }
        template.active = free && !split;
        template.setMessage(split && !menu.getSlot(INPUT).hasItem() ? text("auto_template")
                : split ? menu.template().label() : text("pick_template",menu.template().label()));
        assemble.active = free && (split || craft || editing);
        dismantle.active = free && !split;
        confirm.active = free && menu.ready();
        confirm.setMessage(editing ? text("modify_confirm") : craft ? text("parts_make",menu.quantity()) : text(split ? "confirm_split" : "confirm"));
        save.visible = open.visible = normal && menu.upgraded() && !split && !craft && !editing;
        save.active = free && menu.canSavePlan();
        open.active = free && menu.hasPlan();
        back.visible = choosing || plan;
        back.active = choosing || deleting || free;
        back.setMessage(deleting ? CommonComponents.GUI_CANCEL : CommonComponents.GUI_BACK);
        forget.visible = plan && !deleting;
        erase.visible = plan && deleting;
        forget.active = erase.active = free;
        one.visible = all.visible = plan;
        one.active = all.active = free && plan && !deleting && menu.ready() && menu.batchCount() > 0;
        if (plan) all.setMessage(text("plan_all",menu.batchCount()));
        if (getFocused() instanceof Button current && !current.visible) setFocused(null);
    }

    private void picker(GuiGraphics g) {
        Panels.label(g,font,text("templates").getString(),leftPos+13,topPos+15,200,GOLD);
        var current = menu.template();
        if (category(current)!=category) for (var candidate:TEMPLATES) {
            if (category(candidate)==category) { current=candidate; break; }
        }
        for (var blueprint : TEMPLATES) {
            if (category(blueprint)!=category) continue;
            int i = blueprint.ordinal();
            var button = pickers.get(i);
            if (button.isHoveredOrFocused()) current = blueprint;
            int left=button.getX()-19, top=button.getY();
            Panels.inset(g,left,top,18,18);
            if (menu.template()==blueprint || button.isHoveredOrFocused())
                g.renderOutline(left,top,18,18,menu.template()==blueprint?0xffffd371:0xff91ebef);
            g.renderItem(icons.get(i),left+1,top+1);
            if (menu.template()==blueprint) g.fill(button.getX(),button.getY()+16,
                    button.getX()+button.getWidth(),button.getY()+17,0xffffd371);
        }
        var hint = Component.empty();
        for (int i = 0; i < current.size(); i++) {
            if (i != 0) hint.append(" + ");
            hint.append(current.role(i));
        }
        Panels.inset(g,leftPos+12,topPos+193,272,22);
        var parts=samples.get(current.ordinal());
        for (int i=0;i<parts.size();i++) g.renderItem(parts.get(i),leftPos+16+18*i,topPos+196);
        int begin=20+18*parts.size();
        Panels.centered(g,font,hint.getString(),leftPos+(begin+280)/2,topPos+200,280-begin,CYAN);
    }

    private int partCenter(int index) {
        if (menu.disassembling() && menu.columns()==1) return 190;
        if (menu.disassembling()) return menu.columns()==4 ? 119 + 48 * index : 132 + 62 * index;
        return menu.getSlot(INPUT + index).x + 8;
    }

    private int gearCenter() {
        if (menu.disassembling()) return menu.getSlot(INPUT).x + 8;
        return menu.columns()==4 ? 254 : 247;
    }
    private int gearSlot() { return menu.disassembling() ? INPUT : PREVIEW; }
    private int partSlot(int index) { return (menu.disassembling() ? 4 : INPUT) + index; }

    // Real slots use the native hover test. Only inactive previews need custom tooltip areas.
    private int previewAt(int mx, int my) {
        int x = mx - leftPos, y = my - topPos;
        if (y < 52 || y >= 78) return -1;
        if (!menu.disassembling() && Math.abs(x - gearCenter()) < 13) return gearSlot();
        if (menu.disassembling() || menu.planning()) {
            for (int i = 0; i < menu.columns(); i++)
                if (Math.abs(x - partCenter(i)) < 13) return partSlot(i);
        }
        return -1;
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        // The tabs replace the title. The inventory caption is drawn with the slot grid.
        if (!menu.makingParts() || menu.makingCores() || choosing) return;
        for (int i=0; i<patterns.size(); i++) {
            var part=menu.getSlot(PartBench.SLOTS[i]).getItem();
            if (part.isEmpty() && menu.partIndex()>=4) part=(i%2==0 ? EquipmentTemplate.SPEAR : EquipmentTemplate.DAGGER)
                    .options(i/2).getFirst();
            if (part.isEmpty()) part=switch (i) {
                case 0 -> EquipmentTemplate.AXE.options(0).getFirst();
                case 1 -> EquipmentTemplate.PICKAXE.options(0).getFirst();
                case 2 -> EquipmentTemplate.SWORD.options(0).getFirst();
                default -> Equipment.guard("iron");
            };
            int x=115+26*i;
            if (menu.getSlot(PartBench.SLOTS[i]).hasItem()) g.renderItem(part,x,57);
            else ghost(g,part,x,57);
            if (menu.partIndex()%4==i) g.renderOutline(x-4,53,24,24,0xffffd371);
        }
    }

    // Keep normal-sized lines when possible. For longer translations find the smallest
    // wrap width that fits the available rows, then compress only rows that still overflow.
    private List<FormattedText> rows(String message, int limit, int count) {
        String s = message.replace('\n',' ').replace('\r',' ');
        int low = limit, high = Math.max(limit, font.width(s));
        if (low == high) return List.of(FormattedText.of(s));
        var splitter = font.getSplitter();
        var lines = splitter.splitLines(s, limit, Style.EMPTY);
        if (lines.size() <= count) return lines;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (splitter.splitLines(s, mid, Style.EMPTY).size() > count) low = mid + 1;
            else high = mid;
        }
        return splitter.splitLines(s, low, Style.EMPTY);
    }

    private void notes(GuiGraphics g, Component message, int y, int count, int color) {
        for (var line : rows(message.getString(), 90, count)) {
            Panels.label(g,font,line.getString(),leftPos+189,topPos+y,90,color);
            y += 12;
        }
    }

    private static void ghost(GuiGraphics g, ItemStack example, int x, int y) {
        g.renderItem(example,x,y);
        g.pose().pushPose();
        g.pose().translate(0,0,160);
        g.fill(x,y,x+16,y+16,0xad8b8b8b);
        g.pose().popPose();
    }

    // These cells show the material's capacity, not the position of any existing enchantment.
    private void grid(GuiGraphics g, ItemStack part, int x, int y) {
        var material=PartGrades.material(part);
        if (material==null) return;
        for (int r=0;r<material.height();r++) for (int c=0;c<material.width();c++) {
            int left=x+c*2, top=y+r*2;
            g.fill(left,top,left+1,top+1,0xff91ebef);
        }
    }

    private void preview(GuiGraphics g, int slot, int center, Component role, boolean output, boolean hover) {
        int x = leftPos + center;
        var stack = menu.getSlot(slot).getItem();
        boolean empty = stack.isEmpty();
        boolean marked = !output && (menu.missing(slot-INPUT) || menu.conflicted(slot-INPUT));
        int labelWidth = menu.columns()==1 && output ? 144 : menu.columns()==4 || !output ? 46 : 60;
        if (slot == gearSlot() && !menu.disassembling()) labelWidth = menu.columns()==4 ? 62 : 70;
        Panels.centered(g,font,role.getString(),x,topPos+40,labelWidth,marked ? MISSING : output ? GOLD : WHITE);
        if (output || menu.planning()) {
            if (output && !empty) g.fill(x-14,topPos+51,x+14,topPos+79,0xffe8bd63);
            if (marked) g.fill(x-14,topPos+51,x+14,topPos+79,0xffed6a5e);
            g.blitSprite(FRAME,x-13,topPos+52,26,26);
            if (hover) g.fill(x-12,topPos+53,x+12,topPos+77,0x50ffffff);
            if (!empty) {
                g.renderItem(stack,x-8,topPos+57);
                g.renderItemDecorations(font,stack,x-8,topPos+57);
            }
        } else {
            if (marked) g.fill(x-10,topPos+55,x+10,topPos+75,0xffed6a5e);
            g.blitSprite(SLOT,x-9,topPos+56,18,18);
            if (!menu.disassembling()) {
                if (empty && menu.getCarried().isEmpty())
                    ghost(g,samples.get(menu.template().ordinal()).get(slot-INPUT),x-8,topPos+57);
                if (!empty) grid(g,stack,x-20,topPos+60);
            }
        }
        if (marked) g.drawString(font,"!",x+10,topPos+52,MISSING);
        var lines = rows(empty ? "—" : stack.getHoverName().getString(), labelWidth, 2);
        int tint = marked ? MISSING : empty ? 0x999999 : output ? GOLD : GRAY;
        int y = topPos + (lines.size() == 1 ? 84 : 80);
        for (var line : lines) {
            Panels.centered(g,font,line.getString(),x,y,labelWidth,tint);
            y += font.lineHeight;
        }
    }

    private void inventory(GuiGraphics g) {
        if (menu.planning()) Panels.label(g,font,menu.planHint().getString(),leftPos+12,topPos+119,162,WHITE);
        else Panels.label(g,font,inventory.getDisplayName().getString(),leftPos+12,topPos+119,84,WHITE);
        if (menu.modifying() && menu.getSlot(PREVIEW).hasItem())
            Panels.label(g,font,text("compare_more").getString(),leftPos+100,topPos+119,73,CYAN);
        for (int k=0; k<36; k++) {
            var slot = menu.getSlot(INVENTORY+k);
            int x = leftPos + slot.x - 1, y = topPos + slot.y - 1;
            g.blitSprite(SLOT,x,y,18,18);
            if (menu.planning() && menu.selectedColumn(slot.getContainerSlot()) >= 0) {
                g.fill(x,y,x+18,y+18,0xfff8d371);
                g.fill(x+1,y+1,x+17,y+17,0xff62502c);
            }
        }
    }

    private void stat(GuiGraphics g, int y, String key, int value, int tint) {
        String s = Integer.toString(value);
        Panels.label(g,font,text(key).getString(),leftPos+190,topPos+y,84-font.width(s),GRAY);
        g.drawString(font,s,leftPos+278-font.width(s),topPos+y,tint);
    }

    private void summary(GuiGraphics g, boolean split, ItemStack status) {
        Panels.label(g,font,text(split ? "return_title" : "preview").getString(),leftPos+185,topPos+119,98,GOLD);
        g.fill(leftPos+184,topPos+132,leftPos+284,topPos+186,0xff202020);
        var gear = menu.getSlot(gearSlot()).getItem();
        if (menu.ready() && !gear.isEmpty()) {
            if (split) {
                stat(g,137,"return_count",menu.columns(),WHITE);
                Panels.pips(g,leftPos+190,topPos+151,88,8,freeSlots(),menu.columns(),0xffb2ffac);
                Panels.label(g,font,text("slot_total",freeSlots(),menu.columns()).getString(),leftPos+190,topPos+167,88,GOLD);
            } else {
                if (menu.template().storage()) {
                    notes(g,text("capacity",Accessories.capacity(gear)),137,2,GOLD);
                    notes(g,Accessories.mainMaterial(gear).getHoverName(),161,2,CYAN);
                    return;
                }
                stat(g,136,"level",Equipment.level(gear),GOLD);
                int gap = Equipment.skillGap(inventory.player,gear);
                Panels.label(g,font,AssemblyStats.largestGap(inventory.player,gear).getString(),leftPos+190,
                        topPos+150,88,gap>0 ? 0xffad83 : 0xb2ffac);
                int max=Math.max(1,gear.getMaxDamage()-1);
                int life=Math.max(0,max-gear.getDamageValue());
                stat(g,164,"durability",life,WHITE);
                Panels.meter(g,leftPos+190,topPos+176,88,6,(double)life/max,life*5L<=max?0xffff9586:0xffb2ffac);
            }
        } else if (status.is(Items.BARRIER)) {
            notes(g,status.getHoverName(),137,split?2:4,MISSING);
            if (split && !gear.isEmpty() && freeSlots()<menu.columns()) {
                Panels.pips(g,leftPos+190,topPos+162,88,6,freeSlots(),menu.columns(),0xffff9586);
                Panels.label(g,font,text("slot_total",freeSlots(),menu.columns()).getString(),leftPos+190,topPos+173,88,MISSING);
            }
        } else {
            var hint = status.isEmpty() ? text(split ? "choose_gear" : "missing") : status.getHoverName();
            notes(g,hint,137,4,GRAY);
        }
    }

    private int freeSlots() {
        int count = 0;
        for (var stack : inventory.items) if (stack.isEmpty()) count++;
        return count;
    }

    private void runeSummary(GuiGraphics g, List<Component> problem) {
        Panels.label(g,font,problem.getFirst().getString(),leftPos+185,topPos+119,98,MISSING);
        g.fill(leftPos+184,topPos+132,leftPos+284,topPos+186,0xff202020);
        notes(g,problem.get(1),137,4,WHITE);
    }

    private void runeHelp(GuiGraphics g, ItemStack status, List<Component> problem, int mx, int my) {
        var lines = new ArrayList<FormattedCharSequence>();
        int limit = Math.min(240,Math.max(mx,width-mx)-20);
        lines.addAll(font.split(status.getHoverName(),limit));
        lines.addAll(font.split(problem.getFirst().copy().withStyle(ChatFormatting.GOLD),limit));
        lines.addAll(font.split(problem.get(1),limit));
        lines.addAll(font.split(text("replace_rune_part").withStyle(ChatFormatting.GRAY),limit));
        g.renderTooltip(font,lines,mx,my);
    }

    private Component shortage(int column) {
        return text("plan_missing",menu.role(column),menu.getSlot(INPUT+column).getItem().getHoverName())
                .withStyle(ChatFormatting.RED);
    }

    private int stock(ItemStack part) {
        int total=0;
        for (var stack:inventory.items)
            if (stack.is(part.getItem()) && PartBench.plain(stack)) total+=stack.getCount();
        return total;
    }

    private int perSet(ItemStack part) {
        int count=0;
        for (int i=0;i<menu.columns();i++) if (menu.getSlot(INPUT+i).getItem().is(part.getItem())) count++;
        return count;
    }

    private void planStock(GuiGraphics g) {
        for (int i=0;i<menu.columns();i++) {
            var item=menu.getSlot(INPUT+i).getItem();
            if (item.isEmpty()) continue;
            int have=stock(item), need=perSet(item);
            Panels.centered(g,font,have+" / "+need,leftPos+partCenter(i),topPos+103,44,have>=need?CYAN:MISSING);
        }
        Panels.centered(g,font,text("stock_ratio").getString(),leftPos+gearCenter(),topPos+103,62,GRAY);
    }

    private void planSummary(GuiGraphics g, ItemStack status) {
        int count = menu.batchCount();
        Panels.label(g,font,text("plan_count",count).getString(),leftPos+185,topPos+119,98,count>0 ? GOLD : MISSING);
        g.fill(leftPos+184,topPos+132,leftPos+284,topPos+164,0xff202020);
        var gear = menu.getSlot(PREVIEW).getItem();
        if (count>0 && !gear.isEmpty()) {
            if (menu.template().storage()) {
                notes(g,text("capacity",Accessories.capacity(gear)),137,2,GOLD);
                return;
            }
            stat(g,137,"level",Equipment.level(gear),GOLD);
            int gap = Equipment.skillGap(inventory.player,gear);
            stat(g,150,"gap",gap,gap>0 ? 0xffad83 : 0xb2ffac);
            return;
        }
        int missing=0;
        for (int i=0; i<menu.columns(); i++) {
            if (!menu.missing(i)) continue;
            g.renderItem(menu.getSlot(INPUT+i).getItem(),leftPos+190+23*missing++,topPos+134);
        }
        if (missing>0) Panels.label(g,font,text("short_parts",missing).getString(),leftPos+190,topPos+153,88,MISSING);
        else notes(g,status.isEmpty()?text("missing"):status.getHoverName(),137,2,MISSING);
    }

    private void planHelp(GuiGraphics g, ItemStack status, int mx, int my) {
        var lines = new ArrayList<Component>();
        for (int i=0; i<menu.columns(); i++) if (menu.missing(i)) lines.add(shortage(i));
        if (lines.isEmpty() && !menu.ready() && !status.isEmpty()) lines.add(status.getHoverName());
        for (int i=0;i<menu.columns();i++) {
            var item=menu.getSlot(INPUT+i).getItem();
            if (item.isEmpty()) continue;
            boolean duplicate=false;
            for (int j=0;j<i;j++) if (menu.getSlot(INPUT+j).getItem().is(item.getItem())) duplicate=true;
            if (!duplicate) {
                int units=inventory.player.isCreative() || one.isHovered() ? 1 : Math.max(1,menu.batchCount());
                lines.add(text("need_batch",item.getHoverName(),perSet(item)*units,stock(item)));
            }
        }
        lines.add(menu.planHint().withStyle(ChatFormatting.GRAY));
        detailTooltip(g,lines,mx,my);
    }

    private void partHelp(GuiGraphics g, ItemStack stack, int column, List<Component> problem, int mx, int my) {
        if (hasShiftDown() && !stack.isEmpty()) {
            g.renderTooltip(font,stack,mx,my);
            return;
        }
        var lines = new ArrayList<Component>();
        boolean example = stack.isEmpty();
        if (example) {
            stack = menu.template().options(column).getFirst();
            lines.add(text("example",menu.role(column),stack.getHoverName()).withStyle(ChatFormatting.GRAY));
        } else lines.add(stack.getHoverName().copy().withStyle(ChatFormatting.GOLD));
        lines.add(text("part_role",menu.role(column)).withStyle(ChatFormatting.GRAY));
        if (menu.template().storage()) {
            for (var allowed:menu.template().options(column))
                lines.add(allowed.getHoverName().copy().withStyle(ChatFormatting.AQUA));
            if (menu.planning() && menu.missing(column)) lines.add(shortage(column));
            detailTooltip(g,lines,mx,my);
            return;
        }
        if (menu.template().armor() && column == 1)
            lines.add(Component.translatable("tooltip." + MOD_ID + ".local_armor_connector",
                    dev.theancientsouls.traits.MaterialTraits.connectorProtection(stack)).withStyle(ChatFormatting.GREEN));
        var material = PartGrades.material(stack);
        int grade = material == null ? 0 : material.level();
        lines.add((grade > 0 ? text("part_grade",grade) : text("part_grade_unknown"))
                .withStyle(ChatFormatting.AQUA));
        lines.add(text("part_weight",menu.partWeight(column)).withStyle(ChatFormatting.YELLOW));
        if (material != null)
            lines.add(text("part_grid",material.width(),material.height()).withStyle(ChatFormatting.LIGHT_PURPLE));
        else lines.add(text("part_grid_unknown").withStyle(ChatFormatting.GRAY));
        lines.add(text("part_grid_hint").withStyle(ChatFormatting.DARK_GRAY));
        if (menu.planning() && menu.missing(column)) {
            lines.add(shortage(column));
            lines.add(menu.planHint().withStyle(ChatFormatting.GRAY));
        } else if (menu.conflicted(column) && problem.size() == 2) {
            lines.add(problem.getFirst().copy().withStyle(ChatFormatting.RED));
            lines.add(problem.get(1));
            lines.add(text("replace_rune_part").withStyle(ChatFormatting.GRAY));
        }
        if (!example) lines.add(text("part_shift").withStyle(ChatFormatting.DARK_GRAY));
        detailTooltip(g,lines,mx,my);
    }

    private void detailTooltip(GuiGraphics g, List<Component> details, int mx, int my) {
        var lines = new ArrayList<FormattedCharSequence>();
        int limit = Math.min(240,Math.max(mx,width-mx)-20);
        for (Component detail : details) lines.addAll(font.split(detail,limit));
        int rows=Math.max(1,(height-30)/(font.lineHeight+1));
        if (lines.size()>rows) {
            if (Math.abs(mx-pageX)>2 || Math.abs(my-pageY)>2) detailsPage=0;
            paging=true;
            pageX=mx;
            pageY=my;
            pageCount=Math.ceilDiv(lines.size(),rows);
            detailsPage=Math.min(detailsPage,pageCount-1);
            int first=detailsPage*rows;
            lines=new ArrayList<>(lines.subList(first,Math.min(lines.size(),first+rows)));
            lines.add(text("scroll",detailsPage+1,pageCount).withStyle(ChatFormatting.AQUA).getVisualOrderText());
        } else detailsPage=0;
        if (!lines.isEmpty()) g.renderTooltip(font,lines,mx,my);
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (paging && dy!=0 && Math.abs(x-pageX)<=2 && Math.abs(y-pageY)<=2) {
            detailsPage=Math.clamp(detailsPage-(int)Math.signum(dy),0,pageCount-1);
            return true;
        }
        return super.mouseScrolled(x,y,dx,dy);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float tick) {
        if ((menu.disassembling() || menu.planning() || menu.makingParts() || menu.modifying()) && choosing) showPicker(false);
        updateControls();
        if (!paging) detailsPage=0;
        paging=false;
        shownConfirmation=confirm.visible && confirm.active ? menu.confirmationRequest() : -1;
        super.render(g,mx,my,tick);
        if (choosing) picker(g);
        else if (menu.getCarried().isEmpty() && !isQuickCrafting) renderTooltip(g,mx,my);
    }

    @Override protected void renderBg(GuiGraphics g, float tick, int mx, int my) {
        g.blitSprite(PANEL, leftPos, topPos, WIDTH, HEIGHT);
        if (choosing) return;
        boolean split = menu.disassembling();
        boolean plan = menu.planning();
        int hover = previewAt(mx,my);
        var status = menu.getSlot(CONFIRM).getItem();
        var problem = menu.runeProblem();
        if (deleting) {
            Panels.centered(g,font,text("plan_question").getString(),leftPos+148,topPos+15,130,MISSING);
        } else if (plan) {
            Panels.label(g,font,text("plan_title",menu.template().label()).getString(),leftPos+12,topPos+15,125,GOLD);
        } else {
            var tab = menu.honing() ? honing : menu.modifying() ? modify : menu.makingParts() ? parts : split ? dismantle : assemble;
            g.fill(tab.getX(),topPos+28,tab.getX()+tab.getWidth(),topPos+30,0xffffd371);
        }
        g.fill(leftPos+10,topPos+34,leftPos+286,topPos+98,0xff202020);
        if (menu.modifying()) {
            servicePage(g);
            return;
        }
        if (menu.makingParts()) {
            partPage(g);
            return;
        }
        preview(g,gearSlot(),gearCenter(),text(split ? "gear" : "product"),!split,hover==gearSlot());
        int arrow = (gearCenter() + partCenter(split ? 0 : menu.columns()-1))/2;
        g.blitSprite(ARROW,leftPos+arrow-12,topPos+57,24,16);
        for (int i=0; i<menu.columns(); i++) {
            preview(g,partSlot(i),partCenter(i),menu.role(i),split,hover==partSlot(i));
            if (i>0) g.drawCenteredString(font,"+",leftPos+(partCenter(i-1)+partCenter(i))/2,topPos+61,GRAY);
        }
        if (!problem.isEmpty()) {
            Panels.centered(g,font,text("replace_rune_part").getString(),
                    leftPos+(save.visible ? 93 : 148),topPos+103,save.visible ? 162 : 274,MISSING);
        } else if (save.visible) {
            Panels.centered(g,font,text("plan_pick").getString(),leftPos+93,topPos+103,162,CYAN);
        } else if (plan) {
            planStock(g);
        } else {
            var hint = text(menu.reclaiming() ? "reclaim_hint" : split && !menu.upgraded() ? "choose_vanilla"
                    : menu.legacy() ? "legacy" : split ? "hint_split" : "hint_upgrade");
            Panels.centered(g,font,hint.getString(),leftPos+148,topPos+102,274,menu.reclaiming() ? GOLD : CYAN);
        }
        inventory(g);
        if (plan) planSummary(g,status);
        else if (!problem.isEmpty()) runeSummary(g,problem);
        else summary(g,split,status);
    }

    private ItemStack nextPart() {
        var result=menu.getSlot(PREVIEW).getItem();
        if (!Equipment.isEquipment(result)) return result;
        var parts=Equipment.parts(result);
        var schema=EquipmentTemplate.forParts(parts);
        if (schema==null || menu.serviceColumn()>=parts.size()) return ItemStack.EMPTY;
        return schema.displayParts(parts).get(menu.serviceColumn());
    }

    private void change(GuiGraphics g, AssemblyStats.Change row, int y) {
        int tint=row.trend()>0 ? 0xb2ffac : row.trend()<0 ? MISSING : WHITE;
        int base=leftPos+188;
        String delta=row.before()+"→"+row.after();
        int span=Math.min(63,font.width(delta));
        Panels.label(g,font,text("brief."+row.key()).getString(),base,topPos+y,89-span,GRAY);
        Panels.label(g,font,delta,base+92-span,topPos+y,span,tint);
        if (row.trend()!=0) g.fill(base-3,topPos+y,base-1,topPos+y+8,0xff000000|tint);
    }

    private void servicePage(GuiGraphics g) {
        inventory(g);
        var action=menu.operation();
        var work=menu.getSlot(INPUT).getItem();
        var result=menu.getSlot(PREVIEW).getItem();
        var original=menu.getSlot(4).getItem();
        var next=nextPart();
        var material=menu.getSlot(5).getItem();
        for (int i=0; i<(menu.honing()?1:2); i++) {
            int x=leftPos+33+48*i;
            Panels.centered(g,font,text(i==0 ? "modify_work" : "modify_part").getString(),x,topPos+40,43,WHITE);
            g.blitSprite(SLOT,x-9,topPos+56,18,18);
        }
        if (Accessories.capacity(work)>0)
            Panels.centered(g,font,text("expand_hint").getString(),leftPos+192,topPos+40,178,CYAN);
        else if (!Equipment.isEquipment(work))
            Panels.centered(g,font,text("modify_input").getString(),leftPos+192,topPos+40,178,GRAY);
        int[] centers={124,183,259};
        var items=List.of(original,next,result);
        for (int i=0; i<3; i++) {
            int x=leftPos+centers[i];
            g.blitSprite(SLOT,x-9,topPos+56,18,18);
            if (!items.get(i).isEmpty()) g.renderItem(items.get(i),x-8,topPos+57);
        }
        g.blitSprite(ARROW,leftPos+142,topPos+57,24,16);
        Panels.centered(g,font,text("product").getString(),leftPos+222,topPos+61,47,GOLD);
        if (menu.honing()) {
            var selected=operations.get(action.ordinal()-1);
            g.fill(selected.getX(),topPos+95,selected.getX()+selected.getWidth(),topPos+97,0xffffd371);
            if (Accessories.capacity(work)>0) {
                Panels.centered(g,font,text("capacity",Accessories.capacity(work)).getString(),leftPos+78,topPos+61,64,CYAN);
            } else if (!original.isEmpty()) {
                Panels.centered(g,font,Honing.progress(original).getString(),leftPos+78,topPos+52,64,CYAN);
                Panels.meter(g,leftPos+47,topPos+61,62,4,Honing.practiceFraction(original),0xff91ebef);
                Panels.centered(g,font,text("hone_rank",Honing.rank(original)).getString(),leftPos+78,topPos+66,62,GOLD);
                Panels.pips(g,leftPos+47,topPos+75,62,4,Honing.rank(original),5,0xffffdc80);
            }
        } else Panels.centered(g,font,text("swap_hint").getString(),leftPos+148,topPos+83,262,CYAN);
        if (!expectedWork.isEmpty() && inventory.player.tickCount<receiptUntil && ItemStack.matches(work,expectedWork)) {
            Panels.centered(g,font,receipt.getString(),leftPos+148,topPos+103,274,0xff92ef9a);
        } else if (!material.isEmpty()) {
            g.renderItem(material,leftPos+15,topPos+99);
            Panels.centered(g,font,text("modify_cost",material.getHoverName(),menu.rawCost(),menu.fiberCost()).getString(),
                    leftPos+126,topPos+103,183,menu.ready()?CYAN:MISSING);
            Panels.pips(g,leftPos+224,topPos+104,55,7,menu.fiberCost(),menu.rawCost(),menu.ready()?0xff91ebef:0xffff9586);
        } else {
            var message=menu.ready() ? (action==AssemblyService.Action.SWAP ? text("modify_return")
                    : text("hone_choice",path(action.ordinal()-1)))
                    : menu.getSlot(CONFIRM).getItem().getHoverName();
            Panels.centered(g,font,message.getString(),leftPos+148,topPos+103,274,menu.ready()?CYAN:MISSING);
        }
        Panels.label(g,font,text("modify_before").getString(),leftPos+184,topPos+119,100,GOLD);
        g.fill(leftPos+184,topPos+131,leftPos+284,topPos+188,0xff202020);
        if (Accessories.capacity(work)>0) {
            measurements=List.of();
            notes(g,text("capacity",Accessories.capacity(work)),134,1,WHITE);
            if (!result.isEmpty()) notes(g,text("capacity",Accessories.capacity(result)),150,1,CYAN);
            notes(g,Accessories.mainMaterial(work).getHoverName(),166,2,GOLD);
            return;
        }
        // Recompute on a fresh server quote or a new tick (skills, weather and worn armor can change).
        int request=menu.confirmationRequest();
        if (measuredRequest!=request || measuredTick!=inventory.player.tickCount) {
            measurements=AssemblyStats.measures(inventory.player,work,result,original,next);
            measuredRequest=request;
            measuredTick=inventory.player.tickCount;
        }
        if (menu.honing()) {
            if (original.isEmpty()) {
                notes(g,text("hone_help"),135,4,CYAN);
                return;
            }
            var gain=HoningText.gain(original,Honing.Improvement.valueOf(action.name()),secondBlade());
            if (measurements.isEmpty()) {
                boolean full=action==AssemblyService.Action.REINFORCE ? Honing.rank(original)>=5 : Honing.choices(original)>=3;
                notes(g,full ? menu.getSlot(CONFIRM).getItem().getHoverName() : gain,135,2,full ? MISSING : CYAN);
                Panels.label(g,font,text("choices",Honing.choices(original)).getString(),leftPos+189,topPos+159,90,GRAY);
                Panels.pips(g,leftPos+189,topPos+171,90,8,Honing.choices(original),3,0xff91ebef);
                return;
            }
            notes(g,gain,134,2,CYAN);
            String focus=switch(action) {
                case RESILIENT -> "modify_protection";
                case KEEN -> "modify_power";
                case SPECIALIZE -> "modify_action_4";
                default -> "modify_rank";
            };
            var chosen=measurements.stream().filter(row -> row.key().equals(focus)).findFirst().orElseThrow();
            change(g,chosen,160);
            var extra=measurements.stream().filter(row -> row!=chosen && !row.before().equals(row.after())).findFirst();
            if (extra.isPresent()) change(g,extra.get(),174);
            else {
                Panels.label(g,font,text("choices",Honing.choices(next)).getString(),leftPos+188,topPos+173,53,GRAY);
                Panels.pips(g,leftPos+244,topPos+175,36,6,Honing.choices(next),3,0xff91ebef);
            }
            return;
        }
        if (measurements.isEmpty()) {
            notes(g,menu.getSlot(CONFIRM).getItem().getHoverName(),137,4,MISSING);
            return;
        }
        int row=0;
        for (var value:measurements) {
            if (value.before().equals(value.after())) continue;
            change(g,value,134+row++*10);
            if (row==4) break;
        }
        if (row==0) notes(g,text("no_difference"),135,3,GRAY);
        if (Equipment.isEquipment(result)) Panels.label(g,font,AssemblyStats.largestGap(inventory.player,result).getString(),
                leftPos+188,topPos+175,92,Equipment.skillGap(inventory.player,result)>0 ? MISSING : CYAN);
    }

    private List<ItemStack> partSupplies() {
        if (menu.fiberCost()<=0) return List.of();
        if (menu.partIndex()!=3) return List.of(Materials.PLANT_FIBER.toStack());
        return PartBench.fasteners(inventory.player.level(),menu.getSlot(INPUT).getItem(),
                menu.getSlot(PREVIEW).getItem());
    }

    private static boolean matchesSupply(List<ItemStack> choices,ItemStack stack) {
        return PartBench.plain(stack) && choices.stream().anyMatch(s -> ItemStack.isSameItemSameComponents(s,stack));
    }

    private void partPage(GuiGraphics g) {
        inventory(g);
        if (menu.makingCores()) {
            corePage(g);
            return;
        }
        var raw=menu.getSlot(INPUT).getItem();
        var choices=partSupplies();
        var offered=menu.getSlot(INPUT+1).getItem();
        var example=matchesSupply(choices,offered) ? offered : choices.isEmpty() ? ItemStack.EMPTY
                : choices.get((int)(net.minecraft.Util.getMillis()/1600%choices.size()));
        var result=menu.getSlot(PREVIEW).getItem();
        boolean shortSupply=false;
        for (int i=0; i<2; i++) {
            int x=leftPos+33+48*i;
            g.blitSprite(SLOT,x-9,topPos+56,18,18);
            int used=(i==0 ? menu.rawCost() : menu.fiberCost())*menu.quantity();
            var stack=menu.getSlot(INPUT+i).getItem();
            if (used>0) {
                int have=(i==0 ? PartBench.plain(stack) : matchesSupply(choices,stack)) ? stack.getCount() : 0;
                shortSupply|=have<used;
                if (i==1 && !example.isEmpty() && stack.isEmpty() && menu.getCarried().isEmpty())
                    ghost(g,example,x-8,topPos+57);
                Panels.centered(g,font,have+" / "+used,x,topPos+79,42,have>=used?CYAN:MISSING);
                Panels.meter(g,x-18,topPos+90,36,5,(double)have/used,have>=used?0xff91ebef:0xffff9586);
            }
        }
        Panels.centered(g,font,(example.isEmpty()?text("parts_extra"):example.getHoverName()).getString(),
                leftPos+83,topPos+40,46,GRAY);
        Panels.centered(g,font,(raw.isEmpty()?text("input_type"):raw.getHoverName()).getString(),leftPos+32,topPos+40,42,GRAY);
        Panels.centered(g,font,patterns.get(menu.partIndex()%4).getMessage().getString(),leftPos+162,topPos+40,98,GOLD);
        g.blitSprite(ARROW,leftPos+218,topPos+57,24,16);
        g.blitSprite(FRAME,leftPos+248,topPos+52,26,26);
        g.renderItem(result,leftPos+253,topPos+57);
        if (!result.isEmpty()) Panels.centered(g,font,result.getHoverName().getString(),leftPos+196,topPos+81,172,GOLD);
        var hint=text(menu.partIndex()>=4 ? "parts_more_help" : "parts_help");
        if (!result.isEmpty()) {
            if (shortSupply) hint=text("modify_short");
            else if (freeSlots()<menu.quantity()) hint=text("slot_total",freeSlots(),menu.quantity());
            else hint=text("stock_need");
        }
        Panels.centered(g,font,hint.getString(),leftPos+148,topPos+103,274,menu.ready()||result.isEmpty()?CYAN:MISSING);
        Panels.label(g,font,text("preview").getString(),leftPos+185,topPos+119,98,GOLD);
        g.fill(leftPos+184,topPos+132,leftPos+284,topPos+165,0xff202020);
        if (!result.isEmpty()) {
            stat(g,137,"durability",result.getMaxDamage(),WHITE);
            stat(g,151,"level",PartGrades.grade(result),GOLD);
        } else notes(g,text("parts_stock"),137,2,MISSING);
        Panels.centered(g,font,menu.quantity()+" / "+menu.batchLimit(),leftPos+234,topPos+171,56,WHITE);
    }

    private void corePage(GuiGraphics g) {
        var result=menu.getSlot(PREVIEW).getItem();
        var schema=EquipmentTemplate.forHead(result);
        String title=(schema==null ? text("parts_other") : schema.label()).getString();
        Panels.centered(g,font,title+" "+menu.rawCost()+"/"+menu.groupCount(),leftPos+89,topPos+43,106,GOLD);
        Panels.centered(g,font,text("variant").getString()+" "+menu.fiberCost()+"/"+menu.variantCount(),leftPos+224,topPos+43,69,WHITE);
        var status=menu.getSlot(CONFIRM).getItem();
        for (int i=0; i<4; i++) {
            var item=menu.getSlot(INPUT+i).getItem();
            if (item.isEmpty()) continue;
            int x=leftPos+14+44*i;
            g.blitSprite(SLOT,x,topPos+66,18,18);
            g.renderItem(item,x+1,topPos+67);
            int have=stock(item), need=menu.coreCost(i);
            Panels.label(g,font,"×"+need,x+19,topPos+71,24,have>=need?WHITE:MISSING);
            Panels.meter(g,x,topPos+85,38,3,(double)have/Math.max(1,need),have>=need?0xff91ebef:0xffff9586);
            Panels.centered(g,font,have+"/"+need,x+19,topPos+89,40,have>=need?CYAN:MISSING);
        }
        g.blitSprite(ARROW,leftPos+194,topPos+66,24,16);
        g.blitSprite(FRAME,leftPos+239,topPos+61,26,26);
        if (!result.isEmpty()) {
            g.renderItem(result,leftPos+244,topPos+66);
            grid(g,result,leftPos+224,topPos+70);
        }
        Panels.centered(g,font,result.isEmpty()?text("parts_stock").getString():result.getHoverName().getString(),
                leftPos+148,topPos+102,272,GOLD);
        Panels.label(g,font,status.getHoverName().getString(),leftPos+184,topPos+119,100,menu.ready()?CYAN:MISSING);
        g.fill(leftPos+184,topPos+132,leftPos+284,topPos+165,0xff202020);
        if (!result.isEmpty()) {
            stat(g,137,"durability",result.getMaxDamage(),WHITE);
            stat(g,151,"level",PartGrades.grade(result),GOLD);
        }
        Panels.centered(g,font,menu.quantity()+" / "+menu.batchLimit(),leftPos+234,topPos+171,56,WHITE);
    }

    @Override protected void renderTooltip(GuiGraphics g, int mx, int my) {
        if (nextPatterns.visible && nextPatterns.isHovered() && menu.partIndex()<4) {
            detailTooltip(g,List.of(EquipmentTemplate.SPEAR.role(0),EquipmentTemplate.DAGGER.role(0),
                    EquipmentTemplate.SPEAR.role(1),EquipmentTemplate.DAGGER.role(1)),mx,my);
            return;
        }
        if (honing.visible && honing.isHovered()) {
            detailTooltip(g,List.of(text(menu.modifying() && !menu.honing() && menu.getSlot(INPUT+1).hasItem()
                    ? "hone_remove" : "hone_help")),mx,my);
            return;
        }
        if (menu.modifying()) {
            var result=menu.getSlot(PREVIEW).getItem();
            var old=menu.getSlot(4).getItem();
            var next=nextPart();
            if (menu.honing()) for (int i=0;i<operations.size();i++) {
                if (!operations.get(i).isHovered()) continue;
                if (Accessories.capacity(old)>0) detailTooltip(g,List.of(text("expand_hint")),mx,my);
                else if (old.isEmpty()) detailTooltip(g,List.of(text("hone_help")),mx,my);
                else {
                    var hint=HoningText.explain(inventory.player,old,Honing.Improvement.values()[i],secondBlade());
                    if (menu.operation().ordinal()==i+1 && !menu.ready() && menu.rawCost()>0)
                        hint.add(menu.getSlot(CONFIRM).getItem().getHoverName().copy().withStyle(ChatFormatting.RED));
                    detailTooltip(g,hint,mx,my);
                }
                return;
            }
            if (menu.honing() && isHovering(46,52,64,27,mx,my) && !old.isEmpty()) {
                if (Accessories.capacity(old)>0) g.renderTooltip(font,old,mx,my);
                else detailTooltip(g,List.of(text("choices",Honing.choices(old)),text("hone_limit"),text("hone_payment")),mx,my);
            } else if (isHovering(115,56,18,18,mx,my) && !old.isEmpty()) g.renderTooltip(font,old,mx,my);
            else if (isHovering(174,56,18,18,mx,my) && !next.isEmpty()) g.renderTooltip(font,next,mx,my);
            else if (isHovering(250,56,18,18,mx,my) && !result.isEmpty()) g.renderTooltip(font,result,mx,my);
            else if (confirm.isHovered() || isHovering(184,117,100,72,mx,my) ||
                    !result.isEmpty() && isHovering(100,117,73,12,mx,my)) {
                var lines=AssemblyStats.details(inventory.player,menu.getSlot(INPUT).getItem(),result,next,measurements);
                if (menu.honing() && !old.isEmpty() && Accessories.capacity(old)==0)
                    lines.add(0,HoningText.explain(inventory.player,old,Honing.Improvement.valueOf(menu.operation().name()),secondBlade()).getFirst());
                if (!menu.ready()) lines.add(menu.getSlot(CONFIRM).getItem().getHoverName().copy().withStyle(ChatFormatting.RED));
                detailTooltip(g,lines,mx,my);
            } else super.renderTooltip(g,mx,my);
            return;
        }
        if (menu.makingCores()) {
            var status=menu.getSlot(CONFIRM).getItem();
            var result=menu.getSlot(PREVIEW).getItem();
            if (isHovering(239,61,26,26,mx,my) && !result.isEmpty()) g.renderTooltip(font,result,mx,my);
            else if (isHovering(10,58,178,43,mx,my) || confirm.isHovered())
                g.renderTooltip(font,status,mx,my);
            else super.renderTooltip(g,mx,my);
            return;
        }
        if (menu.makingParts()) {
            int index=PREVIEW;
            for (int i=0; i<patterns.size(); i++) if (patterns.get(i).isHovered()) {
                index=PartBench.SLOTS[i];
                if (!menu.getSlot(index).hasItem()) {
                    detailTooltip(g,List.of(patterns.get(i).getMessage(),text("schematic")),mx,my);
                    return;
                }
            }
            boolean result=isHovering(248,52,26,26,mx,my);
            if ((index!=PREVIEW || result) && menu.getSlot(index).hasItem())
                g.renderTooltip(font,menu.getSlot(index).getItem(),mx,my);
            else if (confirm.isHovered() || menu.partIndex()==3 && menu.fiberCost()>0
                    && isHovering(60,38,44,36,mx,my) && !menu.getSlot(INPUT+1).hasItem()) {
                var lines=new ArrayList<Component>();
                if (menu.rawCost()>0) lines.add(text("parts_cost",menu.getSlot(INPUT).getItem().getHoverName(),menu.rawCost()));
                var choices=partSupplies();
                if (choices.size()>1) lines.add(text("parts_choose").withStyle(ChatFormatting.AQUA));
                for (var option:choices) {
                    var cost=text("parts_cost",option.getHoverName(),menu.fiberCost());
                    if (ItemStack.isSameItemSameComponents(option,menu.getSlot(INPUT+1).getItem()))
                        lines.add(cost.copy().withStyle(ChatFormatting.GREEN));
                    else lines.add(cost);
                }
                if (!menu.ready()) lines.add(text("parts_stock").withStyle(ChatFormatting.RED));
                if (menu.rawCost()>0) lines.add(text("slot_total",freeSlots(),menu.quantity()));
                detailTooltip(g,lines,mx,my);
            } else super.renderTooltip(g,mx,my);
            return;
        }
        int hover = hoveredSlot == null ? previewAt(mx,my) : hoveredSlot.index;
        var status = menu.getSlot(CONFIRM).getItem();
        var problem = menu.runeProblem();
        boolean plan = menu.planning();
        int partColumn = -1;
        for (int i=0; i<menu.columns(); i++) if (hover == partSlot(i)) { partColumn = i; break; }
        if (plan && partColumn < 0 && hover >= INVENTORY && hover < INVENTORY+36)
            partColumn = menu.selectedColumn(menu.getSlot(hover).getContainerSlot());
        if (hover >= 0 && menu.getSlot(hover).hasItem()
                && (hover == gearSlot() || partColumn >= 0 && hover >= INVENTORY)
                && (Equipment.isEquipment(menu.getSlot(hover).getItem()) || Accessories.capacity(menu.getSlot(hover).getItem())>0)) {
            // Keep the ItemStack context for GearTooltip and the measured Ctrl+wheel pager.
            g.renderTooltip(font,menu.getSlot(hover).getItem(),mx,my);
        } else if (partColumn >= 0 && (!menu.disassembling() || menu.getSlot(hover).hasItem())) {
            partHelp(g,menu.getSlot(hover).getItem(),partColumn,problem,mx,my);
        } else if (!problem.isEmpty() && (hover==PREVIEW || menu.conflicted(hover-INPUT)
                || confirm.isHovered() || save.visible && save.isHovered()
                || mx>=leftPos+184 && mx<leftPos+284 && my>=topPos+117 && my<topPos+187)) {
            runeHelp(g,status,problem,mx,my);
        } else if (save.visible && save.isHovered()) {
            var info = new ArrayList<Component>();
            if (menu.hasPlan()) info.add(text("plan_replace").withStyle(ChatFormatting.GOLD));
            info.add(text("plan_write"));
            if (!menu.canSavePlan()) info.add(text("missing").withStyle(ChatFormatting.GRAY));
            detailTooltip(g,info,mx,my);
        } else if (open.visible && open.isHovered()) {
            detailTooltip(g,List.of(menu.hasPlan() ? menu.planHint() : text("plan_empty")),mx,my);
        } else if (plan && !deleting && (one.isHovered() || all.isHovered() || isHovering(10,98,274,30,mx,my) ||
                (mx>=leftPos+184 && mx<leftPos+284 && my>=topPos+119 && my<topPos+164))) {
            planHelp(g,status,mx,my);
        } else if (hoveredSlot != null) {
            super.renderTooltip(g,mx,my);
        } else if (confirm.visible && confirm.isHovered() && !status.isEmpty()) {
            g.renderTooltip(font,status,mx,my);
        } else if (dismantle.visible && !menu.upgraded() && dismantle.isHovered()) {
            detailTooltip(g,menu.grindstoneOnly() ? List.of(text("choose_vanilla"))
                    : List.of(text("choose_vanilla"),text("upgrade_hint")),mx,my);
        }
    }
}
