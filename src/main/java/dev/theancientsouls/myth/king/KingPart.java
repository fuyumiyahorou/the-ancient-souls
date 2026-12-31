package dev.theancientsouls.myth.king;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.neoforged.neoforge.entity.PartEntity;

/** Like an EnderDragonPart, a hit proxy shares the parent's tracking, persistence and damage source. */
final class KingPart extends PartEntity<DragonKing> {
    private final int head;
    private final EntityDimensions shape;
    private final double x,y,z;

    KingPart(DragonKing owner,int head,double x,double y,double z,float width,float height) {
        super(owner);
        this.head=head;
        this.x=x;
        this.y=y;
        this.z=z;
        shape=EntityDimensions.scalable(width,height);
        refreshDimensions();
    }

    void follow() {
        var body=getParent();
        double angle=body.getYRot()*Math.PI/180;
        double cos=Math.cos(angle),sin=Math.sin(angle);
        setPos(body.getX()+x*cos-z*sin,body.getY()+y,body.getZ()+z*cos+x*sin);
    }

    @Override public EntityDimensions getDimensions(Pose pose) { return shape; }
    @Override public boolean isPickable() { return getParent().isAlive() && (head<0 || getParent().hp(head)>0); }
    @Override public boolean hurt(DamageSource source,float amount) {
        return isPickable() && getParent().hit(head,source,amount);
    }
    @Override public boolean is(Entity other) { return other==this || other==getParent(); }
    @Override public boolean shouldBeSaved() { return false; }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket(ServerEntity tracker) {
        throw new UnsupportedOperationException("Tracked with the three-headed king");
    }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
}
