package dev.theancientsouls.abyss.city;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

final class Chronicles {
    private Chronicles() {}
    static Component text(String id,Object... args) {
        return Component.translatable("archive."+MOD_ID+"."+id,args);
    }

    // Each city retains a fixed permutation. The entries refer to blocks, not UI colours alone.
    static int symbol(ArchiveSite site,int step) {
        int first=Math.floorMod(site.seed()>>>7,3);
        return (first+step*((site.seed()&64)==0?1:2))%3;
    }

    static Component order(ArchiveSite site) {
        return text("order",ArchivePlan.rune(symbol(site,0)).getName(),
                ArchivePlan.rune(symbol(site,1)).getName(),ArchivePlan.rune(symbol(site,2)).getName());
    }

    static ItemStack book(ArchiveSite site,int chapter) {
        List<Filterable<Component>> pages=new ArrayList<>();
        pages.add(Filterable.passThrough(text("entry."+chapter)));
        switch(chapter) {
            case 0 -> {
                pages.add(Filterable.passThrough(text("knock")));
                pages.add(Filterable.passThrough(order(site)));
            }
            case 1 -> {
                pages.add(Filterable.passThrough(text("history."+site.hero())));
                pages.add(Filterable.passThrough(text("expedition")));
            }
            case 2 -> {
                pages.add(Filterable.passThrough(text("disaster")));
                pages.add(Filterable.passThrough(text("fragment")));
            }
            case 3 -> {
                pages.add(Filterable.passThrough(text("exodus")));
                pages.add(Filterable.passThrough(text("gate")));
            }
            default -> throw new IllegalArgumentException("Bad archive volume");
        }
        var book=new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT,new WrittenBookContent(
                Filterable.passThrough("VIII / "+(site.hero()+1)+" / "+(chapter+1)),"VIII",2,pages,true));
        book.set(DataComponents.ITEM_NAME,text("title."+chapter));
        return book;
    }
}
