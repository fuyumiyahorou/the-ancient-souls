package dev.theancientsouls.clienthud;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.food.harvest.HarvestTable;
import dev.theancientsouls.potential.AdvancedAllocation;
import dev.theancientsouls.potential.AllocationRequest;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.souls.SoulClient;
import dev.theancientsouls.trauma.BandageInput;
import dev.theancientsouls.trauma.Care;
import dev.theancientsouls.trauma.CareRequest;
import dev.theancientsouls.trauma.MedicalSupplies;
import dev.theancientsouls.trauma.Trauma;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static dev.theancientsouls.clienthud.SurvivalHud.*;

final class StatusScreen extends Screen {
    private static final int WIDTH = 304, HEIGHT = 230, CARD = 94;
    private static final int GROWTH_WIDTH = 108, GROWTH_HEIGHT = 33;
    private static final ResourceLocation INSET = ResourceLocation.withDefaultNamespace("container/bundle/background");
    private static final ResourceLocation WATER = ResourceLocation.fromNamespaceAndPath(
            dev.theancientsouls.TheAncientSouls.MOD_ID, "hud/water_full");
    private static final ResourceLocation STAMINA = ResourceLocation.fromNamespaceAndPath(
            dev.theancientsouls.TheAncientSouls.MOD_ID, "hud/stamina_full");
    private static final int BASE = 0xffd7d7d7, PERMANENT = 0xff8cdb72, TEMPORARY = 0xff62d4ee;
    private ItemStack supply = ItemStack.EMPTY;
    private SupplyButton supplies;
    private int uses, chargedSlot = -1;
    private boolean cooling;
    private final ItemStack crystal = Potential.CRYSTAL.toStack();
    private final ItemStack pie = HarvestTable.HEART_PIE.toStack();
    private final ItemStack bed = Items.RED_BED.getDefaultInstance();
    private final ItemStack apple = Items.APPLE.getDefaultInstance();
    private boolean growth;
    private boolean pointerMoved;
    private int left, top;
    private Button confirm;
    private int selected = -1;
    private AllocationRequest quoted;
    private AdvancedAllocation advanced;
    private int points = 1, plan;
    private Button material, clear;
    private boolean reselect;

    // Front-facing skin UVs. A player's right arm and leg appear on the viewer's left.
    private record Part(int id, int x, int y, int w, int h, int u, int v, int outerU, int outerV,
                        PlayerModelPart overlay, int cardX, int cardY, int joinX, int joinY) {
        private int pixels(boolean slim) { return slim && (id == 2 || id == 3) ? 3 : w; }
        private int start(boolean slim) { return slim && id == 3 ? x+4 : x; }

        private boolean contains(int mx, int my, boolean slim) {
            return (mx >= cardX && mx < cardX+CARD && my >= cardY && my < cardY+32)
                    || (mx >= start(slim) && mx < start(slim)+4*pixels(slim) && my >= y && my < y+4*h);
        }

        private void draw(GuiGraphics g, int left, int top, LocalPlayer p, PlayerSkin skin, boolean slim) {
            drawAt(g, left+start(slim), top+y, p, skin, slim, 4);
        }

        private void drawAt(GuiGraphics g, int px, int py, LocalPlayer p, PlayerSkin skin, boolean slim, int unit) {
            int sw = pixels(slim);
            g.blit(skin.texture(), px, py, sw*unit, h*unit, (float)u, v, sw, h, 64, 64);
            if (p.isModelPartShown(overlay)) {
                int pad = id == 0 ? 2 : 1;
                g.blit(skin.texture(), px-pad, py-pad, sw*unit + 2*pad, h*unit + 2*pad,
                        (float)outerU, outerV, sw, h, 64, 64);
            }
        }

        private int growthX(boolean slim) { return WIDTH/2 + (start(slim)-WIDTH/2)/4*3; }
        private int growthY() { return 64 + (y-24)/4*3; }
        private boolean cardOnRight() { return cardX >= WIDTH/2; }
        private int growthCardX() { return cardX + (cardOnRight() ? CARD-GROWTH_WIDTH : 0); }
        private int growthCardY() { return 60 + id/2*36; }
        private boolean onFigure(int mx, int my, boolean slim) {
            return mx>=growthX(slim) && mx<growthX(slim)+3*pixels(slim)
                    && my>=growthY() && my<growthY()+3*h;
        }
    }

    private static final List<Part> BODY = List.of(
            new Part(0,136,24,8,8,8,8,40,8,PlayerModelPart.HAT,10,24,134,40),
            new Part(1,136,56,8,12,20,20,20,36,PlayerModelPart.JACKET,200,32,164,59),
            new Part(2,168,56,4,12,36,52,52,52,PlayerModelPart.LEFT_SLEEVE,200,67,179,83),
            new Part(3,120,56,4,12,44,20,44,36,PlayerModelPart.RIGHT_SLEEVE,10,67,125,83),
            new Part(4,152,104,4,12,20,52,4,52,PlayerModelPart.LEFT_PANTS_LEG,200,102,167,118),
            new Part(5,136,104,4,12,4,20,4,36,PlayerModelPart.RIGHT_PANTS_LEG,10,102,137,118));

    private final LocalPlayer owner=net.minecraft.client.Minecraft.getInstance().player;
    StatusScreen() { super(label("title")); }

    @Override public void tick() {
        if (owner==null || owner!=minecraft.player || !owner.isAlive() || owner.isRemoved()
                || owner.isSpectator() || minecraft.getConnection()==null) minecraft.setScreen(null);
    }

    @Override protected void init() {
        BandageInput.cancel();
        left = (width - WIDTH) / 2;
        top = (height - HEIGHT) / 2;
        pointerMoved = false;
        // Rebuilding after a resize or a child screen keeps the draft. updateGrowth revalidates it.
        addRenderableWidget(new ReadingButton(left + 76, top + 3, 60, 18,
                label(growth ? "growth.back" : "growth.open"), b -> {
                    clearPlan(false);
                    growth = !growth;
                    rebuildWidgets();
                }));
        addRenderableWidget(new ReadingButton(left + 138, top + 3, 44, 18,
                Component.translatable("souls.the_ancient_souls.browse"), b -> SoulClient.browse(this)))
                .setTooltip(Tooltip.create(Component.translatable("souls.the_ancient_souls.browse_hint")));
        if (growth) initGrowth();
        else {
            for (var part:BODY) addRenderableWidget(new CareCard(part));
            confirm = addRenderableWidget(new ReadingButton(left + 200, top + 137, CARD, 19, label("aid.select"), b -> treat()));
            supplies = addRenderableWidget(new SupplyButton());
            updateTreatment();
        }
        addRenderableWidget(new ReadingButton(left+10,top+201,71,20,label("guide"),
                b -> minecraft.setScreen(new GuideScreen(this))))
                .setTooltip(Tooltip.create(Component.translatable("guide.the_ancient_souls.routes.hint")));
        addRenderableWidget(new ReadingButton(left+84,top+201,37,20,label("defense.open"),b -> {
            if (owner != null && minecraft.player == owner) {
                BandageInput.cancel();
                minecraft.setScreen(new DefenseDetailsScreen(this, owner));
            }
        }));
        var journal=addRenderableWidget(new ReadingButton(left+124,top+201,105,20,JournalScreen.text("title"),
                b -> minecraft.setScreen(new JournalScreen(this))));
        if (!ClientKeys.JOURNAL.isUnbound()) journal.setTooltip(Tooltip.create(ClientKeys.journal()));
        addRenderableWidget(new ReadingButton(left+233,top+201,61,20,CommonComponents.GUI_DONE,b -> onClose()));
    }

    @Override public boolean isPauseScreen() { return false; }

    private final class CareCard extends Button {
        private final Part part;
        CareCard(Part part) {
            super(left+part.cardX,top+part.cardY,CARD,32,label("part."+part.id),
                    b->selectTreatment(part),DEFAULT_NARRATION);
            this.part=part;
        }
        @Override protected void renderWidget(GuiGraphics graphics,int x,int y,float partial) {
            // The body renderer draws the matching card and its connector over the player model.
        }
        @Override public Component getMessage() {
            var p=StatusScreen.this.minecraft.player;
            if (p==null || part==null) return super.getMessage();
            return label("part."+part.id).copy().append(" "+health(Trauma.hp(p,part.id))+"/"+(int)Trauma.max(p,part.id)+" ")
                    .append(label(injury(p,part.id))).append(" ").append(Care.canTreat(p,part.id)
                            ? treatmentHint() : JournalScreen.text("unavailable"));
        }
    }

    private void selectTreatment(Part part) {
        var p=minecraft.player;
        if (p==null || BandageInput.pressed()) return;
        selected=part.id!=selected && Care.canTreat(p,part.id) ? part.id : -1;
        updateTreatment();
    }

    private void choose(int index) {
        if (points > 1) {
            adjust(index, hasShiftDown() ? -1 : 1);
            return;
        }
        selected = selected == index ? -1 : index;
        var player = minecraft.player;
        quoted = selected < 0 || player == null ? null :
                AllocationRequest.capture(player, selected, Potential.slot(player));
        reselect = false;
        updateGrowth();
    }

    private void adjust(int part, int delta) {
        var player = minecraft.player;
        updateGrowth();
        if (player == null || points == 1 || delta > 0 && AdvancedAllocation.total(plan) >= points) return;
        int changed = AdvancedAllocation.step(plan,part,delta);
        if (plan == changed || Potential.permanent(player,part) + AdvancedAllocation.at(changed,part) > Potential.SAFE_PART)
            return;
        plan = changed;
        advanced = plan == 0 ? null : AdvancedAllocation.capture(player,points,plan);
        reselect = false;
        updateGrowth();
    }

    private void clearPlan(boolean invalidated) {
        selected = -1;
        quoted = null;
        plan = 0;
        advanced = null;
        reselect = invalidated;
    }

    private final class MaterialButton extends Button {
        MaterialButton() {
            super(left+10,top+179,166,20,label("growth.rotate"), b -> {
                points = points == 1 ? 3 : points == 3 ? 6 : 1;
                clearPlan(false);
                updateGrowth();
            }, DEFAULT_NARRATION);
        }

        @Override public void renderString(GuiGraphics g, Font f, int color) {
            g.drawString(f,">",getX()+getWidth()-11,getY()+6,Panels.GOLD);
        }
    }

    private void initGrowth() {
        for (var part : BODY) addRenderableWidget(new GrowthCard(part));
        material = addRenderableWidget(new MaterialButton());
        material.setTooltip(Tooltip.create(label("growth.rotate")));
        clear = addRenderableWidget(new ReadingButton(left+141,top+179,35,20,label("growth.undo"), b -> {
            clearPlan(false);
            updateGrowth();
        }));
        confirm = addRenderableWidget(new ReadingButton(left + 180, top + 179, 114, 20,
                label("growth.select"), b -> {
                    var player = minecraft.player;
                    updateGrowth();
                    if (player == null || !confirm.active) return;
                    if (points == 1 && quoted != null) AllocationRequest.send(player, selected, quoted.slot());
                    else if (advanced != null) advanced.send(player);
                    clearPlan(false);
                    updateGrowth();
                }));
        updateGrowth();
    }

    private void updateGrowth() {
        var p = minecraft.player;
        material.setWidth(points == 1 ? 166 : 128);
        clear.visible = points > 1;
        if (points > 1) {
            if (p != null && advanced != null && !advanced.equals(AdvancedAllocation.capture(p,points,plan)))
                clearPlan(true);
            clear.active = plan != 0;
            confirm.active = p != null && advanced != null && advanced.ready(p);
            confirm.setMessage(reselect ? label("growth.reselect") : label("growth.apply",points));
            return;
        }
        // A rule reload, a new life, another allocation or a different stack invalidates the selection.
        if (p != null && selected >= 0 && !AllocationRequest.capture(p,selected,Potential.slot(p)).equals(quoted)) {
            clearPlan(true);
        }
        confirm.active = p != null && Potential.canAllocate(p, selected);
        confirm.setMessage(selected < 0 ? label(reselect ? "growth.reselect" : "growth.select")
                : label("growth.confirm", label("part." + selected)));
    }

    private final class SupplyButton extends Button {
        SupplyButton() {
            super(left + 10, top + 137, CARD, 19, label("aid.recipe"),
                    b -> StatusScreen.this.openRecipe(), DEFAULT_NARRATION);
        }

        void updateHint() {
            var tip = getMessage().copy().append("\n");
            if (uses > 0) {
                tip.append(label("aid.supply", supply.getItem().getDescription(), uses));
                if (cooling) tip.append("\n").append(label("aid.cooldown").copy().withStyle(ChatFormatting.GOLD));
            } else tip.append(label("aid.empty").copy().withStyle(ChatFormatting.RED));
            setTooltip(Tooltip.create(tip));
        }

        @Override public void renderString(GuiGraphics g, Font font, int color) {
            if (uses > 0) g.renderItem(supply, getX()+2, getY()+1);
            String count = "×" + uses;
            int right = getX()+CARD-5-font.width(count);
            int start = getX()+(uses > 0 ? 21 : 5);
            Panels.label(g,font,label("aid.craft").getString(),start,getY()+5,right-start-3,color);
            g.drawString(font,count,right,getY()+5,uses == 0 ? Panels.RED : cooling ? Panels.GOLD : Panels.GREEN);
        }
    }

    private void openRecipe() {
        minecraft.setScreen(GuideScreen.bandages(this));
    }

    private Component treatmentHint() {
        return label(uses == 0 ? "aid.empty" : cooling ? "aid.cooldown" : "aid.choose");
    }

    private int updateTreatment() {
        var p = minecraft.player;
        if (selected >= 0 && (p == null || !Care.canTreat(p, selected))) selected = -1;
        int progress = BandageInput.percent(selected);
        // Quote one stack, not the combined count of dissimilar supplies. A hold stays on its original slot.
        int slot = p == null ? -1 : progress >= 0 ? chargedSlot : Care.find(p);
        var next = slot < 0 ? ItemStack.EMPTY : p.getInventory().getItem(slot);
        int remainingUses = MedicalSupplies.isBandage(next) ? MedicalSupplies.usesLeft(next) : 0;
        boolean blocked = remainingUses > 0 && p.getCooldowns().isOnCooldown(next.getItem());
        boolean changed = uses != remainingUses || supply.getItem() != next.getItem() || cooling != blocked;
        supply = next;
        uses = remainingUses;
        cooling = blocked;
        if (changed || supplies.getTooltip() == null) supplies.updateHint();
        confirm.active = selected >= 0 && !BandageInput.pressed() && uses > 0 && !cooling
                && p.isAlive() && !p.isSpectator() && !p.isSleeping() && !p.isUsingItem()
                && p.containerMenu == p.inventoryMenu && p.containerMenu.getCarried().isEmpty();
        confirm.setMessage(progress >= 0 ? label("aid.charging", progress + "%")
                : cooling ? label("aid.cooldown")
                : selected < 0 ? label("aid.select") : label("aid.confirm", label("part." + selected)));
        return slot;
    }

    private void treat() {
        int slot = updateTreatment();
        if (!confirm.active) return;
        chargedSlot = slot;
        CareRequest.send(minecraft.player, selected, slot);
        updateTreatment();
    }

    @Override public boolean mouseReleased(double mx, double my, int button) {
        if (!growth && button == 0) BandageInput.cancel();
        return super.mouseReleased(mx, my, button);
    }

    @Override public void removed() {
        BandageInput.cancel();
        super.removed();
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button >= 2 && STATUS.matchesMouse(button)) { onClose(); return true; }
        if (button >= 2 && ClientKeys.JOURNAL.matchesMouse(button)) {
            minecraft.setScreen(new JournalScreen(this)); return true;
        }
        var p = minecraft.player;
        if (button == 1 && p != null && growth && points > 1) {
            int x = Mth.floor(mx)-left, y = Mth.floor(my)-top;
            boolean slim = p.getSkin().model() == PlayerSkin.Model.SLIM;
            for (var part : BODY) {
                if (part.onFigure(x,y,slim) || x >= part.growthCardX() && x < part.growthCardX()+GROWTH_WIDTH
                        && y >= part.growthCardY() && y < part.growthCardY()+GROWTH_HEIGHT) {
                    adjust(part.id,-1);
                    return true;
                }
            }
        }
        if (button == 0 && !growth && BandageInput.pressed()) return true;
        if (button == 0 && p != null) {
            boolean slim = p.getSkin().model() == PlayerSkin.Model.SLIM;
            for (var part : BODY) {
                if (growth) {
                    if (!part.onFigure(Mth.floor(mx)-left,Mth.floor(my)-top,slim)) continue;
                    setFocused(null);
                    choose(part.id);
                    return true;
                }
                if (!part.contains(Mth.floor(mx) - left, Mth.floor(my) - top, slim)) continue;
                setFocused(null);
                selectTreatment(part);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (STATUS.matches(key,scan)) { onClose(); return true; }
        if (ClientKeys.JOURNAL.matches(key,scan)) { minecraft.setScreen(new JournalScreen(this)); return true; }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public void renderBackground(GuiGraphics g, int x, int y, float tick) {
        super.renderBackground(g,x,y,tick);
        g.blitSprite(Panels.PANEL, left, top, WIDTH, HEIGHT);
    }

    private Component preview(LocalPlayer player, int part) {
        if (uses == 0) return label("aid.empty");
        float maximum = Trauma.max(player, part);
        float missing = maximum - Trauma.hp(player, part);
        int points = MedicalSupplies.points(supply.getItem(), maximum);
        return label("aid.preview", supply.getItem().getDescription(), health(Math.min(missing, points)));
    }

    private void body(GuiGraphics g, LocalPlayer p, int mx, int my) {
        // Opening a screen releases the mouse at the centre, directly over the legs.
        if (Math.abs(mx - width/2) > 1 || Math.abs(my - height/2) > 1) pointerMoved = true;
        var skin = p.getSkin();
        boolean slim = skin.model() == PlayerSkin.Model.SLIM;
        Part hover = null;
        Panels.inset(g,left+113,top+20,78,136);
        RenderSystem.enableBlend();
        for (var part : BODY) part.draw(g,left,top,p,skin,slim);
        RenderSystem.disableBlend();
        var type = heartType(p);
        boolean hardcore = p.level().getLevelData().isHardcore();
        for (var part : BODY) {
            int i = part.id;
            int x = left + part.cardX, y = top + part.cardY;
            boolean active = pointerMoved && part.contains(mx-left, my-top, slim)
                    || minecraft.getLastInputType().isKeyboard() && getFocused() instanceof CareCard card && card.part==part;
            float hp = Trauma.hp(p, i), maximum = Trauma.max(p, i);
            boolean severe = Trauma.severe(p, i, hp);
            boolean critical = i < 2 && severe;
            float healing = Math.min(Care.remaining(p, i), maximum - hp);
            int wire = i == selected ? 0xffffdc85 : active ? 0xffffffff : critical ? 0xffff5d51
                    : healing > 0 ? 0xff92f994 : severe ? 0xffed8f77 : 0xffa8a8a8;
            int origin = x < left + WIDTH/2 ? x + CARD : x-1;
            int dotX = left + part.joinX, dotY = top + part.joinY;
            // The chest lead turns above the arm, separate from its sleeve's horizontal line.
            if (i == 1) {
                g.hLine(left+176,origin,y+16,wire);
                g.vLine(left+176,y+16,top+54,wire);
                g.hLine(dotX,left+176,top+54,wire);
                g.vLine(dotX,top+54,dotY,wire);
            } else g.hLine(origin,dotX,dotY,wire);
            g.fill(dotX-2,dotY-2,dotX+3,dotY+3,0xff282828);
            g.fill(dotX-1,dotY-1,dotX+2,dotY+2,wire);
            g.blitSprite(INSET, x, y, CARD, 32);
            if (critical) g.fill(x+2,y+2,x+CARD-2,y+30,0x30e6160a);
            if (active && part.contains(mx-left,my-top,slim)) hover = part;
            if (active || i == selected || critical)
                g.renderOutline(x-1,y-1,CARD+2,34,wire);
            if (active || i == selected)
                g.renderOutline(left+part.start(slim)-1,top+part.y-1,part.pixels(slim)*4+2,part.h*4+2,wire);
            String reading = health(hp) + "/" + (int)maximum;
            var name = label("part." + i);
            int nameColor = critical ? 0x980900 : i < 2 ? 0x693710 : 0x272727;
            int hpColor = severe ? 0x991c0c : 0x272727;
            // Keep a bounded heart row even with uncapped potential. Numeric HP is always shown.
            int slots = Math.min(7, Mth.ceil(maximum / 2));
            int points = Mth.ceil(Mth.clamp(hp, 0, maximum) * Math.min(1, 2 * slots / maximum));
            String plus = healing > 0 ? "+" + health(healing) : "";
            int bonusX = x + CARD - 5 - font.width(plus);
            int start = Math.min(x + CARD/2 - slots * 4, bonusX - slots * 8 - 3);
            boolean stacked = font.width(name) + font.width(reading) + 4 > CARD - 12
                    || start < x + (critical ? 16 : 4);
            if (stacked) {
                Panels.centered(g,font,name.getString(),x+CARD/2,y+2,CARD-10,nameColor,false);
                int bonusWidth = Math.min(34,font.width(plus));
                Panels.label(g,font,reading,x+5,y+12,CARD-13-bonusWidth,hpColor,false);
                Panels.label(g,font,plus,x+CARD-5-bonusWidth,y+12,bonusWidth,0x135c24,false);
                start = x + CARD/2 - slots * 4;
            } else {
                g.drawString(font,name,x+6,y+5,nameColor,false);
                g.drawString(font,reading,x+CARD-6-font.width(reading),y+5,hpColor,false);
                if (healing > 0) g.drawString(font,plus,bonusX,y+19,0x135c24,false);
                if (healing > 0) {
                    // A dark track marks the current wound, green shows paid recovery.
                    int span = CARD-12;
                    int solid = Math.min(span-1, (int)(span*hp/maximum));
                    int after = Math.max(solid+1, Math.round(span*(hp+healing)/maximum));
                    g.fill(x+6,y+15,x+6+span,y+17,0xff575757);
                    g.fill(x+6,y+15,x+6+solid,y+17,0xff922c23);
                    g.fill(x+6+solid,y+15,x+6+after,y+17,0xff187b3c);
                }
            }
            if (critical) g.drawString(font,"!",x+8,y+(stacked ? 21 : 19),0x980900,false);
            for (int j = 0; j < slots; j++)
                heart(g,start + 8*j,y+(stacked ? 21 : 18),type,hardcore,points - j*2);
        }
        if (hover != null) {
            var detail = new ArrayList<Component>();
            var state = injury(p, hover.id);
            boolean critical = hover.id < 2 && state.equals("bad");
            detail.add(label("part." + hover.id).copy().append("  ").append(critical
                    ? label("aid.critical").copy().withStyle(ChatFormatting.RED) : label(state)));
            int id = hover.id;
            detail.add(label("growth.breakdown", (int) Trauma.max(id), Potential.permanent(p, id),
                    PlayerState.temporary(p)[id]).copy().withStyle(ChatFormatting.AQUA));
            if (hover.id < 2) detail.add(label("fatal").copy().withStyle(ChatFormatting.GOLD));
            else if (hover.id < 4 && Trauma.armsDisabled(p))
                detail.add(label(Trauma.reliefTicks(p)>0 ? "aid.arms_relief" : "aid.arms").copy().withStyle(ChatFormatting.GOLD));
            else if (hover.id >= 4 && state.equals("lost"))
                detail.add(label(Trauma.reliefTicks(p)>0 ? "aid.leg_relief" : "aid.leg").copy().withStyle(ChatFormatting.GOLD));
            float healing = Math.min(Care.remaining(p, hover.id), Trauma.max(p, hover.id) - Trauma.hp(p, hover.id));
            if (healing > 0) detail.add(label("aid.healing",health(healing)).copy().withStyle(ChatFormatting.GREEN));
            else if (!state.equals("well")) {
                if (state.equals("light")) detail.add(label("rest"));
                else detail.add(label("dress", ClientKeys.sneak(), ClientKeys.use()));
                if (uses > 0) detail.add(preview(p, hover.id).copy().withStyle(ChatFormatting.AQUA));
                detail.add(treatmentHint().copy().withStyle(uses == 0 ? ChatFormatting.RED
                        : cooling ? ChatFormatting.GOLD : ChatFormatting.GREEN));
            }
            // Fit on one side of the pointer, including when hovering the centre of the skin.
            int available = Math.min(240, Math.max(mx, width - mx) - 24);
            var lines = new ArrayList<FormattedCharSequence>();
            for (var row : detail) lines.addAll(font.split(row, available));
            int anchor = Math.min(my, top + 137 - lines.size() * 10);
            g.renderTooltip(font, lines, mx, Math.max(18, anchor));
        }
    }

    private static String health(float hp) {
        if (hp > 0 && hp < 0.1f) return "<0.1";
        return hp == (int) hp ? Integer.toString((int) hp) : decimal(hp);
    }

    // Each card is a real button for keyboard focus and narration. The skin and card
    // share one quote path. No local preview can spend an item.
    private final class GrowthCard extends Button {
        private final int part;

        GrowthCard(Part region) {
            super(StatusScreen.this.left + region.growthCardX(),
                    StatusScreen.this.top + region.growthCardY(), GROWTH_WIDTH, GROWTH_HEIGHT,
                    label("growth.choose",label("part."+region.id)), b -> StatusScreen.this.choose(region.id), DEFAULT_NARRATION);
            part = region.id;
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float tick) {
            var p = StatusScreen.this.minecraft.player;
            if (p == null) return;
            int x = getX(), y = getY(), width = getWidth(), height = getHeight();
            boolean slim = p.getSkin().model() == PlayerSkin.Model.SLIM;
            boolean lit = isHoveredOrFocused() || BODY.get(part).onFigure(mx-left,my-top,slim);
            int extra = AdvancedAllocation.at(plan,part);
            boolean picked = selected==part || extra>0;
            int base = (int) Trauma.max(part), earned = Potential.permanent(p,part) + extra;
            int gear = PlayerState.temporary(p)[part], max = base+earned+gear;
            Panels.inset(g,x,y,width,height);
            if (picked || lit) {
                g.fill(x+1,y+1,x+width-1,y+height-1,picked ? 0xff433720 : 0xff343943);
                g.renderOutline(x,y,width,height,picked ? 0xffffdc85 : 0xffffffff);
            }
            String name = label("part."+part).getString() + (extra > 0 ? " +" + extra : "");
            Panels.label(g,font,name,x+6,y+4,60,picked ? Panels.GOLD : 0xffffff);
            String total = Integer.toString(max);
            g.drawString(font,total,x+width-6-font.width(total),y+4,Panels.GOLD);
            // Retain all digits even at the per-part limit. The bar shows composition,
            // not current health, and reserves one pixel for each nonzero contribution.
            g.drawString(font,Integer.toString(base),x+6,y+15,BASE);
            g.drawString(font,"+"+earned,x+34,y+15,PERMANENT);
            g.drawString(font,"+"+gear,x+82,y+15,TEMPORARY);
            int span = width-12;
            int last = gear==0 ? span : span-Math.max(1,Math.round((float)span*gear/max));
            int first = earned==0 ? last : Math.clamp(Math.round((float)span*base/max),1,last-1);
            g.fill(x+5,y+25,x+width-5,y+31,0xff101010);
            g.fill(x+6,y+26,x+6+first,y+30,BASE);
            if (earned>0) g.fill(x+6+first,y+26,x+6+last,y+30,PERMANENT);
            if (gear>0) g.fill(x+6+last,y+26,x+6+span,y+30,TEMPORARY);
        }
    }

    private void growthFigure(GuiGraphics g, LocalPlayer p, int mx, int my) {
        var skin = p.getSkin();
        boolean slim = skin.model() == PlayerSkin.Model.SLIM;
        Panels.inset(g,left+121,top+60,62,105);
        RenderSystem.enableBlend();
        for (var part : BODY)
            part.drawAt(g,left+part.growthX(slim),top+part.growthY(),p,skin,slim,3);
        RenderSystem.disableBlend();
        for (var part : BODY) {
            int i = part.id;
            int x = left+part.growthX(slim), y = top+part.growthY();
            boolean right = part.cardOnRight();
            int cardX = left+part.growthCardX(), cardY = top+part.growthCardY();
            boolean hover = part.onFigure(mx-left,my-top,slim)
                    || mx>=cardX && mx<cardX+GROWTH_WIDTH && my>=cardY && my<cardY+GROWTH_HEIGHT;
            boolean picked = selected==i || AdvancedAllocation.at(plan,i)>0;
            int ink = picked ? 0xffffdc85 : hover ? 0xffffffff : 0xff9b9b9b;
            int w = part.pixels(slim)*3, h = part.h*3;
            if (picked || hover) g.renderOutline(x-1,y-1,w+2,h+2,ink);
            int edge = right ? cardX-1 : cardX+GROWTH_WIDTH;
            int dot = right ? x+w-1 : x;
            int row = cardY+GROWTH_HEIGHT/2;
            // Reach the torso above the arm instead of running its line through the sleeve.
            if (i==1) {
                int elbow = edge + (right ? -7 : 7);
                dot += right ? 2 : -2;
                g.hLine(edge,elbow,row,ink);
                g.vLine(elbow,row,top+85,ink);
                g.hLine(elbow,dot,top+85,ink);
                g.vLine(dot,top+85,top+91,ink);
                row = top+91;
            } else g.hLine(edge,dot,row,ink);
            g.fill(dot-1,row-1,dot+2,row+2,ink);
        }
    }

    private void renderGrowth(GuiGraphics g, LocalPlayer player, int mx, int my) {
        int stage = Potential.stage(player), foods = Potential.foodCount(player);
        long spent = Potential.spent(player), limit = Potential.limit(stage);
        int pending = Potential.pending(player), threshold = Potential.FOODS_PER_POINT;
        int meals = Potential.mealPoints(player);
        Panels.inset(g,left+10,top+22,141,25);
        Panels.inset(g,left+153,top+22,141,25);
        g.renderItem(bed,left+13,top+26);
        g.renderItem(apple,left+156,top+26);
        long preview = spent + AdvancedAllocation.total(plan);
        var progress = stage==3 ? label("growth.unlimited",preview) : label("growth.spent",preview,limit);
        Panels.label(g,font,label("growth.stage",stage).getString(),left+32,top+25,65,Panels.GOLD);
        Panels.pips(g,left+103,top+26,42,7,stage,3,0xffffca55);
        Panels.label(g,font,progress.getString(),left+32,top+36,114,preview+meals>limit ? Panels.RED : Panels.GREEN);
        Panels.label(g,font,label("growth.foods",foods,foods%threshold,threshold).getString(),
                left+175,top+25,72,Panels.AQUA);
        Panels.pips(g,left+250,top+26,40,7,foods%threshold,threshold,0xff88d95a);
        var awaiting=meals>0 ? label("growth.mealBank",pending,meals) : label("growth.pending",pending);
        Panels.label(g,font,awaiting.getString(),left+175,top+36,115,
                pending>0 || meals>0 ? Panels.GOLD : Panels.MUTED);

        legend(g,12,"growth.base",BASE);
        legend(g,58,"growth.permanent",PERMANENT);
        legend(g,110,"growth.gear",TEMPORARY);
        legend(g,159,"growth.max",0xffffdc85);
        int cost = Potential.cost(player);
        String payment = points>1 ? "×1 → +" + points
                : meals>0 ? label("growth.mealCost").getString()
                : label("growth.cost",cost>0 ? Integer.toString(cost) : "…").getString();
        column(g,payment,250,50,88,Panels.MUTED);
        growthFigure(g,player,mx,my);
        if (points == 1) crystalPayment(g,player,spent,limit,cost,threshold);
        else advancedPayment(g,player,spent+meals,limit);
        if (my>=top+22 && my<top+47 && mx>=left+10 && mx<left+294) {
            var hint = mx<left+152 ? label("growth.path") : label("growth.bank",threshold,pending);
            g.renderTooltip(font,font.split(hint,178),mx,my);
        }
    }

    private void crystalPayment(GuiGraphics g, LocalPlayer player, long spent, long limit, int cost, int threshold) {
        int meals=Potential.mealPoints(player);
        if (meals>0) {
            var note=spent>=limit ? label("growth.capped")
                    : selected<0 ? label("growth.mealRule")
                    : Potential.permanent(player,selected)>=Potential.SAFE_PART ? label("growth.safe")
                    : label("growth.preview",label("part."+selected),(int)Trauma.max(player,selected),
                            (int)Trauma.max(player,selected)+1);
            column(g,note.getString(),152,168,284,Panels.GOLD);
            g.renderItem(pie,left+12,top+181);
            Panels.label(g,font,label("growth.mealBalance",meals).getString(),left+31,top+185,130,Panels.AQUA);
            return;
        }
        int count = player.getOffhandItem().is(Potential.CRYSTAL.get()) ? player.getOffhandItem().getCount() : 0;
        for (var item : player.getInventory().items) if (item.is(Potential.CRYSTAL.get())) count+=item.getCount();
        boolean payable = Potential.slot(player)>=0;
        Component note;
        if (spent>=limit) note=label("growth.capped");
        else if (selected>=0 && Potential.permanent(player,selected)>=Potential.SAFE_PART) note=label("growth.safe");
        else if (cost>0 && count>=cost && !payable) note=label("growth.combine",cost);
        else if (selected>=0 && count<cost) note=label("growth.short",cost-count);
        else if (selected>=0 && payable) {
            int max = (int)Trauma.max(player,selected);
            note=label("growth.preview",label("part."+selected),max,max+1);
        } else note=label("growth.rule",threshold);
        column(g,note.getString(),152,168,284,selected>=0 || spent>=limit ? Panels.GOLD : Panels.MUTED);
        g.renderItem(crystal,left+12,top+181);
        var balance = confirm.active ? label("growth.payment",count,cost,count-cost) : label("growth.crystals",count);
        Panels.label(g,font,balance.getString(),left+31,top+185,130,payable ? Panels.AQUA : Panels.RED);
    }

    private void advancedPayment(GuiGraphics g, LocalPlayer player, long spent, long limit) {
        var ingredient = AdvancedAllocation.material(points);
        int count = player.getInventory().countItem(ingredient);
        boolean shortfall = spent + points > limit;
        var note = shortfall ? label("growth.room",spent + points - limit)
                : count == 0 ? label("growth.missing",ingredient.getDescription())
                : label("growth.split",AdvancedAllocation.total(plan),points);
        column(g,note.getString(),152,168,284,shortfall || count==0 ? Panels.RED : Panels.GOLD);
        g.renderItem(ingredient.getDefaultInstance(),left+12,top+181);
        Panels.label(g,font,ingredient.getDescription().getString()+" ×"+count,
                left+31,top+185,93,count>0 ? Panels.AQUA : Panels.RED);
    }

    private void legend(GuiGraphics g, int x, String key, int color) {
        g.fill(left+x,top+51,left+x+6,top+57,color);
        Panels.label(g,font,label(key).getString(),left+x+9,top+50,36,color);
    }

    private void column(GuiGraphics g, String text, int x, int y, int width, int color) {
        Panels.centered(g, font, text, left + x, top + y, width, color);
    }

    private void vital(GuiGraphics g, int x, ResourceLocation icon, Component caption, double ratio, int tint) {
        g.blitSprite(icon,x,top+161,9,9);
        Panels.label(g,font,caption.getString(),x+12,top+161,89,tint);
        Panels.meter(g,x+104,top+162,29,7,ratio,tint);
    }

    private void readings(GuiGraphics g, LocalPlayer player) {
        var v = PlayerState.vitals(player);
        float water=value(v,"water",20), stamina=value(v,"stamina",100), temp=value(v,"temperature",37);
        Panels.inset(g,left+10,top+158,284,28);
        vital(g,left+15,WATER,label("water",decimal(water)),water/20,0xff77ccff);
        vital(g,left+156,STAMINA,label("stamina",Math.round(stamina)),stamina/100,0xffb6e77e);
        int heat=temp<=34.5f ? 0xff77ddff : temp>=39.5f ? 0xffff9065 : 0xffe5e5e5;
        int x=left+19, y=top+174;
        g.fill(x-1,y,x+2,y+7,heat);
        g.fill(x-2,y+5,x+3,y+9,heat);
        Panels.label(g,font,label("temp",decimal(temp)).getString(),left+27,y,89,heat);
        // Match the HUD range (30–44 °C) and the 34.5 / 39.5 injury thresholds.
        g.fill(left+119,y+2,left+129,y+7,0xff4c87b2);
        g.fill(left+129,y+2,left+138,y+7,0xff699455);
        g.fill(left+138,y+2,left+148,y+7,0xffb95e39);
        int marker=left+119+Math.round(28*Mth.clamp((temp-30)/14,0,1));
        g.fill(marker-1,y,marker+2,y+9,0xff121212);
        g.fill(marker,y+1,marker+1,y+8,0xffffffff);
        // Match the cyan glint used by the soul pickup HUD.
        x=left+160;
        g.fill(x-3,y+1,x+4,y+8,0xff167f91);
        g.fill(x-2,y,x+3,y+9,0xff45ddeb);
        g.fill(x-1,y+1,x+1,y+5,0xffcafaff);
        Panels.label(g,font,label("souls",PlayerState.souls(player)).getString(),left+168,y,121,0x79edff);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float tick) {
        if (growth) updateGrowth();
        else updateTreatment();
        var p = minecraft.player;
        super.render(g, mouseX, mouseY, tick);
        if (p == null) return;
        int center = left + WIDTH / 2;
        var notice = EventNotice.current(p);
        var date = notice == null ? calendar(p) : notice.summary();
        int dateWidth = Math.min(108,font.width(date));
        Panels.label(g,font,(growth ? label("growth.open") : title).getString(),left+11,top+9,61,0xffffff);
        Panels.label(g,font,date.getString(),left+293-dateWidth,top+9,dateWidth,notice == null ? 0xffebae : notice.color());
        if (notice != null && mouseX >= left+293-dateWidth && mouseX < left+294
                && mouseY >= top+6 && mouseY < top+20)
            g.renderTooltip(font,font.split(notice.detail(),Math.min(200,width-36)),mouseX,mouseY);
        if (growth) {
            renderGrowth(g, p, mouseX, mouseY);
            return;
        }
        int progress = BandageInput.percent(selected);
        if (progress >= 0) {
            int x = confirm.getX() + 4, y = confirm.getY() + confirm.getHeight() - 5;
            int span = confirm.getWidth() - 8;
            g.fill(x, y, x + span, y + 3, 0xff262626);
            g.fill(x, y, x + Math.max(1,span*progress/100), y + 2, 0xffffdc85);
        }
        var v = PlayerState.vitals(p);
        readings(g,p);
        if (selected<0 && (v.getInt("thirst") > 0 || v.getInt("parasites") > 0)) {
            if (v.getInt("thirst") > 0) Panels.label(g,font,label("thirst",v.getInt("thirst")).getString(),left+15,top+189,138,0xff9264);
            if (v.getInt("parasites") > 0) Panels.label(g,font,label("parasites",v.getInt("parasites")).getString(),center+8,top+189,130,0xff9264);
        } else if (selected >= 0) {
            var note = progress >= 0 ? Component.translatable("trauma.the_ancient_souls.charging", label("part." + selected))
                    : preview(p, selected);
            // Keep conditions visible while giving the active treatment its own space.
            int thirst=v.getInt("thirst"), parasites=v.getInt("parasites");
            if (thirst>0) HudGlyph.THIRST.draw(g,left+15,top+189);
            if (parasites>0) HudGlyph.PARASITE.draw(g,left+280,top+189);
            Panels.centered(g,font,note.getString(),center,top+189,thirst>0 || parasites>0 ? 248 : 284,Panels.AQUA);
            if (mouseY>=top+188 && mouseY<top+199) {
                if (thirst>0 && mouseX>=left+14 && mouseX<left+25)
                    g.renderTooltip(font,label("thirst",thirst),mouseX,mouseY);
                if (parasites>0 && mouseX>=left+279 && mouseX<left+290)
                    g.renderTooltip(font,label("parasites",parasites),mouseX,mouseY);
            }
        } else {
            Panels.centered(g,font,label("warning").getString(),center,top+189,284,0xffcc91);
        }
        body(g,p,mouseX,mouseY);
        if (mouseX >= left+10 && mouseX < center && mouseY >= top+158 && mouseY < top+172)
            g.renderTooltip(font,font.split(label("drink_hint",ClientKeys.sneak(),ClientKeys.use()),Math.min(width-36,200)),mouseX,mouseY);
    }
}
