package dev.theancientsouls.souls;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.clienthud.ClientKeys;
import dev.theancientsouls.clienthud.Panels;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.trauma.Trauma;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static dev.theancientsouls.clienthud.Panels.*;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
public final class SoulClient {
    private SoulClient() {}

    // Occluded particles cannot be recovered by whitelisting the no-op entity renderer.
    // Keep a single vanilla-scale HUD glint for the nearest tracked soul behind a wall.
    private static int hintId = -1;
    private static int sampledAt = -1;
    private static boolean visible;
    private static final org.joml.Vector4f projected = new org.joml.Vector4f();

    @SubscribeEvent
    public static void resetHint(ClientPlayerNetworkEvent.LoggingOut event) {
        sampledAt = hintId = -1;
        visible = false;
    }

    private static int blockedSoul(Minecraft mc, Vec3 eye) {
        double best = 12 * 12;
        SoulOrb nearest = null;
        for (var orb : mc.level.getEntitiesOfClass(SoulOrb.class, AABB.ofSize(eye, 24, 24, 24))) {
            double distance = orb.distanceToSqr(eye);
            if (distance < best && orb.isAlive()) {
                nearest = orb;
                best = distance;
            }
        }
        if (nearest == null) return -1;
        var hit = mc.level.clip(new ClipContext(eye, nearest.position(), ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.BLOCK ? nearest.getId() : -1;
    }

    @SubscribeEvent
    public static void projectHint(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        visible = false;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui || mc.screen != null) return;
        Vec3 eye = event.getCamera().getPosition();
        int tick = mc.player.tickCount;
        if (sampledAt < 0 || tick < sampledAt || tick - sampledAt >= 5) {
            sampledAt = tick;
            hintId = blockedSoul(mc, eye);
        }
        if (hintId < 0 || !(mc.level.getEntity(hintId) instanceof SoulOrb orb) || !orb.isAlive()) return;
        projected.set((float)(orb.getX() - eye.x), (float)(orb.getY() - eye.y), (float)(orb.getZ() - eye.z), 1);
        projected.mul(event.getModelViewMatrix()).mul(event.getProjectionMatrix());
        visible = projected.w > 0 && Math.abs(projected.x) < projected.w && Math.abs(projected.y) < projected.w;
    }

    @SubscribeEvent
    public static void drawHint(RenderGuiEvent.Post event) {
        if (!visible) return;
        visible = false;
        var g = event.getGuiGraphics();
        int x = Math.round((1 + projected.x / projected.w) * g.guiWidth() / 2);
        int y = Math.round((1 - projected.y / projected.w) * g.guiHeight() / 2);
        if (x < 3 || x >= g.guiWidth() - 3 || y < 4 || y >= g.guiHeight() - 4) return;
        if (dev.theancientsouls.clienthud.HudLayout.obscures(x,y)) return;
        g.fill(x - 2, y - 2, x + 3, y + 2, 0x99003554);
        g.fill(x - 1, y - 3, x + 2, y + 3, 0x99003554);
        g.fill(x - 1, y - 1, x + 2, y + 2, 0xc042edfa);
        g.fill(x, y - 2, x + 1, y + 1, 0xb0caffff);
    }

    private static Component label(String key, Object... values) {
        return Component.translatable("souls.the_ancient_souls." + key, values);
    }

    @EventBusSubscriber(modid = MOD_ID, value = Dist.CLIENT)
    public static final class Renderer {
        @SubscribeEvent
        public static void register(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Souls.ORB.get(), NoopRenderer::new);
        }
    }

    private static WeakReference<InBedChatScreen> sleeping = new WeakReference<>(null);

    /** Browse the local state already synchronized by StateSync, without requesting a bed session. */
    public static void browse(Screen previous) {
        var mc=Minecraft.getInstance();
        if (mc.screen==previous && mc.player!=null && mc.player.isAlive() && !mc.player.isSleeping())
            mc.setScreen(new Skills(previous,true));
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof InBedChatScreen bed) || sleeping.refersTo(bed)) return;
        int y = bed.height - 63;
        var skills = new SkillButton(bed.width / 2 - 100, y, 98, 20, label("title"),
                b -> Minecraft.getInstance().setScreen(new Skills(bed,false)));
        event.addListener(skills);
        event.addListener(new SkillButton(bed.width / 2 + 2, y, 98, 20, label("direct_sleep"), b -> {
            var mc = Minecraft.getInstance();
            if (mc.screen != bed || mc.player == null || !mc.player.isSleeping() || !b.active) return;
            // Release only our panel hold. Leave chat, wake-up and the vanilla sleep vote alone.
            sleeping = new WeakReference<>(bed);
            skills.active = skills.visible = b.active = b.visible = false;
            if (mc.getConnection() != null) PacketDistributor.sendToServer(new Souls.Intent(-1, 0));
        }));
    }

    @SubscribeEvent
    public static void bedControls(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof InBedChatScreen bed)) return;
        if (sleeping.refersTo(bed)) {
            if (bed.getFocused() instanceof SkillButton)
                bed.children().stream().filter(EditBox.class::isInstance).findFirst().ifPresent(bed::setFocused);
            return;
        }
        // With chat disabled vanilla renders only its wake-up button.
        var mc = Minecraft.getInstance();
        if (!mc.getChatStatus().isChatAllowed(mc.isLocalServer())) {
            for (var child : bed.children()) if (child instanceof SkillButton button)
                button.render(event.getGuiGraphics(), event.getMouseX(), event.getMouseY(), event.getPartialTick());
        }
    }

    private static final class SkillButton extends Button {
        SkillButton(int x, int y, int width, int height, Component title, OnPress action) {
            super(x, y, width, height, title, action, DEFAULT_NARRATION);
        }

        @Override public void renderString(GuiGraphics g, Font f, int color) {
            centered(g, f, getMessage().getString(), getX()+getWidth()/2, getY()+(getHeight()-8)/2,
                    getWidth()-6, color);
        }
    }

    private static final class Skills extends Screen {
        private final Screen previous;
        private final boolean awake;
        private BlockPos camp;
        private final net.minecraft.client.player.LocalPlayer owner=Minecraft.getInstance().player;
        private final List<SkillRow> rows = new ArrayList<>();
        private boolean perk;
        private int skill, selected;
        private int quotedCode, quotedFee;
        private boolean reselect;
        private static final int W = 304, H = 226;
        private static final int ATTACK = Souls.IDS.indexOf("attack");
        private static final int FIRST_SLAYER = Souls.IDS.indexOf("slayer_illager");
        private static final int ATTACK_ROWS = 4;
        private static final int ATTACK_PAGES = Math.ceilDiv(1 + Souls.IDS.size() - FIRST_SLAYER, ATTACK_ROWS);
        private int attackPage;
        private static final int DEFENSE = Souls.IDS.indexOf("defense");
        private static final int RECOVERY = Souls.IDS.indexOf("recovery");
        private static final int POTENTIAL = Souls.IDS.indexOf("potential");
        private static final String[] FRAMES = {"task_frame_unobtained", "task_frame_obtained",
                "goal_frame_obtained", "challenge_frame_obtained"};
        private static final int[] COLORS = {0xbbbbbb,0xffffff,GOLD,0x97f3ff};
        private final List<ItemStack> icons = List.of(Equipment.create("sword", "steel"), Items.SHIELD.getDefaultInstance(),
                Items.BOW.getDefaultInstance(), Equipment.create("pickaxe", "iron"), Equipment.create("axe", "bronze"),
                Items.WHEAT.getDefaultInstance(), Items.ANVIL.getDefaultInstance(), Items.BREWING_STAND.getDefaultInstance());
        private final List<ItemStack> perks = List.of(Items.AMETHYST_SHARD.getDefaultInstance(), Items.IRON_BARS.getDefaultInstance(),
                Items.SPECTRAL_ARROW.getDefaultInstance(), Items.RAW_IRON.getDefaultInstance(), Items.LEATHER.getDefaultInstance(),
                Items.WHEAT_SEEDS.getDefaultInstance(), Items.IRON_NUGGET.getDefaultInstance(), Items.BLAZE_POWDER.getDefaultInstance(),
                Trauma.BANDAGE.toStack(), Potential.CRYSTAL.toStack(), Items.TOTEM_OF_UNDYING.getDefaultInstance(),
                Items.BONE.getDefaultInstance(), Items.DRAGON_BREATH.getDefaultInstance(), Items.OAK_SAPLING.getDefaultInstance(),
                Items.ENDER_PEARL.getDefaultInstance(), Items.GOLD_INGOT.getDefaultInstance(), Items.PRISMARINE_SHARD.getDefaultInstance());
        private int left, top, ticks;
        private Button confirm, branch;
        private SkillPreview preview;

        Skills(Screen previous,boolean awake) {
            super(label("title"));
            this.previous = previous;
            this.awake = awake;
        }

        @Override protected void init() {
            rows.clear();
            if (awake && owner != null) camp = CampRest.find(owner);
            signal(0, 0);
            left = (width-W)/2;
            top = (height-H)/2;
            addRenderableWidget(new SkillButton(left+10, top+24, 140, 19, label("skills"), b -> tab(false))).active = perk;
            branch = addRenderableWidget(new SkillButton(left+154, top+24, 140, 19, label("perks"), b -> tab(true)));
            branch.active = !perk;
            if (!perk) {
                for (int i=0; i<icons.size(); i++) rows.add(addRenderableWidget(new SkillRow(i,47+i*21)));
            } else {
                addRenderableWidget(Button.builder(Component.literal("<"), b->cycle(-1))
                    .bounds(left+14,top+55,19,20).build());
                addRenderableWidget(Button.builder(Component.literal(">"), b->cycle(1))
                    .bounds(left+127,top+55,19,20).build());
                if (skill==ATTACK) {
                    for (int i=0;i<ATTACK_ROWS;i++) {
                        int index = attackIndex(i);
                        if (index < Souls.IDS.size()) rows.add(addRenderableWidget(new SkillRow(index,82+i*21)));
                    }
                    addRenderableWidget(Button.builder(Component.literal("<"), b -> turnAttackPage(-1))
                            .bounds(left+14,top+168,19,18).build());
                    addRenderableWidget(Button.builder(Component.literal(">"), b -> turnAttackPage(1))
                            .bounds(left+127,top+168,19,18).build());
                } else {
                    rows.add(addRenderableWidget(new SkillRow(skill,112)));
                    if (skill==DEFENSE) {
                        rows.add(addRenderableWidget(new SkillRow(RECOVERY,136)));
                        rows.add(addRenderableWidget(new SkillRow(POTENTIAL,160)));
                    }
                }
            }
            confirm = addRenderableWidget(new SkillButton(left+161, top+170, 126, 20, label("confirm"), b -> purchase()));
            addRenderableWidget(new SkillButton(left+161, top+194, 126, 20,
                    awake ? CommonComponents.GUI_BACK : label("sleep"), b -> onClose()));
            refresh();
        }

        private void cycle(int direction) {
            skill = Math.floorMod(skill + direction,icons.size());
            tab(true);
        }
        private void tab(boolean next) {
            perk = next;
            attackPage = 0;
            selected = skill;
            reselect = false;
            quotedCode = 0;
            rebuildWidgets();
        }

        private int attackIndex(int row) {
            int position = attackPage * ATTACK_ROWS + row;
            return position == 0 ? ATTACK : FIRST_SLAYER + position - 1;
        }

        private void turnAttackPage(int direction) {
            attackPage = Math.floorMod(attackPage + direction, ATTACK_PAGES);
            selected = attackIndex(0);
            quotedCode = 0;
            reselect = false;
            rebuildWidgets();
        }

        private int tier(boolean passive, int index) {
            int level = Souls.level(minecraft.player,passive,index);
            int cap = Souls.limit(passive,index);
            return level >= cap ? 3 : 2*level >= cap ? 2 : level>1 || (passive && level>0) ? 1 : 0;
        }

        private void icon(GuiGraphics g, int x, int y, int size, boolean passive, int i) {
            var sprite = net.minecraft.resources.ResourceLocation.withDefaultNamespace(
                    "advancements/"+FRAMES[tier(passive,i)]);
            g.blitSprite(sprite,x,y,size,size);
            int inset = (size-16)/2;
            g.renderItem((passive?perks:icons).get(i),x+inset,y+inset);
        }

        private final class SkillRow extends Button {
            private final int index;

            private SkillRow(int i, int y) {
                super(left+(perk ? 24 : 10),top+y,perk ? 126 : 140,20,label(entry(i)),b -> {
                    selected = i;
                    if (!perk) skill = i;
                    reselect = false;
                    quotedCode = 0;
                    refresh();
                }, DEFAULT_NARRATION);
                index = i;
            }

            @Override public void renderString(GuiGraphics g, Font f, int color) {
                boolean current = index == selected && !reselect;
                if (current) {
                    g.fill(getX()+1,getY()+1,getX()+getWidth()-1,getY()+19,0x99543c14);
                    g.renderOutline(getX(),getY(),getWidth(),20,0xffffdc85);
                }
                icon(g,getX()+2,getY(),20,perk,index);
                int level=Souls.level(minecraft.player,perk,index), cap=Souls.limit(perk,index);
                int room=getWidth()-31;
                pair(g,label(entry(index)).getString(),level+"/"+cap,getX()+25,getY()+4,room,
                        current ? GOLD : 0xffffff,COLORS[tier(perk,index)]);
                int tint=level>=cap ? 0xff8deaff : current ? 0xffffce61 : 0xffa5c278;
                if (perk) pips(g,getX()+25,getY()+14,room,3,level,cap,tint);
                else meter(g,getX()+25,getY()+14,room,3,level/(double)cap,tint);
            }
        }

        private Component parent() { return label("skill."+Souls.IDS.get(skill)); }
        private int nextLevel() { return Souls.level(minecraft.player, perk, selected) + 1; }
        private String entry(int i) { return (perk ? "perk." : "skill.") + Souls.IDS.get(i); }

        private void refresh() {
            if (minecraft.player == null) return;
            // Resolve gear and its requirements once per tick, not on every rendered frame.
            preview = SkillPreview.of(minecraft.player,skill);
            branch.setMessage(parent().copy().append(" · ").append(label("perks")));
            for (var row : rows) {
                int i = row.index;
                row.setMessage(label(entry(i)).copy().append("  " + Souls.level(minecraft.player, perk, i) + "/" + Souls.limit(perk, i)));
            }
            refreshQuote();
        }

        private boolean readOnly() {
            return awake && (camp == null || owner.isSpectator() || CampRest.recovering(owner));
        }

        private void refreshQuote() {
            int target = nextLevel();
            boolean available = target > 0 && target <= Souls.limit(perk, selected);
            int code = available ? Souls.encode(perk, selected, target) : 0;
            int fee = available ? Rules.client().price(perk, target) : 0;
            confirm.visible = !readOnly();
            if (!confirm.visible) {
                confirm.active = false;
                quotedCode = 0;
                quotedFee = fee;
                return;
            }
            // A reload can change just the price while this same row is highlighted.
            // Keep the new price visible, but require a deliberate selection before paying it.
            if (available && quotedCode == code && quotedFee != fee) reselect = true;
            quotedCode = code;
            quotedFee = fee;
            confirm.setMessage(label(reselect ? "reselect" : "confirm"));
            confirm.active = available && !reselect && fee >= 0 && PlayerState.souls(minecraft.player) >= fee;
        }

        private void purchase() {
            if (minecraft.screen != this || !canStay() || readOnly() || !confirm.active) return;
            int code = quotedCode;
            int fee = quotedFee;
            // Process a just-arrived sync before accepting a click on the previously rendered offer.
            refreshQuote();
            if (!confirm.active || code != quotedCode || fee != quotedFee) return;
            if (awake) {
                if (!CampRest.lit(owner, camp)) return;
                PacketDistributor.sendToServer(new Souls.CampIntent(owner.level().dimension().location(), camp, code, fee));
            } else signal(code, fee);
            confirm.active = false;
        }

        private void signal(int code, int fee) {
            // Covers init, tab/rebuild, keepalive, purchase and removed (including escape and disconnect).
            if (!awake && minecraft.getConnection() != null) PacketDistributor.sendToServer(new Souls.Intent(code, fee));
        }

        private boolean canStay() {
            return owner!=null && owner==minecraft.player && owner.isAlive() && !owner.isRemoved()
                    && minecraft.getConnection()!=null && owner.isSleeping()!=awake;
        }

        @Override public void tick() {
            if (!canStay()) {
                minecraft.setScreen(null);
                return;
            }
            ++ticks;
            if (awake && (camp == null ? ticks % 5 == 0 : !CampRest.lit(owner, camp))) camp = CampRest.find(owner);
            if (ticks % 40 == 0) signal(0, 0);
            refresh();
        }

        @Override public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
            renderTransparentBackground(g);
            g.blitSprite(PANEL, left, top, W, H);
            if (perk) {
                inset(g,left+10,top+47,140,skill==ATTACK ? 30 : 56);
                if (skill==ATTACK) inset(g,left+10,top+187,140,27);
                else if (skill==DEFENSE) inset(g,left+10,top+183,140,31);
                else inset(g,left+10,top+163,140,51);
            }
            inset(g,left+154,top+47,140,117);
            g.fill(left+(perk ? 154 : 10),top+42,left+(perk ? 294 : 150),top+44,0xffffdc85);
        }

        private void pair(GuiGraphics g, String name, String value, int x, int y, int width, int nameColor, int valueColor) {
            int valueWidth = Math.min(font.width(value), width*2/3);
            Panels.label(g,font,name,x,y,width-valueWidth-4,nameColor);
            Panels.label(g,font,value,x+width-valueWidth,y,valueWidth,valueColor);
        }

        private void detail(GuiGraphics g, String key, String value, int offset, int color) {
            pair(g,label(key).getString(),value,left+162,top+offset,124,MUTED,color);
        }

        private String comparison(int before, int after, boolean percent) {
            String unit = percent ? "%" : "";
            return before+unit+(preview.next()==preview.current() ? "" : " → "+after+unit);
        }

        private void change(GuiGraphics g, int y, SkillPreview.Change change) {
            compare(g,"preview."+change.key(),change.before(),change.after(),change.percent(),y,
                    change.before()==change.after() ? AQUA : GREEN);
        }

        private void compare(GuiGraphics g,String key,int before,int after,boolean percent,int y,int color) {
            if (preview.next()==preview.current()) {
                detail(g,key,comparison(before,after,percent),y,color);
                return;
            }
            String unit=percent ? "%" : "";
            String old=before+unit, next=after+unit;
            int row=top+y;
            int right=left+286;
            int afterWidth=Math.min(34,font.width(next));
            int beforeWidth=Math.min(34,font.width(old));
            int arrow=right-afterWidth-11;
            int start=arrow-beforeWidth;
            Panels.label(g,font,label(key).getString(),left+162,row,start-left-166,MUTED);
            Panels.label(g,font,old,start,row,beforeWidth,0xeeeeee);
            centered(g,font,"→",arrow+5,row,10,color);
            Panels.label(g,font,next,right-afterWidth,row,afterWidth,color);
        }

        private List<FormattedText> wrap(String text, int width, int rows) {
            var splitter=font.getSplitter();
            var lines=splitter.splitLines(text,width,Style.EMPTY);
            if (lines.size()>rows) {
                // Keep normal wrapping when possible. Widen only as much as the available rows require.
                text=text.replace('\n',' ');
                int low=width, high=Math.max(low,font.width(text));
                while (low<high) {
                    int mid=(low+high)/2;
                    if (splitter.splitLines(text,mid,Style.EMPTY).size()>rows) low=mid+1;
                    else high=mid;
                }
                lines=splitter.splitLines(text,low,Style.EMPTY);
            }
            return lines;
        }

        private void description(GuiGraphics g, int lastY) {
            var hint = perk && selected>=FIRST_SLAYER ? "slayer_hint" : entry(selected)+".hint";
            var lines=wrap(label(hint).getString(),124,(lastY-64)/10+1);
            for (int i=0;i<lines.size();i++)
                Panels.label(g,font,lines.get(i).getString(),left+162,top+64+i*10,124,MUTED);
        }

        private int renderPreview(GuiGraphics g) {
            var item=preview.item();
            var changes=preview.changes();
            if (perk && selected==POTENTIAL) {
                int rank=Potential.stage(minecraft.player);
                String cap=rank>=3 ? "∞" : Long.toString(Potential.limit(rank));
                description(g,85);
                centered(g,font,label("cap_hp",Potential.spent(minecraft.player),cap).getString(),
                        left+224,top+96,124,AQUA);
                var allocation=ClientKeys.STATUS.isUnbound() ? label("allocate_hint") : label("allocate_hp",ClientKeys.status());
                centered(g,font,allocation.getString(),left+224,top+107,124,GOLD);
            } else if (perk) {
                description(g,95);
                Component note=item.isEmpty() || selected==RECOVERY || selected>=FIRST_SLAYER
                        ? label("preview.independent") : label("preview.same_gap",preview.gap());
                centered(g,font,note.getString(),left+224,top+107,124,AQUA);
            } else if (!item.isEmpty()) {
                g.renderItem(item,left+162,top+63);
                int count=1+(preview.penalty()!=preview.gap()?1:0)+changes.size();
                var lines=wrap(item.getHoverName().getString(),94,count<=3 ? 3 : 2);
                int y=lines.size()==1 ? 67 : 62;
                int color=Equipment.broken(item) ? RED : 0xffffff;
                for (int i=0;i<lines.size();i++)
                    Panels.label(g,font,lines.get(i).getString(),left+182,top+y+9*i,94,color);
                g.drawString(font,"?",left+280,top+67,AQUA);
                return lines.size();
            } else if (changes.isEmpty()) {
                description(g,85);
                centered(g,font,label("preview.none").getString(),left+224,top+96,124,AQUA);
                centered(g,font,label("preview.hint").getString(),left+224,top+107,124,MUTED);
            } else {
                int count=changes.size();
                int y=106-12*(count-1);
                description(g,y-10);
                for (int i=0;i<count;i++) change(g,y+12*i,changes.get(i));
            }
            return 0;
        }

        private List<FormattedCharSequence> detailLines(int wrap) {
            List<FormattedCharSequence> lines=new ArrayList<>();
            var item=preview.item();
            if (!item.isEmpty()) {
                lines.addAll(font.split(item.getHoverName().copy().withStyle(ChatFormatting.GOLD),wrap));
                for (String id : Equipment.skills(item)) {
                    int level=PlayerState.skill(minecraft.player,id);
                    String value=Souls.IDS.get(skill).equals(id)
                            ? comparison(level,preview.next(),false) : Integer.toString(level);
                    lines.addAll(font.split(Component.translatable("assembly.the_ancient_souls.skill",
                            label("skill."+id),value,Equipment.requirement(item,id)).withStyle(ChatFormatting.GRAY),wrap));
                }
                if (preview.gap()!=preview.penalty()) {
                    lines.addAll(font.split(label("preview.cap").copy().withStyle(ChatFormatting.YELLOW),wrap));
                }
                if (Equipment.broken(item)) {
                    lines.addAll(font.split(Component.translatable("honing.the_ancient_souls.broken")
                            .withStyle(ChatFormatting.RED),wrap));
                }
            } else lines.addAll(font.split(parent(),wrap));
            lines.addAll(font.split(label(entry(selected)+".hint").copy().withStyle(ChatFormatting.GRAY),wrap));
            for (var c : preview.changes()) {
                var value=Component.literal(comparison(c.before(),c.after(),c.percent()))
                        .withStyle(c.before()==c.after() ? ChatFormatting.AQUA : ChatFormatting.GREEN);
                lines.addAll(font.split(label("preview."+c.key()).copy().append("  ").append(value),wrap));
            }
            return lines;
        }

        private void showDetails(GuiGraphics g, int mx, int my) {
            var lines=detailLines(Math.min(208,left+142));
            // A long custom name plus all three axe skills can exceed the compact viewport.
            if (lines.size()*10+12 > height) {
                lines=detailLines(width-24);
                g.renderTooltip(font,lines,(w,h,x,y,tw,th)->new org.joml.Vector2i(
                        (w-tw)/2,Math.max(6,top+162-th)),mx,my);
                return;
            }
            g.renderTooltip(font,lines,(w,h,x,y,tw,th)->new org.joml.Vector2i(
                    left+W+tw+12<w ? left+W+6 : left+146-tw,
                    Math.max(6,top+Math.min(52,162-th))),mx,my);
        }

        private int renderQuote(GuiGraphics g, int nameRows) {
            // An axe can affect combat, mining and gathering at once. Give every effect a row,
            // reserving the last three for payment, and keep the button hit boxes unchanged.
            boolean gear = !perk && !preview.item().isEmpty();
            boolean capped = preview.penalty()!=preview.gap();
            int count = gear ? 1 + (capped ? 1 : 0) + preview.changes().size() : 0;
            boolean compact = count > 3 || nameRows == 3;
            int start = nameRows == 3 ? 90 : compact ? 80 : 82;
            int separator = compact ? Math.max(118,start+1+10*count) : 118;
            int stride = compact ? 11 : 13;
            int end = separator + 5 + 2*stride + 9;
            float scale = Math.min(1f, 81f/(end-80));
            var pose = g.pose();
            pose.pushPose();
            pose.translate(0,top+80,0);
            pose.scale(1,scale,1);
            pose.translate(0,-top-80,0);
            if (gear) {
                int y = start;
                int step = compact ? 10 : 12;
                compare(g,"preview.gap",preview.gap(),preview.nextGap(),false,y,
                        preview.nextGap()>0 ? GOLD : GREEN);
                if (capped)
                    compare(g,"preview.penalty",preview.penalty(),preview.nextPenalty(),false,y+=step,GOLD);
                for (var c : preview.changes()) change(g,y+=step,c);
            }
            int balance = PlayerState.souls(minecraft.player);
            int cost = quotedFee;
            boolean maxed=nextLevel()>Souls.limit(perk,selected);
            if (maxed) g.fill(left+161,top+separator,left+287,top+separator+1,0xff4d4d4d);
            else meter(g,left+161,top+separator-1,126,5,cost>0 ? balance/(double)cost : 1,
                    balance<cost ? 0xffde9653 : 0xff71c7ce);
            int first = separator+5;
            detail(g,"owned",Integer.toString(balance),first,AQUA);
            if (maxed) {
                centered(g,font,label("max",Souls.limit(perk,selected)).getString(),left+224,top+first+stride+6,124,GOLD);
            } else {
                detail(g,"cost",Integer.toString(cost),first+stride,GOLD);
                detail(g,balance < cost ? "short" : "remaining",Integer.toString(Math.abs(balance-cost)),first+2*stride,
                        balance < cost ? RED : GREEN);
            }
            pose.popPose();
            return top+80+Math.round((separator-80)*scale);
        }

        @Override public void render(GuiGraphics g, int x, int y, float tick) {
            if (minecraft.player == null || preview == null) return;
            super.render(g,x,y,tick);
            int rank = tier(perk,selected);
            var badge = label("tier."+rank);
            Component heading = !awake ? title : label(readOnly() ? "browse_title" : "camp_title");
            pair(g,heading.getString(),badge.getString(),left+11,top+10,282,0xffffff,COLORS[rank]);
            if (perk) renderBranch(g);
            String level=nextLevel()>Souls.limit(perk,selected) ? String.valueOf(nextLevel()-1)
                    : (nextLevel()-1)+" → "+nextLevel();
            pair(g,label(entry(selected)).getString(),level,left+162,top+53,124,GOLD,0xffffff);
            int nameRows=renderPreview(g);
            int divider=renderQuote(g,nameRows);
            if (readOnly()) centered(g,font,label(camp != null && CampRest.recovering(owner) ? "camp_hurt" : "read_only")
                    .getString(),left+224,top+176,126,GOLD);
            if (!perk && x>=left+154 && x<left+294 && y>=top+47 && y<divider)
                showDetails(g,x,y);
        }

        private void renderBranch(GuiGraphics g) {
            int level = Souls.level(minecraft.player,false,skill);
            int cap=Souls.limit(false,skill);
            boolean attack=skill==ATTACK;
            if (!attack) icon(g,left+67,top+51,26,false,skill);
            centered(g,font,parent().getString()+"  "+level+"/"+cap,left+80,top+(attack ? 54 : 81),attack ? 88 : 124,GOLD);
            if (attack) {
                meter(g,left+37,top+66,86,5,level/(double)cap,0xffefc85a);
                centered(g,font,(attackPage+1)+" / "+ATTACK_PAGES,left+80,top+173,88,MUTED);
            } else meter(g,left+24,top+93,112,5,level/(double)cap,0xffefc85a);
            int trunk=left+15;
            int joint=top+(attack ? 80 : 108);
            g.fill(left+79,joint-(attack ? 4 : 6),left+81,joint,0xffb09257);
            g.fill(trunk,joint-2,left+81,joint,0xffb09257);
            g.fill(trunk,joint,trunk+2,rows.getLast().getY()+11,0xffb09257);
            for (var row:rows) {
                int mid=row.getY()+10;
                int color=selected==row.index && !reselect ? 0xffffdc85 : 0xffb09257;
                g.fill(trunk,mid-1,row.getX(),mid+1,color);
                g.fill(trunk-2,mid-3,trunk+4,mid+3,0xff20170b);
                g.fill(trunk-1,mid-2,trunk+3,mid+2,color);
            }
            int current=nextLevel()-1, limit=Souls.limit(true,selected);
            if (!attack && skill!=DEFENSE) centered(g,font,label("bonus").getString(),left+80,top+170,124,MUTED);
            String bonus = current == 0 && selected!=POTENTIAL ? "0" : effect(current);
            if (current<limit) bonus+=" → "+effect(current+1);
            if (selected==POTENTIAL) bonus=label("hp_cap",bonus).getString();
            centered(g,font,bonus,left+80,top+(attack ? 190 : skill==DEFENSE ? 188 : 184),124,GREEN);
            pips(g,left+20,top+(attack ? 202 : 200),120,7,current,limit,0xffefc85a);
        }

        private String effect(int rank) {
            if (selected>=FIRST_SLAYER) return "+"+rank*SlayerSkills.OFFENSE+"%/−"+rank*SlayerSkills.DEFENSE+"%";
            return switch (Souls.IDS.get(selected)) {
                case "attack" -> "+" + java.math.BigDecimal.valueOf(3L*rank,2).toPlainString();
                case "defense" -> "−"+4*rank+"%";
                case "agility" -> "−"+7*rank+"%";
                case "mining" -> "+"+4*rank+"%";
                case "gathering" -> "+"+5*rank+"%";
                case "farming" -> "+"+Math.min(50,8*rank)+"%";
                case "crafting" -> "+"+3*rank+"%";
                case "enchanting" -> "+"+rank+" t/s";
                case "potential" -> rank >= 3 ? "∞" : Long.toString(Potential.limit(rank));
                default -> "+"+java.math.BigDecimal.valueOf(rank,1).toPlainString()+" HP";
            };
        }

        @Override public boolean isPauseScreen() { return false; }
        @Override public void onClose() { minecraft.setScreen(canStay() ? previous : null); }
        @Override public void removed() { signal(-1, 0); }
    }
}
