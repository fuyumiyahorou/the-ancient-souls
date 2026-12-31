package dev.theancientsouls.enchant;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.enchantment.Enchantment;

import static dev.theancientsouls.clienthud.Panels.*;
import static dev.theancientsouls.enchant.Enchanting.text;

/** A client-only view of the current registry. Rows are families, not mergeable ledger inventory. */
final class RuneAtlas {
    private static final List<String> TIERS=List.of(RuneTiers.STANDARD,RuneTiers.ADVANCED,RuneTiers.PINNACLE);
    private static final int ROWS=4;
    private record Card(Holder<Enchantment> key, String name, String id, String tier, int shape,
                        int mark, int cap, boolean table) {
        Card(Holder<Enchantment> key) {
            this(key,RuneTooltip.shortName(key),key.getRegisteredName(),RuneTiers.tier(key),
                    EnchantmentGrid.previewMask(key,0),RuneMark.forId(key.getRegisteredName()),
                    Enchanting.cap(key),key.is(EnchantmentTags.IN_ENCHANTING_TABLE));
        }
    }
    private static final class Family {
        final String id;
        final Card[] cards=new Card[3];
        Family(String id) { this.id=id; }
        int priority() { return cards[2]!=null ? (cards[1]!=null ? 0 : 1) : cards[1]!=null ? 2 : 3; }
        boolean matches(String query) {
            if (id.contains(query)) return true;
            for (var card:cards) if (card!=null && (card.id.contains(query)
                    || card.key.value().description().getString().toLowerCase(Locale.ROOT).contains(query))) return true;
            return false;
        }
    }

    private final List<Family> all;
    private final List<Family> visible=new ArrayList<>();
    private int total;
    private Set<String> known;
    int serial, page;

    RuneAtlas(Player player) {
        var groups=new TreeMap<String,Family>();
        var registry=player.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        registry.holders().forEach(key -> {
            var card=new Card(key);
            var family=groups.computeIfAbsent(RuneTiers.family(key),Family::new);
            family.cards[TIERS.indexOf(card.tier)]=card;
            if (!RuneTiers.STANDARD.equals(card.tier)) total++;
        });
        all=groups.values().stream().sorted(Comparator.comparingInt(Family::priority)).toList();
    }

    void load(Ledger menu,int serial) {
        this.serial=serial;
        known=null;
        RuneAtlasSync.request(menu,serial);
    }
    void receive(int serial,List<String> learned) {
        if (this.serial==serial) known=Set.copyOf(learned);
    }
    boolean ready() { return known!=null; }
    boolean learned(String id) { return ready() && known.contains(id); }

    void filter(String value) {
        String query=value.strip().toLowerCase(Locale.ROOT);
        visible.clear();
        for (var family:all) if (family.matches(query)) visible.add(family);
        page=0;
    }
    int last() { return Math.max(0,(visible.size()-1)/ROWS); }

    private String status(Card card) {
        return switch (card.tier) {
            case RuneTiers.ADVANCED, RuneTiers.PINNACLE ->
                    !ready() ? "…" : text(learned(card.id) ? "atlas.known" : "atlas.locked").getString();
            default -> text(card.table ? "atlas.table" : "atlas.other").getString();
        };
    }

    private Component condition(Card card) {
        return switch (card.tier) {
            case RuneTiers.ADVANCED -> text("atlas.acquire").copy().append("\n")
                    .append(text("atlas.shelves",RuneTiers.ADVANCED_POWER));
            case RuneTiers.PINNACLE -> text("atlas.acquire");
            default -> text(card.table ? "atlas.ordinary" : "atlas.outside");
        };
    }

    void draw(GuiGraphics g,Font font,int x,int y,int mx,int my) {
        label(g,font,text("atlas.title").getString(),x+11,y+14,127,GOLD);
        for (int i=0;i<3;i++) {
            String tier=TIERS.get(i);
            centered(g,font,RuneTiers.label(tier).getString(),x+57+i*97,y+33,91,RuneTooltip.color(tier));
        }
        centered(g,font,(page+1)+" / "+(last()+1),x+57,y+198,44,0xffffff);
        centered(g,font,text("atlas.total",ready()?Integer.toString(known.size()):"…",total).getString(),
                x+161,y+198,104,GOLD);
        if (visible.isEmpty()) centered(g,font,text("none").getString(),x+154,y+107,280,MUTED);
        Card hover=null;
        for (int i=0;i<ROWS && page*ROWS+i<visible.size();i++) {
            var family=visible.get(page*ROWS+i);
            int top=y+46+i*33;
            for (int j=0;j<3;j++) {
                int left=x+10+j*97;
                var card=family.cards[j];
                inset(g,left,top,94,31);
                if (card==null) {
                    centered(g,font,"—",left+47,top+11,30,0x838383);
                    continue;
                }
                int tint=RuneTooltip.color(card.tier);
                boolean locked=j>0 && ready() && !learned(card.id);
                if (mx>=left && mx<left+94 && my>=top && my<top+31) {
                    g.renderOutline(left,top,94,31,0xff000000|tint);
                    hover=card;
                }
                for (int bits=card.shape;bits!=0;bits&=bits-1) {
                    int k=Integer.numberOfTrailingZeros(bits);
                    int px=left+5+(k%5)*5, py=top+4+k/5*5;
                    g.fill(px,py,px+4,py+4,0xff000000|tint);
                }
                RuneScreen.mark(g,left+9,top+21,card.mark,1,0xffffff);
                label(g,font,card.name,left+24,top+5,66,tint);
                if (locked) {
                    g.renderOutline(left+26,top+16,5,6,0xffff9988);
                    g.fill(left+25,top+20,left+32,top+25,0xffff9988);
                }
                label(g,font,status(card),left+(locked?35:24),top+17,locked?31:42,
                        locked ? RED : j>0 && ready() ? GREEN : MUTED);
                label(g,font,"↑"+card.cap,left+69,top+17,22,GOLD);
            }
        }
        centered(g,font,text("atlas.legend").getString(),x+154,y+179,286,MUTED);
        if (hover!=null) {
            var description=hover.key.value().description().copy().append("\n")
                    .append(RuneTooltip.detail(hover.key,EnchantmentGrid.piece(hover.key))).append("\n")
                    .append(condition(hover)).append("\n").append(hover.id);
            g.renderTooltip(font,font.split(description,Math.min(225,g.guiWidth()-30)),mx,my);
        }
    }
}
