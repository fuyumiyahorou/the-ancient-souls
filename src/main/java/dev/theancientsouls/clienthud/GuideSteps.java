package dev.theancientsouls.clienthud;

import dev.theancientsouls.guide.Milestone;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.travel.Travel;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.guide.Milestone.*;

/** Action illustrations are never recipe slots, ingredients, drops or progression predicates. */
final class GuideSteps {
    private static final String PREFIX="guide."+MOD_ID+".steps";
    private static final Component TITLE=Component.translatable(PREFIX);
    private static final ResourceLocation HEART=ResourceLocation.withDefaultNamespace("hud/heart/full");
    private final Mark[] marks;
    private final Component[] labels;

    private interface Mark {
        void draw(GuiGraphics g,int x,int y);
        Mark HEART=(g,x,y)->g.blitSprite(GuideSteps.HEART,x+3,y+3,9,9);
        // The cyan pickup glint in SoulClient, deliberately distinct from a green XP orb.
        Mark ORB=(g,x,y)->{
            g.fill(x+2,y+4,x+14,y+12,0xff003554);
            g.fill(x+4,y+2,x+12,y+14,0xff003554);
            g.fill(x+5,y+5,x+11,y+11,0xff42edfa);
            g.fill(x+7,y+3,x+9,y+9,0xffcaffff);
        };
    }

    private static Mark item(ItemStack stack) { return (g,x,y)->g.renderItem(stack,x,y); }

    static GuideSteps forNode(Milestone node) {
        return switch (node) {
            case STONE -> new GuideSteps(node,item(Items.GRAVEL.getDefaultInstance()), item(Items.COARSE_DIRT.getDefaultInstance()), item(GuideBook.icon(STONE)));
            case WATER -> new GuideSteps(node,item(GuideBook.icon(FLASK)), item(GuideBook.icon(WATER)), item(GuideBook.icon(FIRE)));
            case TREAT -> new GuideSteps(node,item(GuideBook.icon(BANDAGE)), Mark.HEART, item(GuideBook.icon(BANDAGE)));
            case SOUL -> new GuideSteps(node,Mark.ORB, item(Items.LEATHER_BOOTS.getDefaultInstance()), item(GuideBook.icon(SOUL)));
            case SKILL -> new GuideSteps(node,item(GuideBook.icon(BED)), item(Items.SHIELD.getDefaultInstance()), Mark.ORB);
            case PERK -> new GuideSteps(node,item(GuideBook.icon(BED)), item(Items.SHIELD.getDefaultInstance()), item(Potential.CRYSTAL.toStack()));
            case MEMORIAL -> new GuideSteps(node,item(GuideBook.icon(MEMORIAL)), item(Items.CHEST.getDefaultInstance()), item(GuideBook.icon(PACK)));
            case TRAVEL -> new GuideSteps(node,item(Travel.BASE_WAYSTONE.toStack()), item(Items.COMPASS.getDefaultInstance()), item(Items.EXPERIENCE_BOTTLE.getDefaultInstance()));
            case SCALE -> new GuideSteps(node,item(Items.BASALT.getDefaultInstance()), item(Items.LEATHER_BOOTS.getDefaultInstance()), item(Items.COBBLESTONE.getDefaultInstance()));
            case EMBER -> new GuideSteps(node,item(Items.NETHER_BRICKS.getDefaultInstance()), item(Items.BLAZE_ROD.getDefaultInstance()), item(Items.COBBLESTONE.getDefaultInstance()));
            case WING -> new GuideSteps(node,item(Items.PURPUR_BLOCK.getDefaultInstance()), item(Items.END_ROD.getDefaultInstance()), item(Items.ITEM_FRAME.getDefaultInstance()));
            case GUARDIAN -> new GuideSteps(node,item(Items.BARREL.getDefaultInstance()), item(Items.AMETHYST_SHARD.getDefaultInstance()), item(Items.BARREL.getDefaultInstance()));
            default -> null;
        };
    }

    private GuideSteps(Milestone node,Mark... marks) {
        this.marks=marks;
        labels=new Component[marks.length];
        for (int i=0;i<marks.length;i++) labels[i]=Component.translatable(PREFIX+"."+node.key()+"."+i);
    }

    // Fit into unused note space or the gap between heading and state. Never reflow
    // the note, intercept clicks, or reserve a wheel target for these illustrations.
    Component render(GuiGraphics g,Font font,int x,int y,int width,int space,
                     int headerX,int headerY,int available,int mx,int my) {
        boolean compact=space<31;
        int caption=font.width(TITLE);
        if (compact) {
            int minimum=marks.length*21;
            if (available<minimum+16) return null; // unusually wide translated titles
            caption=Math.min(caption,available-minimum-3);
            width=caption+3+minimum;
            x=headerX+(available-width)/2;
            y=headerY-3;
            Panels.label(g,font,TITLE.getString(),x,headerY,caption,Panels.AQUA);
            x+=caption+3;
            width=minimum;
        } else {
            y+=Math.min(6,(space-31)/2);
            Panels.inset(g,x,y,width,31);
            int prefix=Math.min(43,caption)+8;
            Panels.centered(g,font,TITLE.getString(),x+prefix/2,y+11,prefix-6,Panels.AQUA);
            x+=prefix;
            width-=prefix;
        }
        Component hover=null;
        for(int i=0;i<marks.length;i++) {
            int left=x+width*i/marks.length, right=x+width*(i+1)/marks.length;
            int mid=(left+right)/2;
            if (!compact) g.fill(left,y+3,left+1,y+28,0xff454545);
            int iconX=compact?left+7:mid-5;
            g.drawString(font,Integer.toString(i+1),iconX-7,y+3,Panels.GOLD);
            g.pose().pushPose();
            g.pose().translate(iconX,y+(compact?1:2),0);
            if (compact) g.pose().scale(.75f,.75f,1);
            marks[i].draw(g,0,0);
            g.pose().popPose();
            if (!compact) Panels.centered(g,font,labels[i].getString(),mid,y+19,right-left-3,0xffffff);
            if (mx>=left && mx<right && my>=y && my<y+(compact?14:31))
                hover=TITLE.copy().append(" "+(i+1)+" · ").append(labels[i]);
        }
        return hover;
    }
}
