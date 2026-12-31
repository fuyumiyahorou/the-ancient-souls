package dev.theancientsouls.abyss;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import dev.theancientsouls.abyss.gate.AbyssGates;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapFrame;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AbyssMapTests {
    private static void black(GameTestHelper t,MapItemSavedData map) {
        byte expected=MapColor.COLOR_BLACK.getPackedId(MapColor.Brightness.LOWEST);
        for (byte color:map.colors) if (color!=expected) t.fail("Abyss terrain leaked");
        map.addDecoration(MapDecorationTypes.RED_X,t.getLevel(),"target",map.centerX,map.centerZ,0,null);
        t.assertTrue(!map.getDecorations().iterator().hasNext() && map.getBanners().isEmpty(),"Abyss decoration");
    }

    @GameTest(template="empty")
    public static void oldAndLockedAbyssMaps(GameTestHelper t) {
        var access=t.getLevel().registryAccess();
        var abyss=t.getLevel().getServer().getLevel(AbyssGates.ABYSS);
        var sheet=net.minecraft.world.item.MapItem.create(abyss,0,0,(byte)0,true,false);
        var carried=net.minecraft.world.item.MapItem.getSavedData(sheet,abyss);
        var viewer=new net.neoforged.neoforge.common.util.FakePlayer(abyss,
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"abyss-reader"));
        viewer.setPos(0.5,64,0.5);
        viewer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,sheet);
        sheet.getItem().inventoryTick(sheet,abyss,viewer,0,true);
        net.minecraft.world.item.MapItem.renderBiomePreviewMap(abyss,sheet);
        black(t,carried);
        var map=MapItemSavedData.createFresh(0,0,(byte)0,true,false,AbyssGates.ABYSS);
        black(t,map);
        black(t,map.scaled());
        black(t,map.locked());
        var tag=map.save(new CompoundTag(),access);
        var frames=new ListTag();
        frames.add(new MapFrame(BlockPos.ZERO,0,7).save());
        tag.put("frames",frames);
        tag.putBoolean("locked",true);
        tag.putByteArray("colors",new byte[16384]);
        var old=MapItemSavedData.load(tag,access);
        black(t,old);
        t.assertTrue(old.locked && old.save(new CompoundTag(),access).getList("frames",10).isEmpty(),"lock or frame");
        var surface=MapItemSavedData.createFresh(0,0,(byte)0,true,false,Level.OVERWORLD);
        surface.addDecoration(MapDecorationTypes.RED_X,t.getLevel(),"target",surface.centerX,surface.centerZ,0,null);
        t.assertTrue(surface.colors[0]==0 && surface.getDecorations().iterator().hasNext(),"surface map modified");
        t.succeed();
    }
}
