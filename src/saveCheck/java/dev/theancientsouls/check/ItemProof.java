package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Review fixture only. Renders real stacks with client overrides, tints and atlas sampling. */
final class ItemProof extends Screen {
    private final List<List<ItemStack>> columns;
    private final boolean zh;
    int page;
    private final List<List<ItemStack>> kits;

    ItemProof(Minecraft mc) {
        super(Component.empty());
        zh=mc.getLanguageManager().getSelected().equals("zh_cn");
        columns=Equipment.materials().stream().map(m -> samples(m.name())).toList();
        kits=Equipment.materials().stream().skip(10).limit(8).map(m -> kit(m.name())).toList();
        for (var column : java.util.stream.Stream.concat(columns.stream(),kits.stream()).toList()) for (var stack : column) {
            expect(!stack.isEmpty(),"empty art sample");
            var model=mc.getItemRenderer().getModel(stack,mc.level,mc.player,0);
            expect(model!=mc.getModelManager().getMissingModel(),"missing item art "+stack);
        }
        var random=net.minecraft.util.RandomSource.create(13);
        for (var a : Equipment.materials()) for (var b : Equipment.materials()) {
            var twin=EquipmentTemplate.DOUBLE_AXE.assemble(List.of(axeHead(a.name()),
                    axeHead(b.name()),new ItemStack(Items.STICK),new ItemStack(Items.STRING)));
            var model=mc.getItemRenderer().getModel(twin,mc.level,mc.player,0);
            var faces=model.getQuads(null,null,random,net.neoforged.neoforge.client.model.data.ModelData.EMPTY,null);
            String front="item/fittings/"+a.name()+"_axe";
            String back="item/fittings/axe_rear"+(b.name().equals("iron")?"":"_"+b.name());
            expect(faces.stream().anyMatch(q->q.getTintIndex()==0 && q.getSprite().contents().name().getPath().equals(front))
                    && faces.stream().anyMatch(q->q.getTintIndex()==3 && q.getSprite().contents().name().getPath().equals(back)),
                    "wrong axe layers "+a.name()+" / "+b.name());
        }
        System.out.println("TAS_CHECK_ART_OK "+columns.size()+" materials, "+columns.getFirst().size()+" samples each, "+
                columns.size()*columns.size()+" twin axe pairs");
    }

    private static List<ItemStack> kit(String material) {
        var stacks=new java.util.ArrayList<ItemStack>();
        stacks.add(new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("the_ancient_souls",material+"_ingot"))));
        for (var slot: List.of("helmet","chestplate","leggings","boots","bow","crossbow"))
            stacks.add(Equipment.assemble(dev.theancientsouls.equipment.Fittings.core(material+"_"+slot),
                    new ItemStack(Items.STICK),new ItemStack(Items.STRING)));
        return stacks;
    }

    private static ItemStack axeHead(String material) {
        return Equipment.parts(Equipment.create("axe",material)).getFirst();
    }

    private static List<ItemStack> samples(String material) {
        var blade=Equipment.parts(Equipment.create("sword",material)).getFirst();
        var guard=Equipment.guard(material);
        var stick=new ItemStack(Items.STICK);
        var tie=new ItemStack(Items.STRING);
        var sword=EquipmentTemplate.SWORD.assemble(List.of(blade,stick,guard,tie));
        var axe=Equipment.create("axe",material);
        var head=Equipment.parts(axe).getFirst();
        var twin=EquipmentTemplate.DOUBLE_AXE.assemble(List.of(head,head.copy(),stick,tie));
        var pick=Equipment.create("pickaxe",material);
        var mixed=EquipmentTemplate.DOUBLE_AXE.assemble(List.of(head.copy(),
                axeHead(material.equals("ember_steel")?"frost_iron":"ember_steel"),stick,tie));
        return List.of(blade,guard,sword,head,axe,twin,mixed,Equipment.parts(pick).getFirst(),pick);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        int x=(width-314)/2,y=(height-231)/2;
        g.fill(0,0,width,height,0xff171c21);
        var rows=zh?List.of("剑刃","剑格","长剑","斧刃","单头斧","双头斧","混合双刃","镐头","镐"):
                List.of("Blade","Guard","Sword","Axe head","Axe","Twin axe","Mixed","Pick head","Pickaxe");
        var materials=zh?List.of("木","石","燧石","铜","铁","青铜","钢","钻石","金","下界","白钢","赤钢"):
                List.of("Wd","St","Fl","Cu","Fe","Br","Sl","Di","Au","Ne","Fr","Em");
        var data=columns.subList(0,12);
        if (page==1) {
            data=List.of(0,18,19,6,10,11,12,13,14,15,16,17).stream().map(columns::get).toList();
            materials=zh?List.of("木","硬木","乌木","钢","白钢","赤钢","紫钢","乌钢","白金","赤金","紫金","乌金"):
                    List.of("Wd","Hw","Eb","Sl","Fr","Em","VS","DS","WG","RG","VG","DG");
        } else if (page==2) {
            data=kits;
            rows=zh?List.of("锭","头盔","胸甲","护腿","靴子","弓","弩"):
                    List.of("Ingot","Helmet","Chest","Leggings","Boots","Bow","Crossbow");
            materials=zh?List.of("白钢","赤钢","紫钢","乌钢","白金","赤金","紫金","乌金"):
                    List.of("Frost","Ember","VS","DS","WG","RG","VG","DG");
            y+=23;
        }
        g.drawString(font,zh?(page==2?"锭 / 装备":"部件 / 成品"):(page==2?"Ingot / Kit":"Part / Tool"),x+1,y+4,0xf0c67b,false);
        for(int i=0;i<rows.size();i++) {
            int top=y+19+23*i;
            g.fill(x,top,x+314,top+22, i%2==0?0xff313a42:0xff252e36);
            g.drawString(font,rows.get(i),x+4,top+7,0xe2e9ec,false);
            for(int j=0;j<data.size();j++) {
                int left=x+61+(page==2?6+j*31:j*21);
                if(i==0) g.drawString(font,materials.get(j),left+11-font.width(materials.get(j))/2,y+4,0xcbd7dc,false);
                g.renderItem(data.get(j).get(i),left+3,top+3);
            }
        }
    }
}
