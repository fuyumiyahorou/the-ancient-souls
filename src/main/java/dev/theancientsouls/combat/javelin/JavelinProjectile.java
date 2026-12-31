package dev.theancientsouls.combat.javelin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

/** Persist a single worn stack with vanilla's projectile, never a second item drop. */
public final class JavelinProjectile extends AbstractArrow {
    private boolean struck;

    public JavelinProjectile(EntityType<? extends JavelinProjectile> type,Level level) { super(type,level); }

    JavelinProjectile(Player owner,ItemStack carried,boolean creative) {
        super(FieldJavelin.PROJECTILE.get(),owner,owner.level(),carried,null);
        pickup=creative ? Pickup.CREATIVE_ONLY : spent() ? Pickup.DISALLOWED : Pickup.ALLOWED;
    }

    @Override protected ItemStack getDefaultPickupItem() { return FieldJavelin.ITEM.toStack(); }

    private boolean spent() {
        var stack=getPickupItemStackOrigin();
        return !stack.is(FieldJavelin.ITEM.get()) || stack.getCount()!=1 || stack.getDamageValue()>=stack.getMaxDamage();
    }

    @Override protected boolean canHitEntity(Entity entity) { return !struck && super.canHitEntity(entity); }

    @Override protected void onHitEntity(EntityHitResult result) {
        if (struck) return;
        struck=true;
        if (!level().isClientSide()) {
            result.getEntity().hurt(damageSources().thrown(this,getOwner()),5);
            playSound(SoundEvents.ARROW_HIT,1,.8f);
        }
        setDeltaMovement(getDeltaMovement().multiply(-.04,-.08,-.04));
    }

    @Override protected void onHitBlock(BlockHitResult result) {
        struck=true;
        if (spent()) {
            if (!level().isClientSide()) playSound(SoundEvents.ITEM_BREAK,.8f,.85f);
            discard();
        } else super.onHitBlock(result);
    }

    @Override protected boolean tryPickup(Player player) {
        return !isRemoved() && !spent() && ownedBy(player) && super.tryPickup(player);
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Struck",struck);
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        struck=tag.getBoolean("Struck") || inGround;
    }
}
