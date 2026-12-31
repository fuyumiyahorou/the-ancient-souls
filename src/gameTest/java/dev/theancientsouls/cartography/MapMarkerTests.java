package dev.theancientsouls.cartography;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import io.netty.buffer.Unpooled;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.cartography.MapMarkers.*;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class MapMarkerTests {
    private static ServerPlayer player(GameTestHelper t,String name) {
        var profile=new GameProfile(UUID.randomUUID(),name);
        return new ServerPlayer(t.getLevel().getServer(),t.getLevel(),profile,
                CommonListenerCookie.createInitial(profile,false).clientInformation());
    }

    private static CompoundTag network(ServerPlayer player,String field,String dimension) {
        var data=PlayerState.permanent(player);
        if (!data.contains(field)) data.put(field,new CompoundTag());
        var all=data.getCompound(field);
        if (!all.contains(dimension)) all.put(dimension,new CompoundTag());
        return all.getCompound(dimension);
    }

    private static CompoundTag grave(UUID owner,String dimension,BlockPos pos) {
        var tag=new CompoundTag();
        if (owner!=null) tag.putUUID("Owner",owner);
        tag.putString("Dimension",dimension);
        if (pos!=null) tag.putLong("Position",pos.asLong());
        tag.putInt("Souls",4321);
        return tag;
    }

    private static Page roundTrip(GameTestHelper t,Page page) {
        var buffer=Unpooled.buffer();
        try {
            PAGE.encode(buffer,page);
            var copy=PAGE.decode(buffer);
            t.assertTrue(page.equals(copy) && !buffer.isReadable(),"marker packet did not round trip");
            return copy;
        } finally { buffer.release(); }
    }

    @GameTest(template="empty",batch="map_marker_owner")
    public static void privateDimensionAndGraves(GameTestHelper t) {
        var owner=player(t,"Atlas_A");
        var other=player(t,"Atlas_B");
        var beforeEmpty=owner.getPersistentData().copy();
        t.assertTrue(collect(owner).isEmpty() && beforeEmpty.equals(owner.getPersistentData()),"empty map wrote player data");
        String dim=owner.level().dimension().location().toString();
        String foreign=Level.NETHER.location().toString();
        var pos=new BlockPos(-1234567,73,2345678);
        String id=Long.toString(pos.asLong());
        var chunks=t.getLevel().getChunkSource();
        t.assertTrue(chunks.getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null,"expected unloaded destination");
        var sites=network(owner,"waystones",dim);
        sites.putLong(id,pos.asLong());
        sites.putLong("01",1L);
        sites.putLong("7",8L);
        sites.putString("9","9");
        network(owner,"waystone_names",dim).putString(id,"  营地 A  ");
        network(owner,"waystone_pins",dim).putBoolean(id,true);
        network(owner,"waystone_names",dim).putString("2","never activated");
        network(owner,"waystone_pins",dim).putBoolean("2",true);
        network(owner,"waystones",foreign).putLong("2",2);
        network(other,"waystones",dim).putLong(id,pos.asLong());
        network(other,"waystone_names",dim).putString(id,"B");
        var graves=new ListTag();
        graves.add(grave(owner.getUUID(),dim,new BlockPos(-2,61,7)));
        var legacy=grave(null,dim,new BlockPos(-2,61,7));
        legacy.putBoolean("Exchanged",true);
        graves.add(legacy);
        var overflow=grave(owner.getUUID(),dim,new BlockPos(0,62,-7));
        overflow.putBoolean("Exchanged",true);
        overflow.putBoolean("Logout",true);
        graves.add(overflow);
        graves.add(grave(owner.getUUID(),foreign,new BlockPos(8,64,9)));
        graves.add(grave(other.getUUID(),dim,new BlockPos(1,65,1)));
        graves.add(grave(owner.getUUID(),dim,null));
        var corrupt=grave(null,dim,new BlockPos(9,65,2));
        corrupt.putString("Owner","invalid");
        graves.add(corrupt);
        owner.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).put(MOD_ID+":remains",graves);
        var before=owner.getPersistentData().copy();
        var expected=List.of(new Mark(pos.getX(),73,pos.getZ(),0,"营地 A",true),
                new Mark(0,62,-7,3,"",false),new Mark(-2,61,7,2,"",false),new Mark(-2,61,7,1,"",false));
        var delivery=new MapMarkers.Delivery();
        delivery.begin(owner,41);
        t.assertTrue(roundTrip(t,delivery.next()).marks().equals(expected) && delivery.next()==null,
                "map mixed dimensions, private records, pending positions or grave states");
        t.assertTrue(collect(other).equals(List.of(new Mark(pos.getX(),73,pos.getZ(),0,"B",false))),
                "aliases, pins or graves crossed players");
        t.assertTrue(before.equals(owner.getPersistentData()) && chunks.getChunkNow(pos.getX()>>4,pos.getZ()>>4)==null,
                "marker query migrated NBT or loaded a remote chunk");
        network(owner,"waystone_names",dim).putString(id,"bad\nname");
        t.assertTrue(collect(owner).getFirst().alias().isEmpty(),"unsafe alias escaped");
        t.succeed();
    }

    @GameTest(template="empty",batch="map_marker_stream")
    public static void boundedMarkersAndView(GameTestHelper t) {
        var p=player(t,"Atlas_D");
        var dim=p.level().dimension().location();
        var sites=network(p,"waystones",dim.toString());
        for (int i=0;i<=MAX_MARKS;i++) {
            long key=BlockPos.asLong(i,64,7);
            sites.putLong(Long.toString(key),key);
        }
        var graves=new ListTag();
        p.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).put(MOD_ID+":remains",graves);
        var old=grave(null,dim.toString(),new BlockPos(-65,57,-64));
        old.putBoolean("Exchanged",true);
        graves.add(old);
        var few=collect(p);
        t.assertTrue(few.size()==MAX_MARKS && few.getLast().kind()==2 && few.get(MAX_MARKS-2).kind()==0,
                "one grave lost among excess stones or unused slots not lent");
        for (int i=0;i<=MAX_MARKS;i++) graves.add(grave(null,dim.toString(),new BlockPos(i,70,8)));
        var delivery=new Delivery();
        delivery.begin(p,29);
        var inbox=new MarkerInbox();
        inbox.begin(dim,29,0);
        for (int i=0;i<MAX_PAGES;i++) {
            var page=roundTrip(t,delivery.next());
            t.assertTrue(page.index()==i && page.last()==(i==MAX_PAGES-1)
                    && inbox.accept(page,i+1),"maximal page rejected "+i);
        }
        var all=inbox.visible();
        t.assertTrue(delivery.next()==null && all.size()==MAX_MARKS && all.get(MAX_MARKS/2-1).kind()==0
                && all.get(MAX_MARKS/2).x()==MAX_MARKS && all.getLast().kind()==1
                && graves.size()==MAX_MARKS+2 && sites.size()==MAX_MARKS+1,"budget or source mutation");
        var first=new Mark(-65,84,-64,1,"",false);
        var second=new Mark(-65,57,-64,2,"",false);
        var stone=new Mark(-65,69,-64,0,"Tower",true);
        var near=new Mark(-64,69,-63,3,"",false);
        var index=new MarkerIndex(List.of(stone,first,first,near,second));
        var group=List.of(new Icon(stone,1,null),new Icon(first,3,second));
        t.assertTrue(index.within(-65,-64,-65,-64).equals(group)
                && index.within(-64,-64,-64,-63).equals(List.of(new Icon(near,1,null)))
                && index.within(-65,-64,-64,-63).size()==3 && index.within(0,0,500,500).isEmpty(),
                "overlap order, different layers, duplicate or negative cell outside viewport");
        t.succeed();
    }

    @GameTest(template="empty",batch="map_marker_stream")
    public static void frozenPagesAndExpiry(GameTestHelper t) {
        var p=player(t,"Atlas_C");
        var dim=p.level().dimension().location();
        var sites=network(p,"waystones",dim.toString());
        for (int i=-64;i<=64;i++) {
            long key=BlockPos.asLong(i,64,9);
            sites.putLong(Long.toString(key),key);
        }
        var expected=collect(p);
        var delivery=new MapMarkers.Delivery();
        delivery.begin(p,21);
        var first=roundTrip(t,delivery.next());
        sites.remove(Long.toString(BlockPos.asLong(0,64,9)));
        var second=roundTrip(t,delivery.next());
        var last=roundTrip(t,delivery.next());
        t.assertTrue(first.marks().size()==64 && second.marks().size()==64 && last.marks().size()==1
                && last.last() && delivery.next()==null && collect(p).size()==128,"page bounds or snapshot changed");
        var inbox=new MarkerInbox();
        inbox.begin(dim,21,0);
        t.assertTrue(!inbox.accept(second,1) && inbox.accept(first,2) && !inbox.accept(first,3)
                && inbox.visible().isEmpty() && inbox.accept(second,4) && inbox.accept(last,5)
                && inbox.visible().equals(expected) && !inbox.accept(last,6),"partial, reordered or duplicate publish");
        t.assertTrue(!inbox.due(104,false) && inbox.due(105,false),"unexpected refresh interval");
        delivery.begin(p,22);
        inbox.begin(dim,22,105);
        t.assertTrue(!inbox.accept(first,106) && inbox.accept(delivery.next(),107)
                && inbox.visible().size()==129 && inbox.accept(delivery.next(),108)
                && inbox.visible().size()==128,"refresh mixed snapshots or retained removed marker");
        inbox.begin(dim,23,110);
        var delayed=new Page(23,dim,0,true,List.of());
        t.assertTrue(!inbox.accept(delayed,210) && inbox.due(210,false),"expired request accepted");
        inbox.tick(308);
        t.assertTrue(inbox.visible().isEmpty(),"stale marks not expired");
        inbox.begin(Level.NETHER.location(),24,310);
        t.assertTrue(!inbox.accept(new Page(24,dim,0,true,first.marks()),311)
                && inbox.visible().isEmpty(),"wrong dimension accepted");
        boolean rejected=false;
        try { new Page(25,dim,0,true,Collections.nCopies(65,first.marks().getFirst())); }
        catch (IllegalArgumentException expectedFailure) { rejected=true; }
        t.assertTrue(rejected,"oversized page accepted");
        t.succeed();
    }
}
