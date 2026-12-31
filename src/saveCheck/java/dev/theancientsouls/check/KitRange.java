package dev.theancientsouls.check;

import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import static dev.theancientsouls.check.SaveCheck.expect;

/** In-game draw, release and reload in a disposable survival world. No OS-level input. */
final class KitRange {
    private static int step, ticks;
    private static boolean cross;
    private static CompletableFuture<Void> job;
    private static java.util.UUID targetId;
    private static float before;
    private static long firedAt;
    private static CompletableFuture<Boolean> shot;

    private static void prepare(ServerPlayer p) {
        var level = p.serverLevel();
        // Keep the entire flight path in the player's already ticking spawn chunk.
        var chunk = p.chunkPosition();
        var base = new BlockPos(chunk.getMinBlockX()+8, 173, chunk.getMinBlockZ()+12);
        if (!cross) {
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
            level.getGameRules().getRule(GameRules.RULE_ANNOUNCE_ADVANCEMENTS).set(false,level.getServer());
            level.setDayTime(4800);
            level.setWeatherParameters(4000,0,false,false);
            for (int x=-8; x<=8; x++) for (int z=-13; z<=4; z++) {
                for (int y=0; y<=5; ++y) if (!level.isEmptyBlock(base.offset(x,y,z)))
                    level.setBlock(base.offset(x,y,z),Blocks.AIR.defaultBlockState(),2);
                level.setBlock(base.offset(x,-1,z), (Math.abs(x)==8 || z==-13 ? Blocks.OAK_LOG : Blocks.OAK_PLANKS).defaultBlockState(),2);
                if (Math.abs(x)==8 || z==-13) level.setBlock(base.offset(x,0,z),Blocks.OAK_FENCE.defaultBlockState(),2);
                if (z==-11 && Math.abs(x)<=3) for (int y=0; y<4; y++)
                    level.setBlock(base.offset(x,y,z), (Math.abs(x)==3 ? Blocks.SPRUCE_LOG : Blocks.HAY_BLOCK).defaultBlockState(),2);
            }
            p.teleportTo(level, base.getX()+.5,173,base.getZ()+.5,180,0);
            IronGolem target = EntityType.IRON_GOLEM.create(level);
            targetId = target.getUUID();
            target.setNoAi(true);
            target.setSilent(true);
            target.setPersistenceRequired();
            target.moveTo(base.getX()+.5,173,base.getZ()-7.5,0,0);
            expect(level.addFreshEntity(target),"target");
            p.getInventory().setItem(7,new ItemStack(Items.ARROW,2));
            p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TORCH));
        }
        var weapon = Equipment.assemble(Fittings.core(cross ? "ember_steel_crossbow" : "frost_iron_bow"),
                new ItemStack(Items.STICK), new ItemStack(Items.STRING));
        p.setItemInHand(InteractionHand.MAIN_HAND,weapon);
        before = target(p).getHealth();
        firedAt = -1;
        p.inventoryMenu.broadcastChanges();
    }

    private static IronGolem target(ServerPlayer p) {
        var current = p.serverLevel().getEntity(targetId);
        expect(current instanceof IronGolem && current.isAlive() && current.chunkPosition().equals(p.chunkPosition()),
            "missing or unloaded range target");
        return (IronGolem)current;
    }

    // A client can advance several ticks while the integrated server is still loading chunks.
    // Measure flight time on the server, from the first observation of actual weapon wear.
    private static boolean shotResolved(ServerPlayer p) {
        if (p.getMainHandItem().getDamageValue() == 0) return false;
        long now = p.serverLevel().getGameTime();
        if (firedAt < 0) firedAt = now;
        if (now - firedAt < 8) return false;
        verify(p);
        return true;
    }

    private static void verify(ServerPlayer p) {
        var target = target(p);
        float after=target.getHealth();
        var weapon=p.getMainHandItem();
        int arrows=p.getInventory().countItem(Items.ARROW);
        String kind = cross ? "crossbow" : "bow";
        boolean effect = cross ? target.isOnFire() : target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN);
        System.out.println("TAS_CHECK_RANGE " + kind + " health=" + before + "->" + after + " effect=" + effect
                + " arrows=" + arrows + " damage=" + weapon.getDamageValue());
        expect(after<before && effect, "impact " + kind);
        expect(arrows==(cross?0:1) && !CrossbowItem.isCharged(weapon) && weapon.getDamageValue()==1 &&
            Equipment.parts(weapon).stream().allMatch(part -> part.getDamageValue()==1), "ammo or wear " + kind);
    }

    private static CompletableFuture<Void> snap(Minecraft mc, String file) {
        var result=new CompletableFuture<Void>();
        Screenshot.grab(mc.gameDirectory,file+".png",mc.getMainRenderTarget(), message->{
            if (message.getContents() instanceof TranslatableContents t && t.getKey().equals("screenshot.success"))
                result.complete(null);
            else result.completeExceptionally(new IllegalStateException(message.getString()));
        });
        return result;
    }

    static boolean tick(Minecraft mc) {
        if (job!=null) {
            if (!job.isDone()) return false;
            job.join();
            job=null;
        }
        var server=mc.getSingleplayerServer();
        var player=mc.player;
        var id=player.getUUID();
        if (++ticks>160) throw new IllegalStateException("range stalled "+step+" cross="+cross+" main="+player.getMainHandItem());
        switch (step) {
            case 0 -> {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.hideGui=false;
                mc.getToasts().clear();
                job=server.submit(()->prepare(server.getPlayerList().getPlayer(id)));
            }
            case 1 -> {
                if (ticks<35 || Math.abs(player.getY()-173)>.1 || !player.getMainHandItem().getDescriptionId()
                        .endsWith(cross ? "ember_steel_crossbow" : "frost_iron_bow")) return false;
                player.setYRot(180);
                player.setXRot(1.0f);
                if (cross) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                mc.options.keyUse.setDown(true);
            }
            case 2 -> {
                if (!player.isUsingItem() || player.getTicksUsingItem() < (cross ? 15 : 24)) return false;
                job=snap(mc,cross?"kit_charge":"kit_draw");
            }
            case 3 -> {
                if (cross && player.getTicksUsingItem()<28) return false;
                mc.options.keyUse.setDown(false);
                mc.options.setCameraType(CameraType.FIRST_PERSON);
            }
            case 4 -> {
                if (cross) {
                    if (ticks<12 || !CrossbowItem.isCharged(player.getMainHandItem())) return false;
                    job=snap(mc,"kit_aim");
                }
            }
            case 5 -> {
                if (cross) mc.gameMode.useItem(player,InteractionHand.MAIN_HAND);
            }
            case 6 -> {
                if (ticks < 4) return false;
                if (shot == null) shot = server.submit(() -> shotResolved(server.getPlayerList().getPlayer(id)));
                if (!shot.isDone()) return false;
                boolean ready = shot.join();
                shot = null;
                if (!ready) return false;
            }
            case 7 -> {
                if (cross) return true;
                cross=true;
                step=-1;
            }
        }
        ticks=0;
        step++;
        return false;
    }
}
