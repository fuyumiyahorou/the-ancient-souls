package dev.theancientsouls.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.theancientsouls.accessories.StoredAmmo;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ProjectileWeaponItem.class)
abstract class StoredAmmoDrawMixin {
    // Vanilla decides infinity, creative mode, projectile components and multishot. Work
    // on a detached copy so a failed debit can reject the entire volley before firing.
    @WrapMethod(method="draw")
    private static List<ItemStack> ancient$draw(ItemStack weapon, ItemStack ammo, LivingEntity shooter,
                                                 Operation<List<ItemStack>> original) {
        if (!(shooter instanceof ServerPlayer owner) || !StoredAmmo.quoted(ammo))
            return original.call(weapon, ammo, shooter);
        var working = ammo.copy();
        var projectiles = original.call(weapon, working, shooter);
        if (projectiles.isEmpty()) return projectiles;
        int used = ammo.getCount() - working.getCount();
        return StoredAmmo.consume(owner, ammo, used) ? projectiles : List.of();
    }
}
