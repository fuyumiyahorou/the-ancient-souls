package dev.theancientsouls.check;

import dev.theancientsouls.adventure.cache.CachePlacement;
import dev.theancientsouls.waypoints.Waypoints;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.check.SaveCheck.expect;

/** A temporary marker over an already loaded candidate. Reuses the first launch of the ore fixture. */
final class Waypoint55Check {
    private static final String MARK="the_ancient_souls:waypoint";
    private static final int FLAGS=Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE;
    private static final List<ItemStack> original=new ArrayList<>();
    private static int phase,ticks;
    private static CompletableFuture<Void> pending;
    private static BlockPos at;
    private static Vec3 home;
    private static int selected;

    static boolean tick(Minecraft mc) {
        if (phase==7) return true;
        var inv=mc.player.getInventory();
        if (++ticks>=600) throw new IllegalStateException("chart timeout phase="+phase+" main="+mc.player.getMainHandItem()
                +" off="+mc.player.getOffhandItem()+" blank="+inv.countItem(Items.MAP)+" filled="+inv.countItem(Items.FILLED_MAP));
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
            phase++;
        }
        var server=mc.getSingleplayerServer();
        var id=mc.player.getUUID();
        var player=mc.player;
        switch (phase) {
            case 0 -> pending=server.submit(()->prepare(server.getPlayerList().getPlayer(id)));
            case 1,4 -> {
                if (!player.getMainHandItem().is(Items.MAP) || player.getMainHandItem().getCount()!=(phase==1?2:1)
                        || !player.getOffhandItem().is(Items.COMPASS) || player.getCooldowns().isOnCooldown(Items.MAP)
                        || player.position().distanceToSqr(at.getX()+.5,at.getY()+1,at.getZ()+.5)>4) return false;
                boolean prior=player.input.shiftKeyDown;
                try {
                    player.input.shiftKeyDown=true;
                    player.connection.send(new ServerboundPlayerCommandPacket(player,Action.PRESS_SHIFT_KEY));
                    expect(mc.gameMode.useItem(player,InteractionHand.MAIN_HAND).consumesAction(),"chart client use");
                } finally {
                    player.input.shiftKeyDown=prior;
                    if (!prior) player.connection.send(new ServerboundPlayerCommandPacket(player,Action.RELEASE_SHIFT_KEY));
                }
                phase++;
            }
            case 2,5 -> {
                boolean single=phase==5;
                // The inserted chart and the consumed hand stack can arrive in separate packets.
                if (inv.countItem(Items.FILLED_MAP)!=(single?2:1) || inv.countItem(Items.MAP)!=(single?0:1)
                        || !player.getMainHandItem().is(single?Items.FILLED_MAP:Items.MAP)
                        || !player.getOffhandItem().is(Items.COMPASS)) return false;
                expect(inv.getItem(12).is(Items.FILLED_MAP) && inv.countItem(Items.PAPER)==34
                        && player.getMainHandItem().getCount()==1 && inv.countItem(Items.COMPASS)==1,"client chart accounting");
                var chart=single?player.getMainHandItem():inv.getItem(12);
                var mapId=chart.get(DataComponents.MAP_ID);
                expect(mapId!=null && (!single || !mapId.equals(inv.getItem(12).get(DataComponents.MAP_ID))),"client chart id");
                var entry=chart.getOrDefault(DataComponents.MAP_DECORATIONS,MapDecorations.EMPTY).decorations().get(MARK);
                expect(entry!=null && entry.type().is(MapDecorationTypes.RED_X) && entry.x()==at.getX()
                        && entry.z()==at.getZ() && chart.get(DataComponents.LORE).lines().getFirst().getString()
                        .contains(Integer.toString(at.getY())),"wrong client chart target");
                var map=MapItem.getSavedData(chart,mc.level);
                if (map==null) return false;
                for (var marker:map.getDecorations()) {
                    if (!marker.type().is(MapDecorationTypes.RED_X)) continue;
                    expect(marker.x()==(byte)((at.getX()&3)*.5+.5)
                            && marker.y()==(byte)((at.getZ()&3)*.5+.5),"wrong client red cross");
                    pending=server.submit(()->{
                        var p=server.getPlayerList().getPlayer(id);
                        if (single) finish(p);
                        else beforeSingle(p);
                    });
                    phase++;
                    break;
                }
            }
            case 7 -> { return true; }
            default -> throw new IllegalStateException("unexpected chart phase "+phase);
        }
        return false;
    }

    private static BlockPos position(ServerLevel level,ServerPlayer player) {
        try {
            var eligible=Waypoints.class.getDeclaredMethod("candidate",long.class,ResourceKey.class,int.class,int.class);
            eligible.setAccessible(true);
            for (int radius=0;radius<=4;radius++) for (int x=-radius;x<=radius;x++) for (int z=-radius;z<=radius;z++) {
                var chunk=level.getChunkSource().getChunkNow(player.chunkPosition().x+x,player.chunkPosition().z+z);
                if (chunk==null || !(boolean)eligible.invoke(null,level.getSeed(),level.dimension(),
                        chunk.getPos().x,chunk.getPos().z)) continue;
                var pos=chunk.getPos().getBlockAt(9,284,10);
                if (chunk.getBlockEntities().values().stream().anyMatch(be->be instanceof BarrelBlockEntity
                        && be.getPersistentData().contains(MARK))) continue;
                if (chunk.getBlockState(pos).isAir() && chunk.getBlockState(pos.above()).isAir()
                        && chunk.getBlockState(pos.above(2)).isAir()) return pos;
            }
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        throw new IllegalStateException("no spare loaded chart candidate");
    }

    private static void prepare(ServerPlayer p) {
        var level=p.serverLevel();
        expect(Boolean.getBoolean("tas.ore55") && SaveCheck.WORLD_LABEL.equals(level.getServer().getWorldData().getLevelName())
                && !p.isCreative() && !p.isSpectator() && p.isAlive(),"isolated chart fixture");
        home=p.position();
        at=position(level,p);
        var inv=p.getInventory();
        selected=inv.selected;
        for (var stack:inv.items) original.add(stack.copy());
        original.add(p.getOffhandItem().copy());
        for (int i=0;i<inv.items.size();i++) inv.setItem(i,new ItemStack(Items.PAPER));
        p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(Items.COMPASS));
        var cache=CachePlacement.create(level,at,Direction.SOUTH);
        expect(cache!=null,"chart barrel");
        cache.getPersistentData().putString(MARK,"pavilion");
        cache.getPersistentData().putLong(MARK+"_anchor",at.asLong());
        cache.setLootTable(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.fromNamespaceAndPath(
                "the_ancient_souls","chests/waypoints/pavilion")),77113);
        cache.setChanged();
        p.teleportTo(level,at.getX()+.5,at.getY()+1,at.getZ()+.5,0,0);
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.MAP,2));
        use(p);
        expect(inv.countItem(Items.MAP)==2 && inv.countItem(Items.FILLED_MAP)==0
                && inv.countItem(Items.PAPER)==35,"full inventory consumed stacked maps");
        inv.setItem(12,ItemStack.EMPTY);
        p.inventoryMenu.sendAllDataToRemote();
    }

    private static void use(ServerPlayer p) {
        p.getCooldowns().removeCooldown(Items.MAP);
        p.setShiftKeyDown(true);
        try {
            p.gameMode.useItem(p,p.level(),p.getMainHandItem(),InteractionHand.MAIN_HAND);
            expect(p.getCooldowns().isOnCooldown(Items.MAP),"vanilla map path used");
        } finally {
            p.setShiftKeyDown(false);
            p.getCooldowns().removeCooldown(Items.MAP);
        }
    }

    private static void beforeSingle(ServerPlayer p) {
        var level=p.serverLevel();
        var inv=p.getInventory();
        expect(inv.countItem(Items.MAP)==1 && inv.countItem(Items.FILLED_MAP)==1
                && inv.countItem(Items.PAPER)==34 && inv.getFreeSlot()<0,"server chart accounting");
        var cache=(BarrelBlockEntity)level.getBlockEntity(at);
        expect(cache!=null && cache.getLootTable()!=null,"survey unpacked loot");
        p.getCooldowns().removeCooldown(Items.MAP);
    }

    private static void finish(ServerPlayer p) {
        var level=p.serverLevel();
        var inv=p.getInventory();
        var cache=(BarrelBlockEntity)level.getBlockEntity(at);
        expect(cache!=null && cache.getLootTable()!=null,"single chart unpacked loot");
        expect(p.getMainHandItem().is(Items.FILLED_MAP) && inv.countItem(Items.FILLED_MAP)==2
                        && inv.countItem(Items.MAP)==0 && inv.countItem(Items.PAPER)==34 && inv.countItem(Items.COMPASS)==1,
                "single blank should use hand slot in a full bag");
        cache.unpackLootTable(p);
        expect(cache.getLootTable()==null && !cache.isEmpty(),"open fixture cache");
        // Isolate just this previously charted column during the two synchronous negative reads.
        var border=level.getWorldBorder();
        double x=border.getCenterX(),z=border.getCenterZ(),size=border.getSize();
        try {
            border.setCenter(at.getX()+.5,at.getZ()+.5);
            border.setSize(6);
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.MAP));
            use(p);
            expect(p.getMainHandItem().is(Items.MAP),"opened cache charted");
            cache.clearContent();
            level.setBlock(at,Blocks.AIR.defaultBlockState(),FLAGS);
            use(p);
            expect(p.getMainHandItem().is(Items.MAP) && inv.countItem(Items.FILLED_MAP)==1
                    && p.getOffhandItem().is(Items.COMPASS),"missing target consumed map");
        } finally {
            border.setSize(size);
            border.setCenter(x,z);
            for (int i=0;i<inv.items.size();i++) inv.setItem(i,original.get(i));
            inv.selected=selected;
            p.setItemInHand(InteractionHand.OFF_HAND,original.getLast());
            p.teleportTo(level,home.x,home.y,home.z,0,0);
            p.inventoryMenu.sendAllDataToRemote();
        }
        System.out.println("TAS_WAYPOINT55_OK target="+at+" stacked=1 full=preserved single=hand opened=ignored empty=preserved client=red_x");
    }
}
