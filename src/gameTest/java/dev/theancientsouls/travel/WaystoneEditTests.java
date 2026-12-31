package dev.theancientsouls.travel;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WaystoneEditTests {
    @GameTest(template="empty",batch="waystone_edits")
    public static void draftLifetime(GameTestHelper t) {
        var draft = new WaystoneDrafts();
        long home = BlockPos.ZERO.asLong(), village = BlockPos.ZERO.east().asLong();
        draft.input(home,"河谷");
        draft.input(village,"North");
        draft.input(home,"bad\ninput");
        draft.input(home,"12345678901234567");
        t.assertTrue(draft.display(home,"").equals("河谷") && draft.display(village,"Town").equals("North")
                && draft.display(home,"").equals("河谷"),"reorder, invalid input or quote refresh replaced text");
        draft.input(home,"河谷营地");
        t.assertTrue(draft.display(home,"河谷").equals("河谷营地"),"late reply erased later typing");
        t.assertTrue(draft.display(home,"河谷营地").equals("河谷营地") && draft.display(home,"New").equals("New"),
                "confirmed draft shadowed a later rename");
        draft.input(home,"");
        t.assertTrue(draft.display(home,"New").isEmpty() && draft.display(home,"").isEmpty()
                && draft.display(home,"Restored").equals("Restored"),"draft reset was lost");
        draft.clear();
        t.assertTrue(draft.display(village,"Town").equals("Town"),"closed window retained edits");
        t.succeed();
    }

    private static ServerPlayer join(GameTestHelper t, GameProfile profile) {
        var server=t.getLevel().getServer();
        var cookie=CommonListenerCookie.createInitial(profile,false);
        var p=new ServerPlayer(server,t.getLevel(),profile,cookie.clientInformation());
        var connection=new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection,p,cookie);
        p.setGameMode(GameType.SURVIVAL);
        p.setNoGravity(true);
        return p;
    }

    private static void leave(ServerPlayer p) {
        p.closeContainer();
        if (!p.hasDisconnected()) p.disconnect();
        p.serverLevel().getServer().getPlayerList().remove(p);
    }

    private static WaystoneMenu open(ServerPlayer player, BlockPos stone) {
        player.setPos(stone.south(2).getBottomCenter());
        Travel.interact(new PlayerInteractEvent.RightClickBlock(player,InteractionHand.MAIN_HAND,stone,
                new BlockHitResult(stone.getCenter().relative(Direction.SOUTH,.5),Direction.SOUTH,stone,false)));
        return (WaystoneMenu)player.containerMenu;
    }

    private static int revision(WaystoneMenu menu) {
        return menu.getSlot(20).getItem().get(DataComponents.CUSTOM_DATA).copyTag().getInt("revision");
    }

    private static Travel.Edit edit(WaystoneMenu menu,int slot,String name) {
        return new Travel.Edit(menu.containerId,revision(menu),slot,name==null,name==null?"":name);
    }

    @GameTest(template="empty",batch="waystone_edits")
    public static void privateLabelPinAndBase(GameTestHelper t) {
        var level=t.getLevel();
        var pos=t.absolutePos(new BlockPos(2,1,2));
        var near=pos.east(2);
        var far=pos.east(4);
        var profile=new GameProfile(UUID.randomUUID(),"HomeOwner");
        var p=join(t,profile);
        var other=join(t,new GameProfile(UUID.randomUUID(),"Visitor"));
        try {
            level.setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(near,Travel.WAYSTONE.get().defaultBlockState());
            level.setBlockAndUpdate(far,Travel.WAYSTONE.get().defaultBlockState());
            p.setPos(pos.south(2).getBottomCenter());
            p.setItemInHand(InteractionHand.MAIN_HAND,Travel.BASE_WAYSTONE.toStack());
            var hit=new BlockHitResult(pos.below().getCenter().relative(Direction.UP,.5),Direction.UP,pos.below(),false);
            var stack=p.getMainHandItem();
            t.assertTrue(stack.useOn(new UseOnContext(p,InteractionHand.MAIN_HAND,hit)).consumesAction()
                    && p.getMainHandItem().isEmpty() && level.getBlockState(pos).is(Travel.WAYSTONE.get())
                    && !Travel.active(p,pos),"base placement or free activation");
            open(p,near);
            open(p,far);
            var menu=open(p,pos);
            var before=edit(menu,20,"Home");
            t.assertTrue(!before.handle(other) && before.handle(p) && !before.handle(p)
                    && Travel.name(p,pos).getString().equals("Home") && !edit(menu,1,"unknown").handle(p),
                    "origin alias, replay or hidden target");
            t.assertTrue(menu.clickMenuButton(p,revision(menu)<<5|1),"select distant site");
            var bad=edit(menu,1,"§kBad");
            t.assertTrue(!bad.handle(p) && !edit(menu,1,"a\nline").handle(p)
                    && !edit(menu,1,"12345678901234567").handle(p) && !edit(menu,1,"\u202ELTR").handle(p),
                    "control character or excessive label accepted");
            int staleFare=revision(menu)<<5|22;
            t.assertTrue(edit(menu,1,"海岸").handle(p) && !menu.clickMenuButton(p,staleFare)
                    && Travel.alias(p,far).equals("海岸"),"alias or stale confirmation");
            menu.clickMenuButton(p,revision(menu)<<5|1);
            var pin=edit(menu,1,null);
            t.assertTrue(pin.handle(p) && !pin.handle(p) && Travel.pinned(p,far)
                    && menu.getSlot(0).getItem().get(DataComponents.CUSTOM_DATA).copyTag()
                    .getLong("position")==far.asLong(),"pin did not reorder exactly once");
            open(other,far);
            open(other,pos);
            t.assertTrue(!Travel.pinned(other,far) && Travel.alias(other,far).isEmpty()
                    && Travel.alias(other,pos).isEmpty(),"private labels leaked to visitor");
            var dimension=level.dimension().location().toString();
            var sites=PlayerState.permanent(p).getCompound("waystones").getCompound(dimension);
            String id=Long.toString(far.asLong());
            t.assertTrue(sites.getLong(id)==far.asLong(),"legacy activations overwritten");
            menu.clickMenuButton(p,revision(menu)<<5);
            var expired=edit(menu,0,"bad");
            sites.remove(id);
            t.assertTrue(!expired.handle(p),"edited inactive destination");
            sites.putLong(id,far.asLong());
            p.disconnect();
            t.assertTrue(!expired.handle(p),"edited after disconnect");
        } finally {
            leave(other);
            leave(p);
        }
        var again=join(t,profile);
        try {
            var menu=open(again,pos);
            t.assertTrue(Travel.alias(again,pos).equals("Home") && Travel.alias(again,far).equals("海岸")
                    && Travel.pinned(again,far),"relog lost metadata");
            menu.clickMenuButton(again,revision(menu)<<5);
            t.assertTrue(edit(menu,0,"").handle(again) && Travel.alias(again,far).isEmpty()
                    && Travel.pinned(again,far),"reset also removed pin");
            menu.clickMenuButton(again,revision(menu)<<5);
            t.assertTrue(edit(menu,0,null).handle(again) && !Travel.pinned(again,far)
                    && menu.getSlot(0).getItem().get(DataComponents.CUSTOM_DATA).copyTag()
                    .getLong("position")==near.asLong(),"unpin did not restore distance order");
            level.destroyBlock(pos,true);
            t.assertTrue(!edit(menu,20,"gone").handle(again),"destroyed origin still editable");
        } finally {
            leave(again);
            level.removeBlock(near,false);
            level.removeBlock(far,false);
            level.removeBlock(pos.below(),false);
        }
        t.succeed();
    }
}
