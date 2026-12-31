package dev.theancientsouls.abyss.gate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.joml.Vector3f;

import static dev.theancientsouls.abyss.gate.AbyssGates.text;

/** A non-destructive overlay on the real ancient-city sill, including cities made before the update. */
final class GateFrame {
    private static final String SEEN="the_ancient_souls:near_abyss_door";
    private static final DustParticleOptions[] GEMS={
            new DustParticleOptions(new Vector3f(.38f,.98f,.55f),1.4f),
            new DustParticleOptions(new Vector3f(1,.38f,.08f),1.4f),
            new DustParticleOptions(new Vector3f(.77f,.38f,1),1.4f)};
    private GateFrame() {}

    private static boolean sill(ServerLevel level,BlockPos pos) {
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null && chunk.getBlockState(pos).is(Blocks.REINFORCED_DEEPSLATE);
    }

    private static GateData.City discover(GateData data,ServerPlayer player,BlockPos pos) {
        var level=player.serverLevel();
        if (AbyssGates.doors==null || !sill(level,pos)) return null;
        var door=AbyssGates.doors.find(level,pos);
        if (door==null || !door.valid() || !sill(level,door.anchor()) || door.anchor().getY()!=pos.getY()
                || door.anchor().distSqr(pos)>121) return null;
        var city=data.remember(door);
        if (city!=null) player.getPersistentData().putLong(SEEN,city.key());
        return city;
    }

    static void invite(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand()!=InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer p)
                || !(event.getTarget() instanceof ServerPlayer other) || p==other || p.level()!=other.level()
                || p.level().dimension()!=Level.OVERWORLD || !p.isShiftKeyDown() || !other.isShiftKeyDown()
                || !p.getMainHandItem().isEmpty() || !p.getOffhandItem().isEmpty()
                || !AbyssGates.player(p) || !AbyssGates.player(other)
                || !p.canInteractWithEntity(other,0) || !p.hasLineOfSight(other)) return;
        var level=p.serverLevel();
        var data=GateData.get(level.getServer());
        // Only an explicit interaction selects a recipient. No proximity fan-out.
        var city=find(data,p);
        if (city==null || !city.open() || !city.hosts.contains(p.getUUID())
                || city.guests.contains(other.getUUID()) || !sill(level,city.door.anchor())) return;
        var center=Vec3.atCenterOf(city.door.anchor());
        if (p.distanceToSqr(center)>36 || other.distanceToSqr(center)>36) return;
        data.admit(city,other.getUUID(),false);
        other.sendSystemMessage(text("invited"));
        p.displayClientMessage(text("invites",other.getDisplayName()),true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    static void click(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().dimension()!=Level.OVERWORLD
                || !AbyssGates.player(p) || !p.canInteractWithBlock(event.getPos(),0)
                || !sill(p.serverLevel(),event.getPos())) return;
        var level=p.serverLevel();
        var data=GateData.get(level.getServer());
        var city=discover(data,p,event.getPos());
        if (city==null) return;
        int slot=city.door.slot(event.getPos());
        if (slot<0) {
            p.displayClientMessage(status(city),true);
            return;
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
        if (event.getHand()!=InteractionHand.MAIN_HAND) return;
        var stack=p.getMainHandItem();
        if (GateData.seal(stack)<0 && GateData.seal(p.getOffhandItem())>=0) stack=p.getOffhandItem();
        if (city.open()) {
            if (city.legacy && GateData.seal(stack)>=0 && !AbyssGates.permitted(data,p,city)) {
                if (!p.isShiftKeyDown()) p.displayClientMessage(text("legacy"),true);
                else if (Passage.available(p,level.getServer().getLevel(AbyssGates.ABYSS),city)) {
                    stack.shrink(1);
                    data.admit(city,p.getUUID(),true);
                    p.displayClientMessage(text("restored"),true);
                }
            } else if (stack.isEmpty()) Passage.request(data,p,city,true);
            else p.displayClientMessage(status(city),true);
            return;
        }
        if (!city.filled(slot) && GateData.seal(stack)==slot) {
            Passage.prepareSeal(data,p,city,slot,stack);
            return;
        }
        p.displayClientMessage(text(city.filled(slot)?"filled":"wrong",text("slot_"+slot)),true);
    }

    static boolean inReach(ServerPlayer p,GateData.City city,int slot) {
        var pos=city.door.socket(slot);
        return p.canInteractWithBlock(pos,0) && sill(p.serverLevel(),pos) && sill(p.serverLevel(),city.door.anchor());
    }

    static void pay(GateData data,ServerPlayer p,GateData.City city,int slot,net.minecraft.world.item.ItemStack stack) {
        var level=p.serverLevel();
        var result=data.insert(city,slot,stack);
        if (result==GateData.Result.WRONG) {
            p.displayClientMessage(text("wrong",text("slot_"+slot)),true);
            return;
        }
        if (result==GateData.Result.FILLED) {
            p.displayClientMessage(text("filled",text("slot_"+slot)),true);
            return;
        }
        data.admit(city,p.getUUID(),true);
        boolean opened=result==GateData.Result.OPENED;
        level.playSound(null,city.door.socket(slot),opened?SoundEvents.END_PORTAL_SPAWN:SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.BLOCKS,opened?.7f:1,opened?.8f:1+slot*.18f);
        for (var other:level.players()) if (other.distanceToSqr(Vec3.atCenterOf(city.door.anchor()))<18*18)
            other.displayClientMessage(status(city),true);
    }

    private static Component status(GateData.City city) {
        if (city.open()) return text("open",city.won);
        var line=Component.empty();
        for (int i=0;i<3;i++) {
            if (i!=0) line.append("   ");
            line.append(city.filled(i)?"◆ ":"◇ ").append(text("slot_"+i));
        }
        return text("guide",line);
    }

    private static GateData.City find(GateData data,ServerPlayer p) {
        var tag=p.getPersistentData();
        if (tag.contains(SEEN)) {
            var seen=data.cities.get(tag.getLong(SEEN));
            if (seen!=null && p.distanceToSqr(Vec3.atCenterOf(seen.door.anchor()))<=18*18) return seen;
            tag.remove(SEEN);
        }
        var at=p.blockPosition();
        var below=discover(data,p,at.below());
        if (below!=null) return below;
        if (p.getY()>16 || (p.tickCount+p.getId())%20!=0) return null;
        // Check only the loaded floor band around a player. Do not locate structures or scan whole chunks.
        var cursor=new BlockPos.MutableBlockPos();
        int left=at.getX()-7,right=at.getX()+7,north=at.getZ()-7,south=at.getZ()+7;
        for (int cx=left>>4;cx<=right>>4;cx++) for (int cz=north>>4;cz<=south>>4;cz++) {
            var chunk=p.serverLevel().getChunkSource().getChunkNow(cx,cz);
            if (chunk==null) continue;
            for (int y=at.getY()-2;y<=at.getY()+1;y++)
                for (int x=Math.max(left,cx*16);x<=Math.min(right,cx*16+15);x++)
                    for (int z=Math.max(north,cz*16);z<=Math.min(south,cz*16+15);z++) {
                        cursor.set(x,y,z);
                        if (chunk.getBlockState(cursor).is(Blocks.REINFORCED_DEEPSLATE))
                            return discover(data,p,cursor.immutable());
                    }
        }
        return null;
    }

    static void approach(GateData data,ServerPlayer p) {
        if ((p.tickCount+p.getId())%2!=0 || data.trips.containsKey(p.getUUID())) return;
        var city=find(data,p);
        if (city==null) return;
        var level=p.serverLevel();
        var door=city.door;
        var anchor=door.anchor();
        if (!sill(level,anchor)) return;
        var relative=p.position().subtract(Vec3.atBottomCenterOf(anchor));
        var front=door.front();
        double normal=relative.x*front.getStepX()+relative.z*front.getStepZ();
        double along=relative.z*front.getStepX()-relative.x*front.getStepZ();
        if (city.open() && !p.isShiftKeyDown() && Math.abs(normal)<.8 && Math.abs(along)<10 && relative.y>=.9 && relative.y<7) {
            Passage.request(data,p,city,true);
            return;
        }
        if ((p.tickCount+p.getId())%10!=0) return;
        for (int i=0;i<3;i++) {
            Vec3 at=Vec3.atCenterOf(door.socket(i)).add(0,.68,0);
            level.sendParticles(p,GEMS[i],false,at.x,at.y,at.z,city.filled(i)?12:3,.18,.08,.18,.01);
            if (city.filled(i)) level.sendParticles(p,ParticleTypes.END_ROD,false,at.x,at.y,at.z,2,.1,.12,.1,.01);
        }
        if (city.open()) {
            for (int i=-2;i<=2;i++) {
                var at=Vec3.atCenterOf(anchor.relative(front.getClockWise(),4*i)).add(0,2.4,0);
                level.sendParticles(p,ParticleTypes.REVERSE_PORTAL,false,at.x,at.y,at.z,8,1,1,.13,.01);
            }
        }
        if (relative.lengthSqr()<12*12 && (p.tickCount+p.getId())%40==0)
            p.displayClientMessage(status(city),true);
    }
}
