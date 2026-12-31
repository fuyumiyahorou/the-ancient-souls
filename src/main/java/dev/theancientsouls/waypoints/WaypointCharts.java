package dev.theancientsouls.waypoints;

import dev.theancientsouls.exploration.SiteMaps;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.waypoints.Waypoints.*;

@EventBusSubscriber(modid=MOD_ID)
public final class WaypointCharts {
    private static final String ALERTED=MOD_ID+":waypoint_alerted";
    private static final int CHUNK_RADIUS=12;

    private WaypointCharts() {}

    record Target(Kind kind,BlockPos pos) {}

    static Target unopened(BlockEntity entity) {
        if (!(entity instanceof BarrelBlockEntity barrel) || barrel.isRemoved() || barrel.getLootTable()==null)
            return null;
        var data=barrel.getPersistentData();
        var kind=Kind.from(data.getString(MARK));
        var pos=barrel.getBlockPos();
        return kind!=null && kind.loot.equals(barrel.getLootTable()) && data.getLong(ANCHOR)==pos.asLong()
                ? new Target(kind,pos) : null;
    }

    // Replaying the cheap candidate predicate bounds this search to at most 9x9 loaded chunk lookups.
    static Target nearest(ServerLevel level,BlockPos origin) {
        var c=new ChunkPos(origin);
        Target best=null;
        double distance=Double.POSITIVE_INFINITY;
        for (int x=c.x-CHUNK_RADIUS;x<=c.x+CHUNK_RADIUS;x++) for (int z=c.z-CHUNK_RADIUS;z<=c.z+CHUNK_RADIUS;z++) {
            if (!candidate(level.getSeed(),level.dimension(),x,z)) continue;
            var chunk=level.getChunkSource().getChunkNow(x,z);
            if (chunk==null) continue;
            for (var be:chunk.getBlockEntities().values()) {
                var target=unopened(be);
                if (target==null || !level.getWorldBorder().isWithinBounds(target.pos)) continue;
                double d=origin.distSqr(target.pos);
                if (d<distance) {
                    best=target;
                    distance=d;
                }
            }
        }
        return best;
    }

    static ItemStack draw(ServerLevel level,Target site) {
        var pos=site.pos;
        // A centred grid keeps the X icon inside the map even on negative vanilla map seams.
        var fresh=MapItemSavedData.createFresh(pos.getX(),pos.getZ(),(byte)2,true,true,level.dimension());
        var tag=fresh.save(new CompoundTag(),level.registryAccess());
        tag.putInt("xCenter",pos.getX()&~3);
        tag.putInt("zCenter",pos.getZ()&~3);
        var map=MapItemSavedData.load(tag,level.registryAccess());
        SiteMaps.terrain(level,map);
        var id=level.getFreeMapId();
        level.setMapData(id,map);
        var chart=new ItemStack(Items.FILLED_MAP);
        chart.set(DataComponents.MAP_ID,id);
        MapItemSavedData.addTargetDecoration(chart,pos,MARK,MapDecorationTypes.RED_X);
        chart.set(DataComponents.ITEM_NAME,text("chart",text(site.kind.id)));
        chart.set(DataComponents.LORE,new ItemLore(List.of(text("coords",pos.getX(),pos.getY(),pos.getZ())
                .copy().withStyle(ChatFormatting.AQUA))));
        return chart;
    }

    @SubscribeEvent
    public static void hint(ItemTooltipEvent event) {
        if (event.getItemStack().is(Items.MAP)) event.getToolTip().add(text("hint",Component.keybind("key.sneak"),
                Component.keybind("key.use")).copy().withStyle(ChatFormatting.GRAY));
    }

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void survey(PlayerInteractEvent.RightClickItem event) {
        var p=event.getEntity();
        var blank=event.getItemStack();
        if (!blank.is(Items.MAP) || event.getHand()!=InteractionHand.MAIN_HAND || !p.isShiftKeyDown()
                || !p.getOffhandItem().is(Items.COMPASS) || p.isSpectator() || !p.isAlive() || p instanceof FakePlayer)
            return;
        event.setCancellationResult(InteractionResult.sidedSuccess(p.level().isClientSide));
        event.setCanceled(true);
        if (!(p instanceof ServerPlayer player) || p.getCooldowns().isOnCooldown(Items.MAP)) return;
        p.getCooldowns().addCooldown(Items.MAP,100);
        var target=nearest(player.serverLevel(),player.blockPosition());
        if (target==null) {
            player.displayClientMessage(text("missing"),true);
            return;
        }
        if ((blank.getCount()>1 || player.isCreative()) && player.getInventory().getFreeSlot()<0) {
            player.displayClientMessage(Component.translatable("assembly."+MOD_ID+".need_space"),true);
            return;
        }
        var chart=draw(player.serverLevel(),target);
        blank.consume(1,player);
        if (blank.isEmpty()) player.setItemInHand(InteractionHand.MAIN_HAND,chart);
        else player.getInventory().placeItemBackInInventory(chart);
    }

    // An unopened marked barrel can spring its ambush just once. Breaking or bypassing it remains possible.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void guard(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || player.isSpectator() || player.isCreative() || !player.isAlive()) return;
        if (player.isSecondaryUseActive() && (!player.getMainHandItem().isEmpty()
                || !player.getOffhandItem().isEmpty())) return;
        var level=player.serverLevel();
        var pos=event.getPos();
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if (chunk==null) return;
        var be=chunk.getBlockEntities().get(pos);
        var target=unopened(be);
        if (target==null || target.kind.guard==null) return;
        if (level.getDifficulty()==Difficulty.PEACEFUL || !level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || !player.canInteractWithBlock(pos,0) || !level.mayInteract(player,pos)) return;
        if (spawnGuard(level,chunk,be,target,player)==null) return;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
        player.displayClientMessage(text("ambush"),true);
    }

    static Mob spawnGuard(ServerLevel level,LevelChunk chunk,BlockEntity be,Target target,Player player) {
        if (be.getPersistentData().getBoolean(ALERTED)) return null;
        boolean compact=be.getPersistentData().getBoolean(COMPACT);
        var plan=compact ? Layouts.compact(target.kind) : Layouts.plan(target.kind);
        if (plan==null) return null;
        var base=target.pos.subtract(plan.cache);
        int[] floors=compact ? new int[]{1-target.kind.depth} : switch (target.kind) {
            case REDOUBT -> new int[]{5,1};
            case SPIRE -> new int[]{9,8,7};
            default -> new int[]{1-target.kind.depth};
        };
        for (int y:floors) for (int dz:new int[]{2,1,-1,-2,0}) for (int dx:new int[]{2,-2,1,-1,0}) {
            var feet=base.offset(dx,y,dz);
            if (!chunk.getPos().equals(new ChunkPos(feet)) || !level.getWorldBorder().isWithinBounds(feet)
                    || !chunk.getBlockState(feet).isAir() || !chunk.getBlockState(feet.above()).isAir()
                    || !chunk.getBlockState(feet.below()).isFaceSturdy(chunk,feet.below(),Direction.UP)
                    || feet.distToCenterSqr(player.position())<(compact?1:4)) continue;
            var mob=target.kind.guard.create(level,null,feet,MobSpawnType.EVENT,false,false);
            if (mob==null || mob.getBoundingBox().intersects(player.getBoundingBox())
                    || !level.noCollision(mob) || !level.tryAddFreshEntityWithPassengers(mob)) continue;
            mob.setTarget(player);
            be.getPersistentData().putBoolean(ALERTED,true);
            be.setChanged();
            return mob;
        }
        return null;
    }
}
