package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.exploration.SiteMaps;
import dev.theancientsouls.travel.Travel;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.MapDecorations;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import static dev.theancientsouls.check.SaveCheck.expect;

/** A real merchant exchange in a disposable site survey. The fixture supplies only a villager and currency. */
final class SiteTradeCheck {
    private record Sale(UUID seller, int entity, int index, BlockPos site, MapId map, int xp, CompoundTag network) {}
    private static Sale sale;
    private static BlockPos barrel, stone;
    private static int phase, ticks;
    private static CompletableFuture<?> pending;
    private static byte markerX, markerZ;

    static void start(BlockPos cache, BlockPos waystone) {
        barrel=cache.immutable();
        stone=waystone.immutable();
        sale=null;
        phase=ticks=0;
        pending=null;
    }

    static BlockPos purchased() { return sale.site(); }

    private static boolean walkable(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos) || !level.isInWorldBounds(pos.above())) return false;
        var floor=level.getBlockState(pos.below());
        return floor.isFaceSturdy(level,pos.below(),Direction.UP) && floor.getFluidState().isEmpty()
            && !floor.is(BlockTags.LEAVES) && !floor.is(Blocks.MAGMA_BLOCK) && !floor.is(Blocks.CACTUS)
            && !floor.is(Blocks.CAMPFIRE) && !floor.is(Blocks.SOUL_CAMPFIRE)
            && clear(level,pos) && clear(level,pos.above());
    }

    private static boolean clear(ServerLevel level, BlockPos pos) {
        var state=level.getBlockState(pos);
        return state.isAir() || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS)
            || state.is(Blocks.FERN) || state.is(Blocks.SNOW) && state.getCollisionShape(level,pos).isEmpty();
    }

    // Keep the target inside view distance, but far enough for a legitimate new offer.
    private static BlockPos tradingSpot(ServerLevel level) {
        for (int radius : new int[]{60, 54, 68, 76}) {
            for (int i=0;i<96;i++) {
                double a=i*Math.PI/48;
                var column=barrel.offset((int)Math.round(Math.cos(a)*radius),0,(int)Math.round(Math.sin(a)*radius));
                if (!level.isLoaded(column)) continue;
                var feet=level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,column);
                if (walkable(level,feet) && walkable(level,feet.south()) && walkable(level,feet.south(2))) return feet;
            }
        }
        throw new IllegalStateException("No clear strip for cartographer near "+barrel);
    }

    private static void prepare(ServerPlayer player) {
        var level=player.serverLevel();
        expect(player.getInventory().isEmpty() && !player.isCreative() && !player.isSpectator(), "trade fixture needs empty survival inventory");
        expect(level.getBlockState(stone).is(Travel.WAYSTONE.get()),"missing site waystone");
        var network=PlayerState.permanent(player).getCompound("waystones").copy();
        expect(!network.getCompound(level.dimension().location().toString()).contains(Long.toString(stone.asLong())),"site already active");
        var pos=tradingSpot(level);
        for (int roll=1;roll<=16;roll++) {
            var trader=EntityType.VILLAGER.create(level);
            trader.setNoAi(true);
            trader.setSilent(true);
            trader.setInvulnerable(true);
            trader.moveTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5,0,0);
            trader.setVillagerData(trader.getVillagerData().setProfession(VillagerProfession.CARTOGRAPHER).setLevel(2));
            trader.setVillagerXp(10);
            // Roll genuine apprentice offers. Do not call the map factory or insert a recipe.
            var offers=trader.getOffers();
            for (int i=0;i<offers.size();i++) {
                var offer=offers.get(i);
                var result=offer.getResult();
                var target=SiteMaps.target(result);
                if (target==null) continue;
                expect(offer.getUses()==0 && offer.getCostA().is(Items.EMERALD) && offer.getCostA().getCount()==10
                    && offer.getCostB().is(Items.COMPASS) && offer.getCostB().getCount()==1, "unexpected site price");
                expect(result.is(Items.FILLED_MAP) && result.has(DataComponents.MAP_ID),"site map missing id");
                var actual=level.getBlockEntity(target);
                expect(actual!=null && level.getBlockState(target).is(Blocks.BARREL)
                    && (actual.getPersistentData().getBoolean("the_ancient_souls:wayfarer_cache")
                    || "snow_tomb".equals(actual.getPersistentData().getString("the_ancient_souls:shrine"))),"invalid map destination "+target);
                expect(level.addFreshEntity(trader),"cartographer not added");
                player.teleportTo(level,pos.getX()+.5,pos.getY(),pos.getZ()+2.5,180,0);
                player.getInventory().setItem(9,new ItemStack(Items.EMERALD,10));
                player.getInventory().setItem(10,new ItemStack(Items.COMPASS));
                player.inventoryMenu.broadcastChanges();
                sale=new Sale(trader.getUUID(),trader.getId(),i,target,result.get(DataComponents.MAP_ID),
                    trader.getVillagerXp()+offer.getXp(),network);
                System.out.println("TAS_CHECK_SITE_OFFER level=2 roll="+roll+" index="+i+" merchant="+pos+" cache="+target+" id="+sale.map());
                return;
            }
        }
        throw new IllegalStateException("No natural site trade near "+pos);
    }

    private static boolean sameMap(ItemStack item) {
        return item.is(Items.FILLED_MAP) && sale.map().equals(item.get(DataComponents.MAP_ID));
    }

    private static void paid(ServerPlayer player) {
        var menu=(MerchantMenu)player.containerMenu;
        var villager=(Villager)player.serverLevel().getEntity(sale.seller());
        expect(villager!=null && villager.getTradingPlayer()==player && villager.getVillagerXp()==sale.xp()
            && villager.getOffers().get(sale.index()).getUses()==1, "villager did not complete exactly one sale");
        var inv=player.getInventory();
        expect(inv.countItem(Items.EMERALD)==0 && inv.countItem(Items.COMPASS)==0 && inv.countItem(Items.FILLED_MAP)==1
            && menu.getCarried().isEmpty() && !menu.getSlot(0).hasItem() && !menu.getSlot(1).hasItem()
            && !menu.getSlot(2).hasItem(), "sale did not settle");
        System.out.println("TAS_CHECK_SITE_PAID emeralds=10 compass=1 maps=1 uses=1 traderXp="+villager.getVillagerXp());
    }

    private static boolean marker(MapItemSavedData data) {
        if (data!=null) for (var d:data.getDecorations())
            if (d.type().is(MapDecorationTypes.RED_X) && d.x()==markerX && d.y()==markerZ) return true;
        return false;
    }

    private static void verifyMap(ServerPlayer player) {
        var item=player.getMainHandItem();
        expect(sameMap(item) && sale.site().equals(SiteMaps.target(item)), "different survey in hand");
        var entry=item.getOrDefault(DataComponents.MAP_DECORATIONS,MapDecorations.EMPTY).decorations().get(SiteMaps.MARKER);
        expect(entry!=null && entry.type().is(MapDecorationTypes.RED_X) && entry.x()==sale.site().getX()
            && entry.z()==sale.site().getZ(),"wrong map component");
        var data=MapItem.getSavedData(item,player.level());
        expect(data!=null && data.dimension==player.level().dimension(),"missing map data");
        // Use the vanilla half-pixel projection, including its asymmetric rounding for negative offsets.
        double x=(entry.x()-data.centerX)/(1<<data.scale), z=(entry.z()-data.centerZ)/(1<<data.scale);
        expect(Math.abs(x)<=63 && Math.abs(z)<=63,"marker outside map");
        markerX=(byte)(x*2+.5);
        markerZ=(byte)(z*2+.5);
        expect(marker(data),"server red cross not drawn");
        expect(sale.network().equals(PlayerState.permanent(player).getCompound("waystones")),"purchase activated waystone");
        var trader=player.serverLevel().getEntity(sale.seller());
        if (trader!=null) trader.discard();
        System.out.println("TAS_CHECK_SITE_MARKER cache="+sale.site()+" center="+data.centerX+","+data.centerZ
            +" scale="+data.scale+" icon="+markerX+","+markerZ+" waystones=unchanged");
    }

    private static CompletableFuture<Void> capture(Minecraft mc,String file) {
        var result=new CompletableFuture<Void>();
        Screenshot.grab(mc.gameDirectory,file+".png",mc.getMainRenderTarget(),message->{
            if (message.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
        return result;
    }

    static boolean tick(Minecraft mc) {
        if (pending!=null) {
            if (!pending.isDone()) return false;
            pending.join();
            pending=null;
        }
        expect(++ticks<320,"site trade timed out phase="+phase+" screen="+mc.screen);
        mc.getToasts().clear();
        var server=mc.getSingleplayerServer();
        var p=mc.player;
        var id=p.getUUID();
        switch (phase) {
            case 0 -> {
                mc.options.hideGui=false;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                pending=server.submit(()->prepare(server.getPlayerList().getPlayer(id)));
            }
            case 1 -> {
                var seller=mc.level.getEntity(sale.entity());
                if (ticks<10 || seller==null || !p.hasLineOfSight(seller) || p.distanceTo(seller)>3
                    || p.getInventory().countItem(Items.EMERALD)!=10 || p.getInventory().countItem(Items.COMPASS)!=1) return false;
                expect(mc.gameMode.interact(p,seller,InteractionHand.MAIN_HAND).consumesAction(),"villager interaction rejected");
            }
            case 2 -> {
                if (ticks<5 || !(mc.screen instanceof MerchantScreen screen)
                    || screen.getMenu().getOffers().size()<=sale.index()) return false;
                var menu=screen.getMenu();
                expect(menu.getTraderLevel()==2 && sameMap(menu.getOffers().get(sale.index()).getResult()),"wrong merchant screen");
                int x=screen.getGuiLeft()+34, y=screen.getGuiTop()+27+20*sale.index();
                expect(screen.mouseClicked(x,y,0),"cannot select map offer");
                screen.mouseReleased(x,y,0);
            }
            case 3 -> {
                if (ticks<8 || !(p.containerMenu instanceof MerchantMenu menu) || !sameMap(menu.getSlot(2).getItem())) return false;
                expect(menu.getSlot(0).getItem().getCount()==10 && menu.getSlot(1).getItem().is(Items.COMPASS),"payment slots");
                pending=capture(mc,"site_shop");
            }
            case 4 -> mc.gameMode.handleInventoryMouseClick(p.containerMenu.containerId,2,0,ClickType.QUICK_MOVE,p);
            case 5 -> {
                if (ticks<8 || p.getInventory().countItem(Items.FILLED_MAP)!=1) return false;
                pending=server.submit(()->paid(server.getPlayerList().getPlayer(id)));
            }
            case 6 -> mc.screen.onClose();
            case 7 -> {
                if (mc.screen!=null || p.containerMenu!=p.inventoryMenu) return false;
                int slot=0;
                while (slot<9 && !sameMap(p.getInventory().getItem(slot))) ++slot;
                expect(slot<9 && p.getOffhandItem().isEmpty(),"map not in hotbar");
                p.getInventory().selected=slot;
                p.setXRot(68);
            }
            case 8 -> {
                if (ticks<15 || !sameMap(p.getMainHandItem())) return false;
                pending=server.submit(()->verifyMap(server.getPlayerList().getPlayer(id)));
            }
            case 9 -> {
                if (ticks<38 || !marker(MapItem.getSavedData(p.getMainHandItem(),mc.level))) return false;
                pending=capture(mc,"site_map");
            }
            case 10 -> {
                p.setXRot(0);
                System.out.println("TAS_CHECK_SITE_TRADE_OK id="+sale.map()+" clientMarker=true target="+sale.site());
                return true;
            }
        }
        ticks=0;
        phase++;
        return false;
    }
}
